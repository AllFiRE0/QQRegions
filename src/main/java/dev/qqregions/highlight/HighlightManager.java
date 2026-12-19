package dev.qqregions.highlight;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import dev.qqregions.QQRegions;
import dev.qqregions.config.Config;
import dev.qqregions.util.BoxOutline;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Подсветка границ регионов: команды /region visible и флаг territory-visible.
 *
 * Флаг: при входе игрока в регион с territory-visible=allow контур региона
 * рисуется окном highlight.show-seconds и гаснет сам. Повторное срабатывание
 * флага - не чаще раз в highlight.cooldown-seconds на игрока и регион.
 *
 * Команда: /region visible [название] [particles|blocks] показывает/скрывает
 * контур региона; /region visible off скрывает все; /region visible type
 * <particles|blocks> задаёт тип по умолчанию (per-игрок).
 *
 * ПЕР-ИГРОКОВЫЕ ДИСПЛЕИ: PARTICLES/TERRITORY рисуются частицами только
 * владельцу через p.spawnParticle(). BLOCKS/TERRITORY-fence спавнят
 * BlockDisplay-сущности, но они НЕ видны всем: у каждой setVisibleByDefault
 * (false) и показывается только своему игроку через p.showEntity(). Поэтому
 * у каждого игрока СВОИ блоки (материал/свечение по его роли: владелец/
 * участник/чужой), и переключение подсветки одним игроком не ломает чужую и
 * не плодит сущностей на всех.
 *
 * ВАЖНО: ранний вариант спавнил блоки через world.spawn + setVisibleByDefault
 * (true) - такие дисплеи видели ВСЕ игроки в чанке, и при массовой подсветке
 * одного региона сущности копились (десятки тысяч) и роняли TPS (spark).
 * Сейчас каждая сущность видна только тому, кому показана.
 */
public class HighlightManager implements Listener {

    private final QQRegions plugin;

    /** LINE: насколько глубоко ниже окна игрока искать поверхность рельефа,
     *  если пол региона - воздух (земля может быть на несколько блоков ниже
     *  regionMinY). Ограничено высотой мира. */
    private static final int LINE_GROUND_SEARCH = 32;

    /** Активные подсветки: игрок -> (ключ региона -> окно показа). */
    private final Map<UUID, Map<String, RegionShow>> active = new HashMap<>();
    /** Кулдаун флага: игрок -> (ключ региона -> когда можно снова). */
    private final Map<UUID, Map<String, Long>> cooldown = new HashMap<>();
    /** Живые BlockDisplay подсветки (BLOCKS/TERRITORY-fence):
     *  игрок -> (ключ региона -> сущности, видимые только этому игроку). */
    private final Map<UUID, Map<String, List<Entity>>> blockViews = new HashMap<>();
    /** Тип подсветки по умолчанию (/region visible type) на игрока. */
    private final Map<UUID, String> defaultType = new HashMap<>();
    /** Персональный переключатель «подсветка для себя» (/region visible self).
     *  Влияет ТОЛЬКО на автоматическую подсветку по флагу territory-visible;
     *  ручная команда и меню показывают всегда. true - по умолчанию. */
    private final Map<UUID, Boolean> selfEnabled = new HashMap<>();
    /** Кэш точек terrain-подсветки: "world:region" -> (точки + время скана). */
    private final Map<String, TerrainEntry> terrainCache = new HashMap<>();
    /** Флаг-регионы, подсвеченные входом/выходом и ещё НЕ вышедшие (для hide-on-exit). */
    private final Map<UUID, Set<String>> flagShown = new HashMap<>();

    private int scanTimer = 0;
    private int renderTimer = 0;

    private static final class RegionShow {
        final long until;
        final String type;
        final String world;
        final String name;

        RegionShow(long until, String type, String world, String name) {
            this.until = until;
            this.type = type;
            this.world = world;
            this.name = name;
        }
    }

    private static final class TerrainEntry {
        final List<BlockVector3> points;
        final long scannedAt;
        final long version;

        TerrainEntry(List<BlockVector3> points, long scannedAt, long version) {
            this.points = points;
            this.scannedAt = scannedAt;
            this.version = version;
        }
    }

    /** Позиция и параметры одной «штакетины» забора TERRITORY-подсветки: точка,
     *  BlockData, масштаб и цвет свечения (материал/glow зависят от роли игрока
     *  - владелец/участник/чужой - поэтому сканируется на перспективу игрока). */
    private static final class Picket {
        final double x, y, z;
        final org.bukkit.block.data.BlockData data;
        final Vector3f scale;
        final Color glow;
        /** Блок границы (колонка) и верх поверхности - для линии-частиц (LINE). */
        final int bx, bz, by;
        /** Край параллелен X (z фиксирован) и направление «наружу» (+1/-1). */
        final boolean alongX;
        final int outward;

        Picket(double x, double y, double z, org.bukkit.block.data.BlockData data,
               Vector3f scale, Color glow, int bx, int by, int bz, boolean alongX, int outward) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.data = data;
            this.scale = scale;
            this.glow = glow;
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.alongX = alongX;
            this.outward = outward;
        }
    }

    /** Когда и из какой точки в последний раз считался набор забора/линии игрока:
     *  пересчёт только при смещении игрока или по таймеру «лечения». */
    private static final class CalcState {
        final double x, y, z;
        final long at;

        CalcState(double x, double y, double z, long at) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.at = at;
        }
    }

    private final Map<UUID, Map<String, CalcState>> calc = new HashMap<>();
    /** Кадр линии-частиц (LINE): игрок -> (ключ региона -> штакетины-позиции). */
    private final Map<UUID, Map<String, List<Picket>>> lineCache = new HashMap<>();

    private boolean needRecalc(Player p, String key, long now) {
        Map<String, CalcState> m = calc.get(p.getUniqueId());
        CalcState c = m == null ? null : m.get(key);
        if (c == null) {
            return true;
        }
        Config.TerrainFenceOptions f = plugin.config().highlight().fence;
        if (now - c.at >= f.recalcMillis) {
            return true;
        }
        Location l = p.getLocation();
        double dx = l.getX() - c.x;
        double dz = l.getZ() - c.z;
        double lim = f.moveRecalc;
        return dx * dx + dz * dz >= lim * lim || Math.abs(l.getY() - c.y) >= lim;
    }

    private void markCalc(Player p, String key, long now) {
        Location l = p.getLocation();
        calc.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>())
                .put(key, new CalcState(l.getX(), l.getY(), l.getZ(), now));
    }

    private void dropCalc(UUID uid, String key) {
        Map<String, CalcState> m = calc.get(uid);
        if (m != null) {
            m.remove(key);
            if (m.isEmpty()) {
                calc.remove(uid);
            }
        }
        Map<String, List<Picket>> lc = lineCache.get(uid);
        if (lc != null) {
            lc.remove(key);
            if (lc.isEmpty()) {
                lineCache.remove(uid);
            }
        }
    }

    public HighlightManager(QQRegions plugin) {
        this.plugin = plugin;
    }

    public void tick() {
        Config cfg = plugin.config();
        if (!cfg.highlight().enabled) {
            clearAll();
            return;
        }
        scanTimer += 5;
        if (scanTimer >= cfg.highlight().scanTicks) {
            scanTimer = 0;
            scan();
        }
        renderTimer += 5;
        lineTimer += 5;
        boolean doMain = renderTimer >= cfg.highlight().particles.updateTicks;
        boolean doLine = lineTimer >= cfg.highlight().fence.lineUpdateTicks;
        if (doMain) {
            renderTimer = 0;
        }
        if (doLine) {
            lineTimer = 0;
        }
        if (doMain || doLine) {
            render(doMain, doLine);
        }
    }

    /** Таймер кадров линии-частиц (display: LINE) - свой ритм, независимо от particles.update-ticks. */
    private int lineTimer = 0;

    long terrainVersion = 0; // растёт при каждом полном пересканировании terrain

    /** Когда последний раз пересканировалась территория (для TERRITORY-показов). */
    private long lastTerrainRescan = 0;

    /**
     * Периодическое «лечение» активных блоковых подсветок: пересчитать точки
     * территории и пересобрать «забор» (TERRITORY-fence) ИЛИ набор кубиков
     * (BLOCKS), если их дисплеи стали непригодны (например, чанк выгрузился и
     * сервер снял непостоянные сущности, либо чанк подгрузился - набор
     * изменился). Без этой проверки подсветка после перезагрузки чанка
     * исчезала навсегда (у одного игрока «не видно», у остальных видно).
     */
    private void rescanActiveTerrain() {
        for (UUID uid : new ArrayList<>(active.keySet())) {
            Player p = Bukkit.getPlayer(uid);
            if (p == null) {
                continue;
            }
            Map<String, RegionShow> map = active.get(uid);
            if (map == null) {
                continue;
            }
            for (Map.Entry<String, RegionShow> e : new ArrayList<>(map.entrySet())) {
                RegionShow s = e.getValue();
                terrainCache.remove(s.world + ":" + s.name);
                World w = Bukkit.getWorld(s.world);
                ProtectedRegion r = w == null ? null : plugin.wg().byName(w, s.name);
                if (w == null || r == null || !w.getName().equals(p.getWorld().getName())) {
                    continue;
                }
                if (isFence(s.type)) {
                    resyncTerrainFence(p, w, r, s.world + ":" + s.name);
                } else if (isBlocks(s.type)) {
                    resyncBoxBlocks(p, w, r, s.world + ":" + s.name);
                }
            }
        }
        terrainVersion++;
    }

    // ---------- флаг territory-visible ----------

    /** Включена ли у игрока автоматическая подсветка «для себя» (по флагу). */
    public boolean isSelfEnabled(Player p) {
        return selfEnabled.getOrDefault(p.getUniqueId(), Boolean.TRUE);
    }

    /**
     * Задать персональную подсветку «для себя». Влияет ТОЛЬКО на флаг
     * territory-visible: команда и меню показывают подсветку всегда.
     * При выключении скрываются уже показанные автоматические подсветки.
     */
    public void setSelfEnabled(Player p, boolean enabled) {
        if (enabled) {
            selfEnabled.remove(p.getUniqueId());
            return;
        }
        selfEnabled.put(p.getUniqueId(), false);
        Set<String> prev = flagShown.get(p.getUniqueId());
        if (prev != null) {
            for (String k : new ArrayList<>(prev)) {
                prev.remove(k);
                cooldownRemove(p, k);
            }
            if (prev.isEmpty()) {
                flagShown.remove(p.getUniqueId());
            }
        }
    }

    private void scan() {
        Config.HighlightOptions h = plugin.config().highlight();
        if (!h.flagEnabled) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.config().isWorldDisabled(p.getWorld())) {
                continue;
            }
            // личная подсветка «для себя» выключена - флаг не срабатывает
            if (!isSelfEnabled(p)) {
                continue;
            }
            java.util.Set<String> cur = new java.util.HashSet<>();
            // Только at-регионы (ПОД игроком): по этому набору считается ВЫХОД.
            java.util.Set<String> underNow = new java.util.HashSet<>();
            List<ProtectedRegion> under = new ArrayList<>();
            // 1) Чужие/по флагу: регионы ПОД игроком, где territory-visible ALLOW.
            for (ProtectedRegion r : plugin.wg().at(p.getWorld(), p.getLocation())) {
                if (!plugin.wg().territoryVisibleAllows(p.getWorld(), r, p)) {
                    continue;
                }
                String k = key(p.getWorld(), r);
                underNow.add(k);
                if (cur.add(k)) {
                    under.add(r);
                }
            }
            // 2) «Свои» (владелец/участник): АВТО в радиусе auto-show-radius.
            //    Флаг требуется ВСЕМ одинаково - свои подсвечиваются только
            //    там, где territory-visible ALLOW: соседний регион без флага
            //    не загорится ни при полёте рядом, ни при входе/выходе из региона
            //    с флагом (границы не имеют значения).
            List<ProtectedRegion> near = ownRegionsAround(p);
            for (ProtectedRegion r : near) {
                if (!plugin.wg().territoryVisibleAllows(p.getWorld(), r, p)) {
                    continue;
                }
                cur.add(key(p.getWorld(), r));
            }
            Set<String> was = flagShown.get(p.getUniqueId());
            Set<String> next = was == null ? new HashSet<>() : new HashSet<>(was);
            // ВХОД: регион только что появился под игроком - показать один раз
            // (entry-семантика, как entry/exit у WorldGuard: пока игрок бегает
            // внутри, подсветка НЕ перезапускается).
            for (ProtectedRegion r : under) {
                String k = key(p.getWorld(), r);
                if (next.contains(k)) {
                    continue;
                }
                if (onCooldown(p, k, now)) {
                    continue;
                }
                markCooldown(p, k, now);
                next.add(k);
                show(p, p.getWorld(), r, typeFor(p.getWorld(), r), false);
            }
            // ВЫХОД: регион исчез ИЗ-ПОД игрока (набор underNow, а НЕ общий cur).
            // Раньше здесь был cur, в который входил и радиус auto-show-radius:
            // свой регион в радиусе 16 блоков «удерживался» как бы под игроком,
            // из-за чего exit-подсветка владельца зажигалась только ЗА 16+ блоков
            // от реальной границы. У чужих регионов радиус не учитывается вообще,
            // поэтому белый забор всегда гас/зажигался мгновенно на самой границе.
            if (was != null) {
                for (String k : was) {
                    if (underNow.contains(k)) {
                        continue;
                    }
                    next.remove(k);
                    if (h.showOnExit) {
                        if (!onCooldown(p, k, now)) {
                            markCooldown(p, k, now);
                            showOnExit(p, k);
                        }
                    } else {
                        cooldownRemove(p, k);
                        if (h.hideOnExit && isActive(p, k)) {
                            removeActive(p, k);
                        }
                    }
                }
            }
            // 2а) Свои рядом (радиус auto-show-radius), но НЕ под игроком: если
            //     подсветка уже погасла (region-hide-seconds) - показать заново
            //     (раз в cooldown-секунд), чтобы владелец видел границы со стороны.
            //     Это не «вход» в регион и на exit-семантику выше не влияет.
            for (ProtectedRegion r : near) {
                String k = key(p.getWorld(), r);
                if (underNow.contains(k)) {
                    continue;
                }
                if (!plugin.wg().territoryVisibleAllows(p.getWorld(), r, p)) {
                    continue;
                }
                if (next.contains(k) && isActive(p, k)) {
                    continue;
                }
                if (onCooldown(p, k, now)) {
                    continue;
                }
                markCooldown(p, k, now);
                next.add(k);
                show(p, p.getWorld(), r, typeFor(p.getWorld(), r), false);
            }
            if (next.isEmpty()) {
                flagShown.remove(p.getUniqueId());
            } else {
                flagShown.put(p.getUniqueId(), next);
            }
        }
    }

    /** Свои регионы (владелец/участник) в радиусе auto-show-radius вокруг игрока. */
    private List<ProtectedRegion> ownRegionsAround(Player p) {
        int r = plugin.config().highlight().autoShowRadius;
        if (r <= 0) {
            return List.of();
        }
        World w = p.getWorld();
        org.bukkit.Location l = p.getLocation();
        int bx = l.getBlockX();
        int bz = l.getBlockZ();
        BlockVector3 mn = BlockVector3.at(bx - r, w.getMinHeight(), bz - r);
        BlockVector3 mx = BlockVector3.at(bx + r, w.getMaxHeight() - 1, bz + r);
        List<ProtectedRegion> out = new ArrayList<>();
        UUID id = p.getUniqueId();
        for (ProtectedRegion reg : plugin.wg().regionsInCube(w, mn, mx)) {
            if (plugin.wg().isOwner(reg, id) || plugin.wg().isMember(reg, id)) {
                out.add(reg);
            }
        }
        return out;
    }

    private void cooldownRemove(Player p, String key) {
        Map<String, Long> m = cooldown.get(p.getUniqueId());
        if (m != null) {
            m.remove(key);
            if (m.isEmpty()) {
                cooldown.remove(p.getUniqueId());
            }
        }
    }

    private boolean onCooldown(Player p, String key, long now) {
        Map<String, Long> m = cooldown.get(p.getUniqueId());
        return m != null && now < m.getOrDefault(key, 0L);
    }

    private void markCooldown(Player p, String key, long now) {
        cooldown.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>())
                .put(key, now + plugin.config().highlight().cooldownMillis);
    }

    // ---------- показ / скрытие ----------

    /** Показать подсветку региона на show-seconds (shared командой и флагом). */
    public void show(Player p, World world, ProtectedRegion r, String type) {
        show(p, world, r, type, true);
    }

    /** forced: true - команда/меню (принудительная подсветка), false - авто (вход/выход по флагу). */
    private void show(Player p, World world, ProtectedRegion r, String type, boolean forced) {
        String key = key(world, r);
        String t = normalizeType(type);
        Config.HighlightOptions hl = plugin.config().highlight();
        long dur = isLine(t) ? (forced ? hl.fence.lineForceMillis : hl.fence.lineAutoMillis) : hl.showMillis;
        long until = System.currentTimeMillis() + dur;
        // Блоковые типы рисовал раньше spawnBlocks при показе; теперь сущности
        // уже стоят и их надо просто показать игроку (пер-игроково).
        active.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>())
                .put(key, new RegionShow(until, t, world.getName(), r.getId()));
        if (!world.getName().equals(p.getWorld().getName())) {
            return;
        }
        if ("TERRITORY".equals(t)) {
            // повторный запуск = свежий скан (новые блоки на границе видны сразу)
            terrainCache.remove(key);
        }
        if (isLine(t)) {
            dropCalc(p.getUniqueId(), key);   // свежий расчёт линии
        }
        if (isBlocks(t) || isFence(t)) {
            spawnBlocks(p, world, r, key, t);
        }
    }

    /**
     * Показать подсветку при выходе из региона (exit-семантика WorldGuard).
     * В key зашит world:id, поэтому регион доставляется из него, без
     * необходимости иметь объект World на руках.
     */
    private void showOnExit(Player p, String k) {
        int colon = k.indexOf(':');
        if (colon <= 0 || colon == k.length() - 1) {
            return;
        }
        String worldName = k.substring(0, colon);
        String regionId = k.substring(colon + 1);
        World world = p.getWorld();
        if (world == null || !world.getName().equals(worldName)) {
            return;
        }
        ProtectedRegion r = plugin.wg().byName(world, regionId);
        if (r == null || !plugin.wg().territoryVisibleAllows(world, r, p)) {
            return;
        }
        show(p, world, r, typeFor(world, r), false);
    }

    /** true - подсветка включена, false - была активна и скрыта (toggle). */
    public boolean toggle(Player p, World world, ProtectedRegion r, String type) {
        String key = key(world, r);
        if (isActive(p, key)) {
            removeActive(p, key);
            return false;
        }
        show(p, world, r, type);
        return true;
    }

    public boolean isActive(Player p, ProtectedRegion r) {
        return isActive(p, key(p.getWorld(), r));
    }

    /** Скрыть подсветку конкретного региона. */
    public void hide(Player p, World world, ProtectedRegion r) {
        removeActive(p, key(world, r));
    }

    /** Скрыть все подсветки игрока. */
    public void hideAll(Player p) {
        Map<String, RegionShow> map = active.get(p.getUniqueId());
        if (map == null) {
            return;
        }
        for (String key : new ArrayList<>(map.keySet())) {
            removeActive(p, key);
        }
    }

    // ---------- рендер ----------

    private void render(boolean doMain, boolean doLine) {
        long now = System.currentTimeMillis();
        boolean hasBlockBasedActive = false;
        for (UUID uid : new ArrayList<>(active.keySet())) {
            Player p = Bukkit.getPlayer(uid);
            if (p == null) {
                removePlayer(uid);
                continue;
            }
            Map<String, RegionShow> map = active.get(uid);
            for (Map.Entry<String, RegionShow> e : new ArrayList<>(map.entrySet())) {
                RegionShow s = e.getValue();
                if (now >= s.until) {
                    removeActive(p, e.getKey());
                    terrainCache.remove(s.world + ":" + s.name);
                } else if ("TERRITORY".equals(s.type)) {
                    hasBlockBasedActive = true;
                    if (isLine(s.type)) {
                        if (doLine) {
                            renderLine(p, s);
                        }
                    } else if (!isFence(s.type)) {
                        if (doMain) {
                            renderTerrainParticles(p, s);
                        }
                    }
                    // fence - это BlockDisplay-сущности: они стоят сами,
                    // обновляются только rescanActiveTerrain (каждые TTL секунд).
                } else if ("BLOCKS".equals(s.type)) {
                    hasBlockBasedActive = true;
                    // BLOCKS - тоже BlockDisplay-сущности (спавнятся в show()),
                    // рендерить каждый тик не нужно, но надо периодически
                    // проверять их живость (см. rescanActiveTerrain).
                } else if (doMain || doLine) {
                    // PARTICLES шлём с частотой LINE (line.update-ticks), иначе
                    // точки «мигают» между кадрами particles.update-ticks.
                    renderParticles(p, s);
                }
            }
        }
        if (hasBlockBasedActive) {
            int ttl = plugin.config().highlight().terrainCacheSeconds;
            if (ttl > 0 && now - lastTerrainRescan >= ttl * 1000L) {
                lastTerrainRescan = now;
                rescanActiveTerrain();
            }
        }
    }

    /**
     * PARTICLES: объёмный контур по 12 рёбрам куба, но нарисованный ТАК ЖЕ,
     * как LINE (territory.display: LINE):
     *  - точки лежат на ВНЕШНИХ гранях крайних блоков региона (minX-eps,
     *    maxX+1+eps и т.д.), а не в центрах блоков;
     *  - цвет - по роли игрока (fence.owner/member/foreign.line-color),
     *    как у линии;
     *  - шаг точек 1 / fence.line.density (по умолчанию 0.5 блока), а не
     *    outline.max-gap;
     *  - рисуется только в радиусе fence.line.radius вокруг игрока (как LINE),
     *    поэтому огромный регион не заливает мир частицами;
     *  - размер/пульсация/свечение - из настроек line.
     * Регион, висящий в воздухе над рельефом, тоже виден: куб не привязан
     * к поверхности, в отличие от LINE.
     */
    private void renderParticles(Player p, RegionShow s) {
        Config.HighlightOptions h = plugin.config().highlight();
        if (!h.particles.enabled) {
            return;
        }
        World world = Bukkit.getWorld(s.world);
        ProtectedRegion r = world == null ? null : plugin.wg().byName(world, s.name);
        if (world == null || r == null || !world.getName().equals(p.getWorld().getName())) {
            return;
        }
        Config.TerrainFenceOptions f = h.fence;
        Color color = f.forRelation(plugin.wg().isOwner(r, p.getUniqueId()),
                plugin.wg().isMember(r, p.getUniqueId())).lineColor;
        if (color == null) {
            color = h.particles.dustColor;
        }
        float size = f.lineSize;
        long now = System.currentTimeMillis();
        if ("PULSE".equals(f.lineMode)) {
            double phase = (now % (long) (f.linePulseSeconds * 1000.0)) / (f.linePulseSeconds * 1000.0);
            double k = 0.5 + 0.5 * Math.sin(phase * Math.PI * 2.0);
            size = (float) Math.max(0.1, f.lineSize * (0.25 + 0.75 * k));
        }
        // Внешняя поверхность куба: блок minX занимает [minX; minX+1], поэтому
        // западная/северная грани - это minX/minZ, а восточная/южная - max+1.
        // EPS выносит частицу чуть наружу, чтобы её не «съедал» пограничный блок.
        double eps = 0.05;
        BlockVector3 mn = r.getMinimumPoint();
        BlockVector3 mx = r.getMaximumPoint();
        double x0 = mn.getBlockX() - eps;
        double x1 = mx.getBlockX() + 1.0 + eps;
        double y0 = mn.getBlockY() - eps;
        double y1 = mx.getBlockY() + 1.0 + eps;
        double z0 = mn.getBlockZ() - eps;
        double z1 = mx.getBlockZ() + 1.0 + eps;
        Location pl = p.getLocation();
        double px = pl.getX(), py = pl.getY(), pz = pl.getZ();
        double rad = f.lineRadius;
        double rad2 = rad * rad;
        double step = 1.0 / Math.max(1, f.lineDensity);
        List<double[]> pts = new ArrayList<>(512);
        // Верхний и нижний прямоугольники.
        for (double y : new double[]{y0, y1}) {
            edgeX(pts, world, x0, x1, y, z0, px, py, pz, rad, rad2, step);
            edgeX(pts, world, x0, x1, y, z1, px, py, pz, rad, rad2, step);
            edgeZ(pts, world, z0, z1, x0, y, px, py, pz, rad, rad2, step);
            edgeZ(pts, world, z0, z1, x1, y, px, py, pz, rad, rad2, step);
        }
        // Четыре вертикальных ребра.
        for (double x : new double[]{x0, x1}) {
            for (double z : new double[]{z0, z1}) {
                edgeY(pts, world, y0, y1, x, z, px, py, pz, rad, rad2, step);
            }
        }
        int max = Math.max(1, f.lineMaxParticles);
        int stride = Math.max(1, (pts.size() + max - 1) / max);
        Particle.DustOptions dust = new Particle.DustOptions(color, size);
        int sent = 0;
        int n = 0;
        for (int i = 0; i < pts.size() && sent < max; i += stride) {
            double[] q = pts.get(i);
            p.spawnParticle(Particle.DUST, q[0], q[1], q[2], 1, 0.0, 0.0, 0.0, 0.0, dust);
            sent++;
            if (f.lineGlow && n++ % f.lineGlowEvery == 0) {
                try {
                    p.spawnParticle(f.lineGlowParticle, q[0], q[1], q[2], 1, 0.0, 0.0, 0.0, 0.0);
                } catch (Throwable ignored) {
                    // частица требует данные - свечение просто пропускается
                }
            }
        }
    }

    /** Точки ребра вдоль X (фиксированы y,z) в радиусе игрока и в загруженных чанках. */
    private void edgeX(List<double[]> out, World world, double xa, double xb, double y, double z,
                       double px, double py, double pz, double rad, double rad2, double step) {
        double a = Math.max(xa, px - rad);
        double b = Math.min(xb, px + rad);
        if (a > b) {
            return;
        }
        double start = xa + Math.ceil((a - xa) / step - 1e-9) * step;
        for (double x = start; x <= b + 1e-9; x += step) {
            double dx = x - px, dy = y - py, dz = z - pz;
            if (dx * dx + dy * dy + dz * dz > rad2 || !chunkLoaded(world, x, z)) {
                continue;
            }
            out.add(new double[]{x, y, z});
        }
    }

    /** Точки ребра вдоль Z (фиксированы x,y) в радиусе игрока и в загруженных чанках. */
    private void edgeZ(List<double[]> out, World world, double za, double zb, double x, double y,
                       double px, double py, double pz, double rad, double rad2, double step) {
        double a = Math.max(za, pz - rad);
        double b = Math.min(zb, pz + rad);
        if (a > b) {
            return;
        }
        double start = za + Math.ceil((a - za) / step - 1e-9) * step;
        for (double z = start; z <= b + 1e-9; z += step) {
            double dx = x - px, dy = y - py, dz = z - pz;
            if (dx * dx + dy * dy + dz * dz > rad2 || !chunkLoaded(world, x, z)) {
                continue;
            }
            out.add(new double[]{x, y, z});
        }
    }

    /** Точки вертикального ребра вдоль Y (фиксированы x,z) в радиусе игрока. */
    private void edgeY(List<double[]> out, World world, double ya, double yb, double x, double z,
                       double px, double py, double pz, double rad, double rad2, double step) {
        double a = Math.max(ya, py - rad);
        double b = Math.min(yb, py + rad);
        if (a > b) {
            return;
        }
        double start = ya + Math.ceil((a - ya) / step - 1e-9) * step;
        for (double y = start; y <= b + 1e-9; y += step) {
            double dx = x - px, dy = y - py, dz = z - pz;
            if (dx * dx + dy * dy + dz * dz > rad2 || !chunkLoaded(world, x, z)) {
                continue;
            }
            out.add(new double[]{x, y, z});
        }
    }

    private static boolean chunkLoaded(World world, double x, double z) {
        return world.isChunkLoaded(((int) Math.floor(x)) >> 4, ((int) Math.floor(z)) >> 4);
    }

    /** TERRITORY-частицы (territory.display: PARTICLES). Рисуем тот же объёмный
     *  контур по внешним рёбрам куба - регион, висящий в воздухе, тоже виден. */
    private void renderTerrainParticles(Player p, RegionShow s) {
        renderParticles(p, s);
    }

    // ---------- BLOCKS (BlockDisplay-дисплеи, пер-игроковые) ----------

    /**
     * Спавн блок-дисплеев по контуру региона ДЛЯ ОДНОГО ИГРОКА.
     * type == BLOCKS   - миниатюрные дисплеи scale block-scale по рёбрам объёма.
     * type == TERRITORY (fence) - «забор»: BlockDisplay по периметру, повторяющий
     * рельеф, с размерами из highlight.territory.fence.
     * Старые дисплеи игрока по этому ключу скрываются/убиваются, новые спавнятся.
     * ВАЖНО: каждая сущность получает setVisibleByDefault(false) и показывается
     * ТОЛЬКО игроку p через p.showEntity(plugin, e) - другие игроки её НЕ видят
     * (у каждого свой набор с материалом/свечением по его роли).
     */
    private void spawnBlocks(Player p, World world, ProtectedRegion r, String key, String type) {
        Config.HighlightOptions h = plugin.config().highlight();
        Map<String, List<Entity>> perPlayer = blockViews.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        List<Entity> old = perPlayer.remove(key);
        hideAndRemove(old);
        List<Entity> list = "TERRITORY".equals(type)
                ? spawnPickets(world, fencePickets(world, r, h, p), p)
                : boxBlocks(world, r, h, p);
        perPlayer.put(key, list);
        if ("TERRITORY".equals(type)) {
            markCalc(p, key, System.currentTimeMillis());
        }
    }

    /** Удалить дисплеи: remove() сам разошлёт destroy-пакет всем, кто их видит. */
    private void hideAndRemove(List<Entity> list) {
        if (list == null) {
            return;
        }
        for (Entity e : list) {
            if (e.isValid()) {
                e.remove();
            }
        }
    }

    /** Пересобрать «забор» активной TERRITORY-подсветки одного игрока только
     *  если набор штакетин реально изменился (позиции те же - не трогаем). */
    private void resyncTerrainFence(Player p, World w, ProtectedRegion r, String key) {
        long now = System.currentTimeMillis();
        Map<String, List<Entity>> perPlayer = blockViews.get(p.getUniqueId());
        List<Entity> old = perPlayer == null ? null : perPlayer.get(key);
        boolean valid = old != null;
        if (valid) {
            for (Entity e : old) {
                if (!e.isValid()) {
                    valid = false;
                    break;
                }
            }
        }
        // Все сущности живы и игрок почти не сдвинулся - ничего не считаем.
        if (valid && !needRecalc(p, key, now)) {
            return;
        }
        Config.HighlightOptions h = plugin.config().highlight();
        List<Picket> fresh = fencePickets(w, r, h, p);
        markCalc(p, key, now);
        // Разница: совпавшие позиции оставляем, лишние удаляем, недостающие спавним.
        Map<String, Entity> have = new HashMap<>();
        if (old != null) {
            for (Entity e : old) {
                if (e.isValid()) {
                    have.put(posKey(e.getLocation()), e);
                }
            }
        }
        List<Entity> result = new ArrayList<>(fresh.size());
        for (Picket pt : fresh) {
            Entity ex = have.remove(posKey(pt));
            if (ex != null) {
                result.add(ex);
            } else {
                BlockDisplay d = spawnDisplay(w, pt.x, pt.y, pt.z, pt.data, pt.scale, pt.glow, p);
                if (d != null) {
                    result.add(d);
                }
            }
        }
        hideAndRemove(new ArrayList<>(have.values()));
        blockViews.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(key, result);
    }

    // ---------- LINE: тонкая линия-частицы по внешней грани границы ----------

    /**
     * верхней поверхности рельефа (позиции берутся из того же набора, что и
     * «забор»: радиус вокруг игрока, шаг step, углы всегда). Цвет - по роли
     * игрока (highlight.territory.fence.owner/member/foreign.line-color).
     * Сущности не создаются, частицы уходят только этому игроку.
     */
    private void renderLine(Player p, RegionShow s) {
        World world = Bukkit.getWorld(s.world);
        if (world == null || !world.getName().equals(p.getWorld().getName())) {
            return;
        }
        ProtectedRegion r = plugin.wg().byName(world, s.name);
        if (r == null) {
            return;
        }
        Config.HighlightOptions h = plugin.config().highlight();
        Config.TerrainFenceOptions f = h.fence;
        String key = s.world + ":" + s.name;
        long now = System.currentTimeMillis();
        Map<String, List<Picket>> per = lineCache.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        List<Picket> pts = per.get(key);
        if (pts == null || needRecalc(p, key, now)) {
            pts = fencePickets(world, r, h, p, Math.min(f.radiusH, f.lineRadius), LINE_GROUND_SEARCH);
            per.put(key, pts);
            markCalc(p, key, now);
        }
        Color color = f.forRelation(plugin.wg().isOwner(r, p.getUniqueId()),
                plugin.wg().isMember(r, p.getUniqueId())).lineColor;
        // STEADY - ровная линия. PULSE - размер частицы плавно «дышит» по синусоиде
        // (угасание и появление раз в pulse-seconds), без резких миганий.
        float size = f.lineSize;
        if ("PULSE".equals(f.lineMode)) {
            double phase = (now % (long) (f.linePulseSeconds * 1000.0)) / (f.linePulseSeconds * 1000.0);
            double k = 0.5 + 0.5 * Math.sin(phase * Math.PI * 2.0);
            size = (float) Math.max(0.1, f.lineSize * (0.25 + 0.75 * k));
        }
        Particle.DustOptions dust = new Particle.DustOptions(color, size);
        int d = f.lineDensity;
        double inset = f.lineInset;
        int sent = 0;
        int n = 0;
        for (Picket pt : pts) {
            for (int i = 0; i < d; i++) {
                if (sent >= f.lineMaxParticles) {
                    return;
                }
                double t = (i + 0.5) / d;
                double y = pt.by + f.lineLift;
                double x;
                double z;
                // Линия сдвинута ВНУТРЬ региона на inset: блоки за границей не прячут частицы.
                if (pt.alongX) {
                    x = pt.bx + t;
                    z = pt.outward > 0 ? pt.bz + 1.0 - inset : pt.bz + inset;
                } else {
                    x = pt.outward > 0 ? pt.bx + 1.0 - inset : pt.bx + inset;
                    z = pt.bz + t;
                }
                p.spawnParticle(Particle.DUST, x, y, z, 1, 0.0, 0.0, 0.0, 0.0, dust);
                sent++;
                if (f.lineGlow && n++ % f.lineGlowEvery == 0) {
                    try {
                        p.spawnParticle(f.lineGlowParticle, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
                    } catch (Throwable ignored) {
                        // частица требует данные - свечение просто пропускается
                    }
                }
            }
        }
    }

    /**
     * true - текущие дисплеи и новый набор штакетин занимают те же позиции
     * И все они живы. Мёртвые (удалённые sweepChunk или выгрузкой чанка)
     * сущности дают false, чтобы resync пересобрал «забор».
     */
    private static boolean picketsEqual(List<Entity> old, List<Picket> fresh) {
        if (old == null || old.size() != fresh.size()) {
            return false;
        }
        Set<String> have = new HashSet<>(old.size());
        for (Entity e : old) {
            if (!e.isValid()) {
                return false;
            }
            have.add(posKey(e.getLocation()));
        }
        for (Picket pt : fresh) {
            have.remove(posKey(pt));
        }
        return have.isEmpty();
    }

    /** Пересобрать набор кубиков BLOCKS у игрока, если дисплеи мертвы/устарели. */
    private void resyncBoxBlocks(Player p, World w, ProtectedRegion r, String key) {
        Config.HighlightOptions h = plugin.config().highlight();
        Map<String, List<Entity>> perPlayer = blockViews.get(p.getUniqueId());
        List<Entity> old = perPlayer == null ? null : perPlayer.get(key);
        if (allValid(old)) {
            return;
        }
        if (old != null) {
            perPlayer.remove(key);
            hideAndRemove(old);
        }
        List<Entity> list = boxBlocks(w, r, h, p);
        blockViews.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(key, list);
    }

    /** true - список не пуст и все его сущности живы (ни одна не удалена). */
    private static boolean allValid(List<Entity> list) {
        if (list == null || list.isEmpty()) {
            return false;
        }
        for (Entity e : list) {
            if (!e.isValid()) {
                return false;
            }
        }
        return true;
    }

    private static String posKey(Location loc) {
        return posKey(loc.getX(), loc.getY(), loc.getZ());
    }

    /** Ключ позиции с точностью 1 мм (координаты могут быть огромными - строка). */
    private static String posKey(Picket pt) {
        return posKey(pt.x, pt.y, pt.z);
    }

    /** Ключ позиции с точностью 1 мм (координаты могут быть огромными - строка). */
    private static String posKey(double x, double y, double z) {
        return Math.round(x * 1000) + "|" + Math.round(y * 1000) + "|" + Math.round(z * 1000);
    }

    /** Точки-кубики BLOCKS по рёбрам объёма + кольца по высоте (дисплеи одного игрока). */
    private List<Entity> boxBlocks(World world, ProtectedRegion r, Config.HighlightOptions h, Player p) {
        int budget = Math.max(24, plugin.config().outline().maxPoints);
        List<Entity> list = new ArrayList<>(budget);
        BlockVector3 mn = r.getMinimumPoint();
        BlockVector3 mx = r.getMaximumPoint();
        for (BlockVector3 pt : outlinePoints(mn, mx, budget)) {
            int cx = pt.getBlockX() >> 4;
            int cz = pt.getBlockZ() >> 4;
            if (!world.isChunkLoaded(cx, cz)) {
                continue;
            }
            BlockDisplay d = spawnDisplay(world, pt.getBlockX() + 0.5, pt.getBlockY() + 0.5, pt.getBlockZ() + 0.5,
                    h.block.createBlockData(),
                    new Vector3f(h.blockScale, h.blockScale, h.blockScale),
                    h.particles.dustColor, p);
            if (d != null) {
                list.add(d);
            }
        }
        return list;
    }

    /** Создать одиночный BlockDisplay, видимый ТОЛЬКО игроку p. glow == null - без свечения. */
    private BlockDisplay spawnDisplay(World world, double x, double y, double z,
                                      org.bukkit.block.data.BlockData data, Vector3f scale, Color glow, Player p) {
        try {
            BlockDisplay d = world.spawn(new Location(world, x, y, z), BlockDisplay.class);
            d.setBlock(data);
            d.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(), scale, new Quaternionf()));
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(0);
            if (glow != null) {
                d.setGlowColorOverride(glow);
            }
            d.setInvulnerable(true);
            // Не сохранять дисплеи в чанк: иначе при выгрузке чанка во время
            // показа подсветки сущность пишется в файл чанка и остаётся
            // «зависшей» после рестарта сервера / конца показа - снять её
            // можно только /kill. Тег нужен для sweepChunk().
            d.setPersistent(false);
            d.getPersistentDataContainer().set(
                    new NamespacedKey(plugin, "highlight-display"), PersistentDataType.BYTE, (byte) 1);
            // КЛЮЧЕВОЕ: сущность по умолчанию НЕ видна никому. Показываем её
            // пакетно только игроку p - другие игроки даже в том же чанке её
            // не увидят. Это убирает копирование дисплеев «на всех».
            d.setVisibleByDefault(false);
            p.showEntity(plugin, d);
            return d;
        } catch (Throwable t) {
            plugin.dbg("spawnDisplay error: " + t.getMessage());
            return null;
        }
    }

    /** Спавн штакетин fence - дисплеи, видимые только игроку p. */
    private List<Entity> spawnPickets(World world, List<Picket> pickets, Player p) {
        List<Entity> list = new ArrayList<>(pickets.size());
        for (Picket pt : pickets) {
            BlockDisplay d = spawnDisplay(world, pt.x, pt.y, pt.z, pt.data, pt.scale, pt.glow, p);
            if (d != null) {
                list.add(d);
            }
        }
        return list;
    }

    /** Скрыть и удалить дисплеи игрока p по ключу региона. */
    private void despawnBlocks(Player p, String key) {
        Map<String, List<Entity>> perPlayer = blockViews.get(p.getUniqueId());
        if (perPlayer == null) {
            return;
        }
        List<Entity> list = perPlayer.remove(key);
        hideAndRemove(list);
        if (perPlayer.isEmpty()) {
            blockViews.remove(p.getUniqueId());
        }
    }

    // ---------- рёбра + кольца (PARTICLES/BLOCKS) ----------

    /**
     * Точки контура региона для PARTICLES/BLOCKS: рёбра куба + «кольца» по
     * периметру (outline.rings) + сетка-«квадраты» на ВСЕХ гранях (верх, низ
     * и четыре боковые - outline.grid). Шаг точек любой линии не больше
     * outline.max-gap - у высоких регионов нет «дыр» из сотен блоков.
     * TERRITORY сюда не попадает - у него свой проход по рельефу
     * (terrainPoints/fencePickets).
     */
    private List<BlockVector3> outlinePoints(BlockVector3 mn, BlockVector3 mx, int maxPoints) {
        Config.OutlineOptions o = plugin.config().outline();
        int ringStep = o.ringsEnabled ? o.ringStep : Integer.MAX_VALUE;
        return BoxOutline.outline(mn, mx, maxPoints, o.maxGap, ringStep, o.gridStep);
    }

    // ---------- TERRITORY (террейн-подсветка вдоль границы) ----------

    /**
     * Точки подсветки территории вдоль периметра: для каждой колонки (x,z)
     * собираются ВЕРХИ всех пластов (каждый Y-уровень, где блок не воздух,
     * а над ним воздух) и НИЗЫ (блок не воздух, а под ним воздух - своды
     * пещер и выступы). Так деревья больше не «съедают» границу: светятся
     * и трава, и кроны, и потолки пещер.
     *
     * Кэш "world:region" ограничен по времени (terrain-cache-seconds) и
     * инвалидируется: по событиям загрузки чанков (живое появление новых
     * кусков границы), по истечении TTL (подтягиваются свежие блоки) и
     * на каждый повторный запуск подсветки (show()). Внутри одного окна
     * показа пересканирование не чаще раза в TTL секунд.
     */
    private List<BlockVector3> terrainPoints(World world, ProtectedRegion r, long version) {
        String ck = world.getName() + ":" + r.getId();
        TerrainEntry en = terrainCache.get(ck);
        if (en != null && en.version == version && !expired(en)) {
            return en.points;
        }
        List<BlockVector3> out = new ArrayList<>();
        try {
            BlockVector3 mn = r.getMinimumPoint();
            BlockVector3 mx = r.getMaximumPoint();
            int minY = Math.max(world.getMinHeight(), mn.y());
            int maxY = Math.min(world.getMaxHeight() - 1, mx.y());
            Set<Material> ignore = plugin.config().highlight().territoryIgnore;
            Set<Long> seen = new HashSet<>();
            for (BlockVector3 pt : BoxOutline.points(mn, mx, 4000)) {
                long col = ((long) pt.getBlockX() << 32) | (pt.getBlockZ() & 0xffffffffL);
                if (!seen.add(col)) {
                    continue;
                }
                int cx = pt.getBlockX() >> 4;
                int cz = pt.getBlockZ() >> 4;
                if (!world.isChunkLoaded(cx, cz)) {
                    continue;
                }
                addColumnLevels(world, pt.getBlockX(), pt.getBlockZ(), minY, maxY, ignore, out);
            }
        } catch (Throwable t) {
            plugin.dbg("terrainPoints error: " + t.getMessage());
        }
        terrainCache.put(ck, new TerrainEntry(out, System.currentTimeMillis(), version));
        return out;
    }

    private boolean expired(TerrainEntry en) {
        int ttl = plugin.config().highlight().terrainCacheSeconds;
        return ttl > 0 && System.currentTimeMillis() - en.scannedAt > ttl * 1000L;
    }

    /**
     * Дополняет out точками всех «слоёв» одной колонки (верхи + пещерные низы).
     * ignore - материалы, которые НЕ считаются рельефом (грибы, трава и т.п.):
     * такие блоки не дают ни верха, ни низа пласта.
     */
    private void addColumnLevels(World world, int x, int z, int minY, int maxY, Set<Material> ignore, List<BlockVector3> out) {
        boolean prevSolid = false; // блок сразу над текущим был не воздухом
        for (int y = maxY; y >= minY; y--) {
            Material type = world.getBlockAt(x, y, z).getType();
            boolean solid = type != Material.AIR && type != Material.CAVE_AIR && type != Material.VOID_AIR
                    && (ignore.isEmpty() || !ignore.contains(type));
            if (solid && !prevSolid) {
                // верх пласта: воздух сверху (или граница мира) - точка над блоком
                out.add(BlockVector3.at(x, y + 1, z));
            } else if (!solid && prevSolid) {
                // низ пласта: воздух снизу (свод пещеры / выступ) - точка в пустоте
                out.add(BlockVector3.at(x, y + 1, z));
            }
            prevSolid = solid;
        }
    }

    // ---------- BLOCKS ----------

    /**
     * Штакетины TERRITORY-забора: по каждой из 4 сторон прямоугольника региона
     * ставится ОДНА точка (штакетина) с шагом fence.spacing вдоль границы.
     * Позиция поднимается на КАЖДЫЙ видимый верх пласта колонки границы (блок
     * рельефа, над которым уже не рельеф): многослойная граница (дерево,
     * постройка в несколько этажей) получает забор на каждом слое, а ровная
     * земля - сплошную линию по всей длине кромки.
     * Каждый штакет несёт material/glow по роли ИГРОКА (owner/member/foreign) -
     * поэтому сканируется на перспективу конкретного игрока p, и дисплеи
     * строятся/показываются только этому игроку (spawnPickets + showEntity).
     */
    private List<Picket> fencePickets(World world, ProtectedRegion r, Config.HighlightOptions h, Player p) {
        return fencePickets(world, r, h, p, h.fence.radiusH, 0);
    }

    private List<Picket> fencePickets(World world, ProtectedRegion r, Config.HighlightOptions h, Player p,
                                      int radiusH) {
        return fencePickets(world, r, h, p, radiusH, 0);
    }

    /**
     * @param scanBelow для LINE: на сколько блоков ниже нижней границы окна
     *                  игрока разрешено искать поверхность рельефа. Нужно,
     *                  когда игрок стоит выше пола региона и землю в окне не
     *                  видно. Поиск НИКОГДА не опускается ниже regionMinY:
     *                  линия не должна появляться на блоках под регионом.
     *                  Для забора (BlockDisplay) всегда 0 - штакетины не
     *                  должны появляться ниже региона.
     */
    private List<Picket> fencePickets(World world, ProtectedRegion r, Config.HighlightOptions h, Player p,
                                      int radiusH, int scanBelow) {
        Config.TerrainFenceOptions f = h.fence;
        // Цвет забора по роли ИГРОКА: владелец/участник/чужой - свой материал
        // (highlight.territory.fence.owner/member/foreign). У каждого игрока
        // свои дисплеи, поэтому роль читается именно на его перспективу.
        Config.TerrainFenceOptions.FenceRoleStyle role = f.forRelation(
                p != null && plugin.wg().isOwner(r, p.getUniqueId()),
                p != null && plugin.wg().isMember(r, p.getUniqueId()));
        Material roleMat = role.material;
        Color roleGlow = role.glow ? plugin.config().highlight().particles.dustColor : null;
        BlockVector3 mn = r.getMinimumPoint();
        BlockVector3 mx = r.getMaximumPoint();
        int minX = mn.getBlockX(), maxX = mx.getBlockX();
        int minZ = mn.getBlockZ(), maxZ = mx.getBlockZ();
        int minY = Math.max(world.getMinHeight(), mn.getBlockY());
        int maxY = Math.min(world.getMaxHeight() - 1, mx.getBlockY());
        List<Picket> list = new ArrayList<>(16);
        // ОКНО вокруг игрока: колонки в радиусе radius-horizontal и слои по Y в
        // радиусе radius-vertical. Размер региона на объём не влияет.
        int yLo = minY, yHi = maxY;
        int wxLo = minX, wxHi = maxX, wzLo = minZ, wzHi = maxZ;
        boolean nearZMin = true, nearZMax = true, nearXMin = true, nearXMax = true;
        if (p != null) {
            Location pl = p.getLocation();
            int px = pl.getBlockX(), py = pl.getBlockY(), pz = pl.getBlockZ();
            int rh = radiusH, rv = f.radiusV;
            yLo = Math.max(minY, py - rv);
            yHi = Math.min(maxY, py + rv);
            wxLo = Math.max(minX, px - rh);
            wxHi = Math.min(maxX, px + rh);
            wzLo = Math.max(minZ, pz - rh);
            wzHi = Math.min(maxZ, pz + rh);
            nearZMin = Math.abs(minZ - pz) <= rh;
            nearZMax = Math.abs(maxZ - pz) <= rh;
            nearXMin = Math.abs(minX - px) <= rh;
            nearXMax = Math.abs(maxX - px) <= rh;
        }
        // LINE может искать поверхность ниже окна игрока, но НИКОГДА ниже
        // нижней границы региона (regionMinY): иначе линия «падала» на блоки
        // под регионом (5→4→3→2→1→0). Для забора scanBelow=0, набор штакетин
        // не меняется. Если рельефа внутри региона нет (пол - воздух), линия
        // рисуется по нижней плоскости региона (см. fallbackY) - это верхняя
        // грань земли под регионом, т.е. ровно там, где нужно.
        int scanLow = Math.max(minY, yLo - Math.max(0, scanBelow));
        // Бюджет частиц по КАЖДОМУ краю (а не общий): у длинных границ раньше
        // хватало первых сторон, края 3-4 не дорисовывались вовсе.
        int budget = Math.max(1000, h.particles.maxPoints);
        Set<Material> ignore = h.territoryIgnore;
        // Опорные блоки забора (лёд и пр.): полные, но прозрачные блоки, на
        // которых забор всё равно стоит (иначе он проваливался сквозь лёд).
        Set<Material> support = h.territoryFenceSupport;
        // Стороны, параллельные X (z фиксирован): наружу региона = -Z/+Z.
        if (scanLow <= yHi && nearZMin) {
            picketEdge(world, list, f, roleMat, roleGlow, minX, maxX, wxLo, wxHi, scanLow, yHi,
                    scanBelow > 0 ? minY : Integer.MIN_VALUE, minZ, true, -1, budget, ignore, support);
        }
        if (scanLow <= yHi && nearZMax) {
            picketEdge(world, list, f, roleMat, roleGlow, minX, maxX, wxLo, wxHi, scanLow, yHi,
                    scanBelow > 0 ? minY : Integer.MIN_VALUE, maxZ, true, +1, budget, ignore, support);
        }
        // Стороны, параллельные Z (x фиксирован): наружу региона = -X/+X.
        if (scanLow <= yHi && nearXMin) {
            picketEdge(world, list, f, roleMat, roleGlow, minZ, maxZ, wzLo, wzHi, scanLow, yHi,
                    scanBelow > 0 ? minY : Integer.MIN_VALUE, minX, false, -1, budget, ignore, support);
        }
        if (scanLow <= yHi && nearXMax) {
            picketEdge(world, list, f, roleMat, roleGlow, minZ, maxZ, wzLo, wzHi, scanLow, yHi,
                    scanBelow > 0 ? minY : Integer.MIN_VALUE, maxX, false, +1, budget, ignore, support);
        }
        // Углы: каждая сторона ставит свой дисплей в один и тот же угловой блок
        // (X-грань и Z-грань сходятся в центр угла) - оставляем ОДИН штакет на
        // угол, иначе в 4 углах стоят сдвоенные «кресты», ломающие сетку по
        // центрам блоков. По позициям (1 мм) дедупликация не трогает соседей.
        Set<String> seen = new HashSet<>(list.size());
        List<Picket> dedup = new ArrayList<>(list.size());
        for (Picket pt : list) {
            if (seen.add(posKey(pt))) {
                dedup.add(pt);
            }
        }
        if (plugin.config().debug()) {
            StringBuilder sb = new StringBuilder();
            sb.append("[territory-fence] ПАРАМЕТРЫ: material=").append(roleMat.name())
                    .append(" glow=").append(roleGlow != null)
                    .append(" h=").append(f.height).append(" w=").append(f.width)
                    .append(" t=").append(f.thickness).append(" spacing=").append(f.spacing)
                    .append(" offset=").append(f.offset)
                    .append(" along=").append(f.alongOffset)
                    .append(" across=").append(f.acrossOffset)
                    .append(" бюджет=").append(budget);
            plugin.getLogger().info(sb.toString());
            plugin.getLogger().info("[territory-fence] территория x=" + minX + ".." + maxX
                    + " z=" + minZ + ".." + maxZ
                    + " всего=" + dedup.size() + " (до дедупа=" + list.size() + ")");
            int n = Math.min(8, dedup.size());
            for (int i = 0; i < n; i++) {
                Picket pt = dedup.get(i);
                plugin.getLogger().info("[territory-fence] штакетина#" + i
                        + " x=" + String.format(java.util.Locale.ROOT, "%.3f", pt.x)
                        + " y=" + String.format(java.util.Locale.ROOT, "%.3f", pt.y)
                        + " z=" + String.format(java.util.Locale.ROOT, "%.3f", pt.z));
            }
        }
        return dedup;
    }

    /**
     * Один край региона. При alongX=true колонки идут по X при фиксированном
     * fixed=Z; блок получает scale (width, height, thickness). При alongX=false
     * колонки идут по Z при фиксированном fixed=X; scale (thickness, height, width).
     * Штакетина ставится на КАЖДЫЙ видимый верх пласта колонки (блок рельефа,
     * над которым уже не рельеф) и ПОДНИМАЕТСЯ ровно на поверхность (ячейка
     * выше топ-блока), где её не закрывают соседние твёрдые блоки. Раньше
     * штакетина писалась по центру самого блока рельефа -> на ровной границе
     * она тонула внутри земли и была невидима; вдобавок заглубленные слои
     * съедали весь бюджет и грани обрывались уже у углов.
     * outwardSign: +1 - «наружу» региона здесь = рост координаты (maxX/maxZ),
     * -1 - наружу = падение координаты (minX/minZ). Нужен для across-offset.
     */
    private void picketEdge(World world, List<Picket> out, Config.TerrainFenceOptions f,
                            Material picketMat, Color glow,
                            int lo, int hi, int aLo, int aHi, int minY, int maxY, int fallbackY,
                            int fixed, boolean alongX,
                            int outwardSign, int budget, Set<Material> ignore,
                            Set<Material> support) {
        int step = f.step;
        int made = 0;
        int cols = 0;
        int colsTerrain = 0;
        boolean dbg = plugin.config().debug();
        // Колонки: каждые step блоков от угла lo (сетка не «ползёт» при движении
        // игрока), плюс ОБА угла региона всегда (если они в окне игрока).
        java.util.TreeSet<Integer> colSet = new java.util.TreeSet<>();
        if (aLo <= aHi) {
            if (lo >= aLo && lo <= aHi) {
                colSet.add(lo);
            }
            if (hi >= aLo && hi <= aHi) {
                colSet.add(hi);
            }
            int first = lo + (int) Math.ceil((aLo - lo) / (double) step) * step;
            for (int c = Math.max(lo, first); c <= aHi; c += step) {
                colSet.add(c);
            }
        }
        for (int col : colSet) {
            if (made >= budget) {
                break;
            }
            double pos = col;
            int x = alongX ? col : fixed;
            int z = alongX ? fixed : col;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            cols++;
            // Позиция в ячейке: по умолчанию центр колонки (X) и центр колонки (Z);
            // along-offset двигает ВДОЛЬ края границы, across-offset - поперёк
            // (в сторону outwardSign), чтобы забор можно было выставить по центру
            // блока, заподлицо с внешней гранью региона или целиком снаружи.
            // BlockDisplay растёт от точки спавна в +X и +Z (в Y - от низа), поэтому
            // из расчётного центра вычитаем ПОЛОВИНУ протяжённости по обеим осям:
            // иначе панель «прилипает» к спавну правым/южным краем и весь забор
            // визуально съезжает как целое (на max-сторонах - вовсе за стену).
            double cx = (alongX ? pos + 0.5 + f.alongOffset - f.width / 2.0
                                : fixed + 0.5 + outwardSign * f.acrossOffset - f.thickness / 2.0);
            double cz = (alongX ? fixed + 0.5 + outwardSign * f.acrossOffset - f.thickness / 2.0
                                : pos + 0.5 + f.alongOffset - f.width / 2.0);
            Vector3f scale = alongX
                    ? new Vector3f((float) f.width, (float) f.height, (float) f.thickness)
                    : new Vector3f((float) f.thickness, (float) f.height, (float) f.width);
            int madeCol = made;
            // Только ВЕРХИ пластов: блок - опора забора, а над ним уже не опора.
            // Заглублённые слои пропускаем - они всё равно невидимы, а бюджет
            // тратят (раньше первые колонки от угла съедали весь лимит края).
            for (int y = maxY; y >= minY && made < budget; y--) {
                if (!isFenceTerrain(world.getBlockAt(x, y, z).getType(), ignore, support)) {
                    continue;
                }
                Material above = world.getBlockAt(x, y + 1, z).getType();
                if (isFenceTerrain(above, ignore, support)) {
                    continue;
                }
                colsTerrain++;
                // LINE/забор ставятся НАД верхней гранью найденного блока
                // рельефа (ячейка y+1). Это одинаково верно и когда пол
                // региона - земля, и когда пол - воздух: во втором случае
                // рельефа внутри региона нет, срабатывает fallbackY =
                // regionMinY - линия ложится на нижнюю плоскость региона
                // (верхнюю грань земли под ним). Заглублять линию внутрь
                // блока (старый lineY = regionMinY при твёрдом поле) нельзя:
                // она пропадала под поверхностью и «просвечивала» внутри.
                out.add(new Picket(cx,
                        y + 1 + f.height / 2.0 + f.offset, cz,
                        picketMat.createBlockData(), scale, glow,
                        x, y + 1, z, alongX, outwardSign));
                made++;
            }
            // LINE: если в колонке внутри региона рельефа нет вообще (пол -
            // воздух, или рельеф глубже окна поиска), всё равно рисуем линию
            // по НИЖНЕЙ плоскости региона - иначе при поле-воздухе граница
            // исчезала бы целиком. Ниже regionMinY линия не опускается.
            // Для забора fallbackY = MIN_VALUE, т.е. штакетины ниже региона
            // не появляются.
            if (made == madeCol && made < budget && fallbackY != Integer.MIN_VALUE) {
                out.add(new Picket(cx,
                        fallbackY + f.height / 2.0 + f.offset, cz,
                        picketMat.createBlockData(), scale, glow,
                        x, fallbackY, z, alongX, outwardSign));
                made++;
            }
        }
        if (dbg) {
            plugin.getLogger().info("[territory-fence] alongX=" + alongX + " fixed=" + fixed
                    + " lo=" + lo + " hi=" + hi + " колонок=" + cols
                    + " сРельефом=" + colsTerrain + " штакетин=" + made
                    + " лимит=" + budget);
        }
    }

    /** true, если блок - рельеф (не воздух и не в списке ignore). */
    private static boolean isTerrain(Material type, Set<Material> ignore) {
        if (type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR) {
            return false;
        }
        return ignore.isEmpty() || !ignore.contains(type);
    }

    /**
     * Опора ЗАБОРА (только для TERRITORY+BLOCKS): блок считается опорой, если
     * он ПОЛНЫЙ и НЕПРОЗРАЧНЫЙ (Material.isOccluding) ЛИБО входит в список
     * опорных блоков (highlight.territory.fence-support - по умолчанию все виды
     * льда: полные блоки, но прозрачные, из-за чего забор на льду ПРОВАЛИВАЛСЯ
     * на блок ниже). Также не воздух и не в списке ignore.
     * Листья, стёкла, плиты, ступени, заборы, рельсы, люки и всё прочее
     * прозрачное/неполное опорой не являются - забор встаёт ПОД листвой
     * (на ствол/землю), а не сверху кроны, и не стоит на стёклах/плитах.
     * Для particles/particle-рельефа (addColumnLevels) продолжает работать
     * обычный isTerrain - там ignore-blocks просто отсекают декор.
     */
    private static boolean isFenceTerrain(Material type, Set<Material> ignore, Set<Material> support) {
        if (type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR) {
            return false;
        }
        if (!ignore.isEmpty() && ignore.contains(type)) {
            return false;
        }
        if (type.isOccluding()) {
            return true;
        }
        // Опорные блоки (лёд и т.п.): полный блок, но прозрачный - забор на нём
        // стоит, а не проваливается ниже.
        return support != null && support.contains(type);
    }

    // ---------- тип по умолчанию (команда) ----------

    public void setDefaultType(Player p, String type) {
        defaultType.put(p.getUniqueId(), normalizeType(type));
    }

    public String typeOf(Player p) {
        String t = defaultType.get(p.getUniqueId());
        return t != null ? t : plugin.config().highlight().type;
    }

    /** Тип для РУЧНОЙ подсветки (кнопка @highlight, /region view без типа).
     *  Берётся из highlight.manual-type: PARTICLES/BLOCKS дают объёмный контур
     *  по 12 рёбрам (виден даже у региона, висящего в воздухе), TERRITORY -
     *  вдоль рельефа, AUTO - как typeOf(игрока) (/region visible type). */
    public String typeForManual(Player p) {
        String t = plugin.config().highlight().manualType;
        if (t == null || t.isEmpty() || "AUTO".equals(t)) {
            return typeOf(p);
        }
        return normalizeType(t);
    }

    /** Тип подсветки для региона: из флага territory-type региона, иначе тип по умолчанию. */
    private String typeFor(World world, ProtectedRegion r) {
        String t = plugin.wg().territoryTypeOf(world, r);
        return (t == null || t.isEmpty()) ? plugin.config().highlight().type : t;
    }

    // ---------- уборка ----------

    private boolean isActive(Player p, String key) {
        Map<String, RegionShow> map = active.get(p.getUniqueId());
        return map != null && map.containsKey(key);
    }

    private void removeActive(Player p, String key) {
        Map<String, RegionShow> map = active.get(p.getUniqueId());
        if (map != null) {
            map.remove(key);
            if (map.isEmpty()) {
                active.remove(p.getUniqueId());
            }
        }
        despawnBlocks(p, key);
        dropCalc(p.getUniqueId(), key);
    }

    /** Полная очистка игрока (выход / оффлайн). */
    private void removePlayer(UUID uid) {
        Player p = Bukkit.getPlayer(uid);
        Map<String, List<Entity>> perPlayer = blockViews.remove(uid);
        if (perPlayer != null) {
            for (List<Entity> list : perPlayer.values()) {
                for (Entity e : list) {
                    if (e.isValid()) {
                        e.remove();
                    }
                }
            }
        }
        active.remove(uid);
        cooldown.remove(uid);
        defaultType.remove(uid);
        flagShown.remove(uid);
        calc.remove(uid);
        lineCache.remove(uid);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        removePlayer(e.getPlayer().getUniqueId());
    }

    /** Полная очистка всех (выключение плагина / highlight.enabled=false). */
    public void clearAll() {
        for (Map<String, List<Entity>> perPlayer : blockViews.values()) {
            for (List<Entity> list : perPlayer.values()) {
                for (Entity e : list) {
                    if (e.isValid()) {
                        e.remove();
                    }
                }
            }
        }
        blockViews.clear();
        calc.clear();
        lineCache.clear();
        active.clear();
        cooldown.clear();
        defaultType.clear();
        flagShown.clear();
        terrainCache.clear();
    }

    /** Зачистка осиротевших дисплеев подсветки регионов из загружаемого чанка:
     *  если дисплей уже был сохранён в файл чанка и остался без живого владельца
     *  (старые сборки, выгрузка в момент гибели сессии), после перезагрузки
     *  чанка он всплывает и висит вечно. Мы помечаем дисплеи тегом при спавне,
     *  поэтому при загрузке чанка все тегированные удаляем; активные подсветки
     *  пересоздадут свои на следующем тике. */
    public static void sweepChunk(QQRegions plugin, Chunk chunk) {
        NamespacedKey key = new NamespacedKey(plugin, "highlight-display");
        HighlightManager hm = plugin.highlight();
        // Живые дисплеи (принадлежащие активной подсветке игрока) НЕ трогаем:
        // раньше удалялись и живая подсветка пропадала навсегда.
        Set<Entity> live = hm == null ? null : hm.liveEntitySet();
        for (Entity e : chunk.getEntities()) {
            if (e instanceof BlockDisplay
                    && e.getPersistentDataContainer().has(key)
                    && (live == null || !live.contains(e))) {
                e.remove();
            }
        }
    }

    /** Все дисплеи, принадлежащие живой подсветке (идентичность по ссылке). */
    private Set<Entity> liveEntitySet() {
        Set<Entity> out = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Map<String, List<Entity>> per : blockViews.values()) {
            for (List<Entity> list : per.values()) {
                out.addAll(list);
            }
        }
        return out;
    }

    /** Очистить ОСИРОТЕВШИЕ дисплеи подсветки БЕЗ тега (созданные старыми
     *  сборками до появления тегирования + setPersistent(false)): такие
     *  сущности сохранялись в файл чанка и при перезагрузке сервера всплывают
     *  заново, наслаиваясь (пользователь видел «кучу белых стёкол» вокруг
     *  спавна). Удаляем СТРОГО ограниченный набор сущностей, чтобы НЕ задеть
     *  чужие блок-дисплеи других плагинов:
     *   1) только BlockDisplay БЕЗ нашего тега (теговые - новые - пропускаем);
     *   2) материал блока - один из материалов, используемых подсветкой в
     *      текущем конфиге (BLOCKS + забор всех ролей);
     *   3) геометрия «наша»: хотя бы ОДНА ось масштаба < 1.0. Штакетины забора
     *      (width/thickness = 0.3, height = 1.0) и кубики BLOCKS (block-scale
     *      = 0.35) всегда масштабированы; полноразмерные дисплеи (1,1,1) -
     *      чужие или игровые, их НЕ удаляем.
     *  Так старые стёкла подсветки вычищаются, а дисплеи других плагинов
     *  (даже стеклянные, но полноразмерные) остаются нетронутыми. */
    public int cleanupLegacy() {
        Config.HighlightOptions h = plugin.config().highlight();
        java.util.Set<Material> materials = new java.util.HashSet<>();
        materials.add(h.block);
        if (h.fence != null) {
            materials.add(h.fence.material);
            materials.add(h.fence.foreign.material);
            materials.add(h.fence.member.material);
            materials.add(h.fence.owner.material);
        }
        NamespacedKey key = new NamespacedKey(plugin, "highlight-display");
        int removed = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Chunk c : w.getLoadedChunks()) {
                for (Entity e : c.getEntities()) {
                    if (!(e instanceof BlockDisplay d)) {
                        continue;
                    }
                    if (d.getPersistentDataContainer().has(key)) {
                        continue;
                    }
                    if (!materials.contains(d.getBlock().getMaterial())) {
                        continue;
                    }
                    // Геометрия: пропускаем полноразмерные дисплеи (все оси >= 1.0).
                    // Масштаб может отличаться от 1.0 и у чужих, поэтому дополнительно
                    // не очищаем, если масштаб прочитать не удалось.
                    boolean scaled = false;
                    try {
                        org.bukkit.util.Transformation t = d.getTransformation();
                        org.joml.Vector3f s = t.getScale();
                        scaled = s.x < 1.0f || s.y < 1.0f || s.z < 1.0f;
                    } catch (Throwable ignore) {
                        // scale недоступен - оставляем сущность нетронутой
                    }
                    if (scaled) {
                        d.remove();
                        removed++;
                    }
                }
            }
        }
        return removed;
    }

    /** Загрузился чанк - кэш территории мира устарел (могут появиться новые
     *  столбцы) и вычищаются осиротевшие тегированные дисплеи подсветки. */
    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        sweepChunk(plugin, e.getChunk());
        if (terrainCache.isEmpty()) {
            return;
        }
        String prefix = e.getWorld().getName() + ":";
        Iterator<Map.Entry<String, TerrainEntry>> it = terrainCache.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getKey().startsWith(prefix)) {
                it.remove();
            }
        }
    }

    // ---------- утилиты ----------

    private static String key(World world, ProtectedRegion r) {
        return world.getName() + ":" + r.getId();
    }

    private static boolean isBlocks(String type) {
        return "BLOCKS".equals(type);
    }

    /** TERRITORY отображается «забором» (highlight.territory.display: BLOCKS). */
    private boolean isFence(String type) {
        return "TERRITORY".equals(type)
                && "BLOCKS".equals(plugin.config().highlight().terrainDisplay);
    }

    /** TERRITORY отображается линией-частицами (highlight.territory.display: LINE). */
    private boolean isLine(String type) {
        return "TERRITORY".equals(type)
                && "LINE".equals(plugin.config().highlight().terrainDisplay);
    }

    private static String normalizeType(String type) {
        if (type != null && "TERRITORY".equalsIgnoreCase(type)) {
            return "TERRITORY";
        }
        return type != null && "BLOCKS".equalsIgnoreCase(type) ? "BLOCKS" : "PARTICLES";
    }
}
