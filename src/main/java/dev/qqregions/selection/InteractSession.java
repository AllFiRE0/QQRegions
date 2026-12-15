package dev.qqregions.selection;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import dev.qqregions.QQRegions;
import dev.qqregions.config.Config;
import dev.qqregions.config.SelectionTemplate;
import dev.qqregions.gui.MenuItem;
import dev.qqregions.util.Msg;
import dev.qqregions.wg.RegionException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * Интерактивная сессия выделения (/region select).
 * Сохраняет инвентарь игрока, выкладывает кнопки в хотбар (слоты можно
 * свободно переключать; действие — кликом зажатой кнопкой), колесо мыши
 * в режиме выделения двигает активную точку. Частицы и боссбар настраиваются
 * в config.yml. Если включён sync-worldedit, выделение передаётся в WorldEdit
 * (sVis подсвечивает область автоматически).
 */
public class InteractSession {

    public static final int SLOT_CREATE = 0;
    public static final int SLOT_POINT = 1;
    public static final int SLOT_AXE = 2;
    public static final int SLOT_SELECT = 3;
    public static final int SLOT_RESET = -1;
    public static final int SLOT_CANCEL = 8;

    /** Ключ NBT-тега кнопки сессии (значение = id кнопки из config: "create",
     *  "point"|"axe"|"select"|"reset"|"cancel"; слот -1 = кнопка скрыта). */
    public static final String BTN_TAG_KEY = "session-button";

    private final QQRegions plugin;
    private final Player player;

    private final ItemStack[] contents;
    private final ItemStack[] armor;
    private final ItemStack offhand;

    private boolean selectingMode = false;
    private int activePoint = 2;
    private boolean namePrompt = false;

    private BossBar bar;
    private NamespacedKey barKey;
    private int barTimer = 0;
    /** таймеры экшнбаров select-status (тик плагина раз в 5 серверных тиков). */
    private int selectTimer = 0;
    private int infoTimer = 0;
    /** mobs-ignore-player: сброс цели мобов, которые уже нацелились на игрока
     *  (раз в секунду; новые попытки отсекает InteractListener.onTarget). */
    private int mobIgnoreTimer = 0;

    /** Общий рендер выделения (частицы или блок-дисплеи). */
    private final SelectionView view;

    /** Мир, в котором живёт сессия (для сброса WE-селекции). */
    private final World world;

    /** Прежняя WE-селекция игрока: сохраняем на старте и возвращаем в конце. */
    private Region prevRegion;
    private com.sk89q.worldedit.world.World weWorld;

    public InteractSession(QQRegions plugin, Player player) {
        this.plugin = plugin;
        this.player = player;
        this.world = player.getWorld();
        PlayerInventory inv = player.getInventory();
        this.contents = inv.getContents().clone();
        this.armor = inv.getArmorContents().clone();
        this.offhand = inv.getItemInOffHand().clone();
        this.view = new SelectionView(plugin, player);
    }

    /** Запускает сессию. Возвращает false, если инвентарь не удалось снять на
     *  диск — сессия не стартует, игрок не остаётся без вещей. */
    public boolean start() {
        String uuid = player.getUniqueId().toString();
        if (!plugin.store().save(uuid, player.getInventory())) {
            plugin.lang().send(player, "select.interactive-on-fail");
            return false;
        }
        PlayerInventory inv = player.getInventory();
        inv.clear();
        inv.setItemInOffHand(null);
        renderButtons();
        inv.setHeldItemSlot(plugin.config().buttonSlot("select"));
        rebindExisting();
        plugin.lang().send(player, "select.interactive-on");
        plugin.lang().sendMsg(player, "select.interactive-help");
        plugin.dbg("session start: " + player.getName() + " @" + world.getName()
                + " (syncWorldEdit=" + plugin.config().syncWorldEdit() + ")");
        saveWorldEditSelector();
        return true;
    }

    /** Запоминаем прежнюю WE-селекцию, чтобы вернуть её игроку после сессии. */
    private void saveWorldEditSelector() {
        if (!plugin.config().syncWorldEdit()) {
            return;
        }
        try {
            weWorld = BukkitAdapter.adapt(world);
            com.sk89q.worldedit.LocalSession session = com.sk89q.worldedit.WorldEdit.getInstance()
                    .getSessionManager().get(BukkitAdapter.adapt(player));
            prevRegion = session.getSelection(weWorld);
        } catch (Throwable t) {
            plugin.dbg("WE selector save failed for " + player.getName() + ": " + t);
            prevRegion = null;
        }
    }

    private ItemStack button(String id, String nameKey) {
        String texture = plugin.config().buttonTexture(id);
        ItemStack item = texture == null
                ? new ItemStack(plugin.config().buttonMaterial(id))
                : new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            MenuItem.hideVanillaTooltip(meta);
            meta.displayName(Msg.color(plugin.lang().get(nameKey)));
            List<Component> lore = lore(nameKey + "-lore");
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }
            if (texture != null && meta instanceof org.bukkit.inventory.meta.SkullMeta skull) {
                applySkin(skull, texture);
            }
            meta.getPersistentDataContainer().set(buttonKey(), PersistentDataType.STRING, id);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Кладёт на головку текстуру скина из base64 value (value из profile
     *  текстур, не URL). Через MenuItem.applyHeadTexture — тот же путь, что
     *  используют головы в меню (paper-профиль + property "textures", при
     *  провале — рефлексия OBC), без прямых запросов: клиент сам подтянет,
     *  если такой скин есть. */
    private void applySkin(org.bukkit.inventory.meta.SkullMeta skull, String value) {
        try {
            dev.qqregions.gui.MenuItem.applyHeadTexture(skull, null, value);
        } catch (Throwable t) {
            plugin.dbg("applySkin failed for button: " + t);
        }
    }

    /** Собирает описание из lang-списка: каждая строка красится отдельно,
     *  пустые строки становятся пустыми компонентами (разделителями в лоре). */
    private List<Component> lore(String key) {
        List<Component> lines = new ArrayList<>();
        for (String l : plugin.lang().stringList(key)) {
            if (l == null || l.isEmpty()) {
                lines.add(Component.empty());
                continue;
            }
            for (String seg : l.split("\n", -1)) {
                lines.add(seg.isEmpty() ? Component.empty() : Msg.color(seg));
            }
        }
        return lines;
    }

    /** Раскладка кнопок вне режима выделения (слоты из config; слот -1 = скрыть). */
    private void renderButtons() {
        PlayerInventory inv = player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            inv.setItem(slot, null);
        }
        Config cfg = plugin.config();
        putButton(inv, cfg, "create", "select.button-create");
        putButton(inv, cfg, "point", "select.button-point");
        putButton(inv, cfg, "axe", "select.button-axe");
        putButton(inv, cfg, "select", "select.button-select");
        putButton(inv, cfg, "reset", "select.button-reset");
        putButton(inv, cfg, "cancel", "select.button-cancel");
    }

    /** Кладёт кнопку в её слот, если слот валидный (0-8); -1 = кнопка скрыта. */
    private void putButton(PlayerInventory inv, Config cfg, String id, String nameKey) {
        int slot = cfg.buttonSlot(id);
        if (slot >= 0 && slot <= 8) {
            inv.setItem(slot, button(id, nameKey));
        }
    }

    /** Раскладка «стеклянные панели» в режиме выделения: все 9 слотов.
     *  Выбранный слот всегда возвращается на центр (SCM): тогда клавиши 4/6
     *  меняют слот с 4-го, и InteractListener трактует их как шаги колеса. */
    private void renderSelectHotbar() {
        PlayerInventory inv = player.getInventory();
        Config.PointStyle style = plugin.config().pointStyle(activePoint);
        ItemStack pane = new ItemStack(style.pane);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            MenuItem.hideVanillaTooltip(meta);
            meta.displayName(Msg.color(plugin.lang().get(
                    activePoint == 1 ? "select.point-pane-1" : "select.point-pane-2")));
            List<Component> lore = lore(activePoint == 1 ? "select.point-pane-1-lore" : "select.point-pane-2-lore");
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }
            pane.setItemMeta(meta);
        }
        for (int slot = 0; slot < 9; slot++) {
            inv.setItem(slot, pane.clone());
        }
        inv.setHeldItemSlot(plugin.config().selectCenterSlot());
    }

    private NamespacedKey buttonKey() {
        return new NamespacedKey(plugin, "session-button");
    }

    // ---------- действия по кнопкам (клик зажатой кнопкой) ----------

    public void runButton(String id, boolean rightClick, Block clicked) {
        plugin.dbg("session button " + id + (rightClick ? " (RMB)" : " (LMB)")
                + " by " + player.getName());
        switch (id) {
            case "create":
                create();
                break;
            case "point":
                // Единая кнопка точек: ЛКМ = точка 1, ПКМ = точка 2 (как //hpos1|2).
                setPoint(rightClick ? 2 : 1);
                break;
            case "axe":
                // Топор (как в WorldGuard): ЛКМ = точка 1, ПКМ = точка 2 по блоку,
                // на который кликнули (блок рядом с игроком).
                if (clicked != null) {
                    setPointOn(clicked.getX(), clicked.getY(), clicked.getZ(), rightClick ? 2 : 1);
                }
                break;
            case "point1":
                setPoint(1);
                break;
            case "point2":
                setPoint(2);
                break;
            case "select":
                toggleSelect();
                break;
            case "reset":
                reset();
                break;
            case "cancel":
                cancel();
                break;
            default:
                break;
        }
    }

    /**
     * Перепривязка при смене режима: подхватываем выделение WE/FAWE (если у нас
     * своего ещё нет), а прежние точки дальше interactive.rebind-radius
     * сбрасываем полностью. Уцелевшие точки продолжает редактировать новый
     * режим — новые точки при этом не создаются.
     */
    private void rebindExisting() {
        try {
            plugin.toolGuard().selectionFor(player);
        } catch (Throwable t) {
            plugin.dbg("rebind: WE adopt failed for " + player.getName() + ": " + t);
        }
        if (plugin.selections().dropIfFar(player)) {
            selectingMode = false;
            resetWheelAcc();
            renderButtons();
        }
    }

    /** Убрать всю подсветку и WE-селекцию сессии (полный сброс границ). */
    public void dropVisuals() {
        view.cleanup();
        view.forgetFrame();
        hideBar();
        plugin.toolGuard().clearWe(player);
    }

    /** Кнопки «точка 1/2»: как /region select point — берём блок по прицелу
     *  (не дальше interactive.select-point-max-distance), иначе позицию игрока.
     *  Работает и в воздухе, и по блоку. */
    private void setPoint(int which) {
        rebindExisting();
        Block target = player.getTargetBlockExact(plugin.config().pointMaxDistance());
        BlockVector3 pos = target != null
                ? BlockVector3.at(target.getX(), target.getY(), target.getZ())
                : BlockVector3.at(player.getLocation().getBlockX(),
                        player.getLocation().getBlockY(), player.getLocation().getBlockZ());
        applyPoint(which, pos);
    }

    /** Топор: точка ставится на блок, по которому физически кликнули (блок
     *  рядом с игроком, как //pos1|2). Клик в воздухе ничего не делает. */
    private void setPointOn(int x, int y, int z, int which) {
        rebindExisting();
        applyPoint(which, BlockVector3.at(x, y, z));
    }

    private void applyPoint(int which, BlockVector3 pos) {
        SelectionManager mgr = plugin.selections();
        Selection sel = mgr.getOrCreate(player, player.getWorld());
        sel.setPos(which, pos);
        mgr.set(player, sel);
        syncWorldEdit();
        plugin.lang().send(player, plugin.lang().posSetKey(which),
                "point", plugin.lang().fmt("select.point-" + which),
                "x", String.valueOf(pos.getBlockX()),
                "y", String.valueOf(pos.getBlockY()),
                "z", String.valueOf(pos.getBlockZ()));
        plugin.dbg("button point" + which + " -> " + pos);
    }

    private void create() {
        SelectionManager mgr = plugin.selections();
        Selection sel = mgr.get(player);
        if (sel == null) {
            plugin.lang().send(player, "create.none", "alias", plugin.config().commandName());
            return;
        }
        if (mgr.belowMin(player, sel)) {
            SelectionTemplate t = mgr.template(player);
            plugin.lang().send(player, "select.below-min",
                    "current", fmt(sel.volume()), "min", fmt(t.getMinBlocks()));
            return;
        }
        namePrompt = true;
        plugin.lang().send(player, "create.prompt");
    }

    private void toggleSelect() {
        selectingMode = !selectingMode;
        plugin.dbg("toggleSelect -> " + selectingMode);
        if (selectingMode) {
            rebindExisting();
            selectingMode = true;   // rebindExisting мог сбросить режим при полном сбросе
        }
        // Смена режима: подсветка перерисовывается с нуля, старый контур не остаётся.
        view.cleanup();
        view.forgetFrame();
        if (selectingMode) {
            SelectionManager mgr = plugin.selections();
            if (mgr.get(player) == null) {
                // Первая точка — на теле игрока, вторая — в ногах; дальше свободно.
                BlockVector3 feet = feet(player);
                Selection sel = new Selection(player.getWorld(), feet.withY(feet.getBlockY() + 1), feet);
                mgr.set(player, mgr.clampToWorld(sel));
            }
            activePoint = 1;
            renderSelectHotbar();
        } else {
            renderButtons();
        }
        syncWorldEdit();
        plugin.lang().send(player, "select.interactive-select-mode",
                "point", plugin.lang().fmt("select.point-" + activePoint));
    }

    /** «Выбрать границы заново»: сбрасываются ВСЕ границы — выделение,
     *  подсветка сессии/команд и WE-селекция; режим колеса выключается. */
    private void reset() {
        plugin.selections().resetBorders(player);
        resetWheelAcc();
        if (selectingMode) {
            selectingMode = false;
            renderButtons();
        }
        plugin.lang().send(player, "select.reset");
    }

    /**
     * Причина отмены: игрок нажал кнопку "Отмена" в режиме выделения (/rg select).
     * Дальше endSession() снимет сессию, восстановит инвентарь и очистит визуализацию.
     */
    private void cancel() {
        plugin.selections().endSession(player);
    }

    /**
     * Завершение сессии выделения (общая точка).
     * Причины вызова могут быть разными (см. SelectionManager.endSession/InteractListener):
     * - кнопка "Отмена" / cancel();
     * - ручной /rg select (переключение/повторный запуск);
     * - выход игрока, смена мира, отключённый мир;
     * - смерть/кик/телепорт/урон по настройкам interactive.damage.*;
     * - создание региона после ввода имени.
     * Здесь только безопасная очистка состояния/инвентаря/WE; решение "почему" принимает вызывающий код.
     */
    public void end() {
        namePrompt = false;
        resetWheelAcc();
        PlayerInventory inv = player.getInventory();
        String uuid = player.getUniqueId().toString();
        // При смерти инвентарь не восстанавливаем на месте: дроп в этой
        // точке уже собран сервером (иначе предметы «откатились» бы = дубль).
        // Снимок остаётся на диске и обрабатывается в InteractListener.onDeath:
        // при keepInventory=false вещи выпадают из игрока (как обычная смерть),
        // при keepInventory=true возвращаются в инвентарь.
        if (player.isDead()) {
            plugin.dbg("session end (death): " + player.getName() + " — снимок обработает onDeath");
        } else {
            inv.clear();
            inv.setArmorContents(armor);
            inv.setItemInOffHand(offhand);
            inv.setContents(contents);
            // Нормальный выход: снимок на диске больше не нужен.
            plugin.store().delete(uuid);
        }
        hideBar();
        view.cleanup();
        clearWorldEdit();
        if (player.isOnline()) {
            plugin.lang().send(player, "select.interactive-off");
        }
        plugin.dbg("session end: " + player.getName());
    }

    // ---------- события мыши ----------

    public boolean isSelectingMode() {
        return selectingMode;
    }

    public boolean isPrompting() {
        return namePrompt;
    }

    public void onSwing() {
        if (!selectingMode) {
            return;
        }
        if (player.isSneaking()) {
            confirm();
            return;
        }
        setActivePoint(activePoint == 1 ? 2 : 1);
    }

    public void setActivePoint(int point) {
        activePoint = point;
        resetWheelAcc();
        renderSelectHotbar();
        plugin.lang().send(player, "select.interactive-select-mode",
                "point", plugin.lang().fmt("select.point-" + activePoint));
        plugin.dbg("point switch -> " + activePoint);
    }

    /** ЛКМ+Шифт: подтвердить выделение и вернуться к четырём кнопкам. */
    private void confirm() {
        selectingMode = false;
        view.cleanup();
        view.forgetFrame();
        renderButtons();
        invHoldSelectSlot();
        syncWorldEdit();
        Selection sel = plugin.selections().get(player);
        long blocks = sel == null ? 0 : sel.volume();
        plugin.lang().send(player, "select.confirmed", "blocks", fmt(blocks));
        plugin.dbg("select confirmed: " + blocks + " blocks");
    }

    private void invHoldSelectSlot() {
        player.getInventory().setHeldItemSlot(plugin.config().buttonSlot("select"));
    }

    public void onWheel(boolean scrollUp) {
        onWheel(scrollUp, 1);
    }

    /**
     * Обработка прокрутки колеса. steps — число "щелчков" за одно движение
     * (Bukkit при быстром прокручивании шлёт ОДИН PlayerItemHeldEvent с
     * разницей слотов > 1; раньше такие броски игнорировались, и точка не
     * двигалась). Теперь точка смещается пропорционально числу шагов.
     */
    public void onWheel(boolean scrollUp, int steps) {
        if (!selectingMode || steps <= 0) {
            return;
        }
        Selection sel = plugin.selections().get(player);
        if (sel == null) {
            return;
        }
        boolean forward = plugin.config().invertWheel() == scrollUp;
        BlockVector3 cur = sel.getPos(activePoint);
        BlockVector3 next = computeMove(cur, forward, steps);
        if (next == null) {
            plugin.lang().send(player, "select.point-locked");
            return;
        }
        if (next == cur) {
            return; // крошечный шаг округлился в 0 — состояние не меняется
        }
        plugin.selections().set(player, plugin.selections().clampToWorld(sel.withPoint(activePoint, next)));
        syncWorldEdit();
        Selection moved = plugin.selections().get(player);
        if (moved != null) {
            Config cfg = plugin.config();
            view.renderSelect(moved, cfg.pointStyle(1), cfg.pointStyle(2), activePoint);
        }
        plugin.dbg("wheel: point" + activePoint + " " + cur + " -> " + next + " (steps " + steps + ")");
    }

    /**
     * Движение активной точки ТОЛЬКО по направлению взгляда (все оси).
     * За одно деление колеса точка проходит
     * wheel-distance * (shift-множитель) / wheel-slots блоков; steps —
     * сколько делений прокрутили за раз. Дробные остатки копятся в wheelAcc,
     * чтобы медленные значения не терялись.
     */
    private final double[] wheelAcc = new double[3];

    private void resetWheelAcc() {
        wheelAcc[0] = wheelAcc[1] = wheelAcc[2] = 0;
    }

    private BlockVector3 computeMove(BlockVector3 cur, boolean forward, int steps) {
        Config cfg = plugin.config();
        double per = cfg.wheelDistance()
                * (player.isSneaking() ? cfg.wheelShiftSpeed() : 1.0)
                / cfg.wheelSlots();
        if (!forward) {
            per = -per;
        }
        double total = per * steps;
        org.bukkit.util.Vector dir = player.getLocation().getDirection();
        double[] dv = {dir.getX() * total, dir.getY() * total, dir.getZ() * total};

        int x = cur.getBlockX();
        int y = cur.getBlockY();
        int z = cur.getBlockZ();
        BlockVector3 next = BlockVector3.at(
                x + moveAxis(wheelAcc, 0, dv[0]),
                y + moveAxis(wheelAcc, 1, dv[1]),
                z + moveAxis(wheelAcc, 2, dv[2]));

        int minY = player.getWorld().getMinHeight();
        int maxY = player.getWorld().getMaxHeight() - 1;
        BlockVector3 clamped = next;
        if (next.getBlockY() < minY) {
            clamped = clamped.withY(minY);
        } else if (next.getBlockY() > maxY) {
            clamped = clamped.withY(maxY);
        }
        // Совсем не сдвинулось (дробный шаг округлился в 0) — без сообщений.
        if (next.equals(cur)) {
            return cur;
        }
        // Хотели сдвинуться, но упёрлись в границу мира — сообщение.
        if (clamped.equals(cur)) {
            return null;
        }
        return clamped;
    }

    /** Прибавляет дробный сдвиг к аккумулятору оси и возвращает целое число блоков. */
    private int moveAxis(double[] acc, int axis, double delta) {
        acc[axis] += delta;
        int step = (int) Math.round(acc[axis]);
        acc[axis] -= step;
        return step;
    }

    // ---------- ввод названия ----------

    public void tryCreate(String raw) {
        namePrompt = false;
        String name = raw == null ? "" : raw.trim();
        List<String> cancelWords = plugin.lang().stringList("create.cancel-words");
        for (String w : cancelWords) {
            if (name.equalsIgnoreCase(w)) {
                plugin.lang().send(player, "create.cancelled");
                return;
            }
        }
        Selection sel = plugin.toolGuard() != null
                ? plugin.toolGuard().selectionFor(player)
                : plugin.selections().get(player);
        if (sel == null) {
            plugin.lang().send(player, "create.none", "alias", plugin.config().commandName());
            return;
        }
        if (!plugin.config().namePattern().matcher(name).matches()) {
            plugin.lang().send(player, "create.invalid-name",
                    "regex", plugin.config().namePattern().pattern());
            namePrompt = true;
            return;
        }
        String norm = plugin.config().normalizeName(name);
        try {
            plugin.wg().create(sel, norm, player);
            plugin.lang().send(player, "create.ok",
                    "region", norm, "world", sel.getWorld().getName(), "blocks", fmt(sel.volume()));
            // автозакрытие интерактивного select при создании через промпт
            plugin.selections().endSession(player);
        } catch (RegionException e) {
            plugin.lang().send(player, e.getKey(), e.getKv());
        }
    }

    // ---------- рендер: частицы + боссбар ----------

    public void update() {
        Config cfg = plugin.config();
        updateMobIgnore(cfg);
        Selection sel = plugin.selections().get(player);
        if (sel == null) {
            hideBar();
            view.cleanup();
            return;
        }
        // Объём и маркер красим цветом ПОСЛЕДНЕЙ установленной точки (точка 1 —
        // оранжевый, точка 2 — зелёный), как в командном / select point: иначе
        // кнопки точек (и топор) вне select-режима всегда давали зелёный
        // (по умолчанию стиля точки 2).
        Config.PointStyle st = sel.lastPoint() == 1 ? cfg.pointStyle(1) : cfg.pointStyle(2);
        if (selectingMode) {
            view.renderSelect(sel, cfg.pointStyle(1), cfg.pointStyle(2), activePoint);
        } else if (sel.volume() <= 1) {
            // одиночная точка — маркер вместо объёма
            view.renderNow(sel, st.highlight, st.block, sel.getPos(1));
        } else {
            view.update(sel, st.highlight, st.block, null);
        }

        if (cfg.bossbar().enabled) {
            barTimer += 5;
            if (barTimer >= cfg.bossbar().updateTicks) {
                barTimer = 0;
                updateBar(sel, cfg.bossbar());
            }
        } else {
            hideBar();
        }

        // select-status: обновляемый цветной текст в экшнбаре + доп. инфо-экшнбар.
        Config.SelectStatusOptions so = cfg.selectStatus();
        if (so != null && so.enabled) {
            boolean bossbarHandlesActionbar = cfg.bossbar().enabled
                    && "ACTIONBAR".equals(cfg.bossbar().mode);
            if (so.info.enabled) {
                // доп. инфо-экшнбар (высоты/конфликты) — заменяет статусный экшнбар.
                infoTimer += 5;
                if (infoTimer >= so.info.updateTicks) {
                    infoTimer = 0;
                    player.sendActionBar(Msg.color(
                            SelectStatus.renderInfo(plugin, player, sel, so.info.text)));
                }
            } else if (so.interactiveActionbar && !bossbarHandlesActionbar) {
                selectTimer += 5;
                if (selectTimer >= so.updateTicks) {
                    selectTimer = 0;
                    player.sendActionBar(SelectStatus.text(plugin, player, sel, cfg.bossbar()));
                }
            }
        }
    }

    /** mobs-ignore-player: раз в секунду сбрасываем цель мобов, которые уже
     *  нацелились на игрока. После выхода из сессии ничего «возвращать» не
     *  нужно: цель не замораживается, мобы снова видят игрока. */
    private void updateMobIgnore(Config cfg) {
        if (!cfg.sessionMobsIgnorePlayer()) {
            mobIgnoreTimer = 0;
            return;
        }
        mobIgnoreTimer += 5;
        if (mobIgnoreTimer < 20) {
            return;
        }
        mobIgnoreTimer = 0;
        if (!player.isOnline()) {
            return;
        }
        int r = cfg.sessionMobsIgnoreRadius();
        for (org.bukkit.entity.Entity en : player.getWorld()
                .getNearbyEntities(player.getLocation(), r, r, r)) {
            if (en instanceof org.bukkit.entity.Mob mob
                    && player.equals(mob.getTarget())) {
                mob.setTarget(null);
            }
        }
    }

    private void updateBar(Selection sel, Config.BossBarOptions bo) {
        String mode = bo.mode;
        if (mode.equals("NONE")) {
            hideBar();
            return;
        }
        Component comp = SelectStatus.text(plugin, player, sel, bo);
        BarColor color = SelectStatus.color(plugin, player, sel, bo);

        if (mode.equals("ACTIONBAR")) {
            player.sendActionBar(comp);
            return;
        }

        if (bar == null) {
            barKey = new NamespacedKey(plugin, "selection_" + player.getUniqueId());
            bar = Bukkit.createBossBar(
                    barKey,
                    PlainTextComponentSerializer.plainText().serialize(comp), color, bo.style);
        } else {
            bar.setTitle(PlainTextComponentSerializer.plainText().serialize(comp));
            bar.setColor(color);
        }
        bar.setProgress(SelectStatus.progress(plugin, player, sel));
        bar.addPlayer(player);
    }

    private void hideBar() {
        if (bar != null) {
            bar.removePlayer(player);
            if (barKey != null) {
                Bukkit.removeBossBar(barKey);
            }
            bar = null;
            barKey = null;
        }
    }

    // ---------- синхронизация с WorldEdit (для подсветки sVis) ----------

    /**
     * Передаёт текущее выделение в WorldEdit-сессию игрока, чтобы sVis
     * (Selection Visualizer) сразу подсвечивал область. Работает тихим
     * fallback'ом: при любых ошибках — только debug-лог, без помех сессии.
     */
    private void syncWorldEdit() {
        if (!plugin.config().syncWorldEdit()) {
            return;
        }
        try {
            Selection sel = plugin.selections().get(player);
            if (sel == null) {
                return;
            }
            com.sk89q.worldedit.world.World weWorld = BukkitAdapter.adapt(sel.getWorld());
            com.sk89q.worldedit.LocalSession session = com.sk89q.worldedit.WorldEdit.getInstance()
                    .getSessionManager().get(BukkitAdapter.adapt(player));
            session.setRegionSelector(weWorld, new CuboidRegionSelector(weWorld, sel.min(), sel.max()));
        } catch (Throwable t) {
            plugin.dbg("WE sync failed for " + player.getName() + ": " + t);
        }
    }

    /** Возвращает прежнюю WE-селекцию игрока (или сбрасывает, если её не было). */
    private void clearWorldEdit() {
        if (!plugin.config().syncWorldEdit()) {
            return;
        }
        try {
            com.sk89q.worldedit.world.World w = weWorld != null ? weWorld : BukkitAdapter.adapt(world);
            com.sk89q.worldedit.LocalSession session = com.sk89q.worldedit.WorldEdit.getInstance()
                    .getSessionManager().get(BukkitAdapter.adapt(player));
            if (prevRegion != null) {
                session.setRegionSelector(w, new CuboidRegionSelector(w,
                        prevRegion.getMinimumPoint(), prevRegion.getMaximumPoint()));
            } else {
                session.setRegionSelector(w, null);
            }
        } catch (Throwable t) {
            plugin.dbg("WE clear failed for " + player.getName() + ": " + t);
        }
    }

    // ---------- утилиты ----------

    private static BlockVector3 feet(Player p) {
        return BlockVector3.at(p.getLocation().getBlockX(),
                p.getLocation().getBlockY(),
                p.getLocation().getBlockZ());
    }

    private static String fmt(long v) {
        return String.format("%,d", v).replace(',', ' ');
    }
}