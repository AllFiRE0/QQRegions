package dev.qqregions.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.qqregions.QQRegions;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.meta.SkullMeta;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Кэш скинов игроков для голов PLAYER_HEAD + медленный асинхронный дофетч.
 *
 * Прямой SkullMeta#setOwningPlayer(OfflinePlayer) делает HTTP-запрос к Mojang
 * на КАЖДОГО игрока на КАЖДУЮ перерисовку меню: список участников с 50+ головами
 * и автообновлением раз в секунду (update_interval) давал тысячи запросов и
 * рейт-лимит 429 (спам в консоль "Couldn't look up profile properties").
 *
 * Здесь головы собираются из КЭША (синхронно, без сети) — сборка меню никогда не
 * блокируется, а скин приходит из очереди и подхватывается следующей перерисовкой.
 * Источники скина (по порядку, первый непустой выигрывает):
 *   1. живой профиль ОНЛАЙН-игрока (мгновенно, без сети);
 *   2. кэш в памяти/на диске (skins-cache.yml, переживает рестарт/релоад);
 *   3. SkinsRestorer (локально, без сети и лимитов): по UUID и, если нужно,
 *      по НИКУ (getSkinForPlayer) — спасает offline-mode, где UUID нет у Mojang;
 *   4. Mojang sessionserver по UUID — для премиум-UUID (version==4);
 *   5. Mojang по НИКУ: api.mojang.com/users/profiles/minecraft/<ник> -> премиум
 *      UUID -> sessionserver. Только для offline-UUID (version==3) и только если
 *      включён player-search.name-lookup. Так offline-игрок получает скин по
 *      своему премиум-нику.
 *
 * Защита от спама и тормозов:
 *   - ровно maxInFlight одновременных запросов и пауза requestGapMs между
 *     СТАРТАМИ (config player-search.texture-parallel / texture-request-gap-ms);
 *   - отдельная, более длинная пауза (NAME_LOOKUP_GAP_MS) между запросами к
 *     api.mojang.com (у него строже лимит, чем у sessionserver);
 *   - при 429 (rate-limit) — долгий откат (30 с) и повтор;
 *   - при временной ошибке (нет сети/5xx) — повтор с откатом 2 мин (не «навсегда»,
 *     иначе голова оставалась бы пустой «до перезапуска»);
 *   - «ответ получен, скина нет» (404 профиля/ника) — помечается как окончательный
 *     и до перезапуска не перезапрашивается;
 *   - пауза между сохранениями кэша на диск — не чаще 5 с, запись асинхронная.
 */
public final class SkullResolver implements Listener {

    /** Пауза между стартами запросов к session-серверу, мс (из конфига). */
    private long requestGapMs = 300L;
    /** Сколько запросов скинов может идти одновременно (4 по умолчанию). */
    private int maxInFlight = 4;
    /** Доп. пауза после рейт-лимита, мс. */
    private static final long RATE_LIMIT_GAP_MS = 30000L;
    /** Откат перед повтором при временной ошибке (нет сети/5xx), мс. */
    private static final long TRANSIENT_RETRY_MS = 120000L;
    /** Минимальная пауза между запросами к api.mojang.com (по нику), мс. */
    private static final long NAME_LOOKUP_GAP_MS = 1100L;
    /** Минимальная пауза между сохранениями кэша на диск, мс. */
    private static final long SAVE_MIN_GAP_MS = 5000L;
    private static final String USER_AGENT = "QQRegions skull-resolver";
    /** Base64-текстура («value» свойства textures) — сплошные A-Za-z0-9+/=
     *  до закрывающей кавычки; завершающий символ не требует, т.к. длинная. */
    private static final Pattern TEXTURE_VALUE =
            Pattern.compile("\"value\"\\s*:\\s*\"([A-Za-z0-9+/=]+)");
    /** id из ответа api.mojang.com/users/profiles/minecraft (32 hex-символа). */
    private static final Pattern MOJANG_ID =
            Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");

    private static final class Skinned {
        final String base64;
        final long at;

        Skinned(String base64, long at) {
            this.base64 = base64;
            this.at = at;
        }
    }

    /** Заявка на дофетч: UUID-ключ кэша + подсказка-ник (для источников по нику). */
    private static final class Req {
        final UUID uuid;
        final String name;

        Req(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }

    /** Итог запроса скина. base64="" — профиль без скина (окончательно); null — ошибка. */
    private static final class Fetched {
        final String base64;
        final boolean rateLimited;
        final boolean ok;

        Fetched(String base64, boolean rateLimited, boolean ok) {
            this.base64 = base64;
            this.rateLimited = rateLimited;
            this.ok = ok;
        }
    }

    /** Итог поиска UUID по нику (api.mojang.com). uuid="" — ник не найден. */
    private static final class NameLookup {
        final String uuid;
        final boolean rateLimited;
        final boolean ok;

        NameLookup(String uuid, boolean rateLimited, boolean ok) {
            this.uuid = uuid;
            this.rateLimited = rateLimited;
            this.ok = ok;
        }
    }

    private final Map<UUID, Skinned> skins = new ConcurrentHashMap<>();
    /** uuid -> последний известный ник (для источников/повторов по нику). */
    private final Map<UUID, String> knownNames = new ConcurrentHashMap<>();
    /** нижний регистр ника -> премиум-UUID ("" = ник у Mojang не найден). */
    private final Map<String, String> nameToUuid = new ConcurrentHashMap<>();
    private final Deque<Req> pending = new ArrayDeque<>();
    /** UUID, уже стоящие в очереди (чтобы не поставить дважды). */
    private final java.util.Set<UUID> pendingSet = ConcurrentHashMap.newKeySet();
    /** UUID, уже взятые в работу (в полёте). */
    private final java.util.Set<UUID> inFlightSet = ConcurrentHashMap.newKeySet();
    /** UUID, по которым скина точно нет: до перезапуска не перезапрашиваем. */
    private final java.util.Set<UUID> failed = ConcurrentHashMap.newKeySet();
    /** UUID -> время, раньше которого повторять временно неудачный запрос нельзя. */
    private final Map<UUID, Long> retryAt = new ConcurrentHashMap<>();
    private final QQRegions plugin;

    // --- SkinsRestorer (опционально, только рефлексия — нет compile-зависимости) ---
    private Object srStorage;
    private java.lang.reflect.Method srGet2;       // getSkinForPlayer(UUID, String)
    private java.lang.reflect.Method srGetUuid;    // getSkinOfPlayer(UUID) / getSkinForPlayer(UUID)
    private java.lang.reflect.Method srGetName;    // getSkinForPlayer(String)
    private java.lang.reflect.Method srSkinValue;  // SkinProperty.getValue()
    private boolean srAvailable;

    private final Object nameLock = new Object();
    private long lastUserNameLookup = 0;

    private int inFlight = 0;
    private long lastRequest = 0;
    private volatile boolean dirty = false;
    private volatile boolean nameDirty = false;
    private long lastSave = 0;

    public SkullResolver(QQRegions plugin) {
        this.plugin = plugin;
        loadCache();
        hookSkinsRestorer();
    }

    /** Обновить паузу/параллельность из конфига (при релоаде). */
    public void reload() {
        requestGapMs = Math.max(20L, plugin.config().playerSearchTextureGapMs());
        maxInFlight = Math.max(1, plugin.config().playerSearchTextureParallel());
        hookSkinsRestorer();
    }

    /** Подключиться к SkinsRestorer через рефлексию (если есть и разрешён в
     *  config). Любая ошибка/отсутствие — просто отключаем хук. */
    private void hookSkinsRestorer() {
        srStorage = null;
        srGet2 = null;
        srGetUuid = null;
        srGetName = null;
        srSkinValue = null;
        srAvailable = false;
        try {
            if (!plugin.config().playerSearchSkinsRestorer()) {
                return;
            }
            if (Bukkit.getPluginManager().getPlugin("SkinsRestorer") == null) {
                return;
            }
            Class<?> provider = Class.forName("net.skinsrestorer.api.SkinsRestorerProvider");
            Object api = provider.getMethod("get").invoke(null);
            if (api == null) {
                return;
            }
            Class<?> srClass = Class.forName("net.skinsrestorer.api.SkinsRestorer");
            Object storage = srClass.getMethod("getPlayerStorage").invoke(api);
            if (storage == null) {
                return;
            }
            Class<?> psClass = Class.forName("net.skinsrestorer.api.storage.PlayerStorage");
            this.srGet2 = tryMethod(psClass, "getSkinForPlayer", UUID.class, String.class);
            this.srGetName = tryMethod(psClass, "getSkinForPlayer", String.class);
            this.srGetUuid = tryMethod(psClass, "getSkinOfPlayer", UUID.class);
            if (this.srGetUuid == null) {
                this.srGetUuid = tryMethod(psClass, "getSkinForPlayer", UUID.class);
            }
            java.lang.reflect.Method getValue = null;
            try {
                getValue = Class.forName("net.skinsrestorer.api.property.SkinProperty")
                        .getMethod("getValue");
            } catch (Throwable ignored) {
                // другой API — скина из SR просто не будет
            }
            if (getValue == null || (srGet2 == null && srGetUuid == null && srGetName == null)) {
                return;
            }
            this.srStorage = storage;
            this.srSkinValue = getValue;
            this.srAvailable = true;
        } catch (Throwable ignored) {
            srStorage = null;
            srGet2 = null;
            srGetUuid = null;
            srGetName = null;
            srSkinValue = null;
            srAvailable = false;
        }
    }

    private static java.lang.reflect.Method tryMethod(Class<?> c, String name, Class<?>... args) {
        try {
            return c.getMethod(name, args);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Поставить голову игрока на SkullMeta (синхронно, при сборке меню):
     *  онлайн — актуальный скин из профиля; иначе из кэша (при необходимости
     *  ставится в очередь перепроверки); нет скина — простая голова + запрос.
     *  name — подсказка-ник (может быть null), нужна источнику по нику. */
    public void applyHead(SkullMeta meta, UUID uuid, String name) {
        if (uuid == null) {
            return;
        }
        if (name != null && !name.isEmpty()) {
            knownNames.put(uuid, name);
        }
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            String b64 = texturesOf(online.getPlayerProfile());
            if (b64 != null) {
                knownNames.put(uuid, online.getName());
                skins.put(uuid, new Skinned(b64, System.currentTimeMillis()));
                dirty = true;
                setHead(meta, uuid, b64);
                return;
            }
        }
        Skinned sk = skins.get(uuid);
        if (sk != null) {
            setHead(meta, uuid, sk.base64);
            long maxAge = plugin.config().playerSearchTextureRefreshMs();
            if (maxAge > 0 && System.currentTimeMillis() - sk.at >= maxAge) {
                // скин мог устареть — перепроверить, не снимая старый
                enqueue(uuid, name, true);
            }
            return;
        }
        setHead(meta, uuid, null);
        enqueue(uuid, name, false);
    }

    /** Base64-текстура из живого paper-профиля игрока (свойство "textures").
     *  В Leaf getProperties() возвращает МНОЖЕСТВО ProfileProperty, а не Map —
     *  ищем по имени. */
    private static String texturesOf(PlayerProfile profile) {
        try {
            for (ProfileProperty p : profile.getProperties()) {
                if ("textures".equals(p.getName())) {
                    return p.getValue();
                }
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    private void setHead(SkullMeta meta, UUID uuid, String base64) {
        if (base64 == null || base64.isEmpty()) {
            return; // default-голова; настоящий скин придёт из кэша на следующей перерисовке
        }
        MenuItem.applyHeadTexture(meta, uuid, base64);
    }

    private void enqueue(UUID uuid, String name, boolean allowRefresh) {
        if (uuid == null) {
            return;
        }
        if (name != null && !name.isEmpty()) {
            knownNames.put(uuid, name);
        }
        if (pendingSet.contains(uuid) || inFlightSet.contains(uuid)) {
            return;
        }
        if (!allowRefresh && failed.contains(uuid)) {
            return;
        }
        Long r = retryAt.get(uuid);
        if (r != null && System.currentTimeMillis() < r) {
            return;
        }
        pendingSet.add(uuid);
        pending.add(new Req(uuid, name));
    }

    /** Вызывается из тикера плагина: поддерживает до maxInFlight одновременных
     *  запросов с паузой requestGapMs между стартами. Пустая очередь / предел —
     *  сразу выход. */
    public void poll() {
        maybeSave();
        if (pending.isEmpty() || inFlight >= maxInFlight) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastRequest < requestGapMs) {
            return;
        }
        final Req req = pending.poll();
        if (req == null) {
            return;
        }
        pendingSet.remove(req.uuid);
        if (inFlightSet.contains(req.uuid)) {
            return;
        }
        inFlight++;
        inFlightSet.add(req.uuid);
        lastRequest = now;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Fetched f = fetch(req.uuid, req.name);
            try {
                Bukkit.getScheduler().runTask(plugin, () -> finish(req.uuid, f));
            } catch (Throwable ignored) {
                // плагин уже выгружается — сброс в finish() не обязателен
            }
        });
    }

    /** Поток вне main: сначала локальный SkinsRestorer, затем (для премиум-UUID)
     *  HTTP к Mojang; для offline-UUID — поиск премиум-UUID по нику. */
    private Fetched fetch(UUID uuid, String name) {
        if (srAvailable) {
            String b = srTexture(uuid, name);
            if (b != null && !b.isEmpty()) {
                return new Fetched(b, false, true);
            }
        }
        if (name == null || name.isEmpty()) {
            name = knownNames.get(uuid);
        }
        if (uuid.version() == 4) {
            return fetchTexture(uuid);
        }
        if (plugin.config().playerSearchNameLookup()) {
            return fetchTextureByName(uuid, name);
        }
        // offline-mode без резолва по нику: у Mojang такого UUID нет — не тратим запрос
        return new Fetched("", false, true);
    }

    /** offline-UUID: узнать премиум-UUID по нику (api.mojang.com) и взять его скин.
     *  Успешный/негативный результат ник->uuid кэшируется (в т.ч. на диске). */
    private Fetched fetchTextureByName(UUID uuid, String name) {
        if (name == null || name.isEmpty()) {
            return new Fetched("", false, true);
        }
        String lname = name.toLowerCase(Locale.ROOT);
        String cached = nameToUuid.get(lname);
        if (cached != null) {
            return cached.isEmpty() ? new Fetched("", false, true)
                    : fetchTexture(safeUuid(cached));
        }
        NameLookup nl = lookupName(name);
        if (nl.rateLimited) {
            return new Fetched(null, true, false);
        }
        if (!nl.ok) {
            return new Fetched(null, false, false); // временно (нет сети и т.п.)
        }
        if (nl.uuid == null || nl.uuid.isEmpty()) {
            nameToUuid.put(lname, "");
            nameDirty = true;
            return new Fetched("", false, true);
        }
        nameToUuid.put(lname, nl.uuid);
        nameDirty = true;
        UUID premium = safeUuid(nl.uuid);
        if (premium == null) {
            return new Fetched("", false, true);
        }
        return fetchTexture(premium);
    }

    private static UUID safeUuid(String s) {
        try {
            return UUID.fromString(s);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Текстура из локального хранилища SkinsRestorer (без сети): по UUID+нику,
     *  затем по UUID, затем по нику — что доступно в этой версии API. */
    private String srTexture(UUID uuid, String name) {
        if (srStorage == null) {
            return null;
        }
        if (srGet2 != null && name != null && !name.isEmpty()) {
            String v = srInvoke(srGet2, uuid, name);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        if (srGetUuid != null) {
            String v = srInvoke(srGetUuid, uuid);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        if (srGetName != null && name != null && !name.isEmpty()) {
            String v = srInvoke(srGetName, name);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    private String srInvoke(java.lang.reflect.Method m, Object... args) {
        try {
            Object opt = m.invoke(srStorage, args);
            if (opt instanceof java.util.Optional<?> o && o.isPresent()) {
                return (String) srSkinValue.invoke(o.get());
            }
        } catch (Throwable ignored) {
            // любая несовместимость API — просто нет локального скина
        }
        return null;
    }

    /** Запрос к sessionserver.mojang.com (поток вне main). */
    private static Fetched fetchTexture(UUID uuid) {
        if (uuid == null) {
            return new Fetched("", false, true);
        }
        String hex = uuid.toString().replace("-", "");
        HttpURLConnection conn = null;
        try {
            URL u = new URL("https://sessionserver.mojang.com/session/minecraft/profile/"
                    + hex);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code == 429) {
                return new Fetched(null, true, false);
            }
            if (code == 204 || code == 404) {
                return new Fetched("", false, true); // профиля нет
            }
            if (code != 200) {
                return new Fetched(null, false, false);
            }
            try (InputStream in = conn.getInputStream()) {
                String body = new String(readAll(in), StandardCharsets.UTF_8);
                String b64 = textureValueOf(body);
                return new Fetched(b64 == null ? "" : b64, false, true);
            }
        } catch (Throwable ignored) {
            return new Fetched(null, false, false);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** Поиск премиум-UUID по нику: api.mojang.com/users/profiles/minecraft/<ник>.
     *  Между запросами держится пауза NAME_LOOKUP_GAP_MS (у эндпоинта строже
     *  лимит, чем у sessionserver). Если пауза не вышла — вернёт "не ок"
     *  (временная ошибка) — запрос повторится позже. */
    private NameLookup lookupName(String name) {
        synchronized (nameLock) {
            long now = System.currentTimeMillis();
            if (now - lastUserNameLookup < NAME_LOOKUP_GAP_MS) {
                return new NameLookup(null, false, false);
            }
            lastUserNameLookup = now;
        }
        HttpURLConnection conn = null;
        try {
            String enc = URLEncoder.encode(name, "UTF-8");
            URL u = new URL("https://api.mojang.com/users/profiles/minecraft/" + enc);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code == 429) {
                return new NameLookup(null, true, false);
            }
            if (code == 204 || code == 404) {
                return new NameLookup("", false, true); // ник не найден
            }
            if (code != 200) {
                return new NameLookup(null, false, false);
            }
            try (InputStream in = conn.getInputStream()) {
                String body = new String(readAll(in), StandardCharsets.UTF_8);
                Matcher m = MOJANG_ID.matcher(body);
                if (m.find()) {
                    return new NameLookup(dashify(m.group(1)), false, true);
                }
                return new NameLookup("", false, true);
            }
        } catch (Throwable ignored) {
            return new NameLookup(null, false, false);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 32 hex-символа -> каноничный UUID со дефисами. */
    private static String dashify(String hex) {
        if (hex == null || hex.length() != 32) {
            return null;
        }
        return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-"
                + hex.substring(12, 16) + "-" + hex.substring(16, 20) + "-"
                + hex.substring(20, 32);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /** "value" свойства textures из JSON ответа sessionserver (без JSON-библиотеки).
     *  Значение — Base64 длиной до нескольких тысяч символов, поэтому окно поиска
     *  с запасом, а паттерн захватывает до кавычки/запятой. */
    private static String textureValueOf(String body) {
        int cursor = 0;
        while (cursor < body.length()) {
            int idx = body.indexOf("\"textures\"", cursor);
            if (idx < 0) {
                return null;
            }
            int start = Math.max(0, idx - 100);
            int end = Math.min(body.length(), idx + 8000);
            Matcher m = TEXTURE_VALUE.matcher(body.substring(start, end));
            if (m.find()) {
                return m.group(1);
            }
            cursor = idx + 10;
        }
        return null;
    }

    private void finish(UUID uuid, Fetched f) {
        if (inFlight > 0) {
            inFlight--;
        }
        inFlightSet.remove(uuid);
        if (f.ok && f.base64 != null && !f.base64.isEmpty()) {
            skins.put(uuid, new Skinned(f.base64, System.currentTimeMillis()));
            failed.remove(uuid);
            retryAt.remove(uuid);
            dirty = true;
        } else if (f.ok) {
            // ответ получен, но скина нет (профиль без текстур/ник не найден) —
            // помечаем окончательно, чтобы не зацикливаться
            if (!skins.containsKey(uuid)) {
                failed.add(uuid);
                retryAt.remove(uuid);
            }
        } else if (f.rateLimited) {
            // 429 — жёсткая пауза, потом повтор (UUID возвращаем в очередь)
            lastRequest = System.currentTimeMillis() + RATE_LIMIT_GAP_MS;
            requeue(uuid);
        } else {
            // временная ошибка (нет сети/5xx) — повторим позже, не «навсегда»
            retryAt.put(uuid, System.currentTimeMillis() + TRANSIENT_RETRY_MS);
        }
    }

    private void requeue(UUID uuid) {
        if (failed.contains(uuid) || pendingSet.contains(uuid) || inFlightSet.contains(uuid)) {
            return;
        }
        pendingSet.add(uuid);
        pending.add(new Req(uuid, knownNames.get(uuid)));
    }

    /** Игрок вошёл: если в живом профиле уже есть текстуры — пишем их в кэш
     *  сразу (не удаляя старый на случай, если профиль ещё не загрузил их —
     *  иначе голова «мигает» пустой до следующей перерисовки меню). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        String b64 = texturesOf(p.getPlayerProfile());
        knownNames.put(p.getUniqueId(), p.getName());
        if (b64 != null) {
            skins.put(p.getUniqueId(), new Skinned(b64, System.currentTimeMillis()));
            dirty = true;
        }
    }

    // --- персистентность кэша (skins-cache.yml) ---

    private File cacheFile() {
        return new File(plugin.getDataFolder(), "skins-cache.yml");
    }

    private void loadCache() {
        try {
            File f = cacheFile();
            if (!f.isFile()) {
                return;
            }
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            ConfigurationSection sec = y.getConfigurationSection("skins");
            if (sec != null) {
                for (String k : sec.getKeys(false)) {
                    try {
                        UUID u = UUID.fromString(k);
                        String v = sec.getString(k + ".value");
                        long at = sec.getLong(k + ".at", 0L);
                        if (v != null && !v.isEmpty()) {
                            skins.put(u, new Skinned(v, at));
                        }
                    } catch (Throwable ignored) {
                        // битая запись — пропускаем
                    }
                }
            }
            ConfigurationSection nm = y.getConfigurationSection("nameuuid");
            if (nm != null) {
                for (String k : nm.getKeys(false)) {
                    try {
                        nameToUuid.put(k.toLowerCase(Locale.ROOT), nm.getString(k, ""));
                    } catch (Throwable ignored) {
                        // битая запись — пропускаем
                    }
                }
            }
        } catch (Throwable ignored) {
            // нет файла/битый YAML — стартуем с пустым кэшем
        }
    }

    private void maybeSave() {
        if (!dirty && !nameDirty) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSave < SAVE_MIN_GAP_MS) {
            return;
        }
        lastSave = now;
        saveAsync();
    }

    private void saveAsync() {
        dirty = false;
        nameDirty = false;
        Map<UUID, Skinned> snap = new HashMap<>(skins);
        Map<String, String> nameSnap = new HashMap<>(nameToUuid);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(snap, nameSnap));
    }

    /** Синхронная запись (выключение/релоад плагина). */
    public void saveNow() {
        dirty = false;
        nameDirty = false;
        write(new HashMap<>(skins), new HashMap<>(nameToUuid));
    }

    private void write(Map<UUID, Skinned> snap, Map<String, String> nameSnap) {
        try {
            YamlConfiguration y = new YamlConfiguration();
            for (Map.Entry<UUID, Skinned> e : snap.entrySet()) {
                String base = "skins." + e.getKey();
                y.set(base + ".value", e.getValue().base64);
                y.set(base + ".at", e.getValue().at);
            }
            for (Map.Entry<String, String> e : nameSnap.entrySet()) {
                y.set("nameuuid." + e.getKey(), e.getValue());
            }
            File f = cacheFile();
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory()) {
                dir.mkdirs();
            }
            y.save(f);
        } catch (Throwable ignored) {
            // диск недоступен — не критично, кэш просто не переживёт рестарт
        }
    }

    /** Выключение/релоад: сохранить кэш и очистить память. */
    public void clear() {
        saveNow();
        skins.clear();
        knownNames.clear();
        nameToUuid.clear();
        pending.clear();
        pendingSet.clear();
        inFlightSet.clear();
        failed.clear();
        retryAt.clear();
        inFlight = 0;
    }
}
