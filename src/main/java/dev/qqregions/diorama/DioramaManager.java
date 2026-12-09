package dev.qqregions.diorama;

import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.flags.RegionGroup;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import dev.qqregions.QQRegions;
import dev.qqregions.config.Config;
import dev.qqregions.wg.Wg.RegionRole;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerUnregisterChannelEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Показ регионов QQRegions на карте клиентов с модом Diorama.
 *
 * <p>Работает напрямую по официальному каналу {@code diorama:share}
 * (Diorama 0.14+), без отдельного плагина-моста. Клиент сам регистрирует
 * канал при входе — до этого QQRegions ему ничего не отправляет, поэтому
 * на сервере без Diorama модуль не создаёт никакой работы.
 *
 * <p>Отправляются только регионы с флагом {@code territory-visible=allow},
 * причём с учётом группы флага (all/owners/members/nonmembers/nonowners):
 * игрок видит ровно те регионы, которые ему разрешил бы {@code /region visible}.
 * Цвет — по роли игрока (владелец/участник/чужой).
 *
 * <p>Состояние регионов кэшируется и пересобирается только при изменении
 * ревизии WorldGuard (создание/удаление/флаги/участники) или раз в 15 секунд
 * на случай правок через чужие команды. Полный список пересчитывается на
 * игрока не чаще, чем раз в {@code diorama.refresh-seconds}.
 */
public final class DioramaManager implements Listener, org.bukkit.plugin.messaging.PluginMessageListener {

    /** Официальный канал Diorama (docs/server-api.md). */
    private static final String CHANNEL = "diorama:share";
    /** Наше пространство имён: чужие namespace'ы Diorama не затрагиваем. */
    private static final String NAMESPACE = "qqregions";
    /** Максимум оверлеев в одном сообщении по протоколу. */
    private static final int MAX_OVERLAYS = 256;
    /** Максимум углов полигонов в одном namespace по протоколу. */
    private static final int MAX_CORNERS = 4096;
    /** Bukkit не отправляет plugin-message больше 32 766 байт. */
    private static final int MAX_MESSAGE = 32000;
    /** Предел устаревания кэша без событий WG (внешние /rg-команды). */
    private static final long REBUILD_FALLBACK_MS = 15_000L;
    /** Максимум UUID в одном правиле радара по протоколу. */
    private static final int MAX_RADAR = 1024;

    private final QQRegions plugin;
    /** Новый номер при каждом старте плагина: клиент забывает старые оверлеи. */
    private final long instance = java.util.concurrent.ThreadLocalRandom.current().nextLong();
    /** UUID клиентов, у которых Diorama зарегистрировала канал. */
    private final Set<UUID> ready = ConcurrentHashMap.newKeySet();
    /** Последняя отправленная подпись оверлеев на игрока. */
    private final Map<UUID, Long> lastSignature = new ConcurrentHashMap<>();
    /** Последняя отправленная подпись правила радара (NPC-фильтр) на игрока. */
    private final Map<UUID, Long> lastRadar = new ConcurrentHashMap<>();

    private volatile List<WorldSnapshot> snapshot;
    private Config.DioramaOptions cachedOptions;
    private long cachedRevision = Long.MIN_VALUE;
    private long lastRebuildAt;
    private int tickCounter;
    private boolean started;
    private boolean active;
    private boolean sendWarned;
    /** Отправлено ли клиентам наше правило радара (чтобы уметь его снять). */
    private boolean radarActive;
    /** Один раз за запуск пишем в лог найденных NPC — чтобы было что вписать в фильтр. */
    private boolean npcLogged;

    public DioramaManager(QQRegions plugin) {
        this.plugin = plugin;
    }

    /** Регистрирует канал и слушатели. Вызывается из onEnable и при включении через reload. */
    public void start() {
        if (started) {
            return;
        }
        Config.DioramaOptions opt = plugin.config().diorama();
        if (!opt.enabled) {
            plugin.getLogger().info("Diorama: модуль выключен в config.yml (diorama.enabled: false).");
            return;
        }
        try {
            Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
            // Клиент отвечает своим hello на этот же канал: регистрируем и входящий,
            // чтобы сервер не считал его неизвестным, и логируем версию Diorama.
            Bukkit.getMessenger().registerIncomingPluginChannel(plugin, CHANNEL, this);
        } catch (Throwable t) {
            plugin.getLogger().warning("Diorama: не удалось зарегистрировать канал "
                    + CHANNEL + ": " + t.getMessage());
            return;
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        started = true;
        active = true;
        plugin.getLogger().info("Diorama: интеграция включена (канал " + CHANNEL + ").");

        // После /reload клиенты уже в сети и повторно канал не регистрируют —
        // подхватываем тех, у кого diorama:share уже есть.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!plugin.isEnabled()) {
                return;
            }
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getListeningPluginChannels().contains(CHANNEL)) {
                    ready.add(p.getUniqueId());
                    lastSignature.remove(p.getUniqueId());
                    sendHello(p);
                    push(p, true);
                }
            }
        });
    }

    /** Перечитать настройки (вызывается из /region reload). */
    public void reload() {
        snapshot = null;
        cachedOptions = null;
        cachedRevision = Long.MIN_VALUE;
        lastSignature.clear();
        Config.DioramaOptions opt = plugin.config().diorama();
        if (!opt.enabled) {
            // Не просто перестать слать: снимаем оверлеи и канал/слушатели,
            // чтобы выключенный модуль не делал вообще ничего.
            stop();
            active = false;
            return;
        }
        if (!started) {
            // Модуль был выключен в конфиге и его только что включили.
            // start() зарегистрирует канал/слушатели и сам разошлёт данные.
            start();
            return;
        }
        // Применить новые цвета/подписи сразу, не ожидая следующего тика.
        // Заодно подхватываем клиентов, если они успели зарегистрировать
        // канал раньше (например, после /reload).
        List<WorldSnapshot> snaps = snapshots(opt);
        RadarData rd = radar(opt);
        if (rd == null) {
            clearRadar();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.getListeningPluginChannels().contains(CHANNEL)) {
                continue;
            }
            if (ready.add(p.getUniqueId())) {
                sendHello(p);
            }
            push(p, true, snaps, opt, rd);
        }
        active = true;
    }

    /** Полное выключение: убрать оверлеи у клиентов и снять канал/слушатели. */
    public void stop() {
        if (!started) {
            return;
        }
        clearAll();
        HandlerList.unregisterAll(this);
        try {
            Bukkit.getMessenger().unregisterIncomingPluginChannel(plugin, CHANNEL, this);
            Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, CHANNEL);
        } catch (Throwable ignored) {
        }
        started = false;
        active = false;
        ready.clear();
        lastSignature.clear();
        lastRadar.clear();
        radarActive = false;
        npcLogged = false;
        snapshot = null;
    }

    /** Вызывается из общего тика QQRegions (каждые 5 тиков). */
    public void tick() {
        if (!started) {
            return;
        }
        Config.DioramaOptions opt = plugin.config() == null ? null : plugin.config().diorama();
        if (opt == null || !opt.enabled) {
            if (active) {
                clearAll();
                active = false;
            }
            return;
        }
        active = true;
        if (ready.isEmpty()) {
            return;
        }
        tickCounter += 5;
        int interval = Math.max(5, opt.refreshSeconds * 20);
        if (tickCounter < interval) {
            return;
        }
        tickCounter = 0;

        List<WorldSnapshot> snaps = snapshots(opt);
        RadarData rd = radar(opt);
        if (rd == null) {
            clearRadar();
        }
        for (UUID id : new ArrayList<>(ready)) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline() || !p.getListeningPluginChannels().contains(CHANNEL)) {
                ready.remove(id);
                lastSignature.remove(id);
                lastRadar.remove(id);
                continue;
            }
            push(p, false, snaps, opt, rd);
        }
    }

    // ---------- события ----------

    /** Ответный hello клиента (kind 9): версия Diorama и набор поддерживаемых фич. */
    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!CHANNEL.equals(channel) || message == null || message.length < 3
                || (message[0] & 0xFF) != 9) {
            return;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(message))) {
            in.readUnsignedByte();          // kind: hello
            in.readUTF();                   // пустая строка протокола
            int protocol = in.readUnsignedShort();
            String version = in.readUTF();  // версия клиента Diorama
            int count = in.readUnsignedShort();
            StringBuilder features = new StringBuilder();
            for (int i = 0; i < count && i < 64; i++) {
                if (features.length() > 0) {
                    features.append(',');
                }
                features.append(in.readUTF());
            }
            plugin.getLogger().info("Diorama: клиент " + player.getName()
                    + " — версия " + version + ", протокол " + protocol
                    + (features.length() == 0 ? "" : ", принимает: " + features) + ".");
        } catch (IOException | RuntimeException ignored) {
        }
    }

    @EventHandler
    public void onRegister(PlayerRegisterChannelEvent event) {
        if (!CHANNEL.equals(event.getChannel())) {
            return;
        }
        Player p = event.getPlayer();
        ready.add(p.getUniqueId());
        lastSignature.remove(p.getUniqueId());
        sendHello(p);
        schedulePush(p, true);
    }

    @EventHandler
    public void onUnregister(PlayerUnregisterChannelEvent event) {
        if (!CHANNEL.equals(event.getChannel())) {
            return;
        }
        ready.remove(event.getPlayer().getUniqueId());
        lastSignature.remove(event.getPlayer().getUniqueId());
        lastRadar.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        ready.remove(event.getPlayer().getUniqueId());
        lastSignature.remove(event.getPlayer().getUniqueId());
        lastRadar.remove(event.getPlayer().getUniqueId());
        // Список «настоящих игроков» изменился — обновим радар у остальных.
        schedulePushAll();
    }

    /** Новый игрок должен сразу попасть в радар-список остальных клиентов. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        schedulePushAll();
    }

    /** Переслать радар-правило всем готовым клиентам (после входа/выхода игрока). */
    private void schedulePushAll() {
        if (!started || !plugin.isEnabled()) {
            return;
        }
        Runnable task = () -> {
            if (!started || !plugin.isEnabled() || plugin.config() == null) {
                return;
            }
            Config.DioramaOptions opt = plugin.config().diorama();
            if (!opt.enabled) {
                return;
            }
            RadarData rd = radar(opt);
            if (rd == null) {
                clearRadar();
                return;
            }
            List<WorldSnapshot> snaps = snapshots(opt);
            for (UUID id : new ArrayList<>(ready)) {
                Player p = Bukkit.getPlayer(id);
                if (p == null || !p.isOnline() || !p.getListeningPluginChannels().contains(CHANNEL)) {
                    continue;
                }
                push(p, false, snaps, opt, rd);
            }
        };
        // Следующим тиком: к этому моменту список онлайн-игроков уже обновлён.
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        invalidate();
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        invalidate();
    }

    private void invalidate() {
        snapshot = null;
        cachedOptions = null;
        cachedRevision = Long.MIN_VALUE;
        lastSignature.clear();
    }

    private void schedulePush(Player p, boolean force) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            push(p, force);
        } else {
            Bukkit.getScheduler().runTask(plugin, () -> push(p, force));
        }
    }

    // ---------- отправка ----------

    /** Hello (kind 9): версия протокола, без запрашиваемых фич, номер запуска. */
    private void sendHello(Player p) {
        try {
            p.sendPluginMessage(plugin, CHANNEL, hello(instance));
        } catch (Throwable ignored) {
        }
    }

    private void push(Player p, boolean force) {
        if (plugin.config() == null) {
            return;
        }
        Config.DioramaOptions opt = plugin.config().diorama();
        if (!opt.enabled) {
            return;
        }
        push(p, force, snapshots(opt), opt);
    }

    private void push(Player p, boolean force, List<WorldSnapshot> snaps, Config.DioramaOptions opt) {
        push(p, force, snaps, opt, radar(opt));
    }

    private void push(Player p, boolean force, List<WorldSnapshot> snaps,
                      Config.DioramaOptions opt, RadarData rd) {
        if (p == null || !p.isOnline()) {
            return;
        }
        List<OverlayData> overlays = select(p, snaps, opt);
        byte[] message = encode(overlays);
        // Страховка на размер сообщения: режем хвост, сохраняя приоритетные регионы.
        while (message.length > MAX_MESSAGE && overlays.size() > 1) {
            int keep = Math.max(1, overlays.size() * 3 / 4);
            overlays = new ArrayList<>(overlays.subList(0, keep));
            message = encode(overlays);
        }
        long sig = signature(overlays);
        Long prev = lastSignature.get(p.getUniqueId());
        if (force || prev == null || prev.longValue() != sig) {
            try {
                p.sendPluginMessage(plugin, CHANNEL, message);
                lastSignature.put(p.getUniqueId(), sig);
            } catch (Throwable t) {
                if (!sendWarned) {
                    sendWarned = true;
                    plugin.getLogger().warning("Diorama: не удалось отправить данные игроку "
                            + p.getName() + ": " + t.getMessage());
                }
            }
        }
        // NPC-фильтр идёт отдельным сообщением (kind 13) и не должен теряться,
        // даже когда оверлеи не изменились.
        sendRadar(p, rd, force);
    }

    private void sendRadar(Player p, RadarData rd, boolean force) {
        if (rd == null) {
            return;
        }
        UUID id = p.getUniqueId();
        Long prev = lastRadar.get(id);
        if (!force && prev != null && prev.longValue() == rd.signature) {
            return;
        }
        try {
            p.sendPluginMessage(plugin, CHANNEL, rd.message);
            lastRadar.put(id, rd.signature);
            radarActive = true;
        } catch (Throwable t) {
            if (!sendWarned) {
                sendWarned = true;
                plugin.getLogger().warning("Diorama: не удалось отправить радар игроку "
                        + p.getName() + ": " + t.getMessage());
            }
        }
    }

    /** Снять наше правило радара у клиентов (mode 0). */
    private void clearRadar() {
        if (!radarActive && lastRadar.isEmpty()) {
            return;
        }
        byte[] message = encodeRadarClear();
        for (UUID id : new ArrayList<>(ready)) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) {
                continue;
            }
            try {
                p.sendPluginMessage(plugin, CHANNEL, message);
            } catch (Throwable ignored) {
            }
        }
        lastRadar.clear();
        radarActive = false;
    }

    private void clearAll() {
        byte[] empty = encode(List.of());
        byte[] noRadar = encodeRadarClear();
        for (UUID id : new ArrayList<>(ready)) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) {
                continue;
            }
            try {
                p.sendPluginMessage(plugin, CHANNEL, empty);
                p.sendPluginMessage(plugin, CHANNEL, noRadar);
            } catch (Throwable ignored) {
            }
        }
        lastSignature.clear();
        lastRadar.clear();
        radarActive = false;
    }

    /**
     * Правило радара для NPC-фильтра (kind 13, mode 2 «только перечисленные»).
     * {@code null} — фильтр выключен, радар не трогаем.
     *
     * <p>В список всегда входят все настоящие онлайн-игроки, поэтому их
     * видимость не меняется. Дальше добавляются NPC/«фейковые игроки»,
     * которых пропускает фильтр. Всё остальное Diorama скрывает — включая
     * пакетных NPC, которых нет среди серверных сущностей (их UUID просто
     * не попадает в список).
     */
    private RadarData radar(Config.DioramaOptions opt) {
        if (!opt.npcFilterEnabled) {
            return null;
        }
        Set<UUID> allowed = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            allowed.add(p.getUniqueId());
        }
        Set<String> detected = new HashSet<>();
        // NPC, у которых есть настоящая сущность в загруженном мире.
        for (World world : Bukkit.getWorlds()) {
            try {
                for (Player fake : world.getEntitiesByClass(Player.class)) {
                    UUID id = fake.getUniqueId();
                    if (allowed.contains(id)) {
                        continue;   // настоящий игрок
                    }
                    if (fake.getName() != null) {
                        detected.add(fake.getName());
                    }
                    if (opt.npcAllowed(npcNames(fake))) {
                        allowed.add(id);
                    }
                }
            } catch (Throwable ignored) {
                // мир выгрузился между вызовами
            }
        }
        if (!npcLogged && !detected.isEmpty()) {
            npcLogged = true;
            List<String> names = new ArrayList<>(detected);
            names.sort(String.CASE_INSENSITIVE_ORDER);
            int shown = Math.min(100, names.size());
            plugin.getLogger().info("Diorama: найдены NPC/фейковые игроки (" + names.size() + "): "
                    + String.join(", ", names.subList(0, shown))
                    + (names.size() > shown ? ", ..." : "")
                    + ". Впишите нужные имена в diorama.npc-filter.names.");
        }
        List<UUID> list = new ArrayList<>(allowed);
        list.sort(Comparator.comparing(UUID::toString));
        if (list.size() > MAX_RADAR) {
            list = new ArrayList<>(list.subList(0, MAX_RADAR));
        }
        return new RadarData(encodeRadar(list), radarSignature(list));
    }

    /** Варианты имени NPC: ник, кастомное имя, display name и имя в табе. */
    private static String[] npcNames(Player p) {
        return new String[]{p.getName(), p.getCustomName(), p.getDisplayName(), p.getPlayerListName()};
    }

    /**
     * Выбирает регионы для игрока: сначала текущий мир, внутри мира — свои
     * (владелец/участник), затем чужие. Учитывает флаг, group и лимиты.
     */
    private List<OverlayData> select(Player p, List<WorldSnapshot> snaps, Config.DioramaOptions opt) {
        List<OverlayData> out = new ArrayList<>();
        int max = Math.min(MAX_OVERLAYS, opt.maxRegions);
        UUID id = p.getUniqueId();
        World current = p.getWorld();
        int[] corners = {0};
        for (int worldPass = 0; worldPass < 2; worldPass++) {
            for (WorldSnapshot ws : snaps) {
                boolean cur = ws.world.equals(current);
                if ((worldPass == 0) != cur) {
                    continue;
                }
                List<OverlayData> own = new ArrayList<>();
                List<OverlayData> foreign = new ArrayList<>();
                for (RegionEntry e : ws.entries) {
                    boolean owner = plugin.wg().isOwner(e.region, id);
                    boolean member = plugin.wg().isMember(e.region, id);
                    if (!groupAllows(e.group, owner, member)) {
                        continue;
                    }
                    RegionRole role = owner ? RegionRole.OWNER
                            : (member ? RegionRole.MEMBER : RegionRole.NONE);
                    if (role == RegionRole.NONE) {
                        foreign.add(e.foreign);
                    } else {
                        own.add(e.overlay(role));
                    }
                }
                corners[0] = append(out, own, corners[0], max);
                corners[0] = append(out, foreign, corners[0], max);
            }
        }
        return out;
    }

    private int append(List<OverlayData> out, List<OverlayData> add, int corners, int max) {
        for (OverlayData o : add) {
            if (out.size() >= max) {
                return corners;
            }
            if (corners + o.corners > MAX_CORNERS) {
                continue;
            }
            out.add(o);
            corners += o.corners;
        }
        return corners;
    }

    private static boolean groupAllows(RegionGroup group, boolean owner, boolean member) {
        if (group == null) {
            return false;
        }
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

    // ---------- кэш регионов ----------

    private List<WorldSnapshot> snapshots(Config.DioramaOptions opt) {
        long rev = plugin.wg().revision();
        long now = System.currentTimeMillis();
        if (snapshot == null || cachedOptions != opt || cachedRevision != rev
                || now - lastRebuildAt > REBUILD_FALLBACK_MS) {
            snapshot = buildSnapshot(opt);
            cachedOptions = opt;
            cachedRevision = rev;
            lastRebuildAt = now;
        }
        return snapshot;
    }

    private List<WorldSnapshot> buildSnapshot(Config.DioramaOptions opt) {
        List<WorldSnapshot> out = new ArrayList<>();
        for (World world : Bukkit.getWorlds()) {
            if (plugin.config().isWorldDisabled(world) || !opt.worldAllowed(world.getName())) {
                continue;
            }
            RegionManager rm = plugin.wg().manager(world);
            if (rm == null) {
                continue;
            }
            String dimension = world.getKey().toString();
            List<RegionEntry> entries = new ArrayList<>();
            for (ProtectedRegion r : rm.getRegions().values()) {
                if (r == null) {
                    continue;
                }
                String rid = r.getId();
                if (rid == null || rid.isEmpty() || "__global__".equalsIgnoreCase(rid)) {
                    continue;
                }
                if (plugin.config().isBannedRegion(rid)) {
                    continue;
                }
                // Пользовательский фильтр показа: blacklist/whitelist по ID.
                if (!opt.regionAllowed(rid)) {
                    continue;
                }
                RegionGroup group = plugin.wg().territoryVisibleGroup(r);
                if (group == null) {
                    continue;
                }

                boolean polygon;
                int x1 = 0, z1 = 0, x2 = 0, z2 = 0;
                List<int[]> points = null;
                int corners;
                if (r instanceof ProtectedCuboidRegion) {
                    BlockVector3 min = r.getMinimumPoint();
                    BlockVector3 max = r.getMaximumPoint();
                    x1 = min.getBlockX();
                    z1 = min.getBlockZ();
                    x2 = max.getBlockX();
                    z2 = max.getBlockZ();
                    polygon = false;
                    corners = 0;
                } else if (r instanceof ProtectedPolygonalRegion pr) {
                    List<BlockVector2> pts = pr.getPoints();
                    if (pts == null || pts.size() < 3) {
                        continue;
                    }
                    if (pts.size() <= 256) {
                        points = new ArrayList<>(pts.size());
                        for (BlockVector2 p : pts) {
                            points.add(new int[]{p.getBlockX(), p.getBlockZ()});
                        }
                        polygon = true;
                        corners = points.size();
                    } else {
                        // Diorama принимает не больше 256 углов на полигон:
                        // очень сложную территорию показываем прямоугольником
                        // по её границам, а не прячем совсем.
                        BlockVector3 min = r.getMinimumPoint();
                        BlockVector3 max = r.getMaximumPoint();
                        x1 = min.getBlockX();
                        z1 = min.getBlockZ();
                        x2 = max.getBlockX();
                        z2 = max.getBlockZ();
                        polygon = false;
                        corners = 0;
                    }
                } else {
                    continue;
                }

                String id = overlayId(world, rid);
                String label = opt.label(world, rid);
                entries.add(new RegionEntry(r, group,
                        overlay(id, dimension, polygon, x1, z1, x2, z2, points, corners, opt.owner, label),
                        overlay(id, dimension, polygon, x1, z1, x2, z2, points, corners, opt.member, label),
                        overlay(id, dimension, polygon, x1, z1, x2, z2, points, corners, opt.foreign, label)));
            }
            if (!entries.isEmpty()) {
                entries.sort((a, b) -> a.region.getId().compareToIgnoreCase(b.region.getId()));
                out.add(new WorldSnapshot(world, dimension, entries));
            }
        }
        out.sort((a, b) -> a.world.getName().compareToIgnoreCase(b.world.getName()));
        return out;
    }

    private static OverlayData overlay(String id, String dimension, boolean polygon,
                                       int x1, int z1, int x2, int z2,
                                       List<int[]> points, int corners,
                                       Config.DioramaStyle style, String label) {
        return new OverlayData(id, dimension, polygon, x1, z1, x2, z2, points, corners,
                style.fill, style.outline, style.priority, label);
    }

    /** Уникальный ID оверлея: имя мира + ID региона, обрезанное до 64 символов. */
    private static String overlayId(World world, String regionId) {
        String raw = world.getName() + ":" + regionId;
        if (raw.length() <= 64) {
            return raw;
        }
        String hash = Integer.toHexString(raw.hashCode());
        int keep = Math.max(1, 64 - hash.length() - 1);
        return raw.substring(0, keep) + ":" + hash;
    }

    // ---------- сериализация протокола ----------

    private static byte[] hello(long instance) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(32);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(9);           // kind: hello
            out.writeUTF("");           // пустой dimension: старые Diorama безопасно пропускают
            out.writeShort(1);          // версия протокола
            out.writeShort(0);          // ничего не запрашиваем у клиента
            out.writeLong(instance);    // новый номер запуска — клиент забывает старое
        } catch (IOException e) {
            throw new IllegalStateException("Diorama hello encode failed", e);
        }
        return bytes.toByteArray();
    }

    /** Радар (kind 13): mode 2 — показывать только перечисленных игроков/NPC. */
    private static byte[] encodeRadar(List<UUID> allowed) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(16 + allowed.size() * 16);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(13);          // kind: radar
            out.writeUTF("");           // пустой dimension: старые Diorama безопасно пропускают
            out.writeUTF(NAMESPACE);
            out.writeByte(2);           // only listed
            out.writeShort(allowed.size());
            for (UUID id : allowed) {
                out.writeLong(id.getMostSignificantBits());
                out.writeLong(id.getLeastSignificantBits());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Diorama radar encode failed", e);
        }
        return bytes.toByteArray();
    }

    /** Радар (kind 13): mode 0 — снять правило нашего namespace. */
    private static byte[] encodeRadarClear() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(16);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(13);
            out.writeUTF("");
            out.writeUTF(NAMESPACE);
            out.writeByte(0);           // no rule
            out.writeShort(0);
        } catch (IOException e) {
            throw new IllegalStateException("Diorama radar clear encode failed", e);
        }
        return bytes.toByteArray();
    }

    private static long radarSignature(List<UUID> list) {
        long h = 1125899906842597L;
        h = 31 * h + list.size();
        for (UUID id : list) {
            h = 31 * h + id.getMostSignificantBits();
            h = 31 * h + id.getLeastSignificantBits();
        }
        return h;
    }

    private static byte[] encode(List<OverlayData> list) {
        // Сначала кодируем каждый оверлей как entry (u16 длина + поля):
        // длина нужна клиенту, чтобы пропустить незнакомые поля будущих версий.
        List<byte[]> entries = new ArrayList<>(list.size());
        for (OverlayData o : list) {
            ByteArrayOutputStream entry = new ByteArrayOutputStream(96);
            try (DataOutputStream e = new DataOutputStream(entry)) {
                e.writeUTF(o.id);
                e.writeUTF(o.dimension);
                e.writeByte(o.polygon ? 1 : 0);
                if (o.polygon) {
                    e.writeShort(o.points.size());
                    for (int[] point : o.points) {
                        e.writeInt(point[0]);
                        e.writeInt(point[1]);
                    }
                } else {
                    e.writeInt(o.x1);
                    e.writeInt(o.z1);
                    e.writeInt(o.x2);
                    e.writeInt(o.z2);
                }
                e.writeInt(o.fill);
                e.writeInt(o.outline);
                e.writeInt(o.priority);
                e.writeInt(0);          // ttl 0: держать до замены/выхода
                e.writeUTF(o.label);
            } catch (IOException e) {
                throw new IllegalStateException("Diorama overlay entry encode failed", e);
            }
            byte[] raw = entry.toByteArray();
            if (raw.length <= 0xFFFF) {
                entries.add(raw);
            }
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream(256 + entries.size() * 96);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(10);          // kind: overlays
            out.writeUTF("");           // пустой dimension: старые Diorama безопасно пропускают
            out.writeUTF(NAMESPACE);
            out.writeShort(entries.size());
            for (byte[] raw : entries) {
                out.writeShort(raw.length);
                out.write(raw);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Diorama overlay encode failed", e);
        }
        return bytes.toByteArray();
    }

    private static long signature(List<OverlayData> list) {
        long h = 1125899906842597L;
        h = 31 * h + list.size();
        for (OverlayData o : list) {
            h = 31 * h + o.id.hashCode();
            h = 31 * h + o.dimension.hashCode();
            h = 31 * h + o.x1;
            h = 31 * h + o.z1;
            h = 31 * h + o.x2;
            h = 31 * h + o.z2;
            if (o.points != null) {
                for (int[] point : o.points) {
                    h = 31 * h + point[0];
                    h = 31 * h + point[1];
                }
            }
            h = 31 * h + o.fill;
            h = 31 * h + o.outline;
            h = 31 * h + o.priority;
            h = 31 * h + o.label.hashCode();
        }
        return h;
    }

    // ---------- данные ----------

    /** Готовое сообщение радара и его подпись (чтобы не слать одно и то же). */
    private static final class RadarData {
        final byte[] message;
        final long signature;

        RadarData(byte[] message, long signature) {
            this.message = message;
            this.signature = signature;
        }
    }

    private static final class WorldSnapshot {
        final World world;
        final String dimension;
        final List<RegionEntry> entries;

        WorldSnapshot(World world, String dimension, List<RegionEntry> entries) {
            this.world = world;
            this.dimension = dimension;
            this.entries = entries;
        }
    }

    private static final class RegionEntry {
        final ProtectedRegion region;
        final RegionGroup group;
        final OverlayData owner;
        final OverlayData member;
        final OverlayData foreign;

        RegionEntry(ProtectedRegion region, RegionGroup group,
                    OverlayData owner, OverlayData member, OverlayData foreign) {
            this.region = region;
            this.group = group;
            this.owner = owner;
            this.member = member;
            this.foreign = foreign;
        }

        OverlayData overlay(RegionRole role) {
            if (role == RegionRole.OWNER) {
                return owner;
            }
            if (role == RegionRole.MEMBER) {
                return member;
            }
            return foreign;
        }
    }

    private static final class OverlayData {
        final String id;
        final String dimension;
        final boolean polygon;
        final int x1, z1, x2, z2;
        final List<int[]> points;
        final int corners;
        final int fill;
        final int outline;
        final int priority;
        final String label;

        OverlayData(String id, String dimension, boolean polygon,
                    int x1, int z1, int x2, int z2,
                    List<int[]> points, int corners,
                    int fill, int outline, int priority, String label) {
            this.id = id;
            this.dimension = dimension;
            this.polygon = polygon;
            this.x1 = x1;
            this.z1 = z1;
            this.x2 = x2;
            this.z2 = z2;
            this.points = points;
            this.corners = corners;
            this.fill = fill;
            this.outline = outline;
            this.priority = priority;
            this.label = label;
        }
    }
}
