package dev.qqregions.gps;

import dev.qqregions.QQRegions;
import dev.qqregions.config.Config;
import dev.qqregions.util.Msg;
import dev.qqregions.util.TimeFmt;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * GPS по территории/координатам: боссбар с дистанцией и стрелкой либо
 * «компас» через заполнитель %qqregions_gps% (без боссбара).
 *
 * <p>Всё настраивается в {@code config.yml} → {@code gps}: тип, тексты,
 * цвета, стиль и сами символы стрелок. Направление считается по рысканью
 * игрока (8 секторов) - стрелка показывает, куда смотреть, чтобы идти к цели.
 * Цель - территория (ведёт к ближайшей точке её границы) или произвольная точка.
 * Дистанция считается по горизонтали (X/Z): центр высокой территории по Y
 * обычно далеко от земли, и «прибытие» по 3D-расстоянию не наступило бы никогда.
 * Прибытие - в {@code gps.arrive-radius} блоках от цели (по умолчанию 16 = чанк).
 *
 * <p>У GPS может быть таймер: по истечении GPS выключается сам.
 */
public final class GpsManager implements Listener {

    private final QQRegions plugin;
    /** Активные GPS: ключ - игрок, которому показываем навигацию. */
    private final Map<UUID, Active> active = new HashMap<>();
    /** Счётчик тиков менеджера (онТик вызывается раз в 5 игровых тиков). */
    private int tickCounter = 0;
    /** Создаётся лениво - только когда реально нужен LOCATOR (PacketEvents не трогаем). */
    private LocatorBridge locator;

    public GpsManager(QQRegions plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    // ---------------- запуск/остановка ----------------

    /**
     * Запустить GPS для игрока viewer на цель.
     *
     * @param minX..maxZ     прямоугольник цели по горизонтали (территория - её границы,
     *                       точка - minX==maxX, minZ==maxZ). GPS ведёт к ближайшей точке этого
     *                       прямоугольника, а «прибытие» наступает в {@code gps.arrive-radius}
     *                       блоках от него (внутри территории - сразу).
     * @param durationMillis сколько держать GPS (мс); {@code <= 0} - по умолчанию из
     *                       конфига ({@code gps.default-duration}), а если и там 0 - без ограничения.
     * @return true, если GPS запущен.
     */
    public boolean start(Player viewer, Player target, String name, World world,
                         double x, double y, double z,
                         double minX, double minZ, double maxX, double maxZ,
                         boolean silent, long durationMillis) {
        return start(viewer, target, name, world, x, y, z, minX, minZ, maxX, maxZ,
                silent, durationMillis, -1, null, false);
    }

    /**
     * @param rgb цвет метки локатора 0xRRGGBB (-1 - из конфига)
     * @param msg null - actionbar по настройкам; "" - принудительно включить стандартный текст;
     *            иначе - свой текст actionbar
     */
    public boolean start(Player viewer, Player target, String name, World world,
                         double x, double y, double z,
                         double minX, double minZ, double maxX, double maxZ,
                         boolean silent, long durationMillis, int rgb, String msg,
                         boolean regionTarget) {
        Config.GpsOptions o = plugin.config().gps();
        if (!o.enabled || viewer == null) {
            return false;
        }
        // Предыдущий GPS игрока снимаем (иначе старый боссбар «залипнет»).
        stop(viewer.getUniqueId());
        long now = System.currentTimeMillis();
        long dur = durationMillis > 0L ? durationMillis : o.defaultDurationMillis;
        Active a = new Active(target == null ? viewer : target, name, world, x, y, z,
                Math.min(minX, maxX), Math.min(minZ, maxZ), Math.max(minX, maxX), Math.max(minZ, maxZ),
                now, dur > 0L ? now + dur : 0L);
        a.viewer = viewer;
        a.rgb = rgb;
        a.regionTarget = regionTarget;
        a.msg = msg;
        plugin.getLogger().info("[GPS] старт для " + viewer.getName() + ": type=" + o.typeName
                + ", locator=" + o.locator + ", bossbar=" + o.bossbar + ", locator.debug=" + o.locatorDebug);
        active.put(viewer.getUniqueId(), a);
        if (o.bossbar) {
            BossBar bar = Bukkit.createBossBar(legacy(title(a, viewer, false)), o.color, o.style);
            bar.addPlayer(viewer);
            bar.setVisible(true);
            a.bar = bar;
        }
        if (o.locator) {
            sendLocator(viewer, a, true);
        }
        sendActionbar(viewer, a);
        if (!silent) {
            if (dur > 0L) {
                plugin.lang().send(viewer, "menu.gps-started-timed", "region", name,
                        "time", new TimeFmt(plugin).format(dur));
            } else {
                plugin.lang().send(viewer, "menu.gps-started", "region", name);
            }
        }
        return true;
    }

    /** Остановить GPS игрока. */
    public void stop(UUID id) {
        Active a = active.remove(id);
        if (a != null) {
            dispose(a);
        }
    }

    /** Постоянный actionbar с расстоянием. */
    private void sendActionbar(Player viewer, Active a) {
        Config.GpsOptions o = plugin.config().gps();
        if (a.arrived || (a.msg == null && !o.actionbar)) {
            return;
        }
        String text = a.msg == null || a.msg.isEmpty() ? o.actionbarText : a.msg;
        try {
            viewer.sendActionBar(Msg.color(fill(text, a, viewer)));
        } catch (Throwable ignored) {
        }
    }

    private void sendLocator(Player viewer, Active a, boolean first) {
        Config.GpsOptions o = plugin.config().gps();
        if (!o.locator || !sameWorld(viewer, a)) {
            return;
        }
        if (locator == null) {
            locator = new LocatorBridge(plugin.getLogger());
        }
        Location l = viewer.getLocation();
        double tx = nearestX(l.getX(), a);
        double tz = nearestZ(l.getZ(), a);
        int ty = (int) Math.floor(a.y);
        if (o.locatorAlwaysNear) {
            // Клиент рисует метку мелкой и тусклой, если цель далеко. Локатор показывает только
            // направление, поэтому ставим метку в ближней точке на линии «игрок -> цель».
            double dx = tx - l.getX();
            double dz = tz - l.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > o.locatorNearDistance) {
                double k = o.locatorNearDistance / len;
                tx = l.getX() + dx * k;
                tz = l.getZ() + dz * k;
            }
            ty = l.getBlockY();
        }
        int x = (int) Math.floor(tx);
        int z = (int) Math.floor(tz);
        if (!first && x == a.lastLx && z == a.lastLz && ty == a.lastLy) {
            return;
        }
        a.lastLx = x;
        a.lastLz = z;
        a.lastLy = ty;
        a.locatorSent = true;
        if (o.locatorDebug) {
            plugin.getLogger().info("[GPS][locator] " + (first ? "TRACK" : "UPDATE") + " -> "
                    + viewer.getName() + " цель " + x + " " + ty + " " + z
                    + ", игрок " + (int) l.getX() + " " + (int) l.getZ()
                    + ", доступен=" + locator.available());
        }
        locator.send(viewer, a.wpId, x, ty, z, a.rgb >= 0 ? a.rgb : o.locatorColor, o.locatorBowtie, first);
    }

    /** Остановить все GPS (выключение/релоад). */
    public void stopAll() {
        for (Active a : active.values()) {
            dispose(a);
        }
        active.clear();
    }

    /** Активен ли GPS у игрока. */
    public boolean active(UUID id) {
        return active.containsKey(id);
    }

    /** Уведомления о прибытии (actionbar / title / чат / боссбар) - по настройкам gps.arrived. */
    private void notifyArrived(Player viewer, Active a) {
        Config.GpsOptions o = plugin.config().gps();
        try {
            if (o.arrActionbar) {
                viewer.sendActionBar(Msg.color(fill(o.arrActionbarText, a, viewer)));
            }
            if (o.arrTitle) {
                viewer.showTitle(net.kyori.adventure.title.Title.title(
                        Msg.color(fill(o.arrTitleText, a, viewer)),
                        Msg.color(fill(o.arrSubtitleText, a, viewer)),
                        net.kyori.adventure.title.Title.Times.times(
                                java.time.Duration.ofMillis(o.arrFadeIn * 50L),
                                java.time.Duration.ofMillis(o.arrStay * 50L),
                                java.time.Duration.ofMillis(o.arrFadeOut * 50L))));
            }
            if (o.arrChat) {
                viewer.sendMessage(Msg.color(fill(o.arrChatText, a, viewer)));
            }
            if (o.arrBossbar && a.bar == null) {
                BossBar b = Bukkit.createBossBar(legacy(fill(o.arrBossbarText, a, viewer)),
                        o.arrBossbarColor, o.arrBossbarStyle);
                b.addPlayer(viewer);
                b.setVisible(true);
                a.arrBar = b;
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[GPS] уведомление о прибытии: " + t);
        }
    }

    private void dispose(Active a) {
        if (a.arrBar != null) {
            a.arrBar.removeAll();
            a.arrBar.setVisible(false);
            a.arrBar = null;
        }
        if (a.locatorSent && locator != null) {
            locator.remove(a.viewer, a.wpId);
            a.locatorSent = false;
        }
        if (a.bar != null) {
            a.bar.removeAll();
            a.bar.setVisible(false);
            a.bar = null;
        }
    }

    // ---------------- тик ----------------

    /** Обновление боссбаров, таймеров и авто-остановка по прибытии. */
    public void tick() {
        if (active.isEmpty()) {
            return;
        }
        Config.GpsOptions o = plugin.config().gps();
        // onTick вызывается раз в 5 игровых тиков, update-ticks - в игровых тиках.
        tickCounter++;
        int every = Math.max(1, o.updateTicks / 5);
        boolean refresh = tickCounter % every == 0;
        long now = System.currentTimeMillis();
        active.entrySet().removeIf(e -> {
            UUID id = e.getKey();
            Active a = e.getValue();
            Player viewer = plugin.getServer().getPlayer(id);
            if (viewer == null || !viewer.isOnline()) {
                dispose(a);
                return true;
            }
            if (a.expiresAt > 0L && now >= a.expiresAt) {
                dispose(a);
                return true;
            }
            if (!a.arrived && sameWorld(viewer, a) && distance(viewer, a) <= o.arriveRadius) {
                a.arrived = true;
                a.arrivedAt = now;
                notifyArrived(viewer, a);
            }
            if (a.arrived && now - a.arrivedAt > o.arrivedHoldMillis) {
                dispose(a);
                return true;
            }
            if (refresh && a.bar != null) {
                a.bar.setTitle(legacy(title(a, viewer, false)));
            }
            if (o.locator) {
                sendLocator(viewer, a, false);
            }
            if (refresh) {
                sendActionbar(viewer, a);
            }
            return false;
        });
    }

    // ---------------- текст/стрелка ----------------

    /** Текст с цветами -> строка с '\u00a7' (боссбар Bukkit не понимает '&'). */
    private static String legacy(String text) {
        return Msg.toSection(text);
    }

    /** Текст для боссбара/заполнителя с подстановками. */
    private String title(Active a, Player viewer, boolean compass) {
        Config.GpsOptions o = plugin.config().gps();
        String template = a.arrived
                ? (compass ? o.compassArrived : o.bossbarArrived)
                : (compass ? o.compassText : o.bossbarTitle);
        return fill(template, a, viewer);
    }

    /** Подстановки {arrow} {distance} {region} ... в произвольный шаблон. */
    private String fill(String template, Active a, Player viewer) {
        Config.GpsOptions o = plugin.config().gps();
        boolean here = sameWorld(viewer, a);
        double dist = here ? distance(viewer, a) : 0.0D;
        long chunks = (long) Math.floor(dist / 16.0D);
        long blocks = Math.round(dist);
        boolean useChunks = dist > 16.0D;
        long left = a.expiresAt > 0L ? Math.max(0L, (a.expiresAt - System.currentTimeMillis()) / 1000L) : 0L;
        Map<String, String> ph = new HashMap<>();
        ph.put("arrow", a.arrived ? o.arrow("arrived") : (here ? arrow(viewer, a) : "?"));
        ph.put("distance", here ? String.valueOf(useChunks ? chunks : blocks) : "?");
        ph.put("distance-chunks", here ? String.valueOf(chunks) : "?");
        ph.put("chunks", here ? String.valueOf(chunks) : "?");
        ph.put("blocks", here ? String.valueOf(blocks) : "?");
        ph.put("auto", here ? String.valueOf(useChunks ? chunks : blocks) : "?");
        ph.put("time", left > 0L ? new TimeFmt(plugin).timer(left) : "");
        ph.put("region", a.name == null ? "" : a.name);
        ph.put("world", a.world == null ? "" : a.world.getName());
        ph.put("x", String.valueOf(Math.round(a.x)));
        ph.put("y", String.valueOf(Math.round(a.y)));
        ph.put("z", String.valueOf(Math.round(a.z)));
        ph.put("player", viewer.getName());
        // Цвет из -c:<цвет> в виде &#RRGGBB (пусто, если не указан).
        // {target}: имя территории, а для координат - символ из gps.coords-symbol.
        ph.put("target", a.regionTarget ? (a.name == null ? "" : a.name) : o.coordsSymbol);
        ph.put("color", a.rgb >= 0 ? String.format("&#%06X", a.rgb) : "");
        ph.put("player_x", String.valueOf(viewer.getLocation().getBlockX()));
        ph.put("player_y", String.valueOf(viewer.getLocation().getBlockY()));
        ph.put("player_z", String.valueOf(viewer.getLocation().getBlockZ()));
        ph.put("player_world", viewer.getWorld().getName());
        String out = template;
        for (Map.Entry<String, String> e : ph.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        }
        return out;
    }

    /**
     * Стрелка по направлению на цель (8 секторов по рысканью).
     * Рысканье Minecraft: 0° = юг (+Z), 90° = запад (−X), поэтому направление
     */
    private String arrow(Player viewer, Active a) {
        Config.GpsOptions o = plugin.config().gps();
        Location pl = viewer.getLocation();
        double dx = nearestX(pl.getX(), a) - pl.getX();
        double dz = nearestZ(pl.getZ(), a) - pl.getZ();
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double rel = norm(targetYaw - pl.getYaw());
        int sector = (int) Math.round(rel / 45.0D);
        switch (sector) {
            case 0:
                return o.arrow("forward");
            case 1:
                return o.arrow("forward-right");
            case 2:
                return o.arrow("right");
            case 3:
                return o.arrow("back-right");
            case -1:
                return o.arrow("forward-left");
            case -2:
                return o.arrow("left");
            case -3:
                return o.arrow("back-left");
            default:
                return o.arrow("back");
        }
    }

    private static double norm(double a) {
        double r = a % 360.0D;
        if (r > 180.0D) {
            r -= 360.0D;
        } else if (r < -180.0D) {
            r += 360.0D;
        }
        return r;
    }

    private static boolean sameWorld(Player p, Active a) {
        return a.world == null || p.getWorld().equals(a.world);
    }

    private static double nearestX(double px, Active a) {
        return Math.max(a.minX, Math.min(a.maxX, px));
    }

    private static double nearestZ(double pz, Active a) {
        return Math.max(a.minZ, Math.min(a.maxZ, pz));
    }

    /**
     * Горизонтальная дистанция (X/Z) до ближайшей точки цели: для территории -
     * до её границы (внутри = 0), для точки - до самой точки.
     */
    private static double distance(Player p, Active a) {
        Location pl = p.getLocation();
        double dx = pl.getX() - nearestX(pl.getX(), a);
        double dz = pl.getZ() - nearestZ(pl.getZ(), a);
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---------------- заполнители ----------------

    /** Текст компаса для %qqregions_gps% ("" если GPS не активен). */
    public String compassText(UUID id) {
        Active a = id == null ? null : active.get(id);
        Player viewer = id == null ? null : plugin.getServer().getPlayer(id);
        if (a == null || viewer == null || !viewer.isOnline()) {
            return "";
        }
        // Заполнитель отдаёт готовые '\u00a7'-цвета: потребитель (скорборд, TAB, чат)
        // не обязан переводить '&'.
        return Msg.toSection(title(a, viewer, true));
    }

    /** Дистанция до цели GPS ("" если GPS не активен). */
    public String distance(UUID id) {
        Active a = id == null ? null : active.get(id);
        Player viewer = id == null ? null : plugin.getServer().getPlayer(id);
        if (a == null || viewer == null || !viewer.isOnline() || !sameWorld(viewer, a)) {
            return "";
        }
        return String.valueOf(Math.round(distance(viewer, a)));
    }

    /** Сколько секунд осталось у GPS ("" если GPS не активен или без таймера). */
    public String remaining(UUID id) {
        Active a = id == null ? null : active.get(id);
        if (a == null || a.expiresAt <= 0L) {
            return "";
        }
        return String.valueOf(Math.max(0L, (a.expiresAt - System.currentTimeMillis()) / 1000L));
    }

    /** Имя цели GPS ("" если GPS не активен). */
    public String targetName(UUID id) {
        Active a = id == null ? null : active.get(id);
        return a == null ? "" : (a.name == null ? "" : a.name);
    }

    public double targetX(UUID id) {
        Active a = id == null ? null : active.get(id);
        return a == null ? 0 : a.x;
    }

    public double targetY(UUID id) {
        Active a = id == null ? null : active.get(id);
        return a == null ? 0 : a.y;
    }

    public double targetZ(UUID id) {
        Active a = id == null ? null : active.get(id);
        return a == null ? 0 : a.z;
    }

    public String targetWorld(UUID id) {
        Active a = id == null ? null : active.get(id);
        return a == null || a.world == null ? "" : a.world.getName();
    }

    // ---------------- события ----------------

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stop(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        // GPS не «ведёт» через миры: цель лежит в своём мире.
        Active a = active.get(e.getPlayer().getUniqueId());
        if (a != null && a.world != null && !e.getPlayer().getWorld().equals(a.world)) {
            stop(e.getPlayer().getUniqueId());
        }
    }

    /** Активный GPS игрока. */
    private static final class Active {
        final Player target;
        final String name;
        final World world;
        final double x;
        final double y;
        final double z;
        /** Прямоугольник цели по X/Z (точка - вырожденный прямоугольник). */
        final double minX;
        final double minZ;
        final double maxX;
        final double maxZ;
        /** Когда GPS выключится сам (мс, 0 = без ограничения). */
        final long expiresAt;
        BossBar bar;
        BossBar arrBar;
        int rgb = -1;
        String msg;
        boolean regionTarget;
        Player viewer;
        final UUID wpId = UUID.randomUUID();
        boolean locatorSent;
        int lastLx;
        int lastLz;
        int lastLy;
        boolean arrived;
        long arrivedAt;

        Active(Player target, String name, World world, double x, double y, double z,
               double minX, double minZ, double maxX, double maxZ,
               long now, long expiresAt) {
            this.target = target;
            this.name = name;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.minX = minX;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxZ = maxZ;
            this.arrivedAt = now;
            this.expiresAt = expiresAt;
        }
    }
}
