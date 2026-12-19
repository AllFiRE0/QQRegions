package dev.qqregions.config;

import dev.qqregions.QQRegions;
import dev.qqregions.util.Colors;
import dev.qqregions.util.Yml;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Обёртка над config.yml с типизированными геттерами.
 */
public class Config {

    private final QQRegions plugin;
    private FileConfiguration cfg;

    private String commandName;
    private List<String> aliases = new ArrayList<>();
    private Set<String> disabledWorlds = new HashSet<>();
    private Set<String> bannedRegions = new HashSet<>();
    private Pattern namePattern;
    private boolean forceLowercase;

    private final List<SelectionTemplate> templates = new ArrayList<>();

    private int wheelSlots;
    private double wheelDistance;
    private int wheelShiftSpeed;
    private boolean invertWheel;
    private final Map<String, Material> buttonMaterials = new HashMap<>();
    /** base64-текстура скина кнопки (необязательно). Если задана, кнопка
     *  строится как головка игрока PLAYER_HEAD с этим скином вместо материала. */
    private final Map<String, String> buttonTextures = new HashMap<>();
    /** Слот хотбара (0-8) для каждой кнопки сессии выделения. */
    private final Map<String, Integer> buttonSlots = new HashMap<>();
    private int selectCenterSlot = 4;
    private List<String> blockedCommands = new ArrayList<>();
    private boolean syncWorldEdit = true;
    private int rebindRadius = 1000;
    private WeCompatOptions compat = new WeCompatOptions(null);
    private boolean debug;
    /** Главное меню /region: кнопка «Назад» в слоте 0 (выкл. по умолчанию). */
    private boolean mainMenuBackEnabled = false;
    /** Команда кнопки «Назад» в главном меню (выполняется от имени игрока). */
    private String mainMenuBackCommand = "@back";
    /** Показывать в таймерах (time-format.units) две старшие единицы (2д 5ч / 5ч 7м),
     *  а не только одну (2д / 5ч). Действует на все механики: боссбар рейда и т.п. */
    private boolean timeFmtTwoUnits = true;
    private PointStyle point1;
    private PointStyle point2;
    private String viewMode = "PARTICLES";
    private int viewDistance = 200;
    private int viewDotsPerEdge = 16;
    private int viewMaxBlocks = 500;
    private float viewBlockScale = 0.35f;
    /** interactive.conflict-view.*: красить точки контура выделения, попавшие
     *  в существующий регион (пересечение), красным цветом/материалом. */
    private boolean conflictViewEnabled = true;
    private Color conflictViewColor = Color.fromRGB(0xff0000);
    private Material conflictViewBlock = Material.RED_CONCRETE;
    private boolean commandSelectionView = true;
    private int viewHideAfter = 5;
    private int viewHideDistance = 0;
    /** Авто-скрытие командной подсветки выделения (сек; 0 = держать, пока есть). */
    private int cmdViewHideAfter = 0;
    /** Максимальная дальность луча установки точки (команды /select point и кнопки
     *  Точка 1/2): дальше не берём блок, точка = позиция игрока. 1000 = дефолт. */
    private int pointMaxDistance = 1000;
    /** interactive.damage.cancel-session: урон прерывает сессию выделения -
     *  игрока выкидывает из выбора, инвентарь сессии убирается, выделение
     *  сбрасывается. true = прежнее поведение. */
    private boolean sessionCancelOnDamage = true;
    /** interactive.damage.protect-from-damage: пока игрок в сессии выделения,
     *  мобы не нацеливаются на него и не бьют, урон от других игроков не
     *  проходит. Урон от окружения (падение/лава/голод) НЕ отменяется. */
    private boolean sessionProtectFromDamage = false;
    /** interactive.damage.cancel-causes: точные причины урона (Bukkit
     *  DamageCause), которые прерывают сессию. Пусто = прерывают любые. */
    private Set<EntityDamageEvent.DamageCause> sessionCancelCauses = Set.of();
    /** interactive.damage.block-causes: точные причины урона, которые не
     *  наносятся игроку в сессии. */
    private Set<EntityDamageEvent.DamageCause> sessionBlockCauses = Set.of();
    /** Входящий урон от мобов / от игроков (fallback - protect-from-damage). */
    private boolean sessionBlockMobDamage = false;
    private boolean sessionBlockPlayerDamage = false;
    /** Исходящий урон игрока в сессии по игрокам / мобам. */
    private boolean sessionBlockDealPlayerDamage = false;
    private boolean sessionBlockDealMobDamage = false;
    /** Мобы полностью игнорируют игрока в сессии + радиус сброса цели. */
    private boolean sessionMobsIgnorePlayer = false;
    private int sessionMobsIgnoreRadius = 32;
    /** Телепорт во время сессии: завершать сессию / запрещать жемчуг и хорус. */
    private boolean sessionCancelOnTeleport = false;
    private boolean sessionBlockTeleport = false;

    private ParticleOptions particles;
    private BossBarOptions bossbar;
    private HighlightOptions highlight;
    /** Diorama: показ регионов на карте клиентам с модом Diorama. */
    private DioramaOptions diorama = new DioramaOptions(null);
    private MarketOptions market;
    private RaidOptions raid;
    /** outline: общий контроль пунктира контура (выделение + подсветка регионов). */
    private OutlineOptions outline;
    /** select-status: экшнбар/боссбар статуса выделения для всех способов select. */
    private SelectStatusOptions selectStatus;
    /** guard: защита механик от лага (TPS/пинг), enable:false по умолчанию. */
    private GuardOptions guard;
    private TeleportDelayOptions teleportDelay;

    /** menu-update.ticks: глобальный дефолт автообновления меню (тики; 0 = выкл). */
    private int menuUpdateTicks = 20;
    /** menu-update.debounce-after-click: молча не перерисовывать меню раньше
     *  чем через menu-update.ticks после клика игрока (анти-автокликер).
     *  По умолчанию ВЫКЛ (false): клики перерисовывают меню сразу. */
    private boolean menuDebounce = false;

    /** flags-menu.whitelist: флаги, доступные всем бесплатно (пусто = прежнее поведение). */
    private Set<String> flagsMenuWhitelist = new HashSet<>();
    /** flags-menu.shop-ignore: флаги, скрытые из магазина (только по праву). */
    private Set<String> flagsShopIgnore = new HashSet<>();
    /** flags-names: пользовательские названия флагов (key = id флага, value = название). */
    private final Map<String, String> flagNameReplace = new HashMap<>();
    /** flag-groups: группы-шаблоны прав на флаги (конфиг) - право
     *  qqregions.flags.group.<имя> открывает сразу весь список флагов. */
    private final List<FlagGroup> flagGroups = new ArrayList<>();
    /** regions.max-regions: лимит регионов на игрока (0 = без лимита). */
    private int maxRegions;
    /** region-flags-on-create: автофлаги, ставящиеся при создании региона
     *  (формат строки: <флаг>:<значение>[:<группа>]). */
    private boolean regionFlagsOnCreate = false;
    private final List<String> regionFlagsOnCreateList = new ArrayList<>();

    // monsters-spawning-control: настройка поведения кастомного флага monsters-spawning.
    // allow-reasons: какие SpawnReason всегда разрешать (спавнеры/яйца/команды и т.п.).
    // extra-entity-types: дополнительные EntityType (имена Bukkit), блокируются этим флагом
    // даже если сущность не instanceof Monster (например фантомоподобные/особые кейсы).
    // include-monsters: применять ли флаг к обычным Monster (по умолчанию true).
    private final java.util.Set<String> monstersSpawningDenyReasons = new HashSet<>();
    private final java.util.Set<String> monstersSpawningAllowReasons = new HashSet<>();
    private final java.util.Set<String> monstersSpawningExtraEntityTypes = new HashSet<>();
    private boolean monstersSpawningIncludeMonsters = true;
    /** player-search.texture-refresh-seconds: как часто перепроверять скин
     *  оффлайн-игрока у Mojang (0 = не перепроверять; по умолчанию 300 с). */
    private long playerSearchTextureRefreshMs = 300L * 1000L;
    /** player-search.texture-parallel: сколько запросов скинов одновременно. */
    private int playerSearchTextureParallel = 4;
    /** player-search.texture-request-gap-ms: пауза между стартами запросов, мс. */
    private long playerSearchTextureGapMs = 300L;
    /** player-search.skinsrestorer: использовать локальное хранилище
     *  SkinsRestorer как первый источник скинов голов (если плагин установлен). */
    private boolean playerSearchSkinsRestorer = true;
    /** player-search.name-lookup: для offline-UUID искать премиум-скин ПО НИКУ
     *  (api.mojang.com -> sessionserver). Оффлайн-игрок получает скин своего
     *  премиум-ника. false = по нику к Mojang не ходим. */
    private boolean playerSearchNameLookup = true;

    private boolean placeholdersEnabled = true;
    private String ownersSeparator = ", ";
    private String membersSeparator = ", ";
    private String ownedSeparator = ", ";
    private String memberedSeparator = ", ";
    /** distance.format: формат дистанций (blocks_decimal|blocks|chunks|chunks_blocks). */
    private String distanceFormat = "chunks_blocks";
    /** distance.nearregion-format: формат дистанции до ближайшего региона. */
    private String nearregionDistanceFormat = "chunks_blocks";
    /** distance.debug: отладка distance-плейсхолдеров. */
    private boolean distanceDebug = false;
    /** placeholders.parse-nested: разрешать вложенные плейсхолдеры PAPI
     *  ({...} и %...%) внутри аргументов наших плейсхолдеров, напр.
     *  %qqregions_region_{worldguard_region_name}_flags%. */
    private boolean placeholdersParseNested = true;
    /** placeholders.viewing-permission: право, которое проверяет
     *  %qqregions_region_viewing% (yes/no). */
    private String placeholdersViewingPermission = "qqregions.region.view";
    /** search.cyrillic: искать территории по кириллице. По умолчанию выключено:
     *  region-name.regex обычно разрешает только латиницу, цифры и символы. */
    private boolean searchCyrillic = false;
    /** GPS (config.yml -> gps). */
    private GpsOptions gps = new GpsOptions(null);
    /** region-list.owner-color / member-color / other-color: цвета названий
     *  регионов в меню «Территория» (/region list) для владений, участий и
     *  прочих (не владелец и не участник) соответственно. */
    private String regionListOwnerColor = "&e";
    private String regionListMemberColor = "&a";
    private String regionListOtherColor = "&7";

    public Config(QQRegions plugin) {
        this.plugin = plugin;
        reload();
    }

    /**
     * Дописать в config.yml на диске ключи, которых там нет, из дефолта jar -
     * без перезаписи существующих значений и без сброса файла.
     *
     * <p>Зачем: {@link Yml#upgrade} обновляет файл только когда вырос
     * {@code config-version}, а он может и не вырасти (у секции
     * {@code compat.worldedit} версия файла не менялась). Тогда новые ключи
     * жили бы только в коде: функционально работали бы на дефолтах, но в
     * файле их не было бы и настроить их было бы нельзя. Слияние это чинит.
     *
     * <p>Комментарии и значения существующих ключей сохраняются
     * ({@link Yml#savePreserving}); новые ключи дописываются значениями
     * без комментариев - это осознанный размен.
     */
    private void mergeMissingFromJar() {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.exists()) {
            return;
        }
        try {
            YamlConfiguration defs = Yml.jar(plugin, "config.yml");
            if (defs == null) {
                return;
            }
            int before = cfg.getKeys(true).size();
            Yml.mergeDefaults(cfg, defs);
            int added = cfg.getKeys(true).size() - before;
            if (added > 0) {
                String jarText = null;
                try (java.io.InputStream in = plugin.getResource("config.yml")) {
                    if (in != null) {
                        jarText = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    }
                } catch (Throwable ignored) {
                }
                Yml.savePreserving(file, cfg, jarText);
                plugin.getLogger().info("config.yml: дописано отсутствующих ключей: " + added);
            }
        } catch (Throwable t) {
            // Не критично: плагин обязан стартовать, даже если запись не удалась.
            plugin.getLogger().warning("Не удалось дописать новые ключи в config.yml: " + t);
        }
    }

    public void reload() {
        Yml.upgrade(plugin, "config.yml", new File(plugin.getDataFolder(), "config.yml"));
        plugin.reloadConfig();
        cfg = plugin.getConfig();
        if (cfg.getKeys(false).isEmpty()) {
            // Битый config.yml на диске (YamlConfiguration молча вернул пустой):
            // перезаписываем дефолтом из jar и перечитываем ещё раз, чтобы
            // плагин не стартовал на пустых настройках тихо.
            plugin.getLogger().severe("config.yml не прочитался - восстанавливаем из jar.");
            plugin.saveResource("config.yml", true);
            plugin.reloadConfig();
            cfg = plugin.getConfig();
        }
        mergeMissingFromJar();

        commandName = cfg.getString("command.name", "region");
        aliases = new ArrayList<>(cfg.getStringList("command.aliases"));

        disabledWorlds = new HashSet<>(lower(cfg.getStringList("restrictions.disabled-worlds")));
        bannedRegions = new HashSet<>(lower(cfg.getStringList("restrictions.banned-regions")));

        // WorldGuard ID допускает только латиницу/цифры/_-., (кириллица недопустима).
        // Дефолт совпадает с config.yml: безопасный набор без символов, которые
        // WorldGuard может отклонить (точка в ID недопустима).
        namePattern = Pattern.compile(cfg.getString("region-name.regex", "[A-Za-z0-9_-]{3,32}"));
        forceLowercase = cfg.getBoolean("region-name.force-lowercase", true);

        ConfigurationSection ph = cfg.getConfigurationSection("placeholders");
        placeholdersEnabled = ph == null || ph.getBoolean("enabled", true);
        ownersSeparator = ph == null ? ", " : ph.getString("owners-separator", ", ");
        membersSeparator = ph == null ? ", " : ph.getString("members-separator", ", ");
        ownedSeparator = ph == null ? ", " : ph.getString("owned-separator", ", ");
        memberedSeparator = ph == null ? ", " : ph.getString("membered-separator", ", ");
        placeholdersParseNested = ph == null || ph.getBoolean("parse-nested", true);
        placeholdersViewingPermission = ph == null ? "qqregions.region.view"
                : ph.getString("viewing-permission", "qqregions.region.view");
        ConfigurationSection dist = cfg.getConfigurationSection("distance");
        distanceFormat = dist == null ? cfg.getString("distance-format", "chunks_blocks")
                : dist.getString("format", cfg.getString("distance-format", "chunks_blocks"));
        nearregionDistanceFormat = dist == null ? cfg.getString("nearregion-distance-format", distanceFormat)
                : dist.getString("nearregion-format", cfg.getString("nearregion-distance-format", distanceFormat));
        distanceDebug = dist == null ? cfg.getBoolean("distance-debug", false)
                : dist.getBoolean("debug", cfg.getBoolean("distance-debug", false));
        ConfigurationSection searchSec = cfg.getConfigurationSection("search");
        searchCyrillic = searchSec == null || searchSec.getBoolean("cyrillic", false);
        gps = new GpsOptions(cfg.getConfigurationSection("gps"));

        ConfigurationSection rl = cfg.getConfigurationSection("region-list");
        regionListOwnerColor = rl == null ? "&e" : rl.getString("owner-color", "&e");
        regionListMemberColor = rl == null ? "&a" : rl.getString("member-color", "&a");
        regionListOtherColor = rl == null ? "&7" : rl.getString("other-color", "&7");

        templates.clear();
        ConfigurationSection sec = cfg.getConfigurationSection("selection-templates");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                ConfigurationSection t = sec.getConfigurationSection(key);
                if (t == null) {
                    continue;
                }
                templates.add(SelectionTemplate.fromMap(key, t.getValues(false)));
            }
        }
        templates.sort((a, b) -> Integer.compare(b.getPriority(), a.getPriority()));

        wheelSlots = Math.max(1, cfg.getInt("interactive.wheel-slots", 2));
        wheelDistance = Math.max(0.1, cfg.getDouble("interactive.wheel-distance", 1));
        wheelShiftSpeed = Math.max(1, cfg.getInt("interactive.wheel-shift-speed", 4));
        invertWheel = cfg.getBoolean("interactive.invert-wheel", false);
        blockedCommands = new ArrayList<>(lower(cfg.getStringList("interactive.blocked-commands")));
        syncWorldEdit = cfg.getBoolean("interactive.sync-worldedit", true);
        rebindRadius = Math.max(0, cfg.getInt("interactive.rebind-radius", 1000));
        sessionCancelOnDamage = cfg.getBoolean("interactive.damage.cancel-session", true);
        sessionProtectFromDamage = cfg.getBoolean("interactive.damage.protect-from-damage", false);
        sessionCancelCauses = readDamageCauses("interactive.damage.cancel-causes");
        sessionBlockCauses = readDamageCauses("interactive.damage.block-causes");
        // Отдельные ключи переопределяют мастер-переключатель; если их нет -
        // работает старое поведение protect-from-damage.
        sessionBlockMobDamage = cfg.isSet("interactive.damage.block-mob-damage")
                ? cfg.getBoolean("interactive.damage.block-mob-damage") : sessionProtectFromDamage;
        sessionBlockPlayerDamage = cfg.isSet("interactive.damage.block-player-damage")
                ? cfg.getBoolean("interactive.damage.block-player-damage") : sessionProtectFromDamage;
        sessionBlockDealPlayerDamage = cfg.getBoolean("interactive.damage.block-deal-player-damage", false);
        sessionBlockDealMobDamage = cfg.getBoolean("interactive.damage.block-deal-mob-damage", false);
        sessionMobsIgnorePlayer = cfg.isSet("interactive.damage.mobs-ignore-player")
                ? cfg.getBoolean("interactive.damage.mobs-ignore-player") : sessionProtectFromDamage;
        sessionMobsIgnoreRadius = Math.max(1, Math.min(128,
                cfg.getInt("interactive.damage.mobs-ignore-radius", 32)));
        sessionCancelOnTeleport = cfg.getBoolean("interactive.damage.cancel-on-teleport", false);
        sessionBlockTeleport = cfg.getBoolean("interactive.damage.block-teleport", false);
        compat = new WeCompatOptions(cfg.getConfigurationSection("compat.worldedit"));
        debug = cfg.getBoolean("debug", false);
        timeFmtTwoUnits = !"ONE".equalsIgnoreCase(cfg.getString("time-format.units", "TWO"));

        point1 = new PointStyle(cfg.getConfigurationSection("interactive.select-points.point-1"),
                Material.ORANGE_STAINED_GLASS_PANE, Color.fromRGB(0xff8c00), Material.ORANGE_TERRACOTTA);
        point2 = new PointStyle(cfg.getConfigurationSection("interactive.select-points.point-2"),
                Material.GREEN_STAINED_GLASS_PANE, Color.fromRGB(0x00a651), Material.GREEN_CONCRETE);

        viewMode = cfg.getString("interactive.view-mode", "PARTICLES").toUpperCase(java.util.Locale.ROOT);
        viewDistance = cfg.getInt("interactive.view-distance", 200);
        viewDotsPerEdge = Math.max(2, cfg.getInt("interactive.view-dots-per-edge", 16));
        viewMaxBlocks = cfg.getInt("interactive.view-max-blocks", 500);
        viewBlockScale = (float) cfg.getDouble("interactive.view-block-scale", 0.35);
        conflictViewEnabled = cfg.getBoolean("interactive.conflict-view.enabled", true);
        conflictViewColor = Colors.bukkit(
                cfg.getString("interactive.conflict-view.color", "#FF0000"),
                Color.fromRGB(0xff0000));
        Material conflictMat = Material.matchMaterial(
                cfg.getString("interactive.conflict-view.block", "RED_CONCRETE"));
        conflictViewBlock = conflictMat == null ? Material.RED_CONCRETE : conflictMat;
        commandSelectionView = cfg.getBoolean("interactive.command-selection-view", true);
        viewHideAfter = Math.max(0, cfg.getInt("interactive.view-hide-after", 60));
        viewHideDistance = Math.max(0, cfg.getInt("interactive.view-hide-distance", 0));
        cmdViewHideAfter = Math.max(0, cfg.getInt("interactive.command-selection-hide-after", 60));
        pointMaxDistance = Math.max(10, cfg.getInt("interactive.select-point-max-distance", 1000));

        buttonMaterials.clear();
        buttonTextures.clear();
        buttonSlots.clear();
        ConfigurationSection btns = cfg.getConfigurationSection("interactive.buttons");
        if (btns != null) {
            for (String key : btns.getKeys(false)) {
                String mat = btns.getString(key + ".material");
                if (mat != null) {
                    buttonMaterials.put(key, Material.matchMaterial(mat));
                }
                String texture = btns.getString(key + ".texture");
                if (texture != null && !texture.trim().isEmpty()) {
                    buttonTextures.put(key, texture.trim());
                }
                int slot = btns.getInt(key + ".slot", -1);
                if (slot >= -1 && slot <= 8) {
                    buttonSlots.put(key, slot);
                }
            }
        }
        selectCenterSlot = Math.max(0, Math.min(8, cfg.getInt("interactive.select-center-slot", 4)));
        mainMenuBackEnabled = cfg.getBoolean("interactive.main-menu.back-enabled", false);
        mainMenuBackCommand = cfg.getString("interactive.main-menu.back-command", "@back");

        particles = new ParticleOptions(cfg.getConfigurationSection("particles"));
        bossbar = new BossBarOptions(cfg.getConfigurationSection("bossbar"));
        highlight = new HighlightOptions(cfg.getConfigurationSection("highlight"));
        diorama = new DioramaOptions(cfg.getConfigurationSection("diorama"));
        market = new MarketOptions(cfg.getConfigurationSection("market"));
        raid = new RaidOptions(cfg.getConfigurationSection("raid"));
        outline = new OutlineOptions(cfg.getConfigurationSection("outline"));
        selectStatus = new SelectStatusOptions(cfg.getConfigurationSection("select-status"));
        guard = new GuardOptions(cfg.getConfigurationSection("guard"));
        teleportDelay = new TeleportDelayOptions(cfg.getConfigurationSection("teleport-delay"));
        menuUpdateTicks = Math.max(0, cfg.getInt("menu-update.ticks", 20));
        menuDebounce = cfg.getBoolean("menu-update.debounce-after-click", false);

        flagsMenuWhitelist = new HashSet<>(lower(cfg.getStringList("flags-menu.whitelist")));
        flagsShopIgnore = new HashSet<>(lower(cfg.getStringList("flags-menu.shop-ignore")));
        flagNameReplace.clear();
        ConfigurationSection fn = cfg.getConfigurationSection("flags-names");
        if (fn != null) {
            for (String k : fn.getKeys(false)) {
                String v = fn.getString(k);
                if (v != null) {
                    flagNameReplace.put(k.toLowerCase(java.util.Locale.ROOT), v);
                }
            }
        }
        flagGroups.clear();
        ConfigurationSection fg = cfg.getConfigurationSection("flag-groups");
        if (fg != null) {
            for (String key : fg.getKeys(false)) {
                ConfigurationSection g = fg.getConfigurationSection(key);
                if (g == null) {
                    continue;
                }
                Set<String> flags = new HashSet<>(lower(g.getStringList("flags")));
                boolean all = flags.contains("*") || flags.contains("ALL");
                flagGroups.add(new FlagGroup(key, flags, all));
            }
        }
        maxRegions = Math.max(0, cfg.getInt("regions.max-regions", 0));

        regionFlagsOnCreate = cfg.getBoolean("region-flags-on-create.enabled", false);
        regionFlagsOnCreateList.clear();
        regionFlagsOnCreateList.addAll(cfg.getStringList("region-flags-on-create.flags"));

        // По умолчанию поведение как раньше: блокируем только NATURAL спавн Monster,
        // но всегда пропускаем спавнеры/яйца/команды.
        monstersSpawningIncludeMonsters = cfg.getBoolean("monsters-spawning-control.include-monsters", true);
        monstersSpawningDenyReasons.clear();
        for (String s : cfg.getStringList("monsters-spawning-control.deny-reasons")) {
            if (s != null && !s.trim().isEmpty()) monstersSpawningDenyReasons.add(s.trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (monstersSpawningDenyReasons.isEmpty()) {
            monstersSpawningDenyReasons.add("NATURAL");
        }
        monstersSpawningAllowReasons.clear();
        for (String s : cfg.getStringList("monsters-spawning-control.allow-reasons")) {
            if (s != null && !s.trim().isEmpty()) monstersSpawningAllowReasons.add(s.trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (monstersSpawningAllowReasons.isEmpty()) {
            monstersSpawningAllowReasons.add("SPAWNER");
            monstersSpawningAllowReasons.add("TRIAL_SPAWNER");
            monstersSpawningAllowReasons.add("SPAWN_EGG");
            monstersSpawningAllowReasons.add("DISPENSE_EGG");
            monstersSpawningAllowReasons.add("COMMAND");
        }
        monstersSpawningExtraEntityTypes.clear();
        for (String s : cfg.getStringList("monsters-spawning-control.extra-entity-types")) {
            if (s != null && !s.trim().isEmpty()) monstersSpawningExtraEntityTypes.add(s.trim().toUpperCase(java.util.Locale.ROOT));
        }

        playerSearchTextureRefreshMs =
                Math.max(0L, cfg.getLong("player-search.texture-refresh-seconds", 300L) * 1000L);
        playerSearchTextureParallel =
                Math.max(1, Math.min(10, cfg.getInt("player-search.texture-parallel", 4)));
        playerSearchTextureGapMs =
                Math.max(20L, cfg.getLong("player-search.texture-request-gap-ms", 300L));
        playerSearchSkinsRestorer =
                cfg.getBoolean("player-search.skinsrestorer", true);
        playerSearchNameLookup =
                cfg.getBoolean("player-search.name-lookup", true);
    }

    private static List<String> lower(List<String> in) {
        List<String> out = new ArrayList<>(in.size());
        for (String s : in) {
            out.add(s.toLowerCase(java.util.Locale.ROOT));
        }
        return out;
    }

    public String commandName() {
        return commandName;
    }

    public List<String> aliases() {
        return aliases;
    }

    public boolean isWorldDisabled(String world) {
        return disabledWorlds.contains(world.toLowerCase(java.util.Locale.ROOT));
    }

    public boolean isWorldDisabled(World world) {
        return isWorldDisabled(world.getName());
    }

    public boolean isBannedRegion(String name) {
        return bannedRegions.contains(name.toLowerCase(java.util.Locale.ROOT));
    }

    public boolean placeholdersEnabled() {
        return placeholdersEnabled;
    }

    public String ownersSeparator() {
        return ownersSeparator;
    }

    public String membersSeparator() {
        return membersSeparator;
    }

    public String ownedSeparator() {
        return ownedSeparator;
    }

    public String memberedSeparator() {
        return memberedSeparator;
    }

    public String distanceFormat() {
        return distanceFormat;
    }

    public String nearregionDistanceFormat() {
        return nearregionDistanceFormat;
    }

    public boolean distanceDebug() {
        return distanceDebug;
    }

    /** Разрешено ли раскрывать вложенные плейсхолдеры PAPI в аргументах. */
    public boolean placeholdersParseNested() {
        return placeholdersParseNested;
    }

    /** Право для %qqregions_region_viewing%. */
    public String placeholdersViewingPermission() {
        return placeholdersViewingPermission;
    }

    /** Искать территории по кириллице (по умолчанию выключено). */
    public boolean searchCyrillic() {
        return searchCyrillic;
    }

    /** Параметры GPS (gps.*). */
    public GpsOptions gps() {
        return gps;
    }

    public String regionListOwnerColor() {
        return regionListOwnerColor;
    }

    public String regionListMemberColor() {
        return regionListMemberColor;
    }

    public String regionListOtherColor() {
        return regionListOtherColor;
    }

    public boolean sessionCancelOnDamage() {
        return sessionCancelOnDamage;
    }

    public boolean sessionProtectFromDamage() {
        return sessionProtectFromDamage;
    }

    /** Прерывает ли урон с данной причиной интерактивную сессию. */
    public boolean sessionDamageCancels(EntityDamageEvent.DamageCause cause) {
        return sessionCancelOnDamage
                && (sessionCancelCauses.isEmpty() || cause == null
                || sessionCancelCauses.contains(cause));
    }

    /** Нужно ли полностью отменить урон с данной причиной в сессии. */
    public boolean sessionBlocksDamage(EntityDamageEvent.DamageCause cause) {
        return cause != null && sessionBlockCauses.contains(cause);
    }

    public boolean sessionBlockMobDamage() {
        return sessionBlockMobDamage;
    }

    public boolean sessionBlockPlayerDamage() {
        return sessionBlockPlayerDamage;
    }

    public boolean sessionBlockDealPlayerDamage() {
        return sessionBlockDealPlayerDamage;
    }

    public boolean sessionBlockDealMobDamage() {
        return sessionBlockDealMobDamage;
    }

    public boolean sessionMobsIgnorePlayer() {
        return sessionMobsIgnorePlayer;
    }

    public int sessionMobsIgnoreRadius() {
        return sessionMobsIgnoreRadius;
    }

    public boolean sessionCancelOnTeleport() {
        return sessionCancelOnTeleport;
    }

    public boolean sessionBlockTeleport() {
        return sessionBlockTeleport;
    }

    /** Прочитать список Bukkit DamageCause из конфига (неизвестные - warning). */
    private Set<EntityDamageEvent.DamageCause> readDamageCauses(String path) {
        List<String> raw = cfg.getStringList(path);
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Set<EntityDamageEvent.DamageCause> out =
                java.util.EnumSet.noneOf(EntityDamageEvent.DamageCause.class);
        for (String s : raw) {
            if (s == null || s.isBlank()) {
                continue;
            }
            try {
                out.add(EntityDamageEvent.DamageCause.valueOf(
                        s.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("config.yml: " + path
                        + " - неизвестная причина урона \"" + s.trim()
                        + "\" (нужно имя Bukkit DamageCause, например FALL, LAVA, ENTITY_ATTACK)");
            }
        }
        return out;
    }

    public Set<String> bannedRegions() {
        return bannedRegions;
    }

    public Pattern namePattern() {
        return namePattern;
    }

    public boolean forceLowercase() {
        return forceLowercase;
    }

    public String normalizeName(String name) {
        return forceLowercase ? name.toLowerCase(java.util.Locale.ROOT) : name;
    }

    /** Шаблон прав с наибольшим приоритетом, которому игрок удовлетворяет. */
    public SelectionTemplate templateFor(OfflinePlayer player) {
        for (SelectionTemplate t : templates) {
            if (t.matches(player)) {
                return t;
            }
        }
        return templates.isEmpty() ? new SelectionTemplate("default", 1, 10000, 100, 16, "", "") : templates.get(templates.size() - 1);
    }

    public int wheelSlots() {
        return wheelSlots;
    }

    public double wheelDistance() {
        return wheelDistance;
    }

    public int wheelShiftSpeed() {
        return wheelShiftSpeed;
    }

    public boolean invertWheel() {
        return invertWheel;
    }

    public List<String> blockedCommands() {
        return blockedCommands;
    }

    public boolean syncWorldEdit() {
        return syncWorldEdit;
    }

    /** Радиус (блоки), в котором прежние точки выделения перепривязываются к
     *  игроку при смене режима/команде; дальше - выделение сбрасывается. 0 = выкл. */
    public int rebindRadius() {
        return rebindRadius;
    }

    /** Настройки совместимости с внешними инструментами WE/WG (compat.worldedit). */
    public WeCompatOptions compat() {
        return compat;
    }

    public boolean mainMenuBackEnabled() {
        return mainMenuBackEnabled;
    }

    public String mainMenuBackCommand() {
        return mainMenuBackCommand;
    }

    /** Формат таймеров для всех механик (time-format.units): true = две старшие единицы. */
    public boolean timeFmtTwoUnits() {
        return timeFmtTwoUnits;
    }

    public boolean debug() {
        return debug;
    }

    public PointStyle pointStyle(int point) {
        return point == 1 ? point1 : point2;
    }

    public String viewMode() {
        return viewMode;
    }

    public boolean blockView() {
        return "BLOCKS".equals(viewMode);
    }

    public int viewDistance() {
        return viewDistance;
    }

    /** Интервал автообновления открытых меню (тики; 0 = выключено). */
    public int menuUpdateTicks() {
        return menuUpdateTicks;
    }

    /** Молча откладывать перерисовку меню после клика (анти-автокликер). */
    public boolean menuDebounce() {
        return menuDebounce;
    }

    public int viewMaxBlocks() {
        return viewMaxBlocks;
    }

    public int viewDotsPerEdge() {
        return viewDotsPerEdge;
    }

    public float viewBlockScale() {
        return viewBlockScale;
    }

    /** Красить ли точки выделения, попавшие в существующий регион, в цвет конфликта. */
    public boolean conflictViewEnabled() {
        return conflictViewEnabled;
    }

    /** Цвет (свечение) конфликтных точек выделения. */
    public Color conflictViewColor() {
        return conflictViewColor;
    }

    /** Материал конфликтных точек выделения (BLOCKS). */
    public Material conflictViewBlock() {
        return conflictViewBlock;
    }

    public boolean commandSelectionView() {
        return commandSelectionView;
    }

    /** Секунд без изменений, после которых подсветка скрывается (0 = держать всегда). */
    public int viewHideAfter() {
        return viewHideAfter;
    }

    /** Дистанция в блоках, дальше которой подсветка скрывается (0 = не использовать). */
    public int viewHideDistance() {
        return viewHideDistance;
    }

    /** Авто-скрытие подсветки командного выделения в секундах (0 = держать всегда).
     *  Не влияет на интерактивный select (у него свой view-hide-after). */
    public int cmdViewHideAfter() {
        return cmdViewHideAfter;
    }

    /** Максимальная дальность луча установки точки (команды/кнопки Точка 1/2). */
    public int pointMaxDistance() {
        return pointMaxDistance;
    }

    /** Настройки рынка / аренды (Vault + sell/rent/buy). */
    public MarketOptions market() {
        return market;
    }

    /** viewHideAfter в «вызовах» тика плагина (тик раз в 5 серверных тиков). */
    public int viewHideAfterCalls() {
        return viewHideAfter <= 0 ? 0 : viewHideAfter * 4;
    }

    public Material buttonMaterial(String id) {
        Material m = buttonMaterials.get(id);
        return m == null ? Material.BARRIER : m;
    }

    /** base64-текстура скина кнопки (null, если не задана - обычный материал). */
    public String buttonTexture(String id) {
        return buttonTextures.get(id);
    }

    /** Слот хотбара (0-8) кнопки сессии; -1 = кнопка скрыта.
     *  Дефолтная раскладка, если слот не задан. */
    public int buttonSlot(String id) {
        Integer s = buttonSlots.get(id);
        if (s != null) {
            return s;
        }
        switch (id) {
            case "create":
                return 0;
            case "point1":
                return 1;
            case "point":
                return 1;
            case "axe":
                return 2;
            case "point2":
                return 2;
            case "select":
                return 3;
            case "reset":
                return 5;
            case "cancel":
                return 8;
            default:
                return 0;
        }
    }

    /** Слот (0-8), который удерживается по центру в select-режиме (SCM). */
    public int selectCenterSlot() {
        return selectCenterSlot;
    }

    public ParticleOptions particles() {
        return particles;
    }

    public BossBarOptions bossbar() {
        return bossbar;
    }

    /** Настройки подсветки регионов (команды /region visible и флаг territory-visible). */
    public HighlightOptions highlight() {
        return highlight;
    }

    /** Diorama: показ регионов с флагом territory-visible на карте клиента. */
    public DioramaOptions diorama() {
        return diorama;
    }

    /** Общий контроль пунктира контура: выделение и подсветка регионов (outline). */
    public OutlineOptions outline() {
        return outline;
    }

    /** Настройки рейда клана «Воришка» (кнопка в меню info, шаблон other). */
    public RaidOptions raid() {
        return raid;
    }

    /** Экшнбар/боссбар статуса выделения для всех способов select. */
    public SelectStatusOptions selectStatus() {
        return selectStatus;
    }

    /** Защита механик меню от лага/высокого пинга. */
    public TeleportDelayOptions teleportDelay() {
        return teleportDelay;
    }

    public GuardOptions guard() {
        return guard;
    }

    /** Флаги, видимые всем без права (пустой список = как раньше, по правам). */
    public Set<String> flagsMenuWhitelist() {
        return flagsMenuWhitelist;
    }

    /** Флаги, скрытые из магазина и видимые только по праву <prefix><флаг>. */
    public Set<String> flagsShopIgnore() {
        return flagsShopIgnore;
    }

    /** Название флага из config.yml flags-names или исходный id, если замены нет. */
    public String flagName(String id) {
        if (id == null) {
            return "";
        }
        String mapped = flagNameReplace.get(id.toLowerCase(java.util.Locale.ROOT));
        return mapped == null ? id : mapped;
    }

    /** Лимит регионов на игрока (0 = без лимита). */
    public int maxRegions() {
        return maxRegions;
    }

    /** Включена ли автоустановка флагов при создании региона. */
    public boolean regionFlagsOnCreate() {
        return regionFlagsOnCreate;
    }

    /** Список «флаг:значение[:группа]», ставящихся автоматически при создании региона. */
    public List<String> regionFlagsOnCreateList() {
        return regionFlagsOnCreateList;
    }

    /** monsters-spawning-control: применять ли monsters-spawning к обычным Monster. */
    public boolean monstersSpawningIncludeMonsters() {
        return monstersSpawningIncludeMonsters;
    }

    public java.util.Set<String> monstersSpawningDenyReasons() {
        return monstersSpawningDenyReasons;
    }

    /** monsters-spawning-control: причины спавна, которые всегда разрешены (спавнеры/яйца/команды). */
    public java.util.Set<String> monstersSpawningAllowReasons() {
        return monstersSpawningAllowReasons;
    }

    /** monsters-spawning-control: доп. EntityType (Bukkit name), блокируемые этим флагом. */
    public java.util.Set<String> monstersSpawningExtraEntityTypes() {
        return monstersSpawningExtraEntityTypes;
    }

    /** Как часто перепроверять скин оффлайн-игрока у Mojang, мс (0 = не
     *  перепроверять). Обновление ЛОРА кнопок от этого не зависит. */
    public long playerSearchTextureRefreshMs() {
        return playerSearchTextureRefreshMs;
    }

    /** Сколько запросов скинов к Mojang может идти одновременно. */
    public int playerSearchTextureParallel() {
        return playerSearchTextureParallel;
    }

    /** Пауза между стартами запросов скинов, мс. */
    public long playerSearchTextureGapMs() {
        return playerSearchTextureGapMs;
    }

    /** Брать ли скины голов из локального хранилища SkinsRestorer (если он
     *  установлен) - без сетевых запросов к Mojang. */
    public boolean playerSearchSkinsRestorer() {
        return playerSearchSkinsRestorer;
    }

    /** Искать ли премиум-скин offline-игрока ПО НИКУ (api.mojang.com). */
    public boolean playerSearchNameLookup() {
        return playerSearchNameLookup;
    }

    /** Есть ли у игрока группа-шаблон прав (config.yml flag-groups), открывающая
     *  флаг. Право группы: qqregions.flags.group.<имя>. Несколько групп
     *  суммируются; флаг "<имя>": ["*"] открывает ВСЕ флаги. Отдельные права
     *  qqregions.flags.use.<флаг>/qqregions.flags.<флаг> здесь НЕ проверяются -
     *  их смотрит Menu.canSeeFlag, а итоговый доступ - Menu.canUseFlag. */
    public boolean flagGroupAllows(Player player, String flagId) {
        if (player == null || flagId == null) {
            return false;
        }
        String key = flagId.toLowerCase(java.util.Locale.ROOT);
        for (FlagGroup g : flagGroups) {
            if (player.hasPermission(g.permission) && (g.all || g.flags.contains(key))) {
                return true;
            }
        }
        return false;
    }

    // ---------------- вложенные опции ----------------

    /**
     * Совместимость с внешними инструментами WorldEdit/WorldGuard
     * (config.yml → compat.worldedit). Три независимых механизма:
     *
     * 1) BLOCK - обезвреживание инструментов WE (топарь //wand и пр.) для
     *    игроков без bypassPermission: инструмент ОТВЯЗЫВАЕТСЯ от предмета
     *    (LocalSession.setTool(itemType, null)), поэтому предмет остаётся
     *    обычным ванильным, а WorldEdit перестаёт видеть в нём инструмент.
     *    Событие клика при этом НЕ отменяется - добыча/установка блоков
     *    работает как обычно. Если отвязать не удалось (например, у сервера
     *    задан WE default-tool) - клик отменяется как запасной вариант.
     *    Для предметов из blocked-materials (инструменты других плагинов,
     *    например «кожа» для просмотра региона) клик отменяется напрямую.
     *
     * 2) COMMAND_OVERRIDES - перехват команд WG/WE. Если игрок без bypass,
     *    команда из списка отменяется и вместо неё выполняется наше действие
     *    (@select - открыть меню выделения, @point1/@point2 - поставить точку).
     *    С bypass команда уходит в WorldGuard/WorldEdit как обычно.
     *
     * 3) IMPORT - импорт выделения из WorldEdit/FAWE (топарь //wand) в наше
     *    Selection, чтобы /rg create работал с чужим выделением.
     */
    public static class WeCompatOptions {

        /** Право, с которым внешние инструменты остаются рабочими. */
        public final String bypassPermission;
        /** Материалы, клик по которым отменяется (инструменты сторонних плагинов). */
        public final Set<Material> blockedMaterials;
        /** true - обезвреживать инструменты WorldEdit (отвязка от предмета). */
        public final boolean block;
        /** true - перехватывать команды из commandOverrides. */
        public final boolean overrideCommands;
        /** Перехватываемые команды в нижнем регистре, без ведущего «/». */
        public final List<String> commandOverrides;
        /** Встроенный список команд WE/FAWE, которые перехватываются, даже
         *  если их нет в command-overrides (expand/chunk/pos1/...). */
        public static final List<String> BUILT_IN_OVERRIDES = List.of(
                "expand", "contract", "outset", "inset", "shift", "chunk",
                "pos1", "pos2", "hpos1", "hpos2", "sel", "deselect", "gsel",
                "set", "replace", "walls", "outline", "smooth", "move", "stack",
                "regen", "undo", "redo", "copy", "cut", "paste", "rotate", "flip");
        /** true - перехватывать встроенный список (BUILT_IN_OVERRIDES).
         *  false - перехватывать ТОЛЬКО то, что перечислено в command-overrides. */
        public final boolean builtInOverrides;
        /** true - читать выделение WorldEdit/FAWE и отдавать его как наше. */
        public final boolean importSelection;
        /** Право на импорт выделения WE (пусто = bypassPermission). */
        public final String importPermission;
        /** Период живой синхронизации выделения из WE, в тиках (0 = выключить). */
        public final int importIntervalTicks;
        /** true - писать игроку, что команда //wand заменена на нашу (громко, шумно). */
        public final boolean notifyCommandOverridden;
        /** true - писать игроку, что WE-инструмент отвязан (громко, шумно). */
        public final boolean notifyToolUnbound;
        /** true - писать игроку, что WE-инструмент пришлось отменить (важно: отладка). */
        public final boolean notifyToolBlocked;
        /** true - писать игроку об отмене клика по blocked-materials (важно: отладка). */
        public final boolean notifyMaterialBlocked;

        WeCompatOptions(ConfigurationSection s) {
            if (s == null) {
                bypassPermission = "qqregions.bypass.external-tools";
                // По умолчанию пусто: источник «кожи» неизвестен, а отмена
                // клика по материалу вслепую ломает другие плагины (магазины,
                // предметы-инструменты). Добавляйте материал осознанно.
                blockedMaterials = new LinkedHashSet<>();
                block = true;
                overrideCommands = true;
                builtInOverrides = true;
                commandOverrides = new ArrayList<>();
                // Нормализованная форма (как после разбора config.yml): в
                // Bukkit params команда «//wand» приходит как «/wand».
                commandOverrides.add("/wand");
                commandOverrides.add("wand");
                importSelection = true;
                importPermission = "";
                importIntervalTicks = 20;
                // Шумные «информационные» сообщения выключены по умолчанию,
                // предупреждения об отмене - включены.
                notifyCommandOverridden = false;
                notifyToolUnbound = false;
                notifyToolBlocked = true;
                notifyMaterialBlocked = true;
                return;
            }
            bypassPermission = s.getString("bypass-permission", "qqregions.bypass.external-tools");
            blockedMaterials = new LinkedHashSet<>();
            for (String raw : s.getStringList("blocked-materials")) {
                Material m = Material.matchMaterial(raw == null ? "" : raw.trim().toUpperCase(java.util.Locale.ROOT));
                if (m != null && m != Material.AIR) {
                    blockedMaterials.add(m);
                }
            }
            block = s.getBoolean("block-worldedit-tools", true);
            overrideCommands = s.getBoolean("override-commands", true);
            builtInOverrides = s.getBoolean("built-in-overrides", true);
            commandOverrides = new ArrayList<>();
            for (String raw : lower(s.getStringList("command-overrides"))) {
                String c = raw == null ? "" : raw.trim();
                if (c.startsWith("/")) {
                    c = c.substring(1);
                }
                if (!c.isEmpty()) {
                    commandOverrides.add(c);
                }
            }
            importSelection = s.getBoolean("import-selection", true);
            String ip = s.getString("import-permission", "");
            importPermission = ip == null || ip.trim().isEmpty() ? bypassPermission : ip.trim();
            importIntervalTicks = Math.max(0, s.getInt("import-interval-ticks", 20));
            notifyCommandOverridden = s.getBoolean("notify-command-overridden", false);
            notifyToolUnbound = s.getBoolean("notify-tool-unbound", false);
            notifyToolBlocked = s.getBoolean("notify-tool-blocked", true);
            notifyMaterialBlocked = s.getBoolean("notify-material-blocked", true);
        }

        /** Есть ли право пользоваться внешними инструментами (с учётом админа). */
        public boolean canUseExternalTools(org.bukkit.entity.Player p, boolean admin) {
            if (bypassPermission == null || bypassPermission.isEmpty()) {
                return true;
            }
            return admin || p.hasPermission(bypassPermission);
        }

        /** Команда из списка перехвата? cmd - без «/», в любом регистре. */
        public boolean isOverridden(String cmd) {
            if (!overrideCommands || cmd == null) {
                return false;
            }
            String c = cmd.toLowerCase(java.util.Locale.ROOT);
            return commandOverrides.contains(c);
        }

        /**
         * Команда из встроенного списка WE (expand/chunk/pos1/...)?
         * Работает, только если включён built-in-overrides.
         *
         */
        public boolean isBuiltInOverridden(String base) {
            if (!overrideCommands || !builtInOverrides || base == null) {
                return false;
            }
            return BUILT_IN_OVERRIDES.contains(base.trim().toLowerCase(java.util.Locale.ROOT));
        }

        /** Материал из списка блокировки клика? */
        public boolean isBlockedMaterial(Material m) {
            return m != null && blockedMaterials.contains(m);
        }
    }

    /** Группа-шаблон прав на флаги (config.yml flag-groups). Право
     *  qqregions.flags.group.<имя> открывает сразу весь список флагов -
     *  выдача «пачкой» вместо права на каждый флаг по отдельности. */
    public static class FlagGroup {
        /** Полное право группы (qqregions.flags.group.<имя>, id в нижнем регистре). */
        public final String permission;
        /** Ид флагов группы (нижний регистр). */
        public final Set<String> flags;
        /** true - "[*]" в списке: открывает все флаги (для не-админов). */
        public final boolean all;

        FlagGroup(String key, Set<String> flags, boolean all) {
            this.permission = "qqregions.flags.group."
                    + (key == null ? "" : key.toLowerCase(java.util.Locale.ROOT));
            this.flags = flags;
            this.all = all;
        }
    }

    /** Стиль точки выделения: панель хотбара, цвет частиц/свечения, блок-дисплей. */
    public static class PointStyle {
        public final Material pane;
        public final Color highlight;
        public final Material block;

        PointStyle(ConfigurationSection s, Material defaultPane, Color defaultColor, Material defaultBlock) {
            if (s == null) {
                pane = defaultPane;
                highlight = defaultColor;
                block = defaultBlock;
                return;
            }
            String mat = s.getString("pane");
            pane = materialOr(mat, defaultPane);
            highlight = Colors.bukkit(s.getString("highlight"), defaultColor);
            block = materialOr(s.getString("block"), defaultBlock);
        }

        private static Material materialOr(String name, Material def) {
            if (name == null) {
                return def;
            }
            Material m = Material.matchMaterial(name);
            return m == null ? def : m;
        }
    }

    public static class ParticleOptions {
        public final boolean enabled;
        public final int updateTicks;
        public final String particleName;
        public final Color dustColor;
        public final float dustSize;
        public final int amount;
        public final double speed;
        public final int density;
        public final int maxPoints;

        ParticleOptions(ConfigurationSection s) {
            enabled = s == null ? true : s.getBoolean("enabled", true);
            updateTicks = Math.max(1, s == null ? 10 : s.getInt("update-ticks", 10));
            particleName = s == null ? "DUST" : s.getString("particle", "DUST");
            dustColor = Colors.bukkit(s == null ? "#00ff00" : s.getString("dust-color", "#00ff00"), Color.fromRGB(0x00FF00));
            dustSize = (float) (s == null ? 0.6 : s.getDouble("dust-size", 0.6));
            amount = s == null ? 1 : s.getInt("amount", 1);
            speed = s == null ? 0 : s.getDouble("speed", 0);
            density = s == null ? 2 : s.getInt("point-density", 2);
            maxPoints = s == null ? 4000 : s.getInt("max-points", 4000);
        }
    }

/**
     * Общий контроль пунктира объёмного контура (выделение игрока и подсветка
     * регионов типов PARTICLES/BLOCKS). Заменяет разнокалиберные плотности:
     * каждая линия (рёбра + кольца) рисуется точками с шагом НЕ БОЛЬШЕ max-gap
     * блоков, поэтому у высоких областей (например, сгенерированный чанком
     * куб на всю высоту мира) нет «дыр» из сотен блоков. По высоте к рёбрам
     * добавляются горизонтальные «кольца» (прямоугольники по периметру) на
     * каждом ring-step-м уровне - широкие регионы видно даже из середины.
     * max-points - жёсткий потолок точек; при превышении контур прореживается
     * равномерно (рёбра/кольца не пропадают, но шаг может стать больше max-gap).
     */
    public static class OutlineOptions {
        /** Максимальный зазор между соседними точками линии (блоки). */
        public final int maxGap;
        /** Потолок суммарного числа точек контура (для частиц и блок-дисплеев). */
        public final int maxPoints;
        /** Рисовать ли горизонтальные «кольца» по высоте (труба из квадратов). */
        public final boolean ringsEnabled;
        /** Шаг колец по Y в блоках (<= 0 - только верх и низ, без колец). */
        public final int ringStep;
        /** Шаг сетки-«квадратов» на верхней/нижней ПЛОСКОСТЯХ региона (<=1 - сетки нет). */
        public final int gridStep;

        OutlineOptions(ConfigurationSection s) {
            maxGap = Math.max(1, s == null ? 5 : s.getInt("max-gap", 5));
            maxPoints = Math.max(48, s == null ? 3000 : s.getInt("max-points", 3000));
            ConfigurationSection r = s == null ? null : s.getConfigurationSection("rings");
            ringsEnabled = r == null || r.getBoolean("enabled", true);
            ringStep = Math.max(0, r == null ? 8 : r.getInt("step", 8));
            ConfigurationSection g = s == null ? null : s.getConfigurationSection("grid");
            boolean gridEnabled = g == null || g.getBoolean("enabled", true);
            int gs = g == null ? 25 : g.getInt("step", 25);
            gridStep = gridEnabled ? Math.max(0, gs) : 0;
        }
    }

    /**
     * Diorama: показ регионов на карте клиентам с модом Diorama.
     * Клиент сам регистрирует канал diorama:share; QQRegions отправляет
     * только регионы с флагом territory-visible = allow и только тем
     * игрокам, кому этот флаг разрешён (с учётом region group).
     */
    public static class DioramaOptions {
        public final boolean enabled;
        public final int refreshSeconds;
        public final int maxRegions;
        public final boolean showLabels;
        public final String labelFormat;
        /** Подстановки для пустых списков владельцев/участников и разделитель имён. */
        public final String labelEmpty;
        public final String labelSeparator;
        /** Сколько имён показывать в %owners_short%/%members_short%, остальные - «+N». */
        public final int labelShortNames;
        public final String pvpOn;
        public final String pvpOff;
        public final String pvpInherit;
        /** "terrain" - как раньше, по блокам рельефа; "markers" - ровный пунктир по границе. */
        public final String highlightShape;
        /** Шаг точек пунктира по границе региона, в блоках. */
        public final int markerSpacing;
        /** Высота точек: Integer.MIN_VALUE - автоматически (высота игрока). */
        public final int markerY;
        /** Иконка waypoint для точек; пусто - цветная точка. */
        public final String markerIcon;
        /** RGB точки; -1 - цвет роли (владелец/участник/чужой). */
        public final int markerColor;
        /** Максимум маркеров на игрока (протокол Diorama: 256). */
        public final int markerMax;
        /** Оставлять ли заливку региона при шаблоне markers. */
        public final boolean markerKeepFill;
        /** Маркер точки GPS на карте. */
        public final boolean gpsMarkerEnabled;
        public final String gpsMarkerIcon;
        public final int gpsMarkerColor;
        public final String gpsMarkerText;
        /** Пусто - все миры; иначе только перечисленные (имя папки мира). */
        public final Set<String> worlds;
        /** Включён ли фильтр имён регионов для оверлеев на карте. */
        public final boolean regionFilterEnabled;
        /** "whitelist" - показывать только перечисленные; "blacklist" - скрывать их. */
        public final String regionFilterType;
        /** Имена регионов фильтра (в нижнем регистре). */
        public final Set<String> regionFilter;
        /** Включён ли фильтр NPC/«фейковых игроков» на карте и радаре Diorama. */
        public final boolean npcFilterEnabled;
        /** "whitelist" - показывать только перечисленных; "blacklist" - скрывать их. */
        public final String npcFilterType;
        /** Имена NPC для фильтра (в нижнем регистре, без цветовых кодов). */
        public final Set<String> npcFilterNames;
        public final DioramaStyle owner;
        public final DioramaStyle member;
        public final DioramaStyle foreign;

        /** Регионы, которые по умолчанию НЕ подсвечиваются на карте. */
        private static final List<String> DEFAULT_REGION_FILTER = List.of(
                "global", "spawn", "jail", "pvp", "__global__", "pvparena",
                "arena", "pvp_arena", "new_spawn", "new-spawn", "spawn-pvp",
                "spawn_pvp", "tntrun", "mine");

        DioramaOptions(ConfigurationSection s) {
            enabled = s == null || s.getBoolean("enabled", true);
            refreshSeconds = Math.max(1, Math.min(3600,
                    s == null ? 3 : s.getInt("refresh-seconds", 3)));
            maxRegions = Math.max(1, Math.min(256,
                    s == null ? 256 : s.getInt("max-regions", 256)));
            showLabels = s == null || s.getBoolean("show-labels", true);
            String fmt = s == null ? "%region%" : s.getString("label-format", "%region%");
            labelFormat = fmt == null || fmt.isEmpty() ? "%region%" : fmt;
            ConfigurationSection lv = s == null ? null : s.getConfigurationSection("label-values");
            labelEmpty = lv == null ? "-" : lv.getString("empty", "-");
            labelSeparator = lv == null ? ", " : lv.getString("separator", ", ");
            labelShortNames = Math.max(1, Math.min(20,
                    lv == null ? 2 : lv.getInt("short-names", 2)));
            pvpOn = lv == null ? "вкл" : lv.getString("pvp-on", "вкл");
            pvpOff = lv == null ? "выкл" : lv.getString("pvp-off", "выкл");
            pvpInherit = lv == null ? "наслед." : lv.getString("pvp-inherit", "наслед.");

            ConfigurationSection hi = s == null ? null : s.getConfigurationSection("highlight");
            String shape = hi == null ? "terrain" : hi.getString("shape", "terrain");
            highlightShape = "markers".equalsIgnoreCase(shape) ? "markers" : "terrain";
            markerSpacing = Math.max(1, Math.min(256,
                    hi == null ? 8 : hi.getInt("spacing", 8)));
            markerY = parseMarkerY(hi == null ? null : hi.getString("y", "auto"));
            String mi = hi == null ? "" : hi.getString("icon", "");
            markerIcon = mi == null ? "" : mi.trim();
            markerColor = hi == null ? -1 : Colors.parse(hi.getString("color", "auto"));
            markerMax = Math.max(1, Math.min(256,
                    hi == null ? 200 : hi.getInt("max", 200)));
            markerKeepFill = hi == null || hi.getBoolean("keep-fill", true);

            ConfigurationSection gm = s == null ? null : s.getConfigurationSection("gps-marker");
            gpsMarkerEnabled = gm == null || gm.getBoolean("enabled", true);
            String gmi = gm == null ? "diorama:treasure" : gm.getString("icon", "diorama:treasure");
            gpsMarkerIcon = gmi == null ? "" : gmi.trim();
            int gmc = gm == null ? -1 : Colors.parse(gm.getString("color", "#FF5555"));
            gpsMarkerColor = gmc < 0 ? 0xFF5555 : gmc;
            String gmt = gm == null ? "GPS {distance}м" : gm.getString("text", "GPS {distance}м");
            gpsMarkerText = gmt == null ? "" : gmt;

            worlds = new HashSet<>(lower(s == null ? List.of() : s.getStringList("worlds")));
            ConfigurationSection rf = s == null ? null : s.getConfigurationSection("region-filter");
            regionFilterEnabled = rf == null || rf.getBoolean("enabled", true);
            String rfType = rf == null ? "blacklist" : rf.getString("type", "blacklist");
            regionFilterType = "whitelist".equalsIgnoreCase(rfType) ? "whitelist" : "blacklist";
            List<String> rfList = (rf == null || !rf.contains("regions"))
                    ? DEFAULT_REGION_FILTER
                    : rf.getStringList("regions");
            regionFilter = new HashSet<>(lower(rfList));
            ConfigurationSection nf = s == null ? null : s.getConfigurationSection("npc-filter");
            npcFilterEnabled = nf == null || nf.getBoolean("enabled", true);
            String nfType = nf == null ? "whitelist" : nf.getString("type", "whitelist");
            npcFilterType = "blacklist".equalsIgnoreCase(nfType) ? "blacklist" : "whitelist";
            npcFilterNames = new HashSet<>(normalizeNames(
                    nf == null ? List.of() : nf.getStringList("names")));
            ConfigurationSection c = s == null ? null : s.getConfigurationSection("colors");
            owner = new DioramaStyle(c == null ? null : c.getConfigurationSection("owner"),
                    0x80FF85, 0.20, 0.85, 30);
            member = new DioramaStyle(c == null ? null : c.getConfigurationSection("member"),
                    0xCCB666, 0.20, 0.85, 20);
            foreign = new DioramaStyle(c == null ? null : c.getConfigurationSection("foreign"),
                    0x808080, 0.15, 0.70, 10);
        }

        private static int parseMarkerY(String raw) {
            if (raw == null || raw.isEmpty() || "auto".equalsIgnoreCase(raw.trim())) {
                return Integer.MIN_VALUE;
            }
            try {
                return Integer.parseInt(raw.trim());
            } catch (NumberFormatException e) {
                return Integer.MIN_VALUE;
            }
        }

        public boolean worldAllowed(String name) {
            return worlds.isEmpty() || worlds.contains(name.toLowerCase(Locale.ROOT));
        }

        /**
         * Разрешён ли регион к показу по фильтру {@code diorama.region-filter}.
         * Сравнение ID без учёта регистра. При выключенном фильтре - всё можно.
         */
        public boolean regionAllowed(String regionId) {
            if (!regionFilterEnabled || regionId == null) {
                return true;
            }
            boolean listed = regionFilter.contains(regionId.toLowerCase(Locale.ROOT));
            return "whitelist".equals(regionFilterType) ? listed : !listed;
        }

        /**
         * Разрешён ли NPC/«фейковый игрок» к показу на карте и радаре.
         * Имена сравниваются без учёта регистра и цветовых кодов.
         * При выключенном фильтре - всё можно.
         */
        public boolean npcAllowed(String name) {
            if (!npcFilterEnabled) {
                return true;
            }
            String n = normalizeName(name);
            boolean listed = !n.isEmpty() && npcFilterNames.contains(n);
            return "whitelist".equals(npcFilterType) ? listed : !listed;
        }

        /** Проверяет несколько вариантов имени NPC (ник, кастомное имя, display name). */
        public boolean npcAllowed(String... names) {
            if (!npcFilterEnabled) {
                return true;
            }
            boolean listed = false;
            if (names != null) {
                for (String name : names) {
                    String n = normalizeName(name);
                    if (!n.isEmpty() && npcFilterNames.contains(n)) {
                        listed = true;
                        break;
                    }
                }
            }
            return "whitelist".equals(npcFilterType) ? listed : !listed;
        }

        private static List<String> normalizeNames(List<String> in) {
            List<String> out = new ArrayList<>(in == null ? 0 : in.size());
            if (in != null) {
                for (String s : in) {
                    String n = normalizeName(s);
                    if (!n.isEmpty()) {
                        out.add(n);
                    }
                }
            }
            return out;
        }

        /** Убирает цветовые коды (§/&) и приводит имя к нижнему регистру. */
        private static String normalizeName(String s) {
            if (s == null || s.isEmpty()) {
                return "";
            }
            StringBuilder b = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\u00A7' || c == '&') {
                    char next = i + 1 < s.length() ? s.charAt(i + 1) : '\0';
                    // §x§R§R§G§G§B§B - «hex»-цвет.
                    if (next == 'x' || next == 'X') {
                        int j = i + 2;
                        int pairs = 0;
                        while (pairs < 6 && j + 1 < s.length()
                                && (s.charAt(j) == '\u00A7' || s.charAt(j) == '&')
                                && isHex(s.charAt(j + 1))) {
                            j += 2;
                            pairs++;
                        }
                        i = j - 1;
                        continue;
                    }
                    // &#RRGGBB.
                    if (next == '#' && i + 7 < s.length()
                            && isHex(s.charAt(i + 2)) && isHex(s.charAt(i + 3))
                            && isHex(s.charAt(i + 4)) && isHex(s.charAt(i + 5))
                            && isHex(s.charAt(i + 6)) && isHex(s.charAt(i + 7))) {
                        i += 7;
                        continue;
                    }
                    if (next != '\0' && isFormatCode(next)) {
                        i++;
                        continue;
                    }
                }
                b.append(c);
            }
            return b.toString().trim().toLowerCase(Locale.ROOT);
        }

        private static boolean isHex(char c) {
            return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
        }

        private static boolean isFormatCode(char c) {
            return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'k' && c <= 'o') || (c >= 'A' && c <= 'F')
                    || (c >= 'K' && c <= 'O') || c == 'r' || c == 'R' || c == 'x' || c == 'X';
        }

        /** Подпись региона для подсказки на полной карте (не длиннее 64 символов). */
        public String label(World world, String regionId) {
            if (!showLabels) {
                return "";
            }
            String s = labelFormat
                    .replace("%region%", regionId == null ? "" : regionId)
                    .replace("%world%", world == null ? "" : world.getName());
            return s.length() <= 64 ? s : s.substring(0, 64);
        }
    }

    /** Цвета заливки/контура и приоритет для одной роли игрока на карте Diorama. */
    public static class DioramaStyle {
        /** ARGB (альфа уже в старшем байте). */
        public final int fill;
        public final int outline;
        public final int priority;

        DioramaStyle(ConfigurationSection s, int defRgb, double defFillAlpha,
                     double defOutlineAlpha, int defPriority) {
            int rgb = s == null ? -1 : Colors.parse(s.getString("fill"));
            if (rgb < 0) {
                rgb = defRgb;
            }
            fill = argb(rgb, s == null ? defFillAlpha : s.getDouble("fill-alpha", defFillAlpha));
            int orgb = s == null ? -1 : Colors.parse(s.getString("outline"));
            if (orgb < 0) {
                orgb = defRgb;
            }
            outline = argb(orgb, s == null ? defOutlineAlpha : s.getDouble("outline-alpha", defOutlineAlpha));
            priority = s == null ? defPriority : s.getInt("priority", defPriority);
        }

        private static int argb(int rgb, double alpha) {
            int a = (int) Math.round(Math.max(0.0, Math.min(1.0, alpha)) * 255.0);
            return (a << 24) | (rgb & 0xFFFFFF);
        }
    }

    /**
     * Подсветка регионов: /region visible + флаг territory-visible.
     * Контур региона рисуется окном showMillis, потом гаснет сам; повторное
     * срабатывание флага - не чаще cooldownMillis на игрока и регион.
     */
    public static class HighlightOptions {
        public final boolean enabled;
        public final boolean flagEnabled;
        public final String type;
        /** Тип ручной подсветки (кнопка @highlight и /region view без типа):
         *  PARTICLES/BLOCKS/TERRITORY, AUTO - как typeOf(игрока). */
        public final String manualType;
        public final int showSeconds;
        public final long showMillis;
        public final int scanTicks;
        public final long cooldownMillis;
        public final float blockScale;
        public final Material block;
        /** Радиус АВТО-показа «своих» регионов вокруг игрока (0 = только под ногами). */
        public final int autoShowRadius;
        /** Скрывать подсветку при выходе игрока из региона (вход/выход по флагу). */
        public final boolean hideOnExit;
        /** Показывать подсветку при выходе игрока из региона (как exit-флаг WG). */
        public final boolean showOnExit;
        /** Как часто пере-сканировать рельеф территории (сек) при показе TERRITORY. */
        public final int terrainCacheSeconds;
        /** Отображение TERRITORY: PARTICLES - частицы над блоками, BLOCKS - дисплей-«забор». */
        public final String terrainDisplay;
        /** Параметры «забора» (terrainDisplay: BLOCKS). */
        public final TerrainFenceOptions fence;
        /** Блоки рельефа, которые TERRITORY считает пустотой (игнорируются). */
        public final Set<Material> territoryIgnore;
        /** Блоки, на которых «забор» (TERRITORY+BLOCKS) ВСЁ РАВНО стоит,
         *  даже если они не непрозрачные (лёд и т.п.). Без этого поиск опоры
         *  проваливался сквозь лёд на блок ниже - «забор падал». */
        public final Set<Material> territoryFenceSupport;
        public final ParticleOptions particles;

        HighlightOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = true;
                flagEnabled = true;
                type = "PARTICLES";
                manualType = "PARTICLES";
                showSeconds = 10;
                showMillis = 10_000L;
                scanTicks = 20;
                cooldownMillis = 10_000L;
                blockScale = 0.35f;
                block = Material.GLASS;
                autoShowRadius = 16;
                hideOnExit = true;
                showOnExit = true;
                terrainCacheSeconds = 3;
                terrainDisplay = "PARTICLES";
                territoryIgnore = Set.of();
                territoryFenceSupport = defaultFenceSupport();
                fence = new TerrainFenceOptions(null);
                particles = new ParticleOptions(null);
                return;
            }
            enabled = s.getBoolean("enabled", true);
            flagEnabled = s.getBoolean("flag-enabled", true);
            type = s.getString("type", "PARTICLES").toUpperCase(java.util.Locale.ROOT);
            String mt = s.getString("manual-type", "PARTICLES").toUpperCase(java.util.Locale.ROOT);
            manualType = ("BLOCKS".equals(mt) || "PARTICLES".equals(mt)
                    || "TERRITORY".equals(mt) || "AUTO".equals(mt)) ? mt : "PARTICLES";
            // Таймаут подсветки РЕГИОНА (territory-visible / /region visible):
            // отдельный ключ region-hide-seconds, старые auto-hide-seconds
            // и show-seconds читаются как fallback. На выделения не влияет
            // (у них свои ключи: interactive.view-hide-after и др.).
            showSeconds = Math.max(1, s.getInt("region-hide-seconds",
                    s.getInt("auto-hide-seconds", s.getInt("show-seconds", 60))));
            showMillis = showSeconds * 1000L;
            scanTicks = Math.max(1, s.getInt("scan-ticks", 20));
            cooldownMillis = Math.max(0, s.getInt("cooldown-seconds", 10)) * 1000L;
            // Радиус АВТО-показа «своих» регионов (владелец/участник) вокруг игрока;
            // 0 = только регионы, в которых игрок стоит. Чужие - только по флагу ALLOW.
            autoShowRadius = Math.max(0, s.getInt("auto-show-radius", 16));
            blockScale = (float) s.getDouble("block-scale", 0.35);
            String mat = s.getString("block", "GLASS");
            Material m = Material.matchMaterial(mat);
            block = m == null ? Material.GLASS : m;
            hideOnExit = s.getBoolean("hide-on-exit", true);
            showOnExit = s.getBoolean("show-on-exit", true);
            terrainCacheSeconds = Math.max(1, s.getInt("terrain-cache-seconds", 3));
            String td = s.getString("territory.display", "PARTICLES").toUpperCase(java.util.Locale.ROOT);
            terrainDisplay = ("BLOCKS".equals(td) || "PARTICLES".equals(td) || "LINE".equals(td)) ? td : "PARTICLES";
            territoryIgnore = new HashSet<>();
            ConfigurationSection terr = s.getConfigurationSection("territory");
            if (terr != null) {
                for (String v : terr.getStringList("ignore-blocks")) {
                    Material im = Material.matchMaterial(v);
                    if (im != null) {
                        territoryIgnore.add(im);
                    }
                }
            }
            // Опорные блоки забора: по умолчанию все виды льда (полные блоки,
            // но прозрачные - isOccluding() == false, из-за чего забор на них
            // проваливался ниже). Список настраивается: territory.fence-support.
            territoryFenceSupport = new HashSet<>();
            List<String> supportRaw = terr == null
                    ? null : terr.getStringList("fence-support");
            if (supportRaw == null || supportRaw.isEmpty()) {
                territoryFenceSupport.addAll(defaultFenceSupport());
            } else {
                for (String v : supportRaw) {
                    Material im = Material.matchMaterial(v == null ? "" : v.trim().toUpperCase(Locale.ROOT));
                    if (im != null) {
                        territoryFenceSupport.add(im);
                    }
                }
            }
            fence = new TerrainFenceOptions(s.getConfigurationSection("territory.fence"));
            particles = new ParticleOptions(s.getConfigurationSection("particles"));
        }

        /** Опорные блоки забора по умолчанию: все виды льда. */
        static Set<Material> defaultFenceSupport() {
            Set<Material> out = new LinkedHashSet<>();
            for (String n : new String[]{"ICE", "PACKED_ICE", "BLUE_ICE", "FROSTED_ICE"}) {
                try {
                    Material m = Material.matchMaterial(n);
                    if (m != null) {
                        out.add(m);
                    }
                } catch (Throwable ignored) {
                }
            }
            return out;
        }
    }

    /**
     * GPS: {@code config.yml -> gps}. Боссбар с дистанцией и стрелкой либо
     * компас через заполнитель %qqregions_gps%.
     */
    public static class GpsOptions {
        public final boolean enabled;
        /** BOSSBAR - боссбар; COMPASS - текст через %qqregions_gps%. */
        public final boolean bossbar;
        /** LOCATOR: метка в локаторе (нужен PacketEvents, только если true). */
        public final boolean locator;
        /** Цвет метки 0xRRGGBB; -1 - по умолчанию клиента. */
        public final int locatorColor;
        /** Стиль иконки: true - «бантик», false - обычная. */
        public final boolean locatorBowtie;
        /** Писать в консоль, что и куда отправлено в локатор. */
        public final boolean locatorDebug;
        /** Метка всегда «рядом»: крупная, не тускнеет с расстоянием. */
        public final boolean locatorAlwaysNear;
        public final double locatorNearDistance;
        /** Тип GPS как написан в конфиге (для диагностики). */
        public final String typeName;
        /** Постоянный actionbar с дистанцией (gps.actionbar). */
        public final boolean actionbar;
        public final String actionbarText;
        /** Что подставляется в {target}, если цель - координаты (для территории - её имя). */
        public final String coordsSymbol;
        /** Уведомления при прибытии: actionbar / title+subtitle / чат / боссбар. */
        public final boolean arrActionbar;
        public final String arrActionbarText;
        public final boolean arrTitle;
        public final String arrTitleText;
        public final String arrSubtitleText;
        public final int arrFadeIn;
        public final int arrStay;
        public final int arrFadeOut;
        public final boolean arrChat;
        public final String arrChatText;
        public final boolean arrBossbar;
        public final String arrBossbarText;
        public final BarColor arrBossbarColor;
        public final BarStyle arrBossbarStyle;
        public final String compassText;
        public final String compassArrived;
        public final String bossbarTitle;
        public final String bossbarArrived;
        public final BarColor color;
        public final BarStyle style;
        public final int updateTicks;
        /** Сколько живёт GPS по умолчанию (мс); 0 = без ограничения (пока не придёт/не выключат). */
        public final long defaultDurationMillis;
        /** Сколько держать «Вы на месте» после прибытия (мс), затем GPS выключается. */
        public final long arrivedHoldMillis;
        /** Радиус «прибытия» (блоков): до цели (для территории - до её границы). 16 = чанк. */
        public final double arriveRadius;
        /** Флаг региона, запрещающий GPS (allow = запрещён). */
        public final String blockFlag;
        private final Map<String, String> arrows;

        GpsOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = true;
                bossbar = true;
                locator = false;
                locatorColor = -1;
                locatorBowtie = false;
                locatorDebug = false;
                locatorAlwaysNear = true;
                locatorNearDistance = 16.0D;
                typeName = "BOSSBAR";
                actionbar = true;
                coordsSymbol = "ꕥ";
                actionbarText = "До {color}&l{target} &f{blocks}";
                arrActionbar = true;
                arrActionbarText = "&a✔ Вы прибыли на место: &f{region}";
                arrTitle = false;
                arrTitleText = "&aВы прибыли";
                arrSubtitleText = "&7{region}";
                arrFadeIn = 10;
                arrStay = 40;
                arrFadeOut = 10;
                arrChat = false;
                arrChatText = "&aВы прибыли на место GPS-метки: &f{region}";
                arrBossbar = false;
                arrBossbarText = "&a✔ Вы прибыли на место: &f{region}";
                arrBossbarColor = BarColor.GREEN;
                arrBossbarStyle = BarStyle.SOLID;
                compassText = "&f{arrow} &7{region} &8{distance} &7бл.";
                compassArrived = "&a{arrow} &7Вы на месте";
                bossbarTitle = "&f{arrow} &7{region} &8{distance} &7бл.";
                bossbarArrived = "&a{arrow} &7Вы на месте";
                color = BarColor.GREEN;
                style = BarStyle.SOLID;
                updateTicks = 10;
                defaultDurationMillis = 0L;
                arrivedHoldMillis = 4000L;
                arriveRadius = 16.0D;
                blockFlag = "gps-blocked";
                arrows = defaultArrows();
                return;
            }
            enabled = s.getBoolean("enabled", true);
            String type = s.getString("type", "BOSSBAR");
            typeName = String.valueOf(type);
            coordsSymbol = s.getString("coords-symbol", "ꕥ");
            actionbar = s.getBoolean("actionbar.enabled", true);
            actionbarText = s.getString("actionbar.text", "До {color}&l{target} &f{blocks}");
            arrActionbar = s.getBoolean("arrived.actionbar.enabled", true);
            arrActionbarText = s.getString("arrived.actionbar.text", "&a✔ Вы прибыли на место: &f{region}");
            arrTitle = s.getBoolean("arrived.title.enabled", false);
            arrTitleText = s.getString("arrived.title.title", "&aВы прибыли");
            arrSubtitleText = s.getString("arrived.title.subtitle", "&7{region}");
            arrFadeIn = Math.max(0, s.getInt("arrived.title.fade-in", 10));
            arrStay = Math.max(0, s.getInt("arrived.title.stay", 40));
            arrFadeOut = Math.max(0, s.getInt("arrived.title.fade-out", 10));
            arrChat = s.getBoolean("arrived.chat.enabled", false);
            arrChatText = s.getString("arrived.chat.text", "&aВы прибыли на место GPS-метки: &f{region}");
            arrBossbar = s.getBoolean("arrived.bossbar.enabled", false);
            arrBossbarText = s.getString("arrived.bossbar.text", "&a✔ Вы прибыли на место: &f{region}");
            BarColor abc = BarColor.GREEN;
            try {
                abc = BarColor.valueOf(s.getString("arrived.bossbar.color", "GREEN").toUpperCase(Locale.ROOT));
            } catch (Throwable ignored) {
            }
            arrBossbarColor = abc;
            BarStyle abs = BarStyle.SOLID;
            try {
                abs = BarStyle.valueOf(s.getString("arrived.bossbar.style", "SOLID").toUpperCase(Locale.ROOT));
            } catch (Throwable ignored) {
            }
            arrBossbarStyle = abs;
            bossbar = !"COMPASS".equalsIgnoreCase(type) && !"LOCATOR".equalsIgnoreCase(type);
            locator = "LOCATOR".equalsIgnoreCase(type) && s.getBoolean("locator.enabled", true);
            locatorColor = parseRgb(s.getString("locator.color", ""));
            locatorDebug = s.getBoolean("locator.debug", false);
            locatorAlwaysNear = s.getBoolean("locator.always-near", true);
            locatorNearDistance = Math.max(2.0D, s.getDouble("locator.near-distance", 16.0D));
            locatorBowtie = "BOWTIE".equalsIgnoreCase(s.getString("locator.style", "DEFAULT"));
            compassText = s.getString("compass.text",
                    "&f{arrow} &7{region} &8{distance} &7бл.");
            compassArrived = s.getString("compass.arrived-text", "&a{arrow} &7Вы на месте");
            bossbarTitle = s.getString("bossbar.title",
                    "&f{arrow} &7{region} &8{distance} &7бл.");
            bossbarArrived = s.getString("bossbar.arrived-title", "&a{arrow} &7Вы на месте");
            BarColor c = BarColor.GREEN;
            try {
                c = BarColor.valueOf(s.getString("bossbar.color", "GREEN").toUpperCase(Locale.ROOT));
            } catch (Throwable ignored) {
            }
            color = c;
            BarStyle st = BarStyle.SOLID;
            try {
                st = BarStyle.valueOf(s.getString("bossbar.style", "SOLID").toUpperCase(Locale.ROOT));
            } catch (Throwable ignored) {
            }
            style = st;
            updateTicks = Math.max(1, s.getInt("bossbar.update-ticks", 10));
            long dd = dev.qqregions.util.Dur.parseMillis(s.getString("default-duration", "0"));
            defaultDurationMillis = Math.max(0L, dd);
            long ah = dev.qqregions.util.Dur.parseMillis(s.getString("arrived-hold", "4s"));
            arrivedHoldMillis = ah < 0L ? 4000L : ah;
            arriveRadius = Math.max(0.5D, s.getDouble("arrive-radius", 16.0D));
            blockFlag = s.getString("block-flag", "gps-blocked");
            ConfigurationSection a = s.getConfigurationSection("arrows");
            arrows = defaultArrows();
            if (a != null) {
                for (String k : ARROW_KEYS) {
                    String v = a.getString(k, null);
                    if (v != null && !v.isEmpty()) {
                        arrows.put(k, v);
                    }
                }
            }
        }

        /** #RRGGBB / RRGGBB или имя цвета; иначе -1. */
        public static int parseRgb(String v) {
            if (v == null) {
                return -1;
            }
            String t = v.trim().toUpperCase(Locale.ROOT);
            if (t.isEmpty()) {
                return -1;
            }
            switch (t) {
                case "RED": return 0xFF5555;
                case "GREEN": return 0x55FF55;
                case "BLUE": return 0x5555FF;
                case "YELLOW": return 0xFFFF55;
                case "AQUA": return 0x55FFFF;
                case "PURPLE": return 0xAA00AA;
                case "PINK": return 0xFF55FF;
                case "ORANGE": return 0xFFAA00;
                case "WHITE": return 0xFFFFFF;
                case "GRAY": return 0xAAAAAA;
                default: break;
            }
            if (t.startsWith("#")) {
                t = t.substring(1);
            }
            try {
                return t.length() == 6 ? Integer.parseInt(t, 16) : -1;
            } catch (NumberFormatException e) {
                return -1;
            }
        }

        private static final String[] ARROW_KEYS = {
                "forward", "forward-right", "right", "back-right",
                "back", "back-left", "left", "forward-left", "arrived"
        };

        private static Map<String, String> defaultArrows() {
            Map<String, String> m = new HashMap<>();
            m.put("forward", "⬆");
            m.put("forward-right", "⬈");
            m.put("right", "⮕");
            m.put("back-right", "⬊");
            m.put("back", "⬇");
            m.put("back-left", "⬋");
            m.put("left", "⬅");
            m.put("forward-left", "⬉");
            m.put("arrived", "⬆");
            return m;
        }

        /** Символ стрелки по ключу. */
        public String arrow(String key) {
            String v = arrows.get(key);
            return v == null ? "" : v;
        }
    }

    /**
     * Параметры блок-дисплеев TERRITORY (highlight.territory.fence, работает при
     * type: TERRITORY и territory.display: BLOCKS). Блок-дисплеи ставятся
     * ОТДЕЛЬНЫМИ «штакетинами»: размеры каждого - width вдоль границы,
     * height вверх, thickness поперёк; расстояние между ЦЕНТРАМИ соседей -
     * spacing; сдвиг вверх/вниз - offset.
     */
    public static class TerrainFenceOptions {
        public final Material material;
        /** Высота одного блока-дисплея (по Y, в блоках). */
        public final double height;
        /** Ширина вдоль границы (в блоках). */
        public final double width;
        /** Толщина поперёк границы (в блоках). */
        public final double thickness;
        /** Расстояние между центрами соседей вдоль границы (в блоках). */
        public final double spacing;
        /** Сдвиг вверх/вниз относительно вершины рельефа (в блоках). */
        public final double offset;
        /** Сдвиг ВДОЛЬ границы от центра колонки (в блоках); 0 = по центрам блоков. */
        public final double alongOffset;
        /** Сдвиг ПОПЕРЁК границы (в блоках); + = НАРУЖУ из региона, − = внутрь.
         *  Дефолт 0.5 = центр штакетины на ЛИНИИ границы региона (по контуру). */
        public final double acrossOffset;
        public final boolean glow;
        /** Целый шаг между столбиками вдоль границы (1 = каждый блок, 2 = каждый второй...). */
        public final int step;
        /** Горизонтальный радиус подсветки вокруг игрока (блоки, 8..128). */
        public final int radiusH;
        /** Вертикальный радиус подсветки вокруг игрока (блоки, 4..128). */
        public final int radiusV;
        /** Пересчёт набора столбиков, когда игрок сместился на столько блоков. */
        public final int moveRecalc;
        /** Принудительный пересчёт/«лечение» не реже, чем раз в N мс. */
        public final long recalcMillis;
        /** LINE: частиц на один блок границы (1..8). */
        public final int lineDensity;
        public final float lineSize;
        /** LINE: подъём линии над верхней гранью блока (в блоках). */
        public final double lineLift;
        /** LINE: потолок частиц на игрока за один кадр. */
        public final int lineMaxParticles;
        /** LINE: сдвиг линии ВНУТРЬ региона (блоки), чтобы её не «съедали» блоки за границей. */
        public final double lineInset;
        /** LINE: радиус показа вокруг игрока (блоки; частицы видны примерно до 32). */
        public final int lineRadius;
        /** LINE: как часто посылать частицы (серверные тики, шаг 5). */
        public final int lineUpdateTicks;
        /** LINE: STEADY - ровное горение, PULSE - плавное угасание и появление. */
        public final String lineMode;
        /** LINE (PULSE): период одного цикла угасания/появления, секунды. */
        public final double linePulseSeconds;
        /** LINE: добавлять «светящиеся» частицы к линии. */
        public final boolean lineGlow;
        /** LINE: тип свечения (частица без данных: GLOW, END_ROD, ELECTRIC_SPARK...). */
        public final org.bukkit.Particle lineGlowParticle;
        /** LINE: светящаяся частица на каждую N-ю точку линии. */
        public final int lineGlowEvery;
        /** LINE: сколько мс показывать после ВХОДА/ВЫХОДА игрока из региона. */
        public final long lineAutoMillis;
        /** LINE: сколько мс показывать при ПРИНУДИТЕЛЬНОЙ подсветке (меню, /region visible). */
        public final long lineForceMillis;
        /** Стиль забора для ЧУЖИХ регионов. */
        public final FenceRoleStyle foreign;
        /** Стиль забора для регионов, где игрок УЧАСТНИК. */
        public final FenceRoleStyle member;
        /** Стиль забора для регионов, где игрок ВЛАДЕЛЕЦ. */
        public final FenceRoleStyle owner;

        /** Материал + свечение забора конкретной роли (fallback на базовые). */
        public static final class FenceRoleStyle {
            public final Material material;
            public final boolean glow;
            /** Цвет линии-частиц (territory.display: LINE) для этой роли. */
            public final Color lineColor;

            FenceRoleStyle(Material material, boolean glow, Color lineColor) {
                this.material = material;
                this.glow = glow;
                this.lineColor = lineColor;
            }
        }

        public FenceRoleStyle forRelation(boolean isOwner, boolean isMember) {
            if (isOwner) {
                return owner;
            }
            return isMember ? member : foreign;
        }

        TerrainFenceOptions(ConfigurationSection s) {
            String def = "OAK_PLANKS";
            String matName = (s == null || s.getString("material") == null) ? def : s.getString("material");
            Material m = Material.matchMaterial(matName);
            material = m == null ? Material.OAK_PLANKS : m;
            height = Math.max(0.05, s == null ? 1.0 : s.getDouble("height", 1.0));
            width = Math.max(0.05, s == null ? 0.3 : s.getDouble("width", 0.3));
            thickness = Math.max(0.05, s == null ? 0.3 : s.getDouble("thickness", 0.3));
            spacing = Math.max(0.1, s == null ? 1.0 : s.getDouble("spacing", 1.0));
            // Шаг - целое число блоков (ключ step; старый spacing читается как fallback).
            step = Math.max(1, (int) Math.round(s == null ? 1.0 : s.getDouble("step", spacing)));
            radiusH = Math.max(8, Math.min(128, s == null ? 48 : s.getInt("radius-horizontal", 48)));
            radiusV = Math.max(4, Math.min(128, s == null ? 32 : s.getInt("radius-vertical", 32)));
            moveRecalc = Math.max(1, s == null ? 6 : s.getInt("move-recalc-blocks", 6));
            recalcMillis = Math.max(1, s == null ? 10 : s.getInt("recalc-seconds", 10)) * 1000L;
            ConfigurationSection ln = s == null ? null : s.getConfigurationSection("line");
            lineDensity = Math.max(1, Math.min(8, ln == null ? 2 : ln.getInt("density", 2)));
            lineSize = (float) Math.max(0.1, ln == null ? 0.8 : ln.getDouble("size", 0.8));
            lineLift = ln == null ? 0.05 : ln.getDouble("lift", 0.05);
            lineMaxParticles = Math.max(50, ln == null ? 800 : ln.getInt("max-particles", 800));
            lineInset = Math.max(0.0, Math.min(0.49, ln == null ? 0.1 : ln.getDouble("inset", 0.1)));
            lineRadius = Math.max(4, Math.min(128, ln == null ? 24 : ln.getInt("radius", 24)));
            lineUpdateTicks = Math.max(1, ln == null ? 5 : ln.getInt("update-ticks", 5));
            String lm = ln == null ? "STEADY" : ln.getString("mode", "STEADY");
            lineMode = "PULSE".equalsIgnoreCase(lm) ? "PULSE" : "STEADY";
            linePulseSeconds = Math.max(0.5, ln == null ? 3.0 : ln.getDouble("pulse-seconds", 3.0));
            ConfigurationSection lg = ln == null ? null : ln.getConfigurationSection("glow");
            lineGlow = lg != null && lg.getBoolean("enabled", false);
            org.bukkit.Particle gp = org.bukkit.Particle.GLOW;
            if (lg != null) {
                try {
                    gp = org.bukkit.Particle.valueOf(lg.getString("particle", "GLOW").toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    gp = org.bukkit.Particle.GLOW;
                }
            }
            lineGlowParticle = gp;
            lineGlowEvery = Math.max(1, lg == null ? 3 : lg.getInt("every", 3));
            lineAutoMillis = Math.max(1, ln == null ? 10 : ln.getInt("auto-seconds", 10)) * 1000L;
            lineForceMillis = Math.max(1, ln == null ? 30 : ln.getInt("force-seconds", 30)) * 1000L;
            offset = s == null ? -0.5 : s.getDouble("offset", -0.5);
            alongOffset = s == null ? 0.0 : s.getDouble("along-offset", 0.0);
            // 0.5 = центр штакетины на ЛИНИИ границы региона (внешняя грань
            // пограничного блока): забор стоит ровно по контуру региона,
            // пол-внутрь/пол-наружу. 0.0 = центр ПЕЧАТНОГО БЛОКА, т.е.
            // на полблока ВНУТРЬ от контура (визуально «съезжает»).
            acrossOffset = s == null ? 0.0 : s.getDouble("across-offset", 0.0);
            glow = s == null || s.getBoolean("glow", true);
            // Роли: вложенные секции owner/member/foreign с собственными
            // material/glow; при отсутствии своих значений берется базовая пара.
            foreign = style(s, "foreign", material, glow, Color.fromRGB(0xFFFFFF));
            member = style(s, "member", material, glow, Color.fromRGB(0x32CD32));
            owner = style(s, "owner", material, glow, Color.fromRGB(0xFFD700));
        }

        private static FenceRoleStyle style(ConfigurationSection s, String role,
                                            Material baseMat, boolean baseGlow, Color defLine) {
            ConfigurationSection r = s == null ? null : s.getConfigurationSection(role);
            if (r == null) {
                return new FenceRoleStyle(baseMat, baseGlow, defLine);
            }
            Material mat = baseMat;
            if (r.getString("material") != null) {
                Material mm = Material.matchMaterial(r.getString("material"));
                if (mm != null) {
                    mat = mm;
                }
            }
            Color line = Colors.bukkit(r.getString("line-color", null), defLine);
            return new FenceRoleStyle(mat, r.getBoolean("glow", baseGlow), line);
        }
    }

    public static class BossBarOptions {
        public final boolean enabled;
        public final String mode;
        public final int updateTicks;
        public final BarStyle style;
        public final BarColor normalColor;
        public final String normalText;
        public final BarColor fullColor;
        public final String fullText;
        public final BarColor conflictColor;
        public final String conflictText;
        /** Цвет-заполнитель перед {current} ({value-color}): &f в норме, &c на лимите. */
        public final String valueColor;

        BossBarOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = true;
                mode = "BOSSBAR";
                updateTicks = 5;
                style = BarStyle.SEGMENTED_10;
                normalColor = BarColor.WHITE;
                normalText = "&8[{current}&8/&8{max}&8] &7блоков";
                fullColor = BarColor.RED;
                fullText = "&8{value-color}{current}&8/&8{max}&8 - максимум блоков!";
                conflictColor = BarColor.YELLOW;
                conflictText = "&7Выделение пересекает чужую территорию!";
                valueColor = "&f";
                return;
            }
            enabled = s.getBoolean("enabled", true);
            mode = s.getString("mode", "BOSSBAR").toUpperCase(java.util.Locale.ROOT);
            updateTicks = Math.max(1, s.getInt("update-ticks", 5));
            BarStyle st;
            try {
                st = BarStyle.valueOf(s.getString("style", "SEGMENTED_10"));
            } catch (IllegalArgumentException e) {
                st = BarStyle.SEGMENTED_10;
            }
            style = st;
            normalColor = Colors.bar(s.getString("normal.color", "WHITE"), BarColor.WHITE);
            normalText = s.getString("normal.text", "&8[{current}&8/&8{max}&8] &7блоков");
            fullColor = Colors.bar(s.getString("full.color", "RED"), BarColor.RED);
            fullText = s.getString("full.text", "&8{value-color}{current}&8/&8{max}&8 - максимум блоков!");
            conflictColor = Colors.bar(s.getString("conflict.color", "YELLOW"), BarColor.YELLOW);
            conflictText = s.getString("conflict.text", "&7Выделение пересекает чужую территорию!");
            valueColor = s.getString("value-color", "&f");
        }
    }

    /**
     * Экшнбар/боссбар статуса выделения для ВСЕХ способов select:
     *  - interactive-actionbar - обновляемый цветной текст в экшнбаре во время
     *    интерактивного select (тексты/цвета - из bossbar.normal/full/conflict);
     *  - command-show - экшнбар+боссбар после командных выделений (pos, point,
     *    max, chunk, expand, outset) на show-seconds;
     *  - info - отдельный экшнбар с доп. информацией (высоты, конфликты) для
     *    всех способов select, поверх основного статуса/боссбара.
     */
    public static class SelectStatusOptions {
        public final boolean enabled;
        public final boolean interactiveActionbar;
        public final boolean commandShow;
        /** Как показывать статус командных выделений: BOTH | ACTIONBAR | BOSSBAR. */
        public final String commandMode;
        public final int showSeconds;
        public final int updateTicks;
        public final InfoOptions info;

        public static class InfoOptions {
            public final boolean enabled;
            public final int showSeconds;
            public final int updateTicks;
            /** Плейсхолдеры: {height-top} {height-bottom} {conflict} {conflict-regions}
             *  {conflict-count} {current} {max} {percent} {player}. */
            public final String text;

            InfoOptions(ConfigurationSection s) {
                if (s == null) {
                    enabled = false;
                    showSeconds = 10;
                    updateTicks = 5;
                    text = "&7Высота: &a{height-top}&7/&a{height-bottom} &8• &7Количество конфликтов: &f{conflict-count} &8(&f{conflict-regions}&8)";
                    return;
                }
                enabled = s.getBoolean("enabled", false);
                showSeconds = Math.max(1, s.getInt("show-seconds", 10));
                updateTicks = Math.max(1, s.getInt("update-ticks", 5));
                text = s.getString("text",
                        "&7Высота: &a{height-top}&7/&a{height-bottom} &8• &7Конфликты: &f{conflict-count} &8(&f{conflict-regions}&8)");
            }
        }

        SelectStatusOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = true;
                interactiveActionbar = true;
                commandShow = true;
                commandMode = "BOTH";
                showSeconds = 10;
                updateTicks = 5;
                info = new InfoOptions(null);
                return;
            }
            enabled = s.getBoolean("enabled", true);
            interactiveActionbar = s.getBoolean("interactive-actionbar", true);
            commandShow = s.getBoolean("command-show", true);
            String mm = s.getString("command-mode", "BOTH").toUpperCase(java.util.Locale.ROOT);
            if (!mm.equals("ACTIONBAR") && !mm.equals("BOSSBAR") && !mm.equals("BOTH")) {
                mm = "BOTH";
            }
            commandMode = mm;
            showSeconds = Math.max(0, s.getInt("show-seconds", 10));
            updateTicks = Math.max(1, s.getInt("update-ticks", 5));
            info = new InfoOptions(s.getConfigurationSection("info"));
        }
    }

    /**
     * Защита механик (главное - клики меню) от лага/высокого пинга:
     * при включённом guard действие отменяется, если TPS сервера ниже
     * min-tps или пинг игрока выше max-ping. По умолчанию выключено.
     * Предотвращает «дюп» предметов из кнопок меню при лагах.
     */
    public static class GuardOptions {
        public final boolean enabled;
        public final double minTps;
        public final int maxPing;

        GuardOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = false;
                minTps = 15.0;
                maxPing = 5000;
                return;
            }
            enabled = s.getBoolean("enabled", false);
            minTps = Math.max(0, s.getDouble("min-tps", 15.0));
            maxPing = Math.max(0, s.getInt("max-ping", 5000));
        }

        /** Проверить серверный TPS (последняя 1-минутная выборка, Paper/Leaf API). */
        public static double tps() {
            try {
                double[] tps = org.bukkit.Bukkit.getTPS();
                return tps == null || tps.length == 0 ? 20.0 : tps[0];
            } catch (Throwable t) {
                return 20.0;
            }
        }
    }

    /**
     * Задержка перед телепортом (кнопка «телепорт» в info-меню, флаг
     * teleport-owners и любой другой платный/отложенный телепорт).
     *   enabled            - включена ли задержка вообще (false = телепорт мгновенно)
     *   seconds            - сколько секунд ждать перед телепортом (по умолчанию 10)
     *   actionbar          - текст-шаблон обратного отсчёта в actionbar; поддерживает
     *                        {seconds} - сколько секунд осталось
     *   cancel.on-damage        - отменять при получении урона
     *   cancel.on-move          - отменять при любом перемещении (смена X/Y/Z, не только взгляд)
     *   cancel.on-quit          - отменять (без сообщения, игрок уже не онлайн) при выходе с сервера
     *   cancel.on-death         - отменять при смерти
     *   cancel.on-teleport      - отменять, если игрока телепортировали чем-то другим
     */
    public static class TeleportDelayOptions {
        public final boolean enabled;
        public final int seconds;
        public final String actionbar;
        public final boolean cancelOnDamage;
        public final boolean cancelOnDealDamage;
        public final boolean cancelOnMove;
        public final boolean cancelOnQuit;
        public final boolean cancelOnDeath;
        public final boolean cancelOnTeleport;
        public final String cancelMessage;

        TeleportDelayOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = true;
                seconds = 10;
                actionbar = "&eТелепорт через &f{seconds} &eсек...";
                cancelOnDamage = true;
                cancelOnDealDamage = true;
                cancelOnMove = true;
                cancelOnQuit = true;
                cancelOnDeath = true;
                cancelOnTeleport = true;
                cancelMessage = "&cТелепорт отменён.";
                return;
            }
            enabled = s.getBoolean("enabled", true);
            seconds = Math.max(0, s.getInt("seconds", 10));
            actionbar = s.getString("actionbar", "&eТелепорт через &f{seconds} &eсек...");
            ConfigurationSection c = s.getConfigurationSection("cancel");
            cancelOnDamage = c == null || c.getBoolean("on-damage", true);
            cancelOnDealDamage = c == null || c.getBoolean("on-deal-damage", true);
            cancelOnMove = c == null || c.getBoolean("on-move", true);
            cancelOnQuit = c == null || c.getBoolean("on-quit", true);
            cancelOnDeath = c == null || c.getBoolean("on-death", true);
            cancelOnTeleport = c == null || c.getBoolean("on-teleport", true);
            cancelMessage = s.getString("cancel-message", "&cТелепорт отменён.");
        }
    }

    /**
     * Рынок: продажа и аренда регионов через Vault.
     *   economy.enabled        - использовать Vault
     *   economy.symbol         - знак валюты (например ₽, $)
     *   economy.symbol-position - BEFORE | AFTER
     *   economy.decimal-places - сколько знаков после запятой (0-2)
     *   economy.grouping       - группировать разряды (1000 -> 1 000)
     *   economy.group-separator - разделитель разрядов ("," / "." / " ")
     *   economy.decimal-separator - разделитель дробной части ("." / ",")
     *   rent.grant             - MEMBER (арендатор участник) | OWNER (владелец)
     *   rent.charge            - ONCE (платёж один раз за срок) | PERIOD (списывать каждый период)
     *   rent.period-minutes    - период списания/перепроверки (при PERIOD)
     */
    public static class MarketOptions {
        public final boolean enabled;
        public final boolean economyEnabled;
        public final String symbol;
        public final SymbolPosition symbolPosition;
        public final int decimalPlaces;
        public final boolean grouping;
        public final String groupSeparator;
        public final String decimalSeparator;
        public final RentGrant rentGrant;
        public final RentCharge rentCharge;
        public final long periodMillis;
        /** Сколько времени объявление об аренде живёт в маркете (на каждое
         *  автовозвращение на рынок; минуты из market.rent.list-duration-minutes). */
        public final long listDurationMillis;
        /** Мин. срок аренды в минутах (market.rent.min-duration-minutes).
         *  Меньше этого владелец не сможет выставить арендный срок (кнопка
         *  «Шифт+ПКМ» в его объявлении). */
        public final long rentMinMinutes;
        public final long rentMaxMinutes;
        /** Автовозврат с автопродлением: после окончания аренды объявление
         *  автоматически снова выставляется в маркете (market.rent.auto-rent). */
        public final boolean autoRent;
        /** Телепорт «посмотреть в живую» (ЛКМ по СВОЕМУ объявлению во «Все»,
         *  по продаже во вкладке «Мои»): market.teleport-enabled. Если false -
         *  бесплатный телепорт к регионам из объявлений отключён совсем,
         *  чтобы предложения не работали как бесплатные точки /warp. */
        public final boolean teleportEnabled;
        /** Как распределять оплату при нескольких владельцах (market.multiowner). */
        public final MultiOwner multiowner;
        /** Комиссия сервера (market.commission). */
        public final CommissionOptions commission;
        /** Срок жизни ПРИВАТНОГО предложения в минутах (market.offer-timeout-minutes). */
        public final long offerTimeoutMillis;
        /** Что сделать с ПРИВАТНЫМ предложением по истечении срока
         *  (market.offer-timeout-action): RELIST - перевыставить публично;
         *  CANCEL - снять объявление с рынка. */
        public final OfferTimeoutAction offerTimeoutAction;
        /** Голограммы-вывески рынка (market.market-holo). */
        public final MarketHoloOptions marketHolo;

        public enum SymbolPosition { BEFORE, AFTER }

        public enum RentGrant { MEMBER, OWNER }

        public enum RentCharge { ONCE, PERIOD }

        public enum MultiOwner { SINGLE, SPLIT }

        public enum OfferTimeoutAction { RELIST, CANCEL }

        MarketOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = false;
                economyEnabled = true;
                symbol = "₽";
                symbolPosition = SymbolPosition.AFTER;
                decimalPlaces = 0;
                grouping = true;
                groupSeparator = ",";
                decimalSeparator = ".";
                rentGrant = RentGrant.MEMBER;
                rentCharge = RentCharge.PERIOD;
                periodMillis = 1440L * 60_000L;
                listDurationMillis = 7L * 24L * 60_000L;
                rentMinMinutes = 60L;
                rentMaxMinutes = 365L * 1440L;
                autoRent = true;
                teleportEnabled = true;
                multiowner = MultiOwner.SINGLE;
                commission = new CommissionOptions(null);
                offerTimeoutMillis = 60L * 60_000L;
                offerTimeoutAction = OfferTimeoutAction.RELIST;
                marketHolo = new MarketHoloOptions(null);
                return;
            }
            enabled = s.getBoolean("enabled", true);
            ConfigurationSection e = s.getConfigurationSection("economy");
            economyEnabled = e == null || e.getBoolean("enabled", true);
            symbol = e == null ? "₽" : e.getString("symbol", "₽");
            SymbolPosition sp;
            try {
                sp = SymbolPosition.valueOf(e == null ? "AFTER" : e.getString("symbol-position", "AFTER"));
            } catch (IllegalArgumentException ex) {
                sp = SymbolPosition.AFTER;
            }
            symbolPosition = sp;
            decimalPlaces = e == null ? 0 : Math.max(0, Math.min(2, e.getInt("decimal-places", 0)));
            grouping = e == null || e.getBoolean("grouping", true);
            groupSeparator = e == null ? "," : e.getString("group-separator", ",");
            decimalSeparator = e == null ? "." : e.getString("decimal-separator", ".");

            ConfigurationSection r = s.getConfigurationSection("rent");
            RentGrant rg;
            try {
                rg = RentGrant.valueOf(r == null ? "MEMBER" : r.getString("grant", "MEMBER"));
            } catch (IllegalArgumentException ex) {
                rg = RentGrant.MEMBER;
            }
            rentGrant = rg;
            RentCharge rc;
            try {
                rc = RentCharge.valueOf(r == null ? "PERIOD" : r.getString("charge", "PERIOD"));
            } catch (IllegalArgumentException ex) {
                rc = RentCharge.PERIOD;
            }
            rentCharge = rc;
            periodMillis = Math.max(1, r == null ? 1440 : r.getInt("period-minutes", 1440)) * 60_000L;
            listDurationMillis = Math.max(1, r == null ? 10080 : r.getInt("list-duration-minutes", 10080)) * 60_000L;
            rentMinMinutes = Math.max(1, r == null ? 60 : r.getInt("min-duration-minutes", 60));
            rentMaxMinutes = Math.max(rentMinMinutes,
                    (r == null ? 365 : Math.max(1, r.getInt("max-duration-days", 365))) * 1440L);
            autoRent = r == null || r.getBoolean("auto-rent", true);
            MultiOwner mo;
            try {
                mo = MultiOwner.valueOf(s.getString("multiowner", "SINGLE").toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                mo = MultiOwner.SINGLE;
            }
            multiowner = mo;
            teleportEnabled = s.getBoolean("teleport-enabled", true);
            commission = new CommissionOptions(s.getConfigurationSection("commission"));
            offerTimeoutMillis = Math.max(0, s.getInt("offer-timeout-minutes", 60)) * 60_000L;
            OfferTimeoutAction ota;
            try {
                ota = OfferTimeoutAction.valueOf(
                        s.getString("offer-timeout-action", "RELIST").toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                ota = OfferTimeoutAction.RELIST;
            }
            offerTimeoutAction = ota;
            marketHolo = new MarketHoloOptions(s.getConfigurationSection("market-holo"));
        }
    }

    /** Комиссия сервера (market.commission): доля от цены, списывается с получателя. */
    public static class CommissionOptions {
        public final boolean enable;
        /** Доля от суммы (1.0 = 100%, 0.01 = 1%). */
        public final double rate;

        CommissionOptions(ConfigurationSection s) {
            enable = s != null && s.getBoolean("enable", false);
            rate = s == null ? 0.0 : Math.max(0.0, Math.min(1.0, s.getDouble("rate", 0.01)));
        }
    }

    /**
     * Голограмма-вывеска рынка (market.market-holo): ОДНА плавающая голограмма
     * возле периметра региона, которая «облетает» границы следом за игроком и
     * всегда смотрит на него. Видна любому игроку в радиусе view-distance,
     * чьи координаты по Y внутри высот региона.
     */
    public static class MarketHoloOptions {
        public final boolean enabled;
        /** Сдвиг голограммы вверх/вниз относительно уровня Y ИГРОКА (в блоках). */
        public final double yOffset;
        /** Радиус (по X/Z), внутри которого голограмма начинает вести игрока. */
        public final double viewDistance;
        /** Множитель размера текста голограммы. */
        public final double scale;
        /** Длина строки в блоках. */
        public final int lineWidth;

        MarketHoloOptions(ConfigurationSection s) {
            enabled = s == null || s.getBoolean("enabled", true);
            yOffset = s == null ? 1.5 : s.getDouble("y-offset", 1.5);
            viewDistance = s == null ? 24 : Math.max(1, s.getDouble("view-distance", 24));
            scale = s == null ? 1.0 : Math.max(0.05, s.getDouble("scale", 1.0));
            lineWidth = s == null ? 200 : Math.max(10, s.getInt("line-width", 200));
        }
    }

    // ---------------- рейд клана «Воришка» (JustTeams) ----------------

    /**
     * Рейд клана на чужой регион (кнопка в info-меню у роли other).
     *   min-attackers       - мин. число нападающих (членов клана) в регионе для старта;
     *   online-percent      - мин. % ОНЛАЙН-членов клана, которые должны быть в регионе
     *                         (трактовка значения: < 1 = доля (0.5 = 50%), >= 1 = проценты (50 = 50%));
     *   capture-time        - секунды фазы захвата (все нападающие должны ПРОДЕРЖАТЬСЯ в регионе,
     *                         выход любого - сброс);
     *   thief-time          - секунды, которые «вор» держит доступ к региону;
     *   cooldown-time       - секунды кулдауна региона после завершения рейда;
     *   blacklist           - регионы (id), которые нельзя рейдить;
     *   owners-offline-required - владельцы/участники региона должны быть офлайн для старта;
     *   abort-on-owner-online  - сорвать рейд, если владелец/участник региона зашёл во время захвата;
     *   economy             - списание монет (PLAYER = баланс инициатора, CLAN = банк клана);
     *   clan-currency       - своя валюта банка клана (символ/формат), показывается,
     *                         когда economy.source = CLAN (не путать с Vault);
     *   display.thief-bar   - персональный боссбар таймера вора (виден только вору);
     *   notify.thief-end    - приватное уведомление вору об истечении таймера.
     *
     * Время в плейсхолдерах {time} боссбаров/уведомлений форматируется правилом
     * time-format.units (единицы надписей - из lang.yml menu.time-*).
     */
    public static class RaidOptions {
        public final boolean enabled;
        public final int minAttackers;
        public final double onlinePercent;
        public final int captureSeconds;
        public final int thiefSeconds;
        public final int cooldownSeconds;
        public final Set<String> blacklist;
        public final boolean ownersOfflineRequired;
        public final boolean abortOnOwnerOnline;
        public final RaidEconomy economy;
        public final RaidDisplay display;
        /** Валюта банка клана (raid.clan-currency) - отображается, когда
         *  economy.source = CLAN. НЕ путать с Vault-валютой рынка. */
        public final ClanCurrency clanCurrency;
        public final RaidNotify notifyStart;
        public final RaidNotify notifyThief;
        public final RaidNotify notifyThiefEnd;
        public final RaidNotify notifyEnd;
        public final RaidNotify notifyReset;

        public enum RaidSource { PLAYER, CLAN }

        RaidOptions(ConfigurationSection s) {
            if (s == null) {
                enabled = false;
                minAttackers = 2;
                onlinePercent = 50;
                captureSeconds = 60;
                thiefSeconds = 300;
                cooldownSeconds = 300;
                blacklist = Set.of();
                ownersOfflineRequired = true;
                abortOnOwnerOnline = true;
                economy = new RaidEconomy(null);
                display = new RaidDisplay(null);
                clanCurrency = new ClanCurrency(null);
                RaidNotify def = new RaidNotify("", List.of());
                notifyStart = def;
                notifyThief = def;
                notifyThiefEnd = def;
                notifyEnd = def;
                notifyReset = def;
                return;
            }
            enabled = s.getBoolean("enabled", false);
            minAttackers = Math.max(1, s.getInt("min-attackers", 2));
            onlinePercent = s.getDouble("online-percent", 50);
            captureSeconds = Math.max(1, s.getInt("capture-time", 60));
            thiefSeconds = Math.max(1, s.getInt("thief-time", 300));
            cooldownSeconds = Math.max(0, s.getInt("cooldown-time", 300));
            blacklist = new HashSet<>(lower(s.getStringList("blacklist")));
            ownersOfflineRequired = s.getBoolean("owners-offline-required", true);
            abortOnOwnerOnline = s.getBoolean("abort-on-owner-online", true);
            economy = new RaidEconomy(s.getConfigurationSection("economy"));
            display = new RaidDisplay(s.getConfigurationSection("display"));
            clanCurrency = new ClanCurrency(s.getConfigurationSection("clan-currency"));
            notifyStart = new RaidNotify(s.getConfigurationSection("notify.start"));
            notifyThief = new RaidNotify(s.getConfigurationSection("notify.thief"));
            notifyThiefEnd = new RaidNotify(s.getConfigurationSection("notify.thief-end"));
            notifyEnd = new RaidNotify(s.getConfigurationSection("notify.end"));
            notifyReset = new RaidNotify(s.getConfigurationSection("notify.reset"));
        }

        public boolean isBlacklisted(String region) {
            return blacklist.contains(region.toLowerCase(java.util.Locale.ROOT));
        }

        /**
         * Списание при выборе «вора»; PLAYER вычитает процент с баланса нападающего
         * (инициатора), CLAN - процент с банка клана (JustTeams).
         */
        public static class RaidEconomy {
            public final boolean enabled;
            public final RaidSource source;
            public final double percent;

            RaidEconomy(ConfigurationSection s) {
                if (s == null) {
                    enabled = false;
                    source = RaidSource.CLAN;
                    percent = 10;
                    return;
                }
                enabled = s.getBoolean("enabled", false);
                RaidSource src;
                try {
                    src = RaidSource.valueOf(s.getString("source", "CLAN"));
                } catch (IllegalArgumentException e) {
                    src = RaidSource.CLAN;
                }
                source = src;
                percent = s.getDouble("percent", 10);
            }
        }

        /** Валюта банка клана (raid.clan-currency). Отдельный формат и символ -
         *  это СВОЯ валюта кланов (для рейдов/баланса клана), она не связана с
         *  Vault-балансом игроков. Используется, когда economy.source = CLAN. */
        public static class ClanCurrency {
            public final String symbol;
            public final boolean grouping;
            public final String groupSeparator;
            public final String decimalSeparator;
            public final int decimalPlaces;

            ClanCurrency(ConfigurationSection s) {
                if (s == null) {
                    symbol = "⚔";
                    grouping = true;
                    groupSeparator = " ";
                    decimalSeparator = ".";
                    decimalPlaces = 0;
                    return;
                }
                symbol = s.getString("symbol", "⚔");
                grouping = s.getBoolean("grouping", true);
                groupSeparator = s.getString("group-separator", " ");
                decimalSeparator = s.getString("decimal-separator", ".");
                decimalPlaces = Math.max(0, Math.min(4, s.getInt("decimal-places", 0)));
            }

            /** Число БЕЗ символа (формат как у рынка, но со своим разделителем). */
            public String format(double amount) {
                String gs = (groupSeparator == null || groupSeparator.isEmpty()) ? " " : groupSeparator;
                String ds = (decimalSeparator == null || decimalSeparator.isEmpty()) ? "." : decimalSeparator;
                if (gs.equals(".") || gs.equals(ds)) {
                    gs = " ";
                }
                java.text.DecimalFormatSymbols sym = new java.text.DecimalFormatSymbols(java.util.Locale.ROOT);
                sym.setGroupingSeparator(gs.charAt(0));
                sym.setDecimalSeparator(ds.charAt(0));
                StringBuilder pat = new StringBuilder(grouping ? "#,##0" : "#0");
                if (decimalPlaces > 0) {
                    pat.append('.').append("0".repeat(decimalPlaces));
                }
                return new java.text.DecimalFormat(pat.toString(), sym).format(amount);
            }
        }

        /** Боссбар/экшнбар процесса рейда. */
        public static class RaidDisplay {
            public final String mode;
            public final int updateTicks;
            public final BarColor color;
            public final BarStyle style;
            public final String text;
            /** Полоса фазы «вора» (после захвата): {thief} {time}. */
            public final String thiefText;
            public final BarColor thiefColor;
            /** Отдельный персональный боссбар ТОЛЬКО для вора (таймер доступа). */
            public final ThiefBar thiefBar;

            RaidDisplay(ConfigurationSection s) {
                if (s == null) {
                    mode = "ACTIONBAR";
                    updateTicks = 20;
                    color = BarColor.RED;
                    style = BarStyle.SEGMENTED_10;
                    text = "&8Захват #59806f{region}&8: &f{time} • нападающих &f{count}&8/&f{total}";
                    thiefText = "&7Вор &f{thief}&7: &f{time}";
                    thiefColor = BarColor.GREEN;
                    thiefBar = new ThiefBar(null);
                    return;
                }
                mode = s.getString("mode", "ACTIONBAR").toUpperCase(java.util.Locale.ROOT);
                updateTicks = Math.max(5, s.getInt("update-ticks", 20));
                BarColor c;
                try {
                    c = BarColor.valueOf(s.getString("color", "RED"));
                } catch (IllegalArgumentException e) {
                    c = BarColor.RED;
                }
                color = c;
                BarStyle st;
                try {
                    st = BarStyle.valueOf(s.getString("style", "SEGMENTED_10"));
                } catch (IllegalArgumentException e) {
                    st = BarStyle.SEGMENTED_10;
                }
                style = st;
                text = s.getString("text", "&8Захват #59806f{region}&8: &f{time} • нападающих &f{count}&8/&f{total}");
                thiefText = s.getString("thief-text", "&7Вор &f{thief}&7: &f{time}");
                BarColor tc;
                try {
                    tc = BarColor.valueOf(s.getString("thief-color", "GREEN"));
                } catch (IllegalArgumentException e) {
                    tc = BarColor.GREEN;
                }
                thiefColor = tc;
                thiefBar = new ThiefBar(s.getConfigurationSection("thief-bar"));
            }

            /** Персональный боссбар таймера вора (display.thief-bar): виден только
             *  вору, полоса отсчитывает от полной к пустой за thief-time. */
            public static class ThiefBar {
                public final boolean enabled;
                public final BarColor color;
                public final BarStyle style;
                /** Плейсхолдеры: {thief} {time}. */
                public final String text;

                ThiefBar(ConfigurationSection s) {
                    if (s == null) {
                        enabled = true;
                        color = BarColor.RED;
                        style = BarStyle.SOLID;
                        text = "&8Время нахождения на территории: &f{time}";
                        return;
                    }
                    enabled = s.getBoolean("enabled", true);
                    BarColor c;
                    try {
                        c = BarColor.valueOf(s.getString("color", "RED"));
                    } catch (IllegalArgumentException e) {
                        c = BarColor.RED;
                    }
                    color = c;
                    BarStyle st;
                    try {
                        st = BarStyle.valueOf(s.getString("style", "SOLID"));
                    } catch (IllegalArgumentException e) {
                        st = BarStyle.SOLID;
                    }
                    style = st;
                    text = s.getString("text", "&8Время нахождения на территории: &f{time}");
                }
            }
        }

        /** Оповещение стадии рейда. message - если не пусто, шлётся в чат всем
         *  (или приватно для notify.*); commands - исполняются как asConsole!/asPlayer!. */
        public static class RaidNotify {
            public final String message;
            public final List<String> commands;

            RaidNotify(String message, List<String> commands) {
                this.message = message;
                this.commands = commands == null ? List.of() : commands;
            }

            RaidNotify(ConfigurationSection s) {
                if (s == null) {
                    message = "";
                    commands = List.of();
                } else {
                    message = s.getString("message", "");
                    commands = new ArrayList<>(s.getStringList("commands"));
                }
            }
        }
    }
}
