package dev.qqregions.compat;

import dev.qqregions.QQRegions;
import dev.qqregions.config.Config;
import dev.qqregions.selection.Selection;
import dev.qqregions.selection.SelectionManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Защита от чужих инструментов выделения WorldEdit/WorldGuard и от их
 * команд - без единого изменения уже работающей логики плагина.
 *
 * <p>Три независимых механизма (все выключаются в config.yml → compat.worldedit):
 *
 * <ol>
 *   <li><b>Обезвреживание инструмента.</b> WorldEdit слушает только
 *       {@code PlayerInteractEvent}. Мы ловим его на {@link EventPriority#LOWEST}
 *       (раньше WE) и для игрока без bypass-права отвязываем инструмент от
 *       предмета: {@code LocalSession.setTool(itemType, null)}. Предмет при этом
 *       остаётся полностью ванильным - добыча и установка блоков не ломаются,
 *       просто WE перестаёт считать этот предмет своим инструментом. Если
 *       отвязать не вышло (например, у сервера задан WE default-tool), клик
 *       отменяется - это запасной путь.</li>
 *   <li><b>Материалы сторонних плагинов.</b> Для материалов из
 *       {@code blocked-materials} (например «кожа» для просмотра региона)
 *       клик отменяется напрямую - отменять нужно, потому что отвязать
 *       чужой инструмент нечем.</li>
 *   <li><b>Перехват команд.</b> Команды из {@code command-overrides}
 *       ({@code //wand} и т.п.) игроку без bypass-права не выдают топор, а
 *       открывают наше меню выделения (или ставят точку).</li>
 * </ol>
 *
 * <p>Дополнительно (точечно, по галочке в конфиге) плагин умеет <b>читать</b>
 * выделение WorldEdit/FAWE, чтобы {@code /rg create} работал с областью,
 * выбранной обычным топором //wand. Импорт выполняется только для игроков с
 * правом {@code compat.worldedit.import-permission} и никогда не трогает
 * выделение во время нашей интерактивной сессии.
 */
public final class ExternalToolGuard implements Listener {

    private final QQRegions plugin;
    private final WeCompat we;

    /** Троттлинг уведомлений: игрок → время последнего сообщения. */
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    /** Игроки с уже запланированной синхронизацией выделения WE (защита от дублей). */
    private final java.util.Set<UUID> pendingSync = new java.util.HashSet<>();
    /**
     * Игроки, которым на ближайшем тике импорта нужно лишь «запомнить» текущее
     * выделение WE (вход/респавн/смена мира), а не импортировать его. Иначе
     * сохранённое FAWE выделение при входе всплывает как новое (боссбар +
     * подсветка), будто игрок снова что-то выделяет.
     */
    private final java.util.Set<UUID> awaitingFirstSync = new java.util.HashSet<>();

    public ExternalToolGuard(QQRegions plugin, WeCompat we) {
        this.plugin = plugin;
        this.we = we;
    }

    private Config.WeCompatOptions opt() {
        return plugin.config().compat();
    }

    /** Право на внешние инструменты (кроме админа). */
    private boolean mayUse(Player p) {
        return opt().canUseExternalTools(p, p.hasPermission("qqregions.admin"));
    }

    // ---------------- инструменты ----------------

    /**
     * Клик предметом, который WorldEdit считает своим инструментом.
     * LOWEST - раньше WorldEdit (он слушает на NORMAL).
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        Config.WeCompatOptions o = opt();
        Player p = e.getPlayer();
        if (p.isDead()) {
            return;
        }
        if (mayUse(p)) {
            // У админа инструмент WE работает - подхватываем его выделение
            // (после того, как WE обработает клик, т.е. на следующем тике).
            if (e.getHand() == EquipmentSlot.HAND) {
                ItemStack hand = e.getItem() != null ? e.getItem() : heldItem(p, e.getHand());
                if (we.isWeTool(p, hand)) {
                    scheduleSync(p);
                }
            }
            return;
        }

        // Клик по воздуху физически ничего не значит - трогать нечего.
        if (e.getAction() == Action.PHYSICAL) {
            return;
        }

        ItemStack hand = e.getItem() != null ? e.getItem() : heldItem(p, e.getHand());

        // 1) Инструмент WorldEdit: отвязываем от предмета (предмет остаётся ванильным).
        if (o.block && we.isWeTool(p, hand)) {
            if (we.unbindTool(p, hand)) {
                if (o.notifyToolUnbound) {
                    notifyBlockedTool(p, "compat.tool-unbound", null);
                }
            } else {
                // Отвязать не вышло - глушим клик, чтобы инструмент точно не сработал.
                if (e.getHand() == EquipmentSlot.HAND) {
                    e.setCancelled(true);
                    plugin.dbg("external tool click blocked (fallback): " + p.getName());
                    if (o.notifyToolBlocked) {
                        notifyBlockedTool(p, "compat.tool-blocked", null);
                    }
                }
            }
            return;
        }

        // 2) Инструменты других плагинов (например WG-кожа): отменяем клик.
        //    Только для «настоящих» кликов, без PHYSICAL (уже отсечён выше).
        if (o.isBlockedMaterial(hand == null ? null : hand.getType())
                && e.getHand() == EquipmentSlot.HAND) {
            e.setCancelled(true);
            if (o.notifyMaterialBlocked) {
                notifyBlockedTool(p, "compat.material-blocked", null);
            }
        }
    }

    private ItemStack heldItem(Player p, EquipmentSlot slot) {
        if (slot == null) {
            return null;
        }
        return slot == EquipmentSlot.OFF_HAND
                ? p.getInventory().getItemInOffHand()
                : p.getInventory().getItemInMainHand();
    }

    /**
     * Перехват команд WorldEdit/WorldGuard: //wand и прочие из конфига.
     * LOWEST - раньше Bukkit-диспетчера команд.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Config.WeCompatOptions o = opt();
        Player p = e.getPlayer();
        if (mayUse(p)) {
            // Админ: команда уходит в WE как обычно, но выделение после неё
            // (//pos1|//pos2|//expand|//chunk...) надо подхватить нам.
            if (isSelectionCommand(rawCommand(e.getMessage()))) {
                scheduleSync(p);
            }
            return;
        }
        if (!o.overrideCommands) {
            return;
        }
        String raw = e.getMessage();
        if (raw == null || raw.length() < 2) {
            return;
        }
        String cmd = raw.substring(1).split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        boolean overridden = o.isOverridden(cmd);
        if (!overridden) {
            // Also try without extra leading slash for // commands
            String alt = cmd.startsWith("/") ? cmd.substring(1) : "/" + cmd;
            if (o.isOverridden(alt)) {
                overridden = true;
                cmd = alt;
            } else if (o.isOverridden(cmd.replace("//", "/"))) {
                overridden = true;
                cmd = cmd.replace("//", "/");
            }
        }
        // Встроенный список команд выделения WE (если включён в конфиге).
        // Список настраивается: compat.worldedit.built-in-overrides.
        if (!overridden) {
            String c2 = cmd;
            if (c2.startsWith("//")) c2 = c2.substring(1);
            String base2 = c2.startsWith("/") ? c2.substring(1) : c2;
            if (o.isBuiltInOverridden(base2)) {
                overridden = true;
                cmd = "/" + base2;
            }
        }
        if (!overridden) {
            return;
        }
        e.setCancelled(true);
        if (o.notifyCommandOverridden) {
            notifyBlockedTool(p, "compat.command-overridden", "/" + cmd);
        }
        runAction(p, cmd);
        plugin.dbg("external command overridden '" + cmd + "' by " + p.getName());
    }

    /** Команда без ведущих слешей (для сравнения с именами WE-команд). */
    private static String rawCommand(String message) {
        if (message == null || message.length() < 2) {
            return "";
        }
        String cmd = message.substring(1).split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        while (cmd.startsWith("/")) {
            cmd = cmd.substring(1);
        }
        return cmd;
    }

    /**
     * Команды WE/FAWE, которые меняют выделение. После них синхронизируем
     * выделение игрока с QQRegions (точки + подсветка).
     */
    private static boolean isSelectionCommand(String cmd) {
        if (cmd == null || cmd.isEmpty()) {
            return false;
        }
        switch (cmd) {
            case "pos1", "pos2", "hpos1", "hpos2", "1", "2", "chunk", "expand", "contract",
                 "outset", "inset", "shift", "sel", "deselect", "gsel", "wand", "w",
                 "cube", "sphere", "cyl", "cylinder", "prism", "hcyl", "ellipsoid",
                 "poly", "hpoly" -> {
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Запланировать синхронизацию выделения WE -> QQRegions на следующий тик
     * (к этому моменту WE уже обработал клик/команду и обновил сессию).
     * Защита от дублей: на игрока - одна задача.
     */
    private void scheduleSync(Player p) {
        if (!mayImport(p)) {
            return;
        }
        UUID id = p.getUniqueId();
        if (!pendingSync.add(id)) {
            return;
        }
        plugin.dbg("WE sync scheduled for " + p.getName());
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            pendingSync.remove(id);
            try {
                we.importIfChanged(p);
            } catch (Throwable t) {
                plugin.dbg("WE sync failed for " + p.getName() + ": " + t);
            }
        });
    }

    /** Что делать вместо перехваченной команды. */
    private void runAction(Player p, String cmd) {
        // Специальная обработка для команд модификации выделения
        String suggestion = getSuggestion(cmd);
        if (suggestion != null) {
            // Для этих команд просто блокируем с подсказкой, не запускаем интерактивный режим
            try {
                plugin.lang().send(p, "compat.command-overridden-suggest", "command", "//" + normalizeCmd(cmd), "suggest", suggestion);
                return;
            } catch (Throwable t) {
                p.sendMessage("§6[QQRegions] §7Команда §f//" + normalizeCmd(cmd) + " §7перехвачена. Попробуйте §f" + suggestion);
                return;
            }
        }
        // //wand и подобные открывают наш интерактивный выбор.
        SelectionManager mgr = plugin.selections();
        if (mgr.worldDisabledFor(p)) {
            plugin.lang().send(p, "general.disabled-world");
            return;
        }
        if (mgr.startSession(p)) {
            // Сообщения о старте сессии отправляет InteractSession.start().
            return;
        }
        plugin.lang().send(p, "select.interactive-off");
    }

    private String normalizeCmd(String cmd) {
        if (cmd == null) return "";
        String c = cmd.toLowerCase(Locale.ROOT);
        if (c.startsWith("//")) return c.substring(2);
        if (c.startsWith("/")) return c.substring(1);
        return c;
    }

    private String getSuggestion(String cmd) {
        String base = plugin.config().commandName();
        String c = cmd == null ? "" : cmd.toLowerCase(Locale.ROOT);
        if (c.startsWith("//")) {
            c = c.substring(1);
        }
        String c2 = c.startsWith("/") ? c.substring(1) : c;
        return switch (c2) {
            case "expand" -> "/" + base + " select expand";
            case "contract" -> "/" + base + " select expand";
            case "outset" -> "/" + base + " select outset";
            case "inset" -> "/" + base + " select outset";
            case "shift" -> "/" + base + " select expand";
            case "chunk" -> "/" + base + " select chunk";
            case "pos1", "hpos1", "1" -> "/" + base + " select pos 1";
            case "pos2", "hpos2", "2" -> "/" + base + " select pos 2";
            case "sel", "deselect", "gsel" -> "/" + base + " select";
            default -> "/" + base + " select";
        };
    }

    /** Уведомление о том, что внешний инструмент отключён (не чаще раза в 3 с). */
    public void notifyBlockedTool(Player p, String key, String arg) {
        long now = System.currentTimeMillis();
        Long last = lastNotice.get(p.getUniqueId());
        if (last != null && now - last < 3000L) {
            return;
        }
        lastNotice.put(p.getUniqueId(), now);
        if (arg != null) {
            plugin.lang().send(p, key, "command", arg);
        } else {
            plugin.lang().send(p, key, "alias", plugin.config().commandName());
        }
    }

    // ---------------- импорт выделения из WorldEdit ----------------

    /**
     * Живой импорт выделения из WorldEdit/FAWE: выделил область топором
     * //wand - она появилась и у нас. Вызывается из общего тика плагина.
     */
    public void tickImport() {
        Config.WeCompatOptions o = opt();
        if (!o.importSelection || o.importIntervalTicks <= 0 || !we.available()) {
            return;
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            // Первое наблюдение после входа/респавна/смены мира: только
            // запоминаем существующее (возможно, сохранённое FAWE) выделение,
            // не показывая его. Импорт включится со следующего изменения.
            if (awaitingFirstSync.remove(p.getUniqueId())) {
                try {
                    we.prime(p);
                } catch (Throwable t) {
                    plugin.dbg("WE prime failed for " + p.getName() + ": " + t);
                }
                continue;
            }
            if (!mayImport(p)) {
                continue;
            }
            if (plugin.selections().worldDisabledFor(p)) {
                continue;
            }
            try {
                we.importIfChanged(p);
            } catch (Throwable t) {
                plugin.dbg("WE import failed for " + p.getName() + ": " + t);
            }
        }
    }

    /**
     * Может ли игрок импортировать выделение WE (и получать наши точки
     * и подсветку). Админ (qqregions.admin) - всегда: у него топор WE
     * работает, значит выделение должно быть видно и в QQRegions
     * (иначе /rg create не понимает, что выбрано).
     */
    public boolean mayImport(Player p) {
        Config.WeCompatOptions o = opt();
        if (!o.importSelection) {
            return false;
        }
        if (p.hasPermission("qqregions.admin")) {
            return true;
        }
        String perm = o.importPermission;
        return perm != null && !perm.trim().isEmpty() && p.hasPermission(perm.trim());
    }

    /** Нужно ли держать WE-селекцию игрока в синхроне с нашей. */
    private boolean mirrorsWe(Player p) {
        return plugin.config().syncWorldEdit() && we.available()
                && (plugin.selections().session(p) != null || mayImport(p));
    }

    /** Наше выделение изменилось (кнопки, колесо, команды) - отразить в WE/sVis. */
    public void mirrorToWe(Player p, Selection sel) {
        try {
            if (mirrorsWe(p)) {
                we.push(p, sel);
            }
        } catch (Throwable t) {
            plugin.dbg("WE mirror failed for " + p.getName() + ": " + t);
        }
    }

    /** Полный сброс границ - очистить и WE-селекцию. */
    public void clearWe(Player p) {
        try {
            if (mirrorsWe(p)) {
                we.clearSelector(p);
            }
        } catch (Throwable t) {
            plugin.dbg("WE clear failed for " + p.getName() + ": " + t);
        }
    }

    /**
     * Выделение для создания региона: наше, иначе - импорт из WorldEdit.
     * Используется /rg create и кнопкой «создать», чтобы //wand работал.
     */
    public Selection selectionFor(Player p) {
        Selection own = plugin.selections().get(p);
        if (own != null || !mayImport(p)) {
            return own;
        }
        Selection ext = we.selection(p);
        if (ext == null) {
            return null;
        }
        SelectionManager mgr = plugin.selections();
        Selection clamped = mgr.clampToWorld(ext);
        mgr.set(p, clamped);
        mgr.touch(p);
        we.forget(p);
        plugin.dbg("WE selection adopted on create by " + p.getName());
        return clamped;
    }

    // ---------------- события жизненного цикла ----------------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        we.forget(e.getPlayer());
        // На первом тике импорта не подхватывать сохранённое FAWE выделение.
        awaitingFirstSync.add(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        we.forget(e.getPlayer());
        awaitingFirstSync.add(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        we.forget(e.getPlayer());
        awaitingFirstSync.add(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        we.forget(e.getPlayer());
        awaitingFirstSync.remove(e.getPlayer().getUniqueId());
        lastNotice.remove(e.getPlayer().getUniqueId());
    }

    /** Сброс кэшей при выключении. */
    public void clear() {
        we.clear();
        lastNotice.clear();
        pendingSync.clear();
        awaitingFirstSync.clear();
    }
}
