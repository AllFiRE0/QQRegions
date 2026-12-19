package dev.qqregions.gui;

import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.flags.BooleanFlag;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import dev.qqregions.QQRegions;
import dev.qqregions.util.Expressions;
import dev.qqregions.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Шаблон GUI: блок Menus.<имя> в файле меню.
 * Содержит приоритет, группы прав/заполнителей, title, size, fill, кнопки,
 * динамические кнопки флагов (dynamic-flags) с группами и навигацию.
 * Для игрока подбирается шаблон с наибольшим приоритетом, которому он подходит.
 */
public class Menu {

    /** Имя файла меню (без .yml) - для навигации @back и истории переходов. */
    private final String file;
    private final String title;
    private final int rows;
    private final int updateInterval;
    private final int priority;
    private final String permissionGroup;
    private final String placeholderGroup;
    /** требуемая роль: owner / member / other / "" (любая) */
    private final String roleRequired;

    private final MenuItem fill;
    private final Map<Integer, MenuItem> buttons = new LinkedHashMap<>();

    private final DynamicFlags dyn;
    /** Секция purchased-flags (меню «Мои флаги»): только купленные флаги. */
    private final DynamicFlags purchased;
    private final DynamicPlayers dynPlayers;
    /** Шаблоны кнопок списка регионов (owner/member) для меню «Мои территории». */
    private final DynamicRegions dynRegions;
    private final List<Integer> extraSlots = new ArrayList<>();
    private MenuItem navPrev;
    private MenuItem navNext;
    /** Кнопка поиска в навигации (navigation.search) - например «Поиск флагов». */
    private MenuItem navSearch;
    /** Кнопка сортировки в навигации (navigation.sort). */
    private MenuItem navSort;
    /** Свои команды, по которым открывается это меню (как в DeluxeMenus). */
    private List<String> openCommands = new ArrayList<>();

    public Menu(String file, String title, int rows, int updateInterval, int priority,
                String permissionGroup, String placeholderGroup, String roleRequired,
                MenuItem fill, DynamicFlags dyn, DynamicFlags purchased,
                DynamicPlayers dynPlayers, DynamicRegions dynRegions) {
        this.file = file;
        this.title = title;
        this.rows = rows;
        this.updateInterval = updateInterval;
        this.priority = priority;
        this.permissionGroup = permissionGroup;
        this.placeholderGroup = placeholderGroup;
        this.roleRequired = roleRequired;
        this.fill = fill;
        this.dyn = dyn;
        this.purchased = purchased;
        this.dynPlayers = dynPlayers;
        this.dynRegions = dynRegions;
    }

    public String file() {
        return file;
    }

    public int priority() {
        return priority;
    }

    public String roleRequired() {
        return roleRequired;
    }

    /** Совпадает ли роль игрока в регионе с требованием шаблона ("" = любая). */
    public boolean roleMatches(String role) {
        if (roleRequired == null || roleRequired.trim().isEmpty()) {
            return true;
        }
        String r = role == null ? "" : role.trim().toLowerCase(Locale.ROOT);
        return roleRequired.trim().equalsIgnoreCase(r);
    }

    public int updateInterval() {
        return updateInterval;
    }

    public boolean matches(Player player) {
        if (permissionGroup != null && !permissionGroup.isEmpty()
                && !permissionGroup.trim().equals("[]")
                && !player.hasPermission(permissionGroup)) {
            return false;
        }
        return Expressions.matches(placeholderGroup, player);
    }

    public void addButton(Integer slot, MenuItem item) {
        buttons.put(slot, item);
    }

    public Map<Integer, MenuItem> items() {
        return buttons;
    }

    public DynamicFlags dynamicFlags() {
        return dyn;
    }

    public DynamicPlayers dynamicPlayers() {
        return dynPlayers;
    }

    public DynamicRegions dynamicRegions() {
        return dynRegions;
    }

    /** Есть ли активная динамическая секция (флаги, покупки, игроки или menu-slots). */
    private boolean dynamicEnabled() {
        return (dyn != null && dyn.enabled) || (purchased != null && purchased.enabled)
                || (dynPlayers != null && dynPlayers.enabled) || !extraSlots.isEmpty();
    }

    /** Пул слотов под динамические кнопки (из активной секции). */
    public List<Integer> poolSlots() {
        if (dyn != null && dyn.enabled) {
            return dyn.slots;
        }
        if (purchased != null && purchased.enabled) {
            return purchased.slots;
        }
        if (dynPlayers != null && dynPlayers.enabled) {
            return dynPlayers.slots;
        }
        if (!extraSlots.isEmpty()) {
            return extraSlots;
        }
        return java.util.List.of(9);
    }

    public MenuItem navPrev() {
        return navPrev;
    }

    public MenuItem navNext() {
        return navNext;
    }

    /** Кнопка поиска в навигации (null = не задана). */
    public MenuItem navSearch() {
        return navSearch;
    }

    /** Кнопка сортировки в навигации (null = не задана). */
    public MenuItem navSort() {
        return navSort;
    }

    /** Размер пула слотов под динамические кнопки (страница). */
    public int pageSize() {
        if (!dynamicEnabled()) {
            return 1;
        }
        return Math.max(1, poolSlots().size());
    }

    public int maxPages(int dynSize) {
        if (!dynamicEnabled() || dynSize <= 0) {
            return 1;
        }
        int pool = Math.max(1, poolSlots().size());
        return Math.max(1, (dynSize + pool - 1) / pool);
    }

    public void setNav(MenuItem prev, MenuItem next) {
        this.navPrev = prev;
        this.navNext = next;
    }

    /** Навигация: стрелки + кнопки поиска/сортировки. */
    public void setNav(MenuItem prev, MenuItem next, MenuItem search, MenuItem sort) {
        this.navPrev = prev;
        this.navNext = next;
        this.navSearch = search;
        this.navSort = sort;
    }

    /** Итоговый заголовок окна (после {page}/{pages} и остальных подстановок).
     *  Используется и MenuManager для «мягкого» обновления: если заголовок
     *  не менялся - содержимое обновляется на месте без переоткрытия окна. */
    public String titleString(QQRegions plugin, Player player, Map<String, String> ctx,
                              int page, int maxPages) {
        Map<String, String> titleCtx = new LinkedHashMap<>(ctx);
        titleCtx.put("page", String.valueOf(page + 1));
        titleCtx.put("pages", String.valueOf(maxPages));
        return new MenuItem("STONE", 1, null, title, null, null, null)
                .process(plugin, player, titleCtx, title == null ? "" : title);
    }

    public List<String> openCommands() {
        return openCommands;
    }

    // ---------- видимость флагов ----------

    /**
     * Может ли игрок видеть/менять флаг в шаблоне страны:
     * админ/оп или есть право <prefix><флаг>. Принимаются оба неймспейса
     * прав независимо от настройки префикса шаблона (для совместимости и
     * чтобы админ, сменивший префикс в своих странах, не ломал права):
     *   <prefix><флаг>, qqregions.flags.use.<флаг> и legacy qqregions.flags.<флаг>.
     * Если префикс пустой - флаги видны всем (legacy-поведение).
     */
    public static boolean canSeeFlag(Player player, String prefix, String flag) {
        if (player == null) {
            return false;
        }
        if (player.isOp() || player.hasPermission("qqregions.admin")) {
            return true;
        }
        if (prefix == null || prefix.isEmpty()) {
            return true;
        }
        String key = flag == null ? "" : flag.toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            return false;
        }
        return player.hasPermission(prefix + key)
                || player.hasPermission("qqregions.flags.use." + key)
                || player.hasPermission("qqregions.flags." + key);
    }

    /** Полный доступ игрока к флагу: отдельное право (<prefix><флаг> или
     *  qqregions.flags.use.<флаг>/legacy qqregions.flags.<флаг>), админ/оп,
     *  либо группа-шаблон из config.yml flag-groups (право
     *  qqregions.flags.group.<имя> - открывает пачку флагов). */
    public static boolean canUseFlag(QQRegions plugin, Player player, String prefix, String flag) {
        return canSeeFlag(player, prefix, flag)
                || flag != null && plugin.config().flagGroupAllows(player, flag);
    }

    /**
     * Строит список кнопок флагов - ОДНА кнопка на флаг (устраняет дубли 5x).
     * Кнопка показывает текущую группу флага; ЛКМ = переключить значение
     * (для текущей группы), ПКМ = сменить группу (см. MenuManager.onClick).
     *
     * tpl       - шаблон динамической секции (dynamic-flags или purchased-flags);
     * ownedOnly - только купленные игроком флаги (меню «Мои флаги»);
     * owned     - id купленных флагов (нижний регистр), null = пусто.
     *
     * Фильтрация видимости для обычного шаблона (ownedOnly=false):
     *  флаг виден владельцу (куплен) ИЛИ если по правам шаблона
     *  (<flag-permission-prefix><флаг>) или через qqregions.flags.use.<флаг>/
     *  qqregions.flags.<флаг>; админ видит всё. whitelist теперь НЕ даёт
     *  видимость - флаг показывает только разрешённый правами.
     */
    public List<MenuItem> flagItems(QQRegions plugin, Player player, Map<String, String> ctx,
                                    DynamicFlags tpl, boolean ownedOnly, Set<String> owned) {
        List<MenuItem> out = new ArrayList<>();
        if (tpl == null || !tpl.enabled) {
            return out;
        }
        String worldName = ctx.get("world");
        World world = worldName == null ? null : Bukkit.getWorld(worldName);
        ProtectedRegion region = null;
        try {
            region = plugin.wg().byName(world, ctx.get("region"));
        } catch (Throwable ignored) {
        }

        for (Flag<?> flag : plugin.wg().allFlags()) {
            String id = flag.getName();
            String key = id == null ? "" : id.toLowerCase(Locale.ROOT);
            if (key.isEmpty() || tpl.ignore.contains(key)) {
                continue;
            }
            boolean visible;
            if (ownedOnly) {
                visible = owned != null && owned.contains(key);
            } else {
                boolean ownedFlag = owned != null && owned.contains(key);
                visible = ownedFlag || canUseFlag(plugin, player, tpl.permissionPrefix, id);
            }
            if (!visible) {
                continue;
            }
            boolean state = flag instanceof StateFlag;
            // Флаги с ВВОДОМ значения (строковые, наборные, числовые,
            // вводит игрок в чат (как в /rg flag <флаг> <значение>).
            boolean input = !state && !(flag instanceof BooleanFlag);

            String currentGroup = (world != null && region != null)
                    ? plugin.wg().flagGroup(world, region, flag)
                    : "all";
            String group = currentGroup == null || currentGroup.isEmpty() ? "all" : currentGroup;
            String value = (world != null && region != null)
                    ? plugin.wg().flagValueFor(world, region, flag, group)
                    : "";
            if (input && world != null && region != null) {
                value = plugin.wg().flagValueText(region, flag);
            }
            String groupLabel = plugin.replace().resolve("flag-groups", group);
            String valueLabel = value.isEmpty()
                    ? plugin.lang().get("menu.value-not-set")
                    : (input ? value : plugin.replace().resolve("flag-values", value));
            String groupsList = groupsList(plugin, tpl, group);
            String flagName = plugin.replace().flagName(id);

            // активный поиск флагов (ctx["_flagsearch"]): совпадение по id
            // или переведённому имени {flag-name}; пробелы в запросе = "любое
            // число пробелов" (regex), регистр не важен.
            String flagQuery = ctx.get("_flagsearch");
            if (flagQuery != null) {
                String q = flagQuery.trim();
                if (q.isEmpty()) {
                    continue;
                }
                Pattern pat = searchPattern(q);
                String plain = Msg.toLegacy(Msg.color(flagName));
                if (!pat.matcher(id).find() && !pat.matcher(flagName).find()
                        && !pat.matcher(plain).find()) {
                    continue;
                }
            }

            Map<String, String> fc = new LinkedHashMap<>(ctx);
            fc.put("flag-name", flagName);
            fc.put("flag", id);
            fc.put("flag-id", id);
            fc.put("flag-raw", id);
            fc.put("flag-value", value);
            fc.put("flag-value-raw", value);
            fc.put("flag-value-label", valueLabel);
            fc.put("group", group);
            fc.put("group-label", groupLabel);
            fc.put("group-current", "");
            fc.put("groups-list", groupsList);
            fc.put("flag-group", group);
            fc.put("flag-group-label", groupLabel);
            fc.put("flag-with-group", id);

            String name = bake(fc, tpl.name);
            List<String> lore = bakeList(fc, tpl.lore);
            List<String> commands = bakeList(fc, tpl.commands);

            String mat = tpl.materials.getOrDefault(id, tpl.material);
            List<String> states = state ? tpl.states : tpl.customStates;
            if (input) {
                commands = List.of("@flag-input:" + id);
                states = List.of();
                if (lore == null) {
                    lore = new ArrayList<>();
                }
                lore.add(plugin.lang().get("menu.lore-flag-input"));
                if (!plugin.wg().supportsGroup(flag)) {
                    lore.add(plugin.lang().get("menu.lore-flag-nogroup"));
                }
            }
            out.add(new MenuItem(mat, 1, null, name, lore, commands, "",
                    id, group, states, state));
        }
        sortFlags(plugin, out, ctx.getOrDefault("_flagsort", "en"));
        return out;
    }

    /** Сортировка списка флагов (публичный вход для магазина флагов). */
    public static void sortFlagItems(QQRegions plugin, List<MenuItem> items, String mode) {
        sortFlags(plugin, items, mode);
    }

    /** Коллатор для русской сортировки (А-Я). */
    private static final java.text.Collator RU_COLLATOR =
            java.text.Collator.getInstance(java.util.Locale.forLanguageTag("ru"));

    /**
     * Сортировка списка флагов: en (A-Z по английскому id), ru (А-Я по
     */
    private static void sortFlags(QQRegions plugin, List<MenuItem> items, String mode) {
        if (items == null || items.size() < 2 || mode == null) {
            return;
        }
        String m = mode.trim().toLowerCase(Locale.ROOT);
        boolean desc = m.endsWith("-desc");
        boolean ru = m.startsWith("ru");
        Comparator<MenuItem> cmp = (a, b) -> {
            String ka = flagSortKey(plugin, a, ru);
            String kb = flagSortKey(plugin, b, ru);
            int c = ru ? RU_COLLATOR.compare(ka, kb) : ka.compareToIgnoreCase(kb);
            return desc ? -c : c;
        };
        try {
            items.sort(cmp);
        } catch (Throwable ignored) {
        }
    }

    /** Ключ сортировки флага: перевод (без цветов) для ru, id для en. */
    private static String flagSortKey(QQRegions plugin, MenuItem item, boolean ru) {
        String id = item.flag() == null ? "" : item.flag();
        if (!ru) {
            return id;
        }
        String name = plugin.replace().flagName(id);
        if (name == null || name.isEmpty()) {
            return id;
        }
        return Msg.toLegacy(Msg.color(name));
    }

    /** Кнопки «Моих флагов»: только купленные игроком флаги (секция purchased-flags). */
    public List<MenuItem> purchasedItems(QQRegions plugin, Player player, Map<String, String> ctx,
                                         Set<String> owned) {
        return flagItems(plugin, player, ctx, purchased, true, owned);
    }

    /** Список групп для lore «ПКМ - сменить группу»: по строке на группу,
     * текущая отмечена галочкой. Многострочность разбивается в MenuItem.build. */
    private String groupsList(QQRegions plugin, DynamicFlags tpl, String currentGroup) {
        StringBuilder sb = new StringBuilder();
        for (String g : tpl.groups) {
            String label = plugin.replace().resolve("flag-groups", g);
            if (g.equalsIgnoreCase(currentGroup)) {
                sb.append(plugin.lang().get("menu.group-check")).append(label);
            } else {
                sb.append(plugin.lang().get("menu.group-bullet")).append(label);
            }
            sb.append('\n');
        }
        if (sb.length() > 0) {
            sb.setLength(sb.length() - 1);
        }
        return sb.toString();
    }

    private static String bake(Map<String, String> ctx, String text) {
        String out = text == null ? "" : text;
        for (Map.Entry<String, String> e : ctx.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        }
        return out;
    }

    private static List<String> bakeList(Map<String, String> ctx, List<String> in) {
        if (in == null) {
            return null;
        }
        List<String> out = new ArrayList<>(in.size());
        for (String s : in) {
            out.add(bake(ctx, s));
        }
        return out;
    }

    /**
     * Поиск по названию флага: пробел = "любое кол-во пробелов",
     * кириллица/латиница не важны, поиск по raw id,
     * translated {flag-name} и бешиблову тексту (Msg.color).
     */
    static Pattern searchPattern(String query) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < query.length(); i++) {
            char c = query.charAt(i);
            if (c == ' ') {
                sb.append("\\s+");
            } else {
                sb.append(Pattern.quote(String.valueOf(c)));
            }
        }
        try {
            return Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        } catch (Throwable t) {
            return Pattern.compile("");
        }
    }

    /**
     * Собрать инвентарь для конкретной страницы; slotMap (может быть null)
     * заполняется соответствием слот-&gt;кнопка для обработки кликов.
     */
    public Inventory build(QQRegions plugin, Player player, Map<String, String> ctx,
                           int page, int maxPages, List<MenuItem> dynItems,
                           Map<Integer, MenuItem> slotMap) {
        int size = Math.max(1, Math.min(6, rows)) * 9;
        String titleProcessed = titleString(plugin, player, ctx, page, maxPages);
        Inventory inv = Bukkit.createInventory(null, size,
                Msg.color(titleProcessed).decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE));

        if (slotMap != null) {
            slotMap.clear();
        }
        boolean isAdmin = player.hasPermission("qqregions.admin") || player.isOp();
        String role = ctx.get("role");
        for (Map.Entry<Integer, MenuItem> e : buttons.entrySet()) {
            Integer slot = e.getKey();
            MenuItem mi = e.getValue();
            // кнопка рейда (команда @raid:start) видна только при включённом
            // рейде в конфиге (raid.enabled) - иначе кнопка скрывается
            List<String> bcmds = mi.commands();
            boolean raidHidden = bcmds != null && bcmds.contains("@raid:start")
                    && !plugin.config().raid().enabled;
            if (slot != null && slot >= 0 && slot < size
                    && mi.visible(role, isAdmin) && !raidHidden) {
                inv.setItem(slot, mi.build(plugin, player, ctx));
                if (slotMap != null) {
                    slotMap.put(slot, mi);
                }
            }
        }

        if (dynamicEnabled() && dynItems != null && !dynItems.isEmpty()) {
            List<Integer> pool = poolSlots();
            int poolSize = Math.max(1, pool.size());
            int start = Math.max(0, Math.min(dynItems.size(), page * poolSize));
            int end = Math.min(dynItems.size(), start + poolSize);
            for (int i = start; i < end; i++) {
                int slot = pool.get((i - start) % poolSize);
                MenuItem item = dynItems.get(i);
                if (slot < 0 || slot >= size || inv.getItem(slot) != null
                        || !item.visible(role, isAdmin)) {
                    continue;
                }
                inv.setItem(slot, item.build(plugin, player, ctx));
                if (slotMap != null) {
                    slotMap.put(slot, item);
                }
            }
        }

        if (navPrev != null && page > 0) {
            putNav(inv, size, navPrev, 45, plugin, player, ctx, slotMap);
        }
        if (navNext != null && maxPages > 1 && page < maxPages - 1) {
            putNav(inv, size, navNext, 53, plugin, player, ctx, slotMap);
        }
        // Поиск и сортировка (navigation.search / navigation.sort) - рисуются
        // всегда (в отличие от стрелок, которые зависят от страницы).
        if (navSearch != null) {
            putNav(inv, size, navSearch, 4, plugin, player, ctx, slotMap);
        }
        if (navSort != null) {
            putNav(inv, size, navSort, 5, plugin, player, ctx, slotMap);
        }

        if (fill != null) {
            for (int i = 0; i < size; i++) {
                if (inv.getItem(i) == null) {
                    inv.setItem(i, fill.build(plugin, player, ctx));
                }
            }
        }
        return inv;
    }

    private void putNav(Inventory inv, int size, MenuItem item, int defaultSlot,
                        QQRegions plugin, Player player, Map<String, String> ctx,
                        Map<Integer, MenuItem> slotMap) {
        Integer slot = item.slot();
        if (slot == null) {
            slot = defaultSlot;
        }
        if (slot < 0 || slot >= size || inv.getItem(slot) != null) {
            return;
        }
        inv.setItem(slot, item.build(plugin, player, ctx));
        if (slotMap != null) {
            slotMap.put(slot, item);
        }
    }

    // ---------- парсинг ----------

    public static List<Menu> parseFile(QQRegions plugin, File file, int defaultUpdate) {
        List<Menu> out = new ArrayList<>();
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        int topUpdate = cfg.getInt("update_interval", defaultUpdate);
        ConfigurationSection menus = cfg.getConfigurationSection("Menus");
        if (menus == null) {
            menus = cfg;
        }
        for (String groupName : menus.getKeys(false)) {
            ConfigurationSection g = menus.getConfigurationSection(groupName);
            if (g == null) {
                continue;
            }
            Menu menu = parseGroup(g, topUpdate, file.getName().replaceFirst("\\.yml$", ""));
            if (menu != null) {
                out.add(menu);
            }
        }
        return out;
    }

    private static Menu parseGroup(ConfigurationSection g, int topUpdate, String fileBase) {
        String title = g.getString("title", "&0QQRegions");
        int rows = Math.max(1, Math.min(6, g.getInt("size", 6)));
        int update = g.getInt("update_interval", topUpdate);
        int priority = g.getInt("priority", 1);
        String permGroup = g.getString("permission-group", "");
        String phGroup = g.getString("placeholder-group", "");
        String roleRequired = g.getString("role-required", "");

        MenuItem fill = null;
        ConfigurationSection f = g.getConfigurationSection("fill");
        if (f != null && f.getBoolean("enabled", false)) {
            List<String> fillLore = f.getStringList("lore");
            fill = new MenuItem(f.getString("material", "BLACK_STAINED_GLASS_PANE"),
                    1, null,
                    f.getString("name", " "),
                    fillLore.isEmpty() ? null : fillLore,
                    null, null);
            fill.tooltip(f.getBoolean("tooltip", true));
        }

        DynamicFlags dyn = DynamicFlags.parse(g.getConfigurationSection("dynamic-flags"));
        DynamicFlags purchased = DynamicFlags.parseCommon(g.getConfigurationSection("purchased-flags"), true);
        DynamicPlayers dynPlayers = DynamicPlayers.parse(g.getConfigurationSection("dynamic-players"));
        DynamicRegions dynRegions = DynamicRegions.parse(g.getConfigurationSection("dynamic-regions"));
        Menu menu = new Menu(fileBase, title, rows, update, priority,
                permGroup, phGroup, roleRequired, fill, dyn, purchased, dynPlayers, dynRegions);

        ConfigurationSection btns = g.getConfigurationSection("buttons");
        if (btns != null) {
            int auto = 0;
            for (String key : btns.getKeys(false)) {
                ConfigurationSection b = btns.getConfigurationSection(key);
                if (b == null) {
                    continue;
                }
                Integer slot = null;
                if (b.contains("slot")) {
                    slot = b.getInt("slot");
                }
                if (slot == null) {
                    slot = auto++;
                }
                MenuItem item = new MenuItem(
                        b.getString("material", "STONE"),
                        b.getInt("amount", 1),
                        slot,
                        b.getString("name", " "),
                        b.getStringList("lore").isEmpty() ? null : b.getStringList("lore"),
                        b.getStringList("commands").isEmpty() ? null : b.getStringList("commands"),
                        b.getString("permission", ""),
                        null, null, null, false,
                        b.getString("role-required", ""));
                item.tooltip(b.getBoolean("tooltip", true));
                menu.addButton(slot, item);
            }
        }

        // Слоты под динамические кнопки без dynamic-flags/dynamic-players
        // (например меню рынка): menu-slots: [10,11,...]
        for (String s : g.getStringList("menu-slots")) {
            try {
                menu.extraSlots.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
            }
        }

        ConfigurationSection nav = g.getConfigurationSection("navigation");
        if (nav != null) {
            MenuItem prev = parseNav(nav, "prev", "@page:prev", null);
            MenuItem next = parseNav(nav, "next", "@page:next", null);
            // Поиск/сортировка: команды берутся из YAML (commands), иначе -
            // дефолтные псевдокоманды @flag-search / @flag-sort.
            MenuItem search = parseNav(nav, "search", "@flag-search", null);
            MenuItem sort = parseNav(nav, "sort", "@flag-sort", null);
            menu.setNav(prev, next, search, sort);
        }

        // Команды-открыватели меню (как в DeluxeMenus):
        //   open-commands: [ territoryshop, "ts" ]
        // По /territoryshop меню откроется так же, как и через @menu:<файл>.
        List<String> ocmds = new ArrayList<>();
        for (String s : g.getStringList("open-commands")) {
            String c = s.trim().replaceFirst("^/", "");
            if (!c.isEmpty()) {
                ocmds.add(c.toLowerCase(java.util.Locale.ROOT));
            }
        }
        menu.openCommands = ocmds;

        return menu;
    }

    private static MenuItem parseNav(ConfigurationSection nav, String key, String action, Integer defSlot) {
        ConfigurationSection b = nav.getConfigurationSection(key);
        if (b == null) {
            return null;
        }
        Integer slot = defSlot;
        if (b.contains("slot")) {
            slot = b.getInt("slot");
        }
        List<String> lore = b.getStringList("lore");
        // Команды можно задать в YAML (commands) - иначе дефолтная псевдокоманда.
        List<String> commands = b.getStringList("commands");
        if (commands == null || commands.isEmpty()) {
            commands = List.of(action);
        }
        return new MenuItem(
                b.getString("material", "ARROW"),
                b.getInt("amount", 1),
                slot,
                b.getString("name", " "),
                lore.isEmpty() ? null : lore,
                commands,
                b.getString("permission", ""));
    }

    // ---------- настройки динамических кнопок флагов ----------

    public static class DynamicFlags {
        public final boolean enabled;
        public final List<Integer> slots;
        public final String material;
        public final String name;
        public final List<String> lore;
        public final List<String> commands;
        public final List<String> groups;
        public final List<String> states;
        public final List<String> customStates;
        public final Set<String> ignore;
        public final Map<String, String> materials;
        /** префикс права на флаг: показывается только если игрок имеет <prefix><флаг> */
        public final String permissionPrefix;

        DynamicFlags(boolean enabled, List<Integer> slots, String material, String name,
                     List<String> lore, List<String> commands, List<String> groups,
                     List<String> states, List<String> customStates, Set<String> ignore,
                     Map<String, String> materials, String permissionPrefix) {
            this.enabled = enabled;
            this.slots = slots;
            this.material = material;
            this.name = name;
            this.lore = lore;
            this.commands = commands;
            this.groups = groups;
            this.states = states;
            this.customStates = customStates;
            this.ignore = ignore;
            this.materials = materials;
            this.permissionPrefix = permissionPrefix;
        }

        public static DynamicFlags parse(ConfigurationSection d) {
            return parseCommon(d, d != null && d.getBoolean("enabled", false));
        }

        /** Парсинг без проверки enabled: для purchased-flags, где секция
         *  активна всегда, если присутствует (enabled не требуется). */
        static DynamicFlags parseCommon(ConfigurationSection d, boolean enabled) {
            if (d == null || !enabled) {
                return null;
            }
            List<Integer> slots = new ArrayList<>();
            if (d.isList("slots")) {
                for (String s : d.getStringList("slots")) {
                    try {
                        slots.add(Integer.parseInt(s.trim()));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (slots.isEmpty()) {
                int first = Math.max(0, d.getInt("first-slot", 10));
                int last = Math.min(53, d.getInt("last-slot", 44));
                for (int i = first; i <= last; i++) {
                    slots.add(i);
                }
            }
            if (slots.isEmpty()) {
                slots.add(9);
            }
            List<String> groups = d.getStringList("groups");
            if (groups.isEmpty()) {
                groups = List.of("all");
            }
            Set<String> ignore = new HashSet<>();
            for (String s : d.getStringList("ignore-flags")) {
                ignore.add(s.toLowerCase(Locale.ROOT));
            }
            Map<String, String> materials = new HashMap<>();
            ConfigurationSection ms = d.getConfigurationSection("materials");
            if (ms != null) {
                for (String k : ms.getKeys(false)) {
                    materials.put(k, ms.getString(k, "STONE"));
                }
            }
            // states - цикл значений для StateFlag (ЛКМ вкл/выкл/по умолчанию);
            // custom-states - цикл для НЕ-State флагов (Boolean/Set и т.п.).
            // До сессии 20 yml-ключ states попадал в customStates, а StateFlag
            List<String> states = d.getStringList("states");
            if (states.isEmpty()) {
                states = List.of("allow", "deny");
            }
            List<String> customStates = d.getStringList("custom-states");
            return new DynamicFlags(true, slots,
                    d.getString("material", "MAP"),
                    d.getString("name", "&f{flag-name}"),
                    d.getStringList("lore"),
                    d.getStringList("commands"),
                    groups,
                    states,
                    customStates,
                    ignore, materials,
                    d.getString("flag-permission-prefix", ""));
        }
    }

    // ---------- настройки динамических кнопок игроков ----------

    /**
     * Параметры списка участников в меню (как dynamic-flags, но по игрокам):
     *   slots, material/owner-material/member-material, name ({player}),
     *   lore (PAPI резолвится на КОНКРЕТНОГО игрока) и commands
     */
    public static class DynamicPlayers {
        public final boolean enabled;
        public final List<Integer> slots;
        public final String material;
        public final String ownerMaterial;
        public final String memberMaterial;
        public final String name;
        public final List<String> lore;
        public final List<String> commands;

        DynamicPlayers(boolean enabled, List<Integer> slots, String material,
                       String ownerMaterial, String memberMaterial, String name,
                       List<String> lore, List<String> commands) {
            this.enabled = enabled;
            this.slots = slots;
            this.material = material;
            this.ownerMaterial = ownerMaterial;
            this.memberMaterial = memberMaterial;
            this.name = name;
            this.lore = lore;
            this.commands = commands;
        }

        public static DynamicPlayers parse(ConfigurationSection d) {
            if (d == null || !d.getBoolean("enabled", false)) {
                return null;
            }
            List<Integer> slots = new ArrayList<>();
            if (d.isList("slots")) {
                for (String s : d.getStringList("slots")) {
                    try {
                        slots.add(Integer.parseInt(s.trim()));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (slots.isEmpty()) {
                int first = Math.max(0, d.getInt("first-slot", 10));
                int last = Math.min(53, d.getInt("last-slot", 34));
                for (int i = first; i <= last; i++) {
                    slots.add(i);
                }
            }
            if (slots.isEmpty()) {
                slots.add(9);
            }
            String material = d.getString("material", "GOLD_INGOT");
            return new DynamicPlayers(true, slots, material,
                    d.getString("owner-material", material),
                    d.getString("member-material", material),
                    d.getString("name", "{player}"),
                    d.getStringList("lore"),
                    d.getStringList("commands"));
        }
    }

    // ---------- шаблоны кнопок списка регионов (меню «Мои территории») ----------

    /**
     * Секция dynamic-regions: для меню «Мои территории» позволяют задать
     * РАЗНОЕ содержимое кнопок для регионов-владений (owner) и регионов-участий
     * (member) - материал, название, лор и команды. Если owner/member не заданы,
     * берётся под-секция default (общий запасной шаблон).
     *
     * Плейсхолдеры: {region} {world} {role} {player} {rp-world} {rp-type}
     * %PAPI% просмотрщика также резолвится.
     */
    public static class DynamicRegions {
        public final boolean enabled;
        public final RegionTemplate owner;
        public final RegionTemplate member;
        public final RegionTemplate fallback;

        DynamicRegions(boolean enabled, RegionTemplate owner, RegionTemplate member,
                       RegionTemplate fallback) {
            this.enabled = enabled;
            this.owner = owner;
            this.member = member;
            this.fallback = fallback;
        }

        public static DynamicRegions parse(ConfigurationSection d) {
            if (d == null || !d.getBoolean("enabled", false)) {
                return null;
            }
            return new DynamicRegions(true,
                    RegionTemplate.parse(d.getConfigurationSection("owner")),
                    RegionTemplate.parse(d.getConfigurationSection("member")),
                    RegionTemplate.parse(d.getConfigurationSection("default")));
        }
    }

    /** Один шаблон кнопки региона: материал, название, лор и команды. */
    public static class RegionTemplate {
        public final String material;
        public final String name;
        public final List<String> lore;
        public final List<String> commands;

        RegionTemplate(String material, String name, List<String> lore,
                       List<String> commands) {
            this.material = material;
            this.name = name;
            this.lore = lore;
            this.commands = commands;
        }

        static RegionTemplate parse(ConfigurationSection s) {
            if (s == null) {
                return null;
            }
            return new RegionTemplate(
                    s.getString("material"),
                    s.getString("name"),
                    s.getStringList("lore"),
                    s.getStringList("commands"));
        }
    }
}
