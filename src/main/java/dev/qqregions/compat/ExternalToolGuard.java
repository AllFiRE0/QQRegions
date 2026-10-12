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
 * команд — без единого изменения уже работающей логики плагина.
 *
 * <p>Три независимых механизма (все выключаются в config.yml → compat.worldedit):
 *
 * <ol>
 *   <li><b>Обезвреживание инструмента.</b> WorldEdit слушает только
 *       {@code PlayerInteractEvent}. Мы ловим его на {@link EventPriority#LOWEST}
 *       (раньше WE) и для игрока без bypass-права отвязываем инструмент от
 *       предмета: {@code LocalSession.setTool(itemType, null)}. Предмет при этом
 *       остаётся полностью ванильным — добыча и установка блоков не ломаются,
 *       просто WE перестаёт считать этот предмет своим инструментом. Если
 *       отвязать не вышло (например, у сервера задан WE default-tool), клик
 *       отменяется — это запасной путь.</li>
 *   <li><b>Материалы сторонних плагинов.</b> Для материалов из
 *       {@code blocked-materials} (например «кожа» для просмотра региона)
 *       клик отменяется напрямую — отменять нужно, потому что отвязать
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
     * LOWEST — раньше WorldEdit (он слушает на NORMAL).
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        Config.WeCompatOptions o = opt();
        Player p = e.getPlayer();
        if (p.isDead() || mayUse(p)) {
            return;
        }

        // Клик по воздуху физически ничего не значит — трогать нечего.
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
                // Отвязать не вышло — глушим клик, чтобы инструмент точно не сработал.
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
     * LOWEST — раньше Bukkit-диспетчера команд.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Config.WeCompatOptions o = opt();
        if (!o.overrideCommands) {
            return;
        }
        Player p = e.getPlayer();
        if (mayUse(p)) {
            return;
        }
        String raw = e.getMessage();
        if (raw == null || raw.length() < 2) {
            return;
        }
        String cmd = raw.substring(1).split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (!o.isOverridden(cmd)) {
            return;
        }
        e.setCancelled(true);
        if (o.notifyCommandOverridden) {
            notifyBlockedTool(p, "compat.command-overridden", "/" + cmd);
        }
        runAction(p, cmd);
        plugin.dbg("external command overridden '" + cmd + "' by " + p.getName());
    }

    /** Что делать вместо перехваченной команды. */
    private void runAction(Player p, String cmd) {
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
     * //wand — она появилась и у нас. Вызывается из общего тика плагина.
     */
    public void tickImport() {
        Config.WeCompatOptions o = opt();
        if (!o.importSelection || o.importIntervalTicks <= 0 || !we.available()) {
            return;
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!p.hasPermission(o.importPermission)) {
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

    /** Может ли игрок импортировать выделение WE (а не просто иметь bypass). */
    public boolean mayImport(Player p) {
        Config.WeCompatOptions o = opt();
        return o.importSelection && p.hasPermission(o.importPermission);
    }

    /**
     * Выделение для создания региона: наше, иначе — импорт из WorldEdit.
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
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        we.forget(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        we.forget(e.getPlayer());
        lastNotice.remove(e.getPlayer().getUniqueId());
    }

    /** Сброс кэшей при выключении. */
    public void clear() {
        we.clear();
        lastNotice.clear();
    }
}
