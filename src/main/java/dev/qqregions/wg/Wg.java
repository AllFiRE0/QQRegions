package dev.qqregions.wg;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.internal.platform.WorldGuardPlatform;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.flags.BooleanFlag;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.FlagContext;
import com.sk89q.worldguard.protection.flags.RegionGroup;
import com.sk89q.worldguard.protection.flags.RegionGroupFlag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.StringFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.RemovalStrategy;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import dev.qqregions.QQRegions;
import dev.qqregions.selection.Selection;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Бэкенд WorldGuard: создание/удаление регионов, участники, владельцы,
 * поиск текущего региона, флаги.
 */
public class Wg {

    private final QQRegions plugin;

    private StateFlag territoryVisible;
    /** Кастомный флаг типа подсветки региона: particles|blocks|territory. */
    private StringFlag territoryType;
    /** Кастомный флаг «GPS запрещён для региона» (allow = запрещён). */
    private StateFlag gpsBlocked;
    private StateFlag monstersSpawning;
    /** Кастомный платный флаг «телепорт владельцам»: allow = разрешает кнопку
     *  флаг нужно КУПИТЬ в магазине и ВРУЧНУЮ включить на регионе. */
    private StateFlag teleportOwners;
    /** Последний исключённый (удалённый) игрок по id региона -
     *  для плейсхолдера %qqregions_region_expelled%. */
    private final java.util.Map<String, String> lastExpelled = new java.util.concurrent.ConcurrentHashMap<>();
    /** Счётчик изменений регионов (создание/удаление/флаги/участники) для кэшей
     *  внешних модулей (например, Diorama): не пересчитывать всё зря. */
    private final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();

    public Wg(QQRegions plugin) {
        this.plugin = plugin;
    }

    /**
     * Регистрация кастомного флага territory-visible в реестре WorldGuard.
     * Вызывается в onLoad ДО активации WorldGuard - после неё FlagRegistry
     * блокируется (register кидает IllegalStateException). Если флаг уже
     * зарегистрирован другой плагином - берём существующий (StateFlag).
     */
    public void registerFlags() {
        FlagRegistry registry = WorldGuard.getInstance().getFlagRegistry();
        try {
            try {
                territoryVisible = new StateFlag("territory-visible", false);
                registry.register(territoryVisible);
                plugin.getLogger().info("Зарегистрирован флаг territory-visible (StateFlag, дефолт deny).");
            } catch (FlagConflictException | IllegalArgumentException | IllegalStateException e) {
                Flag<?> existing = lookupOrForce(registry, "territory-visible", territoryVisible);
                if (existing instanceof StateFlag) {
                    territoryVisible = (StateFlag) existing;
                    plugin.getLogger().info("Флаг territory-visible уже был зарегистрирован - использую существующий.");
                } else {
                    territoryVisible = null;
                    plugin.getLogger().warning("Флаг territory-visible зарегистрирован с типом "
                            + (existing == null ? "null" : existing.getClass().getSimpleName())
                            + " (ожидался StateFlag) - флаг подсветки не будет работать.");
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("Не удалось зарегистрировать флаг territory-visible: " + t.getMessage());
            territoryVisible = null;
        }
        if (territoryVisible == null) {
            plugin.getLogger().severe("Флаг territory-visible НЕ зарегистрирован. Вход в территории "
                    + "не будет подсвечиваться (команда /region visible продолжит работать).");
        }
        // Флаг типа подсветки региона: значение particles|blocks|territory
        // (используется, когда territory-visible=allow ВКЛЮЧАЕТ входную подсветку).
        try {
            territoryType = new StringFlag("territory-type");
            registry.register(territoryType);
            plugin.getLogger().info("Зарегистрирован флаг territory-type (StringFlag).");
        } catch (FlagConflictException | IllegalArgumentException | IllegalStateException e) {
            Flag<?> existing = lookupOrForce(registry, "territory-type", territoryType);
            if (existing instanceof StringFlag) {
                territoryType = (StringFlag) existing;
                plugin.getLogger().info("Флаг territory-type уже был зарегистрирован - использую существующий.");
            } else {
                territoryType = null;
                plugin.getLogger().warning("Флаг territory-type зарегистрирован с типом "
                        + (existing == null ? "null" : existing.getClass().getSimpleName())
                        + " (ожидался StringFlag) - тип подсветки будет браться по умолчанию из config.");
            }
        }
        // Флаг «GPS запрещён для этого региона» (allow = GPS не работает).
        try {
            gpsBlocked = new StateFlag("gps-blocked", false);
            registry.register(gpsBlocked);
            plugin.getLogger().info("Зарегистрирован флаг gps-blocked (StateFlag, дефолт deny).");
        } catch (FlagConflictException | IllegalArgumentException | IllegalStateException e) {
            Flag<?> existing = lookupOrForce(registry, "gps-blocked", gpsBlocked);
            if (existing instanceof StateFlag) {
                gpsBlocked = (StateFlag) existing;
                plugin.getLogger().info("Флаг gps-blocked уже был зарегистрирован - использую существующий.");
            } else {
                gpsBlocked = null;
                plugin.getLogger().warning("Флаг gps-blocked зарегистрирован с типом "
                        + (existing == null ? "null" : existing.getClass().getSimpleName())
                        + " (ожидался StateFlag) - запрет GPS по региону не будет работать.");
            }
        }
        // Спавнеры/рассадники/яйца/команды призыва не блокируются.
        try {
            monstersSpawning = new StateFlag("monsters-spawning", true);
            registry.register(monstersSpawning);
            plugin.getLogger().info("Зарегистрирован флаг monsters-spawning (StateFlag, дефолт allow).");
        } catch (FlagConflictException | IllegalArgumentException | IllegalStateException e) {
            Flag<?> existing = lookupOrForce(registry, "monsters-spawning", monstersSpawning);
            if (existing instanceof StateFlag) {
                monstersSpawning = (StateFlag) existing;
                plugin.getLogger().info("Флаг monsters-spawning уже был зарегистрирован - использую существующий.");
            } else {
                monstersSpawning = null;
                plugin.getLogger().warning("Флаг monsters-spawning зарегистрирован с типом "
                        + (existing == null ? "null" : existing.getClass().getSimpleName())
                        + " (ожидался StateFlag) - флаг появления монстров не будет работать.");
            }
        }
        // Платный флаг «телепорт владельцам»: allow = владелец региона (не админ)
        // по умолчанию выключен, пока владелец не купит и не включит его сам.
        try {
            teleportOwners = new StateFlag("teleport-owners", false);
            registry.register(teleportOwners);
            plugin.getLogger().info("Зарегистрирован флаг teleport-owners (StateFlag, дефолт deny).");
        } catch (FlagConflictException | IllegalArgumentException | IllegalStateException e) {
            Flag<?> existing = lookupOrForce(registry, "teleport-owners", teleportOwners);
            if (existing instanceof StateFlag) {
                teleportOwners = (StateFlag) existing;
                plugin.getLogger().info("Флаг teleport-owners уже был зарегистрирован - использую существующий.");
            } else {
                teleportOwners = null;
                plugin.getLogger().warning("Флаг teleport-owners зарегистрирован с типом "
                        + (existing == null ? "null" : existing.getClass().getSimpleName())
                        + " (ожидался StateFlag) - платный телепорт владельцам не будет работать.");
            }
        }
    }

    /**
     * Ищет флаг в реестре; если его там нет (реестр WorldGuard уже закрыт -
     * плагин загружен через PlugManX после старта сервера), временно открывает
     * реестр рефлексией и регистрирует наш флаг. При обычном старте сюда не
     * доходит: register() в onLoad проходит штатно. Любая ошибка → null,
     * как и раньше.
     */
    private Flag<?> lookupOrForce(FlagRegistry registry, String name, Flag<?> mine) {
        Flag<?> existing = registry.get(name);
        if (existing == null && mine != null && forceRegister(registry, mine)) {
            existing = registry.get(name);
            if (existing != null) {
                plugin.getLogger().info("Флаг " + name + " зарегистрирован после старта WorldGuard "
                        + "(горячая загрузка). Для регионов с уже сохранённым флагом выполните /wg reload.");
            }
        }
        return existing;
    }

    private static boolean forceRegister(FlagRegistry registry, Flag<?> flag) {
        try {
            java.lang.reflect.Field f = registry.getClass().getDeclaredField("initialized");
            f.setAccessible(true);
            boolean old = f.getBoolean(registry);
            f.setBoolean(registry, false);
            try {
                registry.register(flag);
            } finally {
                f.setBoolean(registry, old);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Запрещает ли регион GPS (флаг gps-blocked = allow). */
    public boolean gpsBlocked(ProtectedRegion region) {
        if (region == null || gpsBlocked == null) {
            return false;
        }
        try {
            return region.getFlag(gpsBlocked) == StateFlag.State.ALLOW;
        } catch (Throwable t) {
            return false;
        }
    }

    public StateFlag territoryVisibleFlag() {
        return territoryVisible;
    }

    public StringFlag territoryTypeFlag() {
        return territoryType;
    }

    public StateFlag monstersSpawningFlag() {
        return monstersSpawning;
    }

    public StateFlag teleportOwnersFlag() {
        return teleportOwners;
    }

    /** Номер версии данных регионов: меняется при любом изменении,
     *  которое должен увидеть внешний кэш (Diorama и т.п.). */
    public long revision() {
        return revision.get();
    }

    private void touch() {
        revision.incrementAndGet();
    }

    /** Разрешён ли телепорт рядовым владельцам на этом регионе (флаг teleport-owners = allow). */
    public boolean teleportOwnersAllowed(ProtectedRegion region) {
        if (region == null || teleportOwners == null) {
            return false;
        }
        try {
            return region.getFlag(teleportOwners) == StateFlag.State.ALLOW;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Нормализованный тип подсветки региона из флага (particles|blocks|territory; "" если не задан). */
    public String territoryTypeOf(World world, ProtectedRegion region) {
        if (world == null || region == null || territoryType == null) {
            return "";
        }
        try {
            Object v = region.getFlag(territoryType);
            if (v == null) {
                return "";
            }
            String t = v.toString().trim().toLowerCase(java.util.Locale.ROOT);
            return t.equals("particles") || t.equals("blocks") || t.equals("territory") ? t : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** Регионы, которые содержат точку (Location игрока) - для флага подсветки. */
    public List<ProtectedRegion> at(World world, org.bukkit.Location loc) {
        RegionManager rm = manager(world);
        if (rm == null) {
            return List.of();
        }
        BlockVector3 v = BukkitAdapter.asBlockVector(loc);
        ApplicableRegionSet set = rm.getApplicableRegions(v);
        List<ProtectedRegion> out = new ArrayList<>();
        for (ProtectedRegion r : set.getRegions()) {
            if (r.contains(v)) {
                out.add(r);
            }
        }
        return out;
    }

    /** Регионы, пересекающие куб [min..max] (для авто-показа «своих» вокруг игрока). */
    public List<ProtectedRegion> regionsInCube(World world, BlockVector3 min, BlockVector3 max) {
        RegionManager rm = manager(world);
        if (rm == null) {
            return List.of();
        }
        int mnX = min.getBlockX(), mnY = min.getBlockY(), mnZ = min.getBlockZ();
        int mxX = max.getBlockX(), mxY = max.getBlockY(), mxZ = max.getBlockZ();
        try {
            // BoundingBox/getApplicableRegions(box) в WE 7.0.x НЕТ - перебор
            // регионов с AABB-пересечением (для кубоидных регионов точно,
            // с полигонами - по bounding box, для авто-показа этого достаточно).
            List<ProtectedRegion> out = new ArrayList<>();
            for (ProtectedRegion r : rm.getRegions().values()) {
                BlockVector3 rMin = r.getMinimumPoint();
                BlockVector3 rMax = r.getMaximumPoint();
                if (rMin.getBlockX() <= mxX && rMax.getBlockX() >= mnX
                        && rMin.getBlockY() <= mxY && rMax.getBlockY() >= mnY
                        && rMin.getBlockZ() <= mxZ && rMax.getBlockZ() >= mnZ) {
                    out.add(r);
                }
            }
            return out;
        } catch (Throwable t) {
            plugin.dbg("regionsInCube error: " + t.getMessage());
            return List.of();
        }
    }

    /**
     * Группа флага territory-visible, если флаг на регионе = allow.
     * приводится к ALL, как и отсутствие группы.
     */
    public RegionGroup territoryVisibleGroup(ProtectedRegion region) {
        if (region == null) {
            return null;
        }
        StateFlag flag = territoryVisible;
        if (flag == null) {
            return null;
        }
        try {
            if (region.getFlag(flag) != StateFlag.State.ALLOW) {
                return null;
            }
            RegionGroup group = null;
            RegionGroupFlag gf = flag.getRegionGroupFlag();
            if (gf != null) {
                group = region.getFlag(gf);
            }
            return group == null || group == RegionGroup.ALL || group == RegionGroup.NONE
                    ? RegionGroup.ALL : group;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Применим ли флаг territory-visible к игроку: значение allow + группа.
     * Учитывается region group флага (all по умолчанию), как /rg flag -g.
     */
    public boolean territoryVisibleAllows(World world, ProtectedRegion region, Player player) {
        if (region == null || player == null) {
            return false;
        }
        RegionGroup group = territoryVisibleGroup(region);
        if (group == null) {
            return false;
        }
        UUID id = player.getUniqueId();
        boolean owner = contains(region.getOwners(), id);
        boolean member = contains(region.getMembers(), id);
        switch (group) {
            case OWNERS:
                return owner;
            case MEMBERS:
                return owner || member;
            case NON_MEMBERS:
                return !owner && !member;
            case NON_OWNERS:
                return !owner;
            default:
                return true;
        }
    }

    public RegionManager manager(World world) {
        if (world == null) {
            return null;
        }
        try {
            WorldGuardPlatform platform = WorldGuard.getInstance().getPlatform();
            if (platform == null || platform.getRegionContainer() == null) {
                return null;
            }
            return platform.getRegionContainer().get(BukkitAdapter.adapt(world));
        } catch (Throwable t) {
            plugin.getLogger().warning("WorldGuard API недоступен: " + t.getMessage());
            return null;
        }
    }

    public ProtectedRegion byName(World world, String name) {
        RegionManager rm = manager(world);
        return rm == null ? null : rm.getRegion(name);
    }

    public Collection<ProtectedRegion> all(World world) {
        RegionManager rm = manager(world);
        return rm == null ? List.of() : rm.getRegions().values();
    }

    /** Самый маленький регион, в котором стоит игрок. */
    public ProtectedRegion current(Player player) {
        RegionManager rm = manager(player.getWorld());
        if (rm == null) {
            return null;
        }
        BlockVector3 v = BukkitAdapter.asBlockVector(player.getLocation());
        ApplicableRegionSet set = rm.getApplicableRegions(v);
        ProtectedRegion best = null;
        long bestVolume = Long.MAX_VALUE;
        for (ProtectedRegion r : set.getRegions()) {
            if (r.contains(v)) {
                long vol = r.volume();
                if (vol < bestVolume) {
                    bestVolume = vol;
                    best = r;
                }
            }
        }
        return best;
    }

    public boolean owns(ProtectedRegion region, Player player) {
        if (region == null) {
            return false;
        }
        if (player.hasPermission("qqregions.admin")) {
            return true;
        }
        return contains(region.getOwners(), player);
    }

    public boolean isOwner(ProtectedRegion region, UUID uuid) {
        return region != null && contains(region.getOwners(), uuid);
    }

    public boolean isMember(ProtectedRegion region, UUID uuid) {
        return region != null && (contains(region.getOwners(), uuid) || contains(region.getMembers(), uuid));
    }

    public boolean isMember(ProtectedRegion region, Player player) {
        return region != null && (contains(region.getOwners(), player) || contains(region.getMembers(), player));
    }

    /** UUID всех владельцев региона. */
    public Set<UUID> ownerUuids(ProtectedRegion region) {
        Set<UUID> out = new HashSet<>();
        if (region == null) {
            return out;
        }
        try {
            out.addAll(region.getOwners().getUniqueIds());
        } catch (Throwable ignored) {
        }
        return out;
    }

    private boolean contains(DefaultDomain set, Player player) {
        try {
            return set.contains(player.getUniqueId());
        } catch (Throwable t) {
            return set.contains(player.getName());
        }
    }

    private boolean contains(DefaultDomain set, UUID uuid) {
        try {
            return set.contains(uuid);
        } catch (Throwable t) {
            return set.contains(uuid.toString());
        }
    }

    /** Список регионов мира, которыми владеет игрок. */
    public List<String> ownedNames(World world, Player player) {
        List<String> out = new ArrayList<>();
        boolean admin = player.hasPermission("qqregions.admin");
        for (ProtectedRegion r : all(world)) {
            boolean owned = admin || contains(r.getOwners(), player);
            if (owned && !plugin.config().isBannedRegion(r.getId())) {
                out.add(r.getId());
            }
        }
        return out;
    }

    /** Сколько регионов мира ещё принадлежит игроку (для лимита region-limit). */
    public int ownedCount(World world, Player player) {
        if (world == null || player == null) {
            return 0;
        }
        boolean admin = player.hasPermission("qqregions.admin");
        int count = 0;
        for (ProtectedRegion r : all(world)) {
            if (plugin.config().isBannedRegion(r.getId())) {
                continue;
            }
            if (admin || contains(r.getOwners(), player)) {
                count++;
            }
        }
        return count;
    }

    /** Роль игрока в регионе: OWNER / MEMBER / NONE (админ всегда OWNER). */
    public RegionRole role(ProtectedRegion region, Player player) {
        if (region == null) {
            return RegionRole.NONE;
        }
        if (player.hasPermission("qqregions.admin")) {
            return RegionRole.OWNER;
        }
        if (contains(region.getOwners(), player)) {
            return RegionRole.OWNER;
        }
        if (contains(region.getMembers(), player)) {
            return RegionRole.MEMBER;
        }
        return RegionRole.NONE;
    }

    /** Регионы, которые игроку дозволено видеть (владелец/участник; админ - все). */
    public List<String> visibleNames(World world, Player player) {
        List<String> out = new ArrayList<>();
        boolean admin = player.hasPermission("qqregions.admin");
        for (ProtectedRegion r : all(world)) {
            if (plugin.config().isBannedRegion(r.getId())) {
                continue;
            }
            if (admin || role(r, player) != RegionRole.NONE) {
                out.add(r.getId());
            }
        }
        return out;
    }

    /** Чарсет ID региона WorldGuard: [0-9A-Za-z_\-,.]+ (кириллица запрещена).
     *  Дублирует проверку ProtectedRegion, чтобы показывать дружелюбную
     *  ошибку, а не ловить IllegalArgumentException. Точка в ID WorldGuard
     *  недопустима - не пропускаем её дальше конструктора региона. */
    private static final Pattern REGION_ID = Pattern.compile("[0-9A-Za-z_\\-,]+");

    public void create(Selection selection, String name, Player owner) throws RegionException {
        RegionManager rm = manager(selection.getWorld());
        if (rm == null) {
            throw new RegionException("create.fail", "error", "RegionManager недоступен");
        }
        if (name == null || !REGION_ID.matcher(name).matches()) {
            throw new RegionException("create.invalid-id", "charset", REGION_ID.pattern());
        }
        if (rm.hasRegion(name)) {
            throw new RegionException("create.already-exists", "region", name);
        }
        ProtectedCuboidRegion region;
        try {
            region = new ProtectedCuboidRegion(name, selection.min(), selection.max());
        } catch (IllegalArgumentException e) {
            // Страховка: если WorldGuard ужесточит правила ID/длины.
            throw new RegionException("create.invalid-id", "charset", REGION_ID.pattern());
        }
        // КРИТИЧНО: нельзя создавать регион поверх любого другого региона.
        // Исключение - только админ (qqregions.admin / op). Проверяем ДО
        // добавления в менеджер, чтобы никакой обход не прошёл.
        if (owner == null || !owner.hasPermission("qqregions.admin")) {
            for (ProtectedRegion other : rm.getRegions().values()) {
                if (other == null || other.getId().equals(region.getId())) {
                    continue;
                }
                // __global__ и прочие не-кубоиды не блокируют создание обычного региона
                if (!(other instanceof ProtectedCuboidRegion) && !(other instanceof ProtectedPolygonalRegion)) {
                    continue;
                }
                if (!region.getIntersectingRegions(List.of(other)).isEmpty()) {
                    throw new RegionException("create.conflict", "region", other.getId());
                }
            }
        }
        region.getOwners().addPlayer(owner.getUniqueId());
        rm.addRegion(region);
        // Автофлаги из конфига region-flags-on-create: ставятся до первого
        // сохранения региона (одним rm.save() внизу).
        if (plugin.config().regionFlagsOnCreate()) {
            applyCreateFlags(region);
        }
        try {
            rm.save();
        } catch (StorageException e) {
            rm.removeRegion(name, RemovalStrategy.REMOVE_CHILDREN);
            throw new RegionException("create.fail", "error", e.getMessage());
        }
        touch();
    }

    /** Автофлаги при создании региона из конфига region-flags-on-create:
     *  каждая строка - <флаг>:<значение>[:<группа>]. Группы: all (все),
     *  members (участники и владельцы), owners, nonmembers, nonowners.
     *  Неизвестные флаги и не State/Boolean значения пропускаются.
     *
     *  08.12: раньше предупреждения о пропущенных флагах были видны ТОЛЬКО
     *  при debug: true в конфиге - на живом сервере (debug off) причина,
     *  по которой, например, monsters-spawning не применялся к новому
     *  региону, оставалась незаметной в логе. Теперь пропуски и ошибки
     *  ВСЕГДА пишутся в лог (warning), плюс итоговая строка про то, сколько
     *  автофлагов реально применилось - чтобы по логу сразу было видно,
     *  сработал ли этот блок вообще для данного /region create. */
    private void applyCreateFlags(ProtectedRegion region) {
        List<String> specs = plugin.config().regionFlagsOnCreateList();
        if (specs.isEmpty()) {
            return;
        }
        int applied = 0;
        int total = 0;
        for (String spec : specs) {
            if (spec == null || spec.trim().isEmpty()) {
                continue;
            }
            total++;
            String[] parts = spec.split(":", 3);
            if (parts.length < 2) {
                plugin.getLogger().warning("region-flags-on-create: строка «" + spec
                        + "» не содержит значения (ожидается <флаг>:<значение>[:<группа>]) - пропущена.");
                continue;
            }
            String flagName = parts[0].trim();
            Flag<?> f = flag(flagName);
            if (f == null) {
                plugin.getLogger().warning("region-flags-on-create: флаг «" + flagName
                        + "» не зарегистрирован в WorldGuard - пропущен для региона «"
                        + region.getId() + "». Проверьте точное имя флага (регистр и дефисы)"
                        + " и что плагин, его регистрирующий, загружен ДО QQRegions.");
                continue;
            }
            if (!(f instanceof StateFlag) && !(f instanceof BooleanFlag)) {
                plugin.getLogger().warning("region-flags-on-create: флаг «" + flagName
                        + "» не StateFlag/BooleanFlag (" + f.getClass().getSimpleName()
                        + ") - автофлаги поддерживают только allow/deny/true/false, пропущен.");
                continue;
            }
            String group = parts.length >= 3 && !parts[2].trim().isEmpty() ? parts[2].trim() : "all";
            boolean ok;
            try {
                ok = setFlagInternal(region, f, parts[1].trim(), group);
            } catch (Throwable t) {
                ok = false;
                plugin.getLogger().warning("region-flags-on-create: ошибка при установке флага «"
                        + flagName + "» на регион «" + region.getId() + "»: " + t);
            }
            if (ok) {
                applied++;
            } else {
                plugin.getLogger().warning("region-flags-on-create: НЕ удалось установить флаг «"
                        + flagName + "»=" + parts[1].trim() + " на регион «" + region.getId()
                        + "» (setFlag вернул false - возможно, неверное значение или группа «"
                        + group + "»).");
            }
        }
        plugin.getLogger().info("region-flags-on-create: регион «" + region.getId() + "» - применено "
                + applied + "/" + total + " автофлагов.");
    }

    public void delete(World world, String name) throws RegionException {
        RegionManager rm = manager(world);
        if (rm == null || !rm.hasRegion(name)) {
            throw new RegionException("delete.not-found", "region", name);
        }
        rm.removeRegion(name, RemovalStrategy.REMOVE_CHILDREN);
        try {
            rm.save();
        } catch (StorageException e) {
            throw new RegionException("delete.fail", "error", e.getMessage());
        }
        touch();
    }

    public void addPlayer(World world, ProtectedRegion region, UUID uuid, boolean owner) {
        if (owner) {
            // Повышение участника до владельца: не оставляем его одновременно
            // в members и owners (WorldGuard проверяет оба домена, дубль
            // ломает отображение ролей и выдачу owner/member в меню).
            region.getMembers().removePlayer(uuid);
            region.getOwners().addPlayer(uuid);
        } else if (!contains(region.getOwners(), uuid)) {
            // Владельца не дублируем в участниках.
            region.getMembers().addPlayer(uuid);
        }
        saveQuiet(world, region);
    }

    public void removePlayer(World world, ProtectedRegion region, UUID uuid, boolean owner) {
        rememberExpelled(region, uuid, null);
        if (owner) {
            region.getOwners().removePlayer(uuid);
        } else {
            region.getMembers().removePlayer(uuid);
        }
        saveQuiet(world, region);
    }

    /** Удалить участника по UUID или имени (владелец/участник). */
    public void removePlayerId(World world, ProtectedRegion region, String id, boolean owner) {
        if (id == null || id.trim().isEmpty()) {
            return;
        }
        String v = id.trim();
        DefaultDomain set = owner ? region.getOwners() : region.getMembers();
        UUID uuid = null;
        try {
            uuid = UUID.fromString(v);
        } catch (IllegalArgumentException ignored) {
        }
        if (uuid != null) {
            rememberExpelled(region, uuid, null);
            set.removePlayer(uuid);
        } else {
            rememberExpelled(region, null, v);
            set.removePlayer(v);
        }
        saveQuiet(world, region);
    }

    /** Запомнить, кого последним исключили из региона (для плейсхолдера). */
    private void rememberExpelled(ProtectedRegion region, UUID uuid, String name) {
        if (region == null) {
            return;
        }
        String n = name;
        if (n == null && uuid != null) {
            try {
                org.bukkit.OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
                n = op.getName();
                if (n == null) {
                    n = uuid.toString().substring(0, 8);
                }
            } catch (Throwable ignored) {
                n = uuid.toString().substring(0, 8);
            }
        }
        if (n != null && !n.isEmpty()) {
            lastExpelled.put(region.getId(), n);
        }
    }

    /** Имя последнего исключённого игрока региона ("" если никого не исключали). */
    public String lastExpelled(ProtectedRegion region) {
        if (region == null) {
            return "";
        }
        return lastExpelled.getOrDefault(region.getId(), "");
    }

    /** Добавить участника по нику (резолвит UUID через сервер, иначе - имя). */
    public void addPlayerByName(World world, ProtectedRegion region, String name, boolean owner) {
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        String n = name.trim();
        DefaultDomain set = owner ? region.getOwners() : region.getMembers();
        UUID uuid = null;
        try {
            uuid = Bukkit.getOfflinePlayer(n).getUniqueId();
        } catch (Throwable ignored) {
        }
        if (uuid != null) {
            set.addPlayer(uuid);
        } else {
            set.addPlayer(n);
        }
        saveQuiet(world, region);
    }

    private void saveQuiet(World world, ProtectedRegion region) {
        RegionManager rm = manager(world);
        if (rm == null) {
            return;
        }
        try {
            rm.save();
        } catch (StorageException ignored) {
        }
        touch();
    }

    /** Все зарегистрированные флаги (WG + WGEFP). */
    public Collection<Flag<?>> allFlags() {
        try {
            return WorldGuard.getInstance().getFlagRegistry().getAll();
        } catch (Throwable t) {
            return List.of();
        }
    }

    /** Флаг по имени из реестра (WG + WGEFP + другие плагины). */
    public Flag<?> flag(String name) {
        try {
            return WorldGuard.getInstance().getFlagRegistry().get(name);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Текущее значение флага для региона (с учётом дефолта мира) в виде строки. */
    public String flagValue(World world, ProtectedRegion region, Flag<?> flag) {
        Object value = region == null ? null : region.getFlag(flag);
        return value == null ? "" : value.toString().toLowerCase(java.util.Locale.ROOT);
    }

    /** Текущая группа (region group) флага. Если группа не задана явно -
     *  считается "all" (приближение для меню; у entry/exit/spawn дефолт
     *  другой, но явно заданной группы нет). */
    public String flagGroup(World world, ProtectedRegion region, Flag<?> flag) {
        if (region == null || flag == null) {
            return "all";
        }
        try {
            RegionGroupFlag groupFlag = flag.getRegionGroupFlag();
            if (groupFlag == null) {
                return "all";
            }
            RegionGroup g = region.getFlag(groupFlag);
            if (g == null || g == RegionGroup.NONE) {
                return defaultGroup(flag);
            }
            switch (g) {
                case MEMBERS:
                    return "members";
                case OWNERS:
                    return "owners";
                case NON_MEMBERS:
                    return "nonmembers";
                case NON_OWNERS:
                    return "nonowners";
                default:
                    return groupName(g);
            }
        } catch (Throwable t) {
            return "all";
        }
    }

    /**
     * Дефолтная группа флага: у большинства флагов это ALL, но у entry/exit
     * дефолт NON_MEMBERS, у spawn - MEMBERS. Именно её WorldGuard подставляет,
     * когда группа не задана явно (и не пишет её в регион).
     */
    public String defaultGroup(Flag<?> flag) {
        try {
            RegionGroupFlag gf = flag == null ? null : flag.getRegionGroupFlag();
            if (gf == null) {
                return "all";
            }
            RegionGroup def = gf.getDefault();
            return def == null ? "all" : groupName(def);
        } catch (Throwable t) {
            return "all";
        }
    }

    /** Поддерживает ли флаг группу (region group). */
    public boolean supportsGroup(Flag<?> flag) {
        try {
            return flag != null && flag.getRegionGroupFlag() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** RegionGroup -> наше имя группы. */
    private static String groupName(RegionGroup g) {
        if (g == null) {
            return "all";
        }
        switch (g) {
            case MEMBERS:
                return "members";
            case OWNERS:
                return "owners";
            case NON_MEMBERS:
                return "nonmembers";
            case NON_OWNERS:
                return "nonowners";
            default:
                return "all";
        }
    }

    /**
     * Значение флага применительно к группе кнопки меню.
     * У флага может быть только ОДНА группа (см. доки WorldGuard), поэтому:
     *  - группа кнопки == текущая группа флага → возвращается значение;
     *  - иначе "" = «не задано для этой группы».
     */
    public String flagValueFor(World world, ProtectedRegion region, Flag<?> flag, String group) {
        String eff = flagGroup(world, region, flag);
        if (!eff.equalsIgnoreCase(group == null ? "all" : group)) {
            return "";
        }
        return flagValue(world, region, flag);
    }

    private RegionGroup parseGroup(String name) {
        if (name == null) {
            return null;
        }
        switch (name.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "all":
                return RegionGroup.ALL;
            case "members":
                return RegionGroup.MEMBERS;
            case "owners":
                return RegionGroup.OWNERS;
            case "nonmembers":
                return RegionGroup.NON_MEMBERS;
            case "nonowners":
                return RegionGroup.NON_OWNERS;
            default:
                return null;
        }
    }

    /**
     * Установить значение флага региона напрямую через API WorldGuard.
     * Return true при успехе. Сохраняет регион.
     */
    public boolean setFlagValue(World world, ProtectedRegion region, Flag<?> flag, String rawValue) {
        return setFlagValue(world, region, flag, rawValue, null);
    }

    /**
     * Установить значение флага + группы (region group) региона.
     * group = all|members|owners|nonmembers|nonowners ("" / null - не трогать).
     * Эквивалентно /rg flag -g <группа> <флаг> <значение>.
     */
    public boolean setFlagValue(World world, ProtectedRegion region, Flag<?> flag, String rawValue, String group) {
        if (world == null || !setFlagInternal(region, flag, rawValue, group)) {
            return false;
        }
        RegionManager rm = manager(world);
        if (rm != null) {
            try {
                rm.save();
            } catch (StorageException e) {
                return false;
            }
        }
        touch();
        return true;
    }

    /** Поставить значение + группу флага БЕЗ сохранения (общая часть
     *  setFlagValue и автофлагов при создании региона). */
    private boolean setFlagInternal(ProtectedRegion region, Flag<?> flag, String rawValue, String group) {
        if (region == null || flag == null) {
            return false;
        }
        Object parsed;
        try {
            String s = rawValue == null ? "" : rawValue.trim();
            if (flag instanceof StateFlag) {
                parsed = "deny".equalsIgnoreCase(s) ? StateFlag.State.DENY : StateFlag.State.ALLOW;
            } else if (flag instanceof BooleanFlag) {
                parsed = Boolean.parseBoolean(s);
            } else {
                // строковые/числовые/наборные флаги не поддерживаются из меню
                return false;
            }
        } catch (Throwable t) {
            return false;
        }
        if (parsed == null) {
            return false;
        }
        try {
            if (group != null && !group.isEmpty()) {
                applyGroup(region, flag, group);
            }
            region.setFlag((Flag) flag, parsed);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Записать группу флага ТАК ЖЕ, как это делает WorldGuard:
     *  - если группа == дефолтная группа флага - флаг группы УДАЛЯЕТСЯ
     *    (в регионе не остаётся записи «xxx-group»);
     *  - иначе группа записывается явно.
     * Проверено по байткоду WorldGuard 7.0.x (RegionCommands.flag).
     */
    private void applyGroup(ProtectedRegion region, Flag<?> flag, String group) {
        RegionGroup rg = parseGroup(group);
        RegionGroupFlag groupFlag = flag.getRegionGroupFlag();
        if (rg == null || groupFlag == null) {
            return;
        }
        RegionGroup def = groupFlag.getDefault();
        if (def != null && rg == def) {
            region.setFlag((Flag) groupFlag, null);
        } else {
            region.setFlag((Flag) groupFlag, rg);
        }
    }

    /**
     * Снять значение флага региона - вернуть «не установлено» (работает
     * дефолт WorldGuard, как /rg flag <флаг> -r). Вместе со значением
     * снимается и группа флага (region group), чтобы не оставалось
     * «осиротевшей» группы без значения.
     */
    public boolean unsetFlag(World world, ProtectedRegion region, Flag<?> flag) {
        if (region == null || world == null || flag == null) {
            return false;
        }
        try {
            RegionGroupFlag groupFlag = flag.getRegionGroupFlag();
            if (groupFlag != null) {
                region.setFlag((Flag) groupFlag, null);
            }
            region.setFlag((Flag) flag, null);
            RegionManager rm = manager(world);
            if (rm != null) {
                rm.save();
            }
            touch();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Установить строковый флаг региона (например, territory-type).
     * Сохраняет регион. Возвращает true при успехе.
     */
    public boolean setStringFlag(World world, ProtectedRegion region, StringFlag flag, String value) {
        if (world == null || region == null || flag == null) {
            return false;
        }
        try {
            region.setFlag(flag, value == null ? "" : value);
            RegionManager rm = manager(world);
            if (rm != null) {
                rm.save();
            }
            touch();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Сменить группу (region group) флага БЕЗ изменения значения.
     * group = all|members|owners|nonmembers|nonowners. Возвращает true при успехе.
     */
    public boolean setFlagGroup(World world, ProtectedRegion region, Flag<?> flag, String group) {
        if (region == null || world == null || flag == null) {
            return false;
        }
        if (parseGroup(group) == null || flag.getRegionGroupFlag() == null) {
            return false;
        }
        try {
            applyGroup(region, flag, group);
            RegionManager rm = manager(world);
            if (rm != null) {
                rm.save();
            }
            touch();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Установить значение флага, которое вводит игрок (строковые, наборные,
     * spawn и т.п.). Разбор значения делает САМ WorldGuard
     * (Flag.parseInput) - так же, как команда /rg flag.
     *
     * @param input текст от игрока (для наборных флагов - через запятую).
     * @return true, если значение принято.
     */
    public boolean setFlagInput(World world, ProtectedRegion region, Flag<?> flag,
                                String input, org.bukkit.entity.Player player) {
        if (world == null || region == null || flag == null) {
            return false;
        }
        try {
            com.sk89q.worldedit.extension.platform.Actor actor = player == null
                    ? null : com.sk89q.worldedit.bukkit.BukkitAdapter.adapt(player);
            com.sk89q.worldguard.protection.flags.FlagContext fc =
                    com.sk89q.worldguard.protection.flags.FlagContext.create()
                            .setSender(actor)
                            .setInput(input == null ? "" : input)
                            .setObject("region", region)
                            .build();
            Object parsed = flag.parseInput(fc);
            region.setFlag((Flag) flag, parsed);
            RegionManager rm = manager(world);
            if (rm != null) {
                rm.save();
            }
            touch();
            return true;
        } catch (Throwable t) {
            plugin.dbg("WG flag input failed for " + flag.getName() + ": " + t);
            return false;
        }
    }

    /** Человекочитаемое значение флага для меню (наборы - через запятую). */
    public String flagValueText(ProtectedRegion region, Flag<?> flag) {
        if (region == null || flag == null) {
            return "";
        }
        try {
            Object v = region.getFlag(flag);
            if (v == null) {
                return "";
            }
            if (v instanceof java.util.Collection<?> c) {
                List<String> parts = new ArrayList<>();
                for (Object o : c) {
                    parts.add(String.valueOf(o));
                }
                return String.join(", ", parts);
            }
            return String.valueOf(v);
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Полная передача владения регионом: продавец и все прочие владельцы
     * удаляются, покупатель становится единственным владельцем. Участники
     * сохраняются. Сохраняет регион.
     */
    public boolean transferOwnership(World world, ProtectedRegion region, UUID buyer, UUID seller) {
        if (region == null || world == null || buyer == null) {
            return false;
        }
        try {
            DefaultDomain owners = region.getOwners();
            // Покупатель не должен оставаться в members после передачи владения.
            region.getMembers().removePlayer(buyer);
            for (UUID u : new ArrayList<>(owners.getUniqueIds())) {
                if (!u.equals(buyer)) {
                    owners.removePlayer(u);
                }
            }
            for (String name : new ArrayList<>(owners.getPlayers())) {
                owners.removePlayer(name);
            }
            owners.addPlayer(buyer);
            RegionManager rm = manager(world);
            if (rm != null) {
                rm.save();
            }
            touch();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Регионы (кубоид/полигон), с которыми пересекается выделение.
     *  Именно они блокируют создание (см. {@link #create}): свои, чужие и
     *  регионы с участием игрока - без разницы. restrictions.banned-regions
     *  здесь НЕ применяется: иначе spawn/jail блокировали бы создание молча,
     *  не попадая в список конфликтов. Не-кубоиды (__global__ и пр.) создание
     *  не блокируют и здесь не возвращаются. */
    public List<ProtectedRegion> intersecting(Selection selection) {
        List<ProtectedRegion> out = new ArrayList<>();
        RegionManager rm = manager(selection.getWorld());
        if (rm == null) {
            return out;
        }
        ProtectedCuboidRegion probe = new ProtectedCuboidRegion(
                "__qqregions_probe__", selection.min(), selection.max());
        for (ProtectedRegion r : rm.getRegions().values()) {
            if (r.getId().equals(probe.getId())) {
                continue;
            }
            if (!(r instanceof ProtectedCuboidRegion) && !(r instanceof ProtectedPolygonalRegion)) {
                continue;
            }
            if (!probe.getIntersectingRegions(List.of(r)).isEmpty()) {
                out.add(r);
            }
        }
        return out;
    }

    /** Проверка применимости флага (для меню): используется FlagContext статически. */
    @SuppressWarnings("unused")
    public static boolean flagContextAvailable() {
        try {
            Class.forName(FlagContext.class.getName());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------- отображение доменов ----------

    private String names(DefaultDomain set) {
        StringBuilder sb = new StringBuilder();
        try {
            for (UUID uuid : set.getUniqueIds()) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                org.bukkit.OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
                String n = op.getName();
                sb.append(n != null ? n : uuid.toString().substring(0, 8));
            }
        } catch (Throwable ignored) {
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    public String owners(ProtectedRegion region) {
        return names(region.getOwners());
    }

    public String members(ProtectedRegion region) {
        return names(region.getMembers());
    }

    /** Список участников для меню: владельцы сначала, потом участники. */
    public List<Participant> participants(ProtectedRegion region) {
        List<Participant> out = new ArrayList<>();
        Set<UUID> seenUuids = new HashSet<>();
        Set<String> seenNames = new HashSet<>();
        if (region != null) {
            addDomain(region.getOwners(), true, out, seenUuids, seenNames);
            addDomain(region.getMembers(), false, out, seenUuids, seenNames);
        }
        return out;
    }

    private void addDomain(DefaultDomain set, boolean owner, List<Participant> out,
                           Set<UUID> seenUuids, Set<String> seenNames) {
        try {
            for (UUID u : set.getUniqueIds()) {
                if (!seenUuids.add(u)) {
                    continue;
                }
                String n = nameOf(u);
                seenNames.add(n.toLowerCase(java.util.Locale.ROOT));
                out.add(new Participant(u, n, owner));
            }
            for (String name : set.getPlayers()) {
                String lc = name.toLowerCase(java.util.Locale.ROOT);
                if (seenNames.contains(lc)) {
                    continue;
                }
                UUID u = null;
                try {
                    u = UUID.fromString(name);
                } catch (IllegalArgumentException ignored) {
                }
                if (u != null) {
                    if (!seenUuids.add(u)) {
                        continue;
                    }
                    out.add(new Participant(u, nameOf(u), owner));
                    seenNames.add(nameOf(u).toLowerCase(java.util.Locale.ROOT));
                } else {
                    out.add(new Participant(null, name, owner));
                    seenNames.add(lc);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private String nameOf(UUID uuid) {
        try {
            org.bukkit.OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
            String n = op.getName();
            return n != null ? n : uuid.toString().substring(0, 8);
        } catch (Throwable t) {
            return uuid == null ? "?" : uuid.toString().substring(0, 8);
        }
    }

    /** Пара «игрок региона» для меню партисипантов. */
    public record Participant(UUID uuid, String name, boolean owner) {
    }

    /** Роль игрока в регионе. */
    public enum RegionRole {
        NONE, MEMBER, OWNER
    }
}
