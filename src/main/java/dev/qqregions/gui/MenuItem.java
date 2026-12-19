package dev.qqregions.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.common.collect.ImmutableMultimap;
import dev.qqregions.QQRegions;
import dev.qqregions.util.Msg;
import dev.qqregions.util.Papi;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Кнопка меню. name/lore/commands поддерживают {переменные} контекста,
 * %плейсхолдеры% PlaceholderAPI и подмену значений через replace.yml.
 */
public class MenuItem {

    private static final Pattern PH = Pattern.compile("%([^%]+)%");

    private final String material;
    private final int amount;
    private final Integer slot;
    private final String name;
    private final List<String> lore;
    private final List<String> commands;
    private final String permission;
    /** Требуемая роль для показа кнопки (owner/member/other); "" = любая.
     *  Админ (qqregions.admin) и операторы видят кнопку при любой роли. */
    private final String roleRequired;
    /** tooltip: false - убрать всплывающее окно у конкретной кнопки
     *  (например у фона из стекла). По умолчанию тултип показывается. */
    private boolean tooltip = true;
    /** UUID игрока для PLAYER_HEAD: при сборке кнопки подставляется голова
     *  скина этого игрока (через SkullResolver - кэш, без спама к Mojang). */
    private String ownerUuid;
    /** Ник игрока для PLAYER_HEAD - подсказка резолверу для источников скина
     *  по нику (SkinsRestorer по нику, Mojang по нику для offline-UUID). */
    private String ownerName;
    /** Base64-текстура кастомного скина для PLAYER_HEAD (одинаковая для всех;
     *  приоритетнее ownerUuid). */
    private String skinTexture;

    /** Имя флага для динамических кнопок, null для статичных. */
    private final String flag;
    /** Группа флага: all / members / owners / ... (null = не динамическая). */
    private final String group;
    private final List<String> states;
    private final boolean stateFlag;

    public MenuItem(String material, int amount, Integer slot, String name,
                    List<String> lore, List<String> commands, String permission) {
        this(material, amount, slot, name, lore, commands, permission, null, null, null, false, null);
    }

    public MenuItem(String material, int amount, Integer slot, String name,
                    List<String> lore, List<String> commands, String permission,
                    String flag, String group, List<String> states, boolean stateFlag) {
        this(material, amount, slot, name, lore, commands, permission, flag, group, states, stateFlag, null);
    }

    public MenuItem(String material, int amount, Integer slot, String name,
                    List<String> lore, List<String> commands, String permission,
                    String flag, String group, List<String> states, boolean stateFlag,
                    String roleRequired) {
        this.material = material;
        this.amount = amount;
        this.slot = slot;
        this.name = name;
        this.lore = lore;
        this.commands = commands;
        this.permission = permission;
        this.roleRequired = roleRequired;
        this.flag = flag;
        this.group = group;
        this.states = states;
        this.stateFlag = stateFlag;
    }

    public Integer slot() {
        return slot;
    }

    public List<String> commands() {
        return commands;
    }

    public String permission() {
        return permission;
    }

    public String roleRequired() {
        return roleRequired;
    }

    /** true, если кнопку можно показывать игроку: роль совпадает или админ/оператор. */
    public boolean visible(String role, boolean isAdmin) {
        if (roleRequired == null || roleRequired.trim().isEmpty()) {
            return true;
        }
        if (isAdmin) {
            return true;
        }
        return roleRequired.trim().equalsIgnoreCase(role == null ? "" : role);
    }

    public boolean isDynamic() {
        return flag != null;
    }

    public String flag() {
        return flag;
    }

    public String group() {
        return group;
    }

    public List<String> states() {
        return states;
    }

    public boolean isStateFlag() {
        return stateFlag;
    }

    /** tooltip: false - скрыть тултип у этой кнопки (setHideTooltip). */
    public MenuItem tooltip(boolean tooltip) {
        this.tooltip = tooltip;
        return this;
    }

    public boolean tooltip() {
        return tooltip;
    }

    /** Поставить голову игрока (для PLAYER_HEAD): скин по UUID игрока. */
    public MenuItem ownerUuid(String ownerUuid) {
        this.ownerUuid = ownerUuid;
        return this;
    }

    /** Задать ник игрока для PLAYER_HEAD (подсказка резолверу скинов по нику). */
    public MenuItem ownerName(String ownerName) {
        this.ownerName = ownerName;
        return this;
    }

    /** Поставить одинаковую кастомную текстуру скина головы для всех кнопок
     *  (для PLAYER_HEAD; приоритетнее ownerUuid). */
    public MenuItem skinTexture(String base64) {
        this.skinTexture = base64;
        return this;
    }

    /** Собрать физический предмет с применением контекста и замен.
     *
     *  material поддерживает синтаксис DeluxeMenus:
     *  - обычное имя (STONE, water_bottle, air);
     *    PLAYER_HEAD (uuid через ownerUuid для динамических кнопок);
     *  - placeholder-<заполнитель> (префикс-форма, {..}/%..% обрабатываются так же);
     *  - живой предмет игрока: main_hand, off_hand, armor_helmet/chestplate/
     *    leggings/boots (показывается как есть, без имени/лора кнопки). */
    public ItemStack build(QQRegions plugin, Player player, Map<String, String> ctx) {
        String raw = material == null ? "" : process(plugin, player, ctx, material).trim();
        String key = raw.toLowerCase(Locale.ROOT);

        // "Живой" предмет руки/слота брони игрока - как в DeluxeMenus.
        if (key.equals("main_hand") || key.equals("off_hand") || key.startsWith("armor_")) {
            return liveItem(player, key);
        }
        if (key.startsWith("placeholder-")) {
            raw = raw.substring("placeholder-".length()).trim();
            key = raw.toLowerCase(Locale.ROOT);
        }

        // Головы (синтаксис DeluxeMenus).
        if (key.startsWith("head-")) {
            String hn = raw.substring(5).trim();
            return buildHead(plugin, player, ctx, uuidForName(hn), hn, null);
        }
        if (key.startsWith("basehead-")) {
            return buildHead(plugin, player, ctx, null, null, raw.substring(9).trim());
        }
        if (key.startsWith("texture-")) {
            return buildHead(plugin, player, ctx, null, null, textureIdToBase64(raw.substring(8).trim()));
        }
        if (key.startsWith("hdb-")) {
            return buildHead(plugin, player, ctx, null, null, hdbBase64(plugin, raw.substring(4).trim()));
        }

        // UUID берётся из строки либо из ownerUuid (динамические кнопки).
        String ownerUu = ownerUuid;
        if (key.startsWith("player_head:")) {
            ownerUu = raw.substring("player_head:".length()).trim();
            raw = "PLAYER_HEAD";
            key = "player_head";
        }
        if (key.equals("player_head")) {
            UUID uuid = null;
            if (ownerUu != null && !ownerUu.isEmpty()) {
                try {
                    uuid = UUID.fromString(ownerUu);
                } catch (Throwable ignored) {
                    // Невалидный UUID - без скина.
                }
            }
            return buildHead(plugin, player, ctx, uuid, ownerName,
                    skinTexture == null || skinTexture.isEmpty() ? null : skinTexture);
        }

        Material m = Material.matchMaterial(raw);
        // Защита от материалов-блоков, которые не являются предметами
        // (например FROSTED_ICE, ENDER_CHEST и т.п.) - иначе весь рендер
        // меню падает с IllegalArgumentException.
        if (m == null || !m.isItem()) {
            if (plugin != null) {
                plugin.getLogger().warning("MenuItem: материал \"" + raw + "\" не является предметом, заменён на STONE");
            }
            m = Material.STONE;
        }
        ItemStack item = new ItemStack(m, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            decorate(item, meta, plugin, player, ctx);
        }
        return item;
    }

    /** Одинаковая сборка любой кнопки-головы: скин по UUID (резолвер/кэш),
     *  поверх - кастомная Base64-текстура (при заданной), затем имя/лор.
     *  name - подсказка-ник для источников скина по нику (может быть null). */
    private ItemStack buildHead(QQRegions plugin, Player player, Map<String, String> ctx,
                                UUID uuid, String name, String base64) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (uuid != null && meta instanceof SkullMeta sm) {
                try {
                    plugin.skulls().applyHead(sm, uuid, name);
                } catch (Throwable ignored) {
                    // Невалидный UUID - без скина.
                }
            }
            if (base64 != null && !base64.isEmpty() && meta instanceof SkullMeta sm) {
                applyHeadTexture(sm, uuid, base64);
            }
            decorate(item, meta, plugin, player, ctx);
        }
        return item;
    }

    /** Имя/лор/флаги кнопки поверх уже готового meta (сам скин головы
     *  проставляется снаружи - в buildHead, см. SkullResolver). */
    private void decorate(ItemStack item, ItemMeta meta, QQRegions plugin,
                          Player player, Map<String, String> ctx) {
        hideVanillaTooltip(meta);
        if (!tooltip) {
            try {
                meta.setHideTooltip(true);
            } catch (Throwable ignored) {
                // Старый/неpaper API без setHideTooltip - просто оставляем тултип.
            }
        }
        meta.displayName(noItalic(Msg.color(process(plugin, player, ctx, name == null ? "" : name))));
        List<Component> lines = new ArrayList<>();
        if (lore != null) {
            for (String l : lore) {
                if (l == null || l.isEmpty()) {
                    lines.add(Component.empty());
                    continue;
                }
                // После Papi/replace в строке могут оказаться \n (например
                // {groups-list}); каждую физическую строку лора делим отдельно.
                String processed = process(plugin, player, ctx, l);
                for (String seg : processed.split("\n", -1)) {
                    if (seg.isEmpty()) {
                        lines.add(Component.empty());
                    } else {
                        lines.add(noItalic(Msg.color(seg)));
                    }
                }
            }
        }
        meta.lore(lines);
        item.setItemMeta(meta);
    }

    /** Скрыть на кнопках меню ванильные "чистые" инфо-строки: атрибуты
     *  ("Когда в ведущей руке: +N урона" и т.п.), броню, краситель
     *  и "прочие" доп. строки. HIDE_ATTRIBUTES по одной причине
     *  (1.21.5+/26.x) не всегда скрывает дефолтный attribute_modifiers
     *  инструментов/брони, поэтому дополнительно чистим сам компонент.
     *  Оставляем лор - он нужен для описания: на предметах/руке/броне его нет. */
    public static void hideVanillaTooltip(ItemMeta meta) {
        if (meta == null) {
            return;
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_DYE,
                ItemFlag.HIDE_ARMOR_TRIM, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        try {
            meta.setAttributeModifiers(ImmutableMultimap.of());
        } catch (Throwable ignored) {
            // Старый/нестандартный API - остаётся только HIDE_ATTRIBUTES.
        }
    }

    /** Проверяет, является ли материал "живым" предметом из экипировки игрока
     *  (main_hand/off_hand/armor_*); остальное - air. Показывается как есть,
     *  без имени/лора кнопки. */
    private static ItemStack liveItem(Player player, String key) {
        if (player == null) {
            return new ItemStack(Material.AIR);
        }
        ItemStack src = switch (key) {
            case "main_hand" -> player.getInventory().getItemInMainHand();
            case "off_hand" -> player.getInventory().getItemInOffHand();
            case "armor_helmet" -> player.getInventory().getHelmet();
            case "armor_chestplate" -> player.getInventory().getChestplate();
            case "armor_leggings" -> player.getInventory().getLeggings();
            case "armor_boots" -> player.getInventory().getBoots();
            default -> null;
        };
        if (src == null || src.getType().isAir()) {
            return new ItemStack(Material.AIR);
        }
        return src.clone();
    }

    private static final Pattern OFFLINE_UUID_PREFIX =
            Pattern.compile("^0{0,8}-?0{0,4}-?0{0,4}-?0{0,4}-?0{0,12}$");

    /** Оффлайн-UUID (version-3 от "OfflinePlayer:<name>") для ника. */
    public static UUID offlineUuidForName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** head-<ник>: UUID игрока для головы (ника нет -> невалидный UUID). */
    public static UUID uuidForName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(name);
        if (off != null) {
            UUID u = off.getUniqueId();
            // Оффлайн-UUID из кэша считаем ненадёжным (часто у лицензионного
            // игрока после перехода на online-mode остаётся оффлайн-кэш).
            // Возвращаем null, чтобы скин резолвился по нику/через API.
            if (off.isOnline() || !OFFLINE_UUID_PREFIX.matcher(u.toString()).matches()) {
                return u;
            }
        }
        try {
            return Bukkit.getOfflinePlayer(name).getUniqueId();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** texture-<id>: по ID текстуры Mineskin строит Base64 properties-значение. */
    private static String textureIdToBase64(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        String url = "http://textures.minecraft.net/texture/" + id.trim();
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"" + url + "\"}}}";
        return java.util.Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /** hdb-<id>: достаёт Base64-текстуру из HeadDatabase (если плагин установлен). */
    private static String hdbBase64(QQRegions plugin, String id) {
        if (plugin == null || id == null || id.isBlank()) {
            return null;
        }
        try {
            org.bukkit.plugin.Plugin hdb = Bukkit.getPluginManager().getPlugin("HeadDatabase");
            if (hdb == null || !hdb.isEnabled()) {
                return null;
            }
            Object api = hdb.getClass().getMethod("getAPI").invoke(hdb);
            Object b64 = api.getClass().getMethod("getBase64", String.class).invoke(api, id.trim());
            return b64 instanceof String s && !s.isBlank() ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Применяет Base64-текстуру к голове без внешних зависимостей и без NMS.
     *  Совместимо с Paper/Spigot: createProfile + setProperty + SkullMeta#setPlayerProfile.
     *  Для uuid == null (basehead-/texture-/hdb-) используется стабильный UUID из base64. */
    public static void applyHeadTexture(SkullMeta meta, UUID owner, String base64) {
        if (meta == null || base64 == null || base64.isEmpty()) {
            return;
        }
        if (owner == null) {
            owner = UUID.nameUUIDFromBytes(base64.getBytes(StandardCharsets.UTF_8));
        }
        // Основной путь - paper/spigot profile API.
        try {
            PlayerProfile profile = Bukkit.createProfile(owner);
            profile.setProperty(new ProfileProperty("textures", base64));
            meta.setPlayerProfile(profile);
            return;
        } catch (Throwable ignored) {
            // Fallback ниже.
        }
        // Fallback через reflection (GameProfile + Property "textures").
        try {
            Class<?> gpClass = Class.forName("com.mojang.authlib.GameProfile");
            Object gp = gpClass.getConstructor(UUID.class, String.class)
                    .newInstance(owner, "qqregions");
            Class<?> propClass = Class.forName("com.mojang.authlib.properties.Property");
            Object prop = propClass.getConstructor(String.class, String.class)
                    .newInstance("textures", base64);
            Object props = gpClass.getMethod("getProperties").invoke(gp);
            props.getClass().getMethod("put", Object.class, Object.class).invoke(props, "textures", prop);
            java.lang.reflect.Field f = meta.getClass().getDeclaredField("profile");
            f.setAccessible(true);
            f.set(meta, gp);
        } catch (Throwable ignored) {
            // Не удалось применить кастомную текстуру.
        }
    }

    /** Отключает курсив у компонента (ванильный лор/имя по умолчанию курсивные). */
    public static Component noItalic(Component component) {
        if (component == null) {
            return Component.empty();
        }
        return component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

        /** Обрабатывает текст: подставляет {key}, плейсхолдеры PAPI и применяет replace.yml. */
    public static String process(QQRegions plugin, org.bukkit.OfflinePlayer player, Map<String, String> ctx, String text) {
        String out = text == null ? "" : text;
        if (ctx != null) {
            for (Map.Entry<String, String> e : ctx.entrySet()) {
                out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
            }
        }
        out = Papi.set(player, out);
        return plugin != null ? plugin.replace().apply(out) : out;
    }
}
