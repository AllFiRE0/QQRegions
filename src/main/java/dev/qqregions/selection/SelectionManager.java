package dev.qqregions.selection;

import com.sk89q.worldedit.math.BlockVector3;
import dev.qqregions.QQRegions;
import dev.qqregions.config.Config;
import dev.qqregions.config.SelectionTemplate;
import dev.qqregions.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Хранилище выделений и интерактивных сессий выделения.
 * Для обычных команд выделения (pos, chunk, expand, ...) поддерживает
 * подсветку выделения через SelectionView (частицы или блок-дисплеи).
 */
public class SelectionManager implements Listener {

    private final QQRegions plugin;
    private final Map<UUID, Selection> selections = new HashMap<>();
    private final Map<UUID, InteractSession> sessions = new HashMap<>();
    private final Map<UUID, SelectionView> views = new HashMap<>();
    private final Map<UUID, Inspected> inspected = new HashMap<>();
    /** Статус (экшнбар/боссбар) командных выделений на N секунд. */
    private final Map<UUID, CommandHud> commandHuds = new HashMap<>();

    /** Просмотр выделения другого игрока (/region select view <ник>). */
    public static final class Inspected {
        public final UUID targetId;
        public final String targetName;
        public final SelectionView view;

        public Inspected(UUID targetId, String targetName, SelectionView view) {
            this.targetId = targetId;
            this.targetName = targetName;
            this.view = view;
        }
    }

    /** Экшнбар/боссбар командного выделения: живёт show-seconds с последнего изменения. */
    private static final class CommandHud {
        BossBar bar;
        NamespacedKey barKey;
        String lastSig;
        /** осталось «вызовов тика плагина» (тик раз в 5 серверных тиков = 4/сек). */
        int remain;
        int timer;
    }

    public SelectionManager(QQRegions plugin) {
        this.plugin = plugin;
    }

    // ---------- выделения ----------

    public Selection get(Player player) {
        return selections.get(player.getUniqueId());
    }

    public Selection getOrCreate(Player player, World world) {
        return selections.computeIfAbsent(player.getUniqueId(), k -> new Selection(world,
                BlockVector3.at(player.getLocation().getBlockX(),
                        player.getLocation().getBlockY(),
                        player.getLocation().getBlockZ()),
                BlockVector3.at(player.getLocation().getBlockX(),
                        player.getLocation().getBlockY(),
                        player.getLocation().getBlockZ())));
    }

    public void set(Player player, Selection selection) {
        selections.put(player.getUniqueId(), selection);
        // Единый источник истины: любое изменение (кнопки, колесо, команды,
        // импорт) отражается в WE-селекции, чтобы sVis не держал старую область.
        if (plugin.toolGuard() != null) {
            plugin.toolGuard().mirrorToWe(player, selection);
        }
    }

    /**
     * Перед сменой режима/командой выделения: если прежние точки дальше
     * interactive.rebind-radius (по умолчанию 1000 блоков) от игрока или в
     * другом мире - выделение сбрасывается ПОЛНОСТЬЮ (с подсветкой), иначе
     * точки остаются и продолжают редактироваться новым режимом.
     *
     * @return true - выделение было сброшено.
     */
    public boolean dropIfFar(Player player) {
        Selection sel = selections.get(player.getUniqueId());
        if (sel == null) {
            return false;
        }
        int radius = plugin.config().rebindRadius();
        boolean far = !player.getWorld().equals(sel.getWorld());
        if (!far && radius > 0) {
            double r2 = (double) radius * radius;
            org.bukkit.Location l = player.getLocation();
            for (int i = 1; i <= 2 && !far; i++) {
                BlockVector3 p = sel.getPos(i);
                double dx = p.getBlockX() + 0.5 - l.getX();
                double dy = p.getBlockY() + 0.5 - l.getY();
                double dz = p.getBlockZ() + 0.5 - l.getZ();
                far = dx * dx + dy * dy + dz * dz > r2;
            }
        }
        if (far) {
            // Reset reason: selection/player moved too far away or to another world.
            // For active /rg select this drops visuals/points and notifies the player.
            plugin.dbg("selection dropped (far/other world): " + player.getName());
            resetBorders(player);
            plugin.lang().send(player, "select.dropped-far", "radius", String.valueOf(radius));
        }
        return far;
    }

    /** Полный сброс ВСЕХ границ игрока: выделение, подсветка (сессии и команд), WE. */
    public void resetBorders(Player player) {
        reset(player);
        InteractSession s = sessions.get(player.getUniqueId());
        if (s != null) {
            s.dropVisuals();
        }
        if (plugin.toolGuard() != null) {
            plugin.toolGuard().clearWe(player);
        }
    }

    public boolean has(Player player) {
        return selections.containsKey(player.getUniqueId());
    }

    /** Есть ли у игрока что-то к сбросу (сессия или выделение/подсветка). */
    public boolean hasAny(Player player) {
        UUID id = player.getUniqueId();
        return sessions.containsKey(id) || selections.containsKey(id) || views.containsKey(id);
    }

    public void reset(Player player) {
        UUID id = player.getUniqueId();
        stopInspect(player);
        selections.remove(id);
        SelectionView v = views.remove(id);
        if (v != null) {
            v.cleanup();
        }
    }

    // ---------- шаблоны прав ----------

    public SelectionTemplate template(Player player) {
        return plugin.config().templateFor(player);
    }

    public boolean isBypassed(Player player) {
        return player.hasPermission("qqregions.admin")
                || player.hasPermission("qqregions.bypass.selection-limits");
    }

    /** Эффективный лимит блоков: максимум из права и купленного расширения. */
    public long effectiveMaxBlocks(Player player) {
        if (isBypassed(player)) {
            return 100_000_000L;
        }
        return Math.max(template(player).getMaxBlocks(),
                plugin.shop().maxBlocksExtension(player.getUniqueId()));
    }

    public boolean overLimit(Player player, Selection selection) {
        return !isBypassed(player) && selection.volume() > effectiveMaxBlocks(player);
    }

    public boolean belowMin(Player player, Selection selection) {
        return !isBypassed(player) && selection.volume() < template(player).getMinBlocks();
    }

    /** Прижатие к границам мира. Сохраняет идентичность точек (без пересортировки!). */
    public Selection clampToWorld(Selection selection) {
        World w = selection.getWorld();
        int minY = w.getMinHeight();
        int maxY = w.getMaxHeight() - 1;
        BlockVector3 p1 = clampPoint(selection.getPos(1), minY, maxY);
        BlockVector3 p2 = clampPoint(selection.getPos(2), minY, maxY);
        return new Selection(w, p1, p2);
    }

    private static BlockVector3 clampPoint(BlockVector3 p, int minY, int maxY) {
        return BlockVector3.at(
                clamp(p.getBlockX(), -30000000, 30000000),
                clamp(p.getBlockY(), minY, maxY),
                clamp(p.getBlockZ(), -30000000, 30000000));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ---------- интерактивные сессии ----------

    public boolean startSession(Player player) {
        if (sessions.containsKey(player.getUniqueId())) {
            return false;
        }
        InteractSession s = new InteractSession(plugin, player);
        if (!s.start()) {
            // Инвентарь не удалось снять на диск - сессия не запускается,
            // чтобы игрок не остался без вещей при краше/рестарте сервера.
            return false;
        }
        sessions.put(player.getUniqueId(), s);
        SelectionView v = views.remove(player.getUniqueId());
        if (v != null) {
            v.cleanup();
        }
        return true;
    }

    public InteractSession session(Player player) {
        return sessions.get(player.getUniqueId());
    }

    public void endSession(Player player) {
        UUID id = player.getUniqueId();
        InteractSession s = sessions.remove(id);
        if (s != null) {
            s.end();
        }
        // «Выход из сессии в обычный инвентарь» всегда сбрасывает выделение
        // и убирает подсветку (cancel, повторный /region select, смерть,
        // урон, кик/бан, запрещённый мир - всё идёт через endSession).
        reset(player);
    }

    /** Запрещён ли мир для плагина с учётом прав игрока. */
    public boolean worldDisabledFor(Player player) {
        return plugin.config().isWorldDisabled(player.getWorld())
                && !player.hasPermission("qqregions.admin")
                && !player.hasPermission("qqregions.bypass.disabled-worlds");
    }

    public void endAll() {
        for (InteractSession s : sessions.values()) {
            s.end();
        }
        sessions.clear();
        for (SelectionView v : views.values()) {
            v.cleanup();
        }
        views.clear();
        for (Inspected in : inspected.values()) {
            in.view.cleanup();
        }
        inspected.clear();
        for (CommandHud h : commandHuds.values()) {
            hideHud(h);
        }
        commandHuds.clear();
    }

    // ---------- просмотр чужого выделения (/region select view) ----------

    /** Включить просмотр выделения игрока target. 0=ok, 1=офлайн, 2=сам себе, 3=нет выделения. */
    public int inspectView(Player viewer, String target) {
        stopInspect(viewer);
        Player t = plugin.getServer().getPlayerExact(target);
        if (t == null) {
            return 1;
        }
        if (t.getUniqueId().equals(viewer.getUniqueId())) {
            return 2;
        }
        Selection sel = selections.get(t.getUniqueId());
        if (sel == null) {
            return 3;
        }
        inspected.put(viewer.getUniqueId(),
                new Inspected(t.getUniqueId(), t.getName(), new SelectionView(plugin, viewer)));
        return 0;
    }

    public void stopInspect(Player viewer) {
        Inspected in = inspected.remove(viewer.getUniqueId());
        if (in != null) {
            in.view.cleanup();
        }
    }

    /** Рендер просмотра чужих выделений (следит за живыми изменениями цели). */
    private void renderInspects() {
        java.util.List<UUID> drop = new ArrayList<>();
        inspected.entrySet().removeIf(e -> {
            Player p = plugin.getServer().getPlayer(e.getKey());
            if (p == null || !p.isOnline() || worldDisabledFor(p)) {
                e.getValue().view.cleanup();
                return true;
            }
            return false;
        });
        for (Map.Entry<UUID, Inspected> e : inspected.entrySet()) {
            Inspected in = e.getValue();
            Player p = plugin.getServer().getPlayer(e.getKey());
            if (p == null) {
                continue;
            }
            Selection sel = selections.get(in.targetId);
            if (sel == null || !p.getWorld().equals(sel.getWorld())) {
                in.view.cleanup();
                drop.add(e.getKey());
                continue;
            }
            Config cfg = plugin.config();
            if (sel.volume() <= 1) {
                Color col = cfg.blockView() ? cfg.pointStyle(2).highlight : cfg.particles().dustColor;
                in.view.renderNow(sel, col, cfg.pointStyle(2).block, sel.getPos(1));
            } else if (cfg.blockView()) {
                in.view.update(sel, cfg.pointStyle(2).highlight, cfg.pointStyle(2).block, null);
            } else {
                in.view.update(sel, cfg.particles().dustColor, cfg.pointStyle(2).block, null);
            }
        }
        for (UUID u : drop) {
            inspected.remove(u);
        }
    }

    public void tick() {
        // В запрещённом мире сессия/выделение не живут (без скана регионов -
        // только проверка конфига).
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (worldDisabledFor(p)) {
                // Cancel reason: world is disabled and player has no bypass permission.
                plugin.dbg("session reset: disabled world " + p.getWorld().getName() + " for " + p.getName());
                endSession(p);
            }
        }
        for (InteractSession s : sessions.values()) {
            s.update();
        }
        renderCommandSelections();
        renderCommandStatus();
        renderInspects();
    }

    /** Подсветка выделений, созданных обычными командами (не через сессию). */
    private void renderCommandSelections() {
        if (!plugin.config().commandSelectionView()) {
            if (!views.isEmpty()) {
                for (SelectionView v : views.values()) {
                    v.cleanup();
                }
                views.clear();
            }
            return;
        }
        views.entrySet().removeIf(e -> {
            UUID id = e.getKey();
            if (!selections.containsKey(id)) {
                e.getValue().cleanup();
                return true;
            }
            Player p = plugin.getServer().getPlayer(id);
            if (p == null || !p.isOnline()) {
                e.getValue().cleanup();
                return true;
            }
            return false;
        });
        for (Map.Entry<UUID, Selection> se : selections.entrySet()) {
            UUID id = se.getKey();
            if (sessions.containsKey(id)) {
                continue; // сессия рисует сама
            }
            Player p = plugin.getServer().getPlayer(id);
            if (p == null || !p.isOnline() || worldDisabledFor(p)) {
                continue;
            }
            Selection sel = se.getValue();
            if (!p.getWorld().equals(sel.getWorld())) {
                continue;
            }
            Config cfg = plugin.config();
            if (cfg.viewHideDistance() > 0 && farFromSelection(p, sel, cfg.viewHideDistance())) {
                SelectionView far = views.remove(id);
                if (far != null) {
                    far.cleanup();
                }
                continue;
            }
            SelectionView v = views.computeIfAbsent(id, k -> new SelectionView(plugin, p));
            // Отдельная логика командного выделения: маркеры обеих точек всегда
            // видны и едут за переустановкой, контур объёма не гаснет сразу.
            v.updateCommand(sel);
        }
    }

    /**
     * Немедленная перерисовка командной подсветки игрока (вызывается из команд
     * /region select pos/point/max/chunk/expand/outset - не ждём тик тика плагина).
     */
    public void touch(Player player) {
        if (!plugin.config().commandSelectionView() || worldDisabledFor(player)) {
            return;
        }
        Selection sel = selections.get(player.getUniqueId());
        if (sel == null || !player.getWorld().equals(sel.getWorld())) {
            return;
        }
        SelectionView v = views.computeIfAbsent(player.getUniqueId(), k -> new SelectionView(plugin, player));
        v.updateCommand(sel);
    }

    /**
     * Статус командных выделений (pos/point/max/chunk/expand/outset):
     * экшнбар + боссбар на show-seconds с обновлением каждые update-ticks.
     * Интерактивную сессию не трогает - она рисует свой бар сама.
     */
    private void renderCommandStatus() {
        Config.SelectStatusOptions so = plugin.config().selectStatus();
        boolean enabled = so != null && so.enabled && so.commandShow;
        if (!enabled) {
            for (CommandHud h : commandHuds.values()) {
                hideHud(h);
            }
            commandHuds.clear();
            return;
        }
        commandHuds.entrySet().removeIf(e -> {
            UUID id = e.getKey();
            Player p = plugin.getServer().getPlayer(id);
            if (p == null || !p.isOnline() || sessions.containsKey(id)) {
                hideHud(e.getValue());
                return true;
            }
            Selection sel = selections.get(id);
            if (sel == null || !p.getWorld().equals(sel.getWorld())) {
                hideHud(e.getValue());
                return true;
            }
            return false;
        });
        Config.BossBarOptions bo = plugin.config().bossbar();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (sessions.containsKey(id) || worldDisabledFor(p)) {
                continue;
            }
            Selection sel = selections.get(id);
            if (sel == null || !p.getWorld().equals(sel.getWorld())) {
                continue;
            }
            String sig = sel.getWorld().getName() + '|' + sel.min() + '|' + sel.max();
            CommandHud hud = commandHuds.computeIfAbsent(id, k -> new CommandHud());
            if (!sig.equals(hud.lastSig)) {
                hud.lastSig = sig;
                hud.remain = so.showSeconds <= 0 ? Integer.MAX_VALUE : so.showSeconds * 4;
                hud.timer = 0;
            }
            if (hud.remain <= 0) {
                hideHud(hud);
                continue;
            }
            hud.remain--;
            hud.timer += 5;
            if (hud.timer >= Math.max(1, so.updateTicks)) {
                hud.timer = 0;
                commandHudShow(p, sel, hud, so, bo);
            }
        }
    }

    private void commandHudShow(Player p, Selection sel, CommandHud hud,
                                Config.SelectStatusOptions so, Config.BossBarOptions bo) {
        String mode = so.commandMode;
        if (so.info.enabled) {
            // доп. инфо-экшнбар (высоты/конфликты) вместо статусного экшнбара.
            p.sendActionBar(Msg.color(SelectStatus.renderInfo(plugin, p, sel, so.info.text)));
        } else if (mode.equals("ACTIONBAR") || mode.equals("BOTH")) {
            p.sendActionBar(SelectStatus.text(plugin, p, sel, bo));
        }
        boolean showBar = (mode.equals("BOSSBAR") || mode.equals("BOTH"))
                && bo.enabled && !bo.mode.equals("NONE");
        if (!showBar) {
            hideHud(hud);
            return;
        }
        Component comp = SelectStatus.text(plugin, p, sel, bo);
        if (hud.bar == null) {
            hud.barKey = new NamespacedKey(plugin, "selcmd_" + p.getUniqueId());
            hud.bar = Bukkit.createBossBar(hud.barKey,
                    PlainTextComponentSerializer.plainText().serialize(comp),
                    SelectStatus.color(plugin, p, sel, bo), bo.style);
        } else {
            hud.bar.setTitle(PlainTextComponentSerializer.plainText().serialize(comp));
            hud.bar.setColor(SelectStatus.color(plugin, p, sel, bo));
        }
        hud.bar.setProgress(SelectStatus.progress(plugin, p, sel));
        hud.bar.addPlayer(p);
    }

    private void hideHud(CommandHud h) {
        if (h.bar != null) {
            h.bar.removeAll();
            if (h.barKey != null) {
                Bukkit.removeBossBar(h.barKey);
            }
            h.bar = null;
            h.barKey = null;
        }
    }

    /** true, если игрок дальше blocks от центра выделения (2D-радиус).
     *  Предназначено для view-hide-distance в config.yml. */
    private boolean farFromSelection(Player p, Selection sel, int blocks) {
        BlockVector3 mn = sel.min();
        BlockVector3 mx = sel.max();
        double cx = (mn.getBlockX() + mx.getBlockX()) / 2.0;
        double cz = (mn.getBlockZ() + mx.getBlockZ()) / 2.0;
        double dx = p.getLocation().getX() - cx;
        double dz = p.getLocation().getZ() - cz;
        return (dx * dx + dz * dz) > ((double) blocks * blocks);
    }

    // ---------- события ----------

    /**
     * Вход на сервер: не показывать «зависшее» выделение/статус прошлой сессии.
     * Обычно всё уже снято в onQuit, но при пропущенном выходе (форс-кик,
     * падение) карта могла сохранить запись - на входе чистим принудительно.
     */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        selections.remove(id);
        stopInspect(e.getPlayer());
        SelectionView v = views.remove(id);
        if (v != null) {
            v.cleanup();
        }
        CommandHud h = commandHuds.remove(id);
        if (h != null) {
            hideHud(h);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        endSession(e.getPlayer());
        // Выделение не должно переживать выход: иначе при следующем входе
        // (без рестарта сервера) снова всплывают боссбар и подсветка,
        // как будто игрок всё ещё что-то выделяет.
        selections.remove(id);
        stopInspect(e.getPlayer());
        SelectionView v = views.remove(id);
        if (v != null) {
            v.cleanup();
        }
        CommandHud h = commandHuds.remove(id);
        if (h != null) {
            hideHud(h);
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        endSession(e.getPlayer());
        stopInspect(e.getPlayer());
        SelectionView v = views.remove(id);
        if (v != null) {
            v.cleanup();
        }
        CommandHud h = commandHuds.remove(id);
        if (h != null) {
            hideHud(h);
        }
    }

    /** Зачистка осиротевших дисплеев выделения из перезагружаемых чанков. */
    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        SelectionView.sweepChunk(plugin, e.getChunk());
    }
}