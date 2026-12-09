package dev.qqregions;

import dev.qqregions.commands.CommandManager;
import dev.qqregions.config.Config;
import dev.qqregions.config.Lang;
import dev.qqregions.config.ReplaceManager;
import dev.qqregions.gui.MenuManager;
import dev.qqregions.highlight.HighlightManager;
import dev.qqregions.listener.MonsterSpawnListener;
import dev.qqregions.market.MarketHolos;
import dev.qqregions.market.MarketManager;
import dev.qqregions.papi.QQExpansion;
import dev.qqregions.raid.RaidManager;
import dev.qqregions.selection.InteractListener;
import dev.qqregions.selection.SelectionManager;
import dev.qqregions.selection.SessionStore;
import dev.qqregions.shop.ShopManager;
import dev.qqregions.util.Papi;
import dev.qqregions.wg.Wg;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.stream.Collectors;

/**
 * QQRegions — мощное управление регионами поверх WorldGuard.
 * Автор: AllF1RE
 */
public final class QQRegions extends JavaPlugin {

    private static QQRegions instance;

    private Config config;
    private Lang lang;
    private ReplaceManager replace;
    private Wg wg;
    private SelectionManager selections;
    private SessionStore store;
    private MenuManager menus;
    private CommandManager commands;
    private InteractListener interactListener;
    private dev.qqregions.compat.WeCompat weCompat;
    private dev.qqregions.compat.ExternalToolGuard toolGuard;
    private HighlightManager highlight;
    private MarketManager market;
    private RaidManager raid;
    private ShopManager shop;
    private MarketHolos marketHolos;
    private dev.qqregions.gui.SkullResolver skulls;
    private dev.qqregions.gps.GpsManager gps;
    private dev.qqregions.diorama.DioramaManager diorama;

    public static QQRegions get() {
        return instance;
    }

    @Override
    public void onLoad() {
        instance = this;
        // Кастомные флаги WG обязаны регистрироваться ДО активации WorldGuard
        // (после неё FlagRegistry блокируется).
        this.wg = new Wg(this);
        this.wg.registerFlags();
    }

    @Override
    public void onEnable() {
        instance = this;

        saveDefaultConfig();
        this.config = new Config(this);
        this.lang = new Lang(this);
        this.replace = new ReplaceManager(this);
        this.selections = new SelectionManager(this);
        this.store = new SessionStore(this);
        this.menus = new MenuManager(this);
        this.commands = new CommandManager(this);
        this.commands.register();

        this.interactListener = new InteractListener(this);
        this.weCompat = new dev.qqregions.compat.WeCompat(this);
        this.toolGuard = new dev.qqregions.compat.ExternalToolGuard(this, weCompat);
        this.highlight = new HighlightManager(this);
        this.market = new MarketManager(this);
        this.raid = new RaidManager(this);
        this.shop = new ShopManager(this);
        this.marketHolos = new MarketHolos(this);
        this.skulls = new dev.qqregions.gui.SkullResolver(this);
        this.gps = new dev.qqregions.gps.GpsManager(this);
        this.diorama = new dev.qqregions.diorama.DioramaManager(this);
        this.diorama.start();
        Bukkit.getPluginManager().registerEvents(skulls, this);
        Bukkit.getPluginManager().registerEvents(interactListener, this);
        Bukkit.getPluginManager().registerEvents(toolGuard, this);
        Bukkit.getPluginManager().registerEvents(selections, this);
        Bukkit.getPluginManager().registerEvents(menus, this);
        Bukkit.getPluginManager().registerEvents(highlight, this);
        Bukkit.getPluginManager().registerEvents(new MonsterSpawnListener(this), this);

        // Одноразовая зачистка осиротевших блок-дисплеев подсветки из старых
        // сборок (сохранялись в чанки и наслаивались после рестарта).
        Bukkit.getScheduler().runTaskLater(this, () -> {
            int removed = highlight.cleanupLegacy();
            if (removed > 0) {
                getLogger().info("QQRegions: убрано осиротевших блоков подсветки: " + removed);
            }
        }, 40L);

        marketHolos.refresh();

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            if (config.placeholdersEnabled()) {
                Papi.setEnabled(true);
                new QQExpansion(this).register();
                getLogger().info("PlaceholderAPI подключён: доступны %qqregions_*% заполнители.");
            } else {
                getLogger().info("PlaceholderAPI установлен, но placeholders.enabled=false в config.yml — "
                        + "расширение %qqregions_*% не зарегистрировано.");
            }
        } else {
            getLogger().info("PlaceholderAPI не найден: внешние заполнители недоступны.");
        }

        Bukkit.getScheduler().runTaskTimer(this, this::onTick, 20L, 5L);

        getLogger().info("QQRegions v" + getDescription().getVersion() + " включён. Команда: /"
                + config.commandName() + " (алиасы: "
                + config.aliases().stream().map(a -> "/" + a).collect(Collectors.joining(", ")) + ")");
    }

    private void onTick() {
        selections.tick();
        menus.tick();
        highlight.tick();
        raid.tick();
        marketHolos.tick();
        weImportTick();
        marketTick();
        if (gps != null) {
            gps.tick();
        }
        if (diorama != null) {
            diorama.tick();
        }
    }

    private int weImportCounter = 0;

    /** Импорт выделения WorldEdit/FAWE — с интервалом из конфига (0 = выключен). */
    private void weImportTick() {
        int interval = config.compat().importIntervalTicks;
        if (interval <= 0 || toolGuard == null) {
            return;
        }
        weImportCounter += 5;
        if (weImportCounter < interval) {
            return;
        }
        weImportCounter = 0;
        try {
            toolGuard.tickImport();
        } catch (Throwable t) {
            getLogger().warning("Импорт выделения WorldEdit не удался: " + t);
        }
    }

    private int marketTickTimer = 0;

    private void marketTick() {
        marketTickTimer += 5;
        if (marketTickTimer < 20 * 60) {
            return;
        }
        marketTickTimer = 0;
        market.tick();
    }

    @Override
    public void onDisable() {
        if (selections != null) {
            selections.endAll();
        }
        if (menus != null) {
            menus.closeAll();
        }
        if (highlight != null) {
            highlight.clearAll();
        }
        if (toolGuard != null) {
            toolGuard.clear();
        }
        if (market != null) {
            market.save();
        }
        if (marketHolos != null) {
            marketHolos.clearAll();
        }
        if (skulls != null) {
            skulls.clear();
        }
        if (gps != null) {
            gps.stopAll();
        }
        if (diorama != null) {
            diorama.stop();
        }
        if (commands != null) {
            commands.unregister();
        }
        instance = null;
        getLogger().info("QQRegions выключен.");
    }

    public Config config() {
        return config;
    }

    public Lang lang() {
        return lang;
    }

    public ReplaceManager replace() {
        return replace;
    }

    public Wg wg() {
        return wg;
    }

    public SelectionManager selections() {
        return selections;
    }

    public SessionStore store() {
        return store;
    }

    public MenuManager menus() {
        return menus;
    }

    public CommandManager commands() {
        return commands;
    }

    public HighlightManager highlight() {
        return highlight;
    }

    public MarketManager market() {
        return market;
    }

    public RaidManager raid() {
        return raid;
    }

    public ShopManager shop() {
        return shop;
    }

    public MarketHolos marketHolos() {
        return marketHolos;
    }

    /** Кэш скинов для голов PLAYER_HEAD (см. SkullResolver). */
    public dev.qqregions.gui.SkullResolver skulls() {
        return skulls;
    }

    /** Diorama: показ регионов на карте клиентов с модом Diorama. */
    public dev.qqregions.diorama.DioramaManager diorama() {
        return diorama;
    }

    /** Защита от чужих инструментов и команд WorldEdit/WorldGuard. */
    public dev.qqregions.compat.ExternalToolGuard toolGuard() {
        return toolGuard;
    }

    /** GPS по территории: боссбар/компас со стрелкой. */
    public dev.qqregions.gps.GpsManager gps() {
        return gps;
    }

    /** Подробный лог в консоль, если в config.yml включён debug: true. */
    public void dbg(String msg) {
        if (config != null && config.debug()) {
            getLogger().info("[DEBUG] " + msg);
        }
    }
}