package dev.qqregions.gps;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Показ цели GPS в «локаторе» (locator bar, 1.21.6+) через пакет waypoint PacketEvents.
 *
 * <p>Класс целиком работает через рефлексию: у плагина НЕТ compile-зависимости от
 * PacketEvents, его классы не загружаются, пока не включён {@code gps.type: LOCATOR}
 * и {@code gps.locator.enabled: true}. Любая ошибка (нет PacketEvents, сменился API
 * при обновлении) гасится: GPS продолжает жить без локатора, в лог — одно предупреждение.
 */
final class LocatorBridge {

    private static final String PE = "com.github.retrooper.packetevents.";

    private final Logger log;
    private boolean failed;
    private boolean ready;

    private Object api;
    private Object pm;
    private Method sendPacket;
    private Constructor<?> wrapperCtor;
    private Object opTrack;
    private Object opUpdate;
    private Object opUntrack;
    private Constructor<?> trackedCtor;
    private Constructor<?> infoCtor;
    private Constructor<?> vecCtor;
    private Constructor<?> iconCtor;
    private Constructor<?> colorCtor;
    private Method eitherLeft;
    private Object defaultStyle;
    private Object bowtieStyle;

    LocatorBridge(Logger log) {
        this.log = log;
    }

    /** Доступен ли PacketEvents (и удалось ли подготовить API). */
    boolean available() {
        if (failed) {
            return false;
        }
        if (ready) {
            return true;
        }
        try {
            if (Bukkit.getPluginManager().getPlugin("packetevents") == null
                    && Bukkit.getPluginManager().getPlugin("PacketEvents") == null) {
                throw new IllegalStateException("плагин PacketEvents не найден на сервере");
            }
            Class<?> peClass = Class.forName(PE + "PacketEvents");
            api = peClass.getMethod("getAPI").invoke(null);
            // Методы берём у ПУБЛИЧНЫХ классов API (реализация закрытая -> IllegalAccessException).
            Class<?> apiClass = Class.forName(PE + "PacketEventsAPI");
            Object pm = apiClass.getMethod("getPlayerManager").invoke(api);
            Class<?> pmClass = Class.forName(PE + "manager.player.PlayerManager");
            Class<?> wrapperBase = Class.forName(PE + "wrapper.PacketWrapper");
            for (Method m : pmClass.getMethods()) {
                if (m.getName().equals("sendPacket") && m.getParameterCount() == 2
                        && m.getParameterTypes()[1] == wrapperBase
                        && !m.getParameterTypes()[0].isPrimitive()) {
                    sendPacket = m;
                    break;
                }
            }
            if (sendPacket == null) {
                for (Method m : pmClass.getMethods()) {
                    if (m.getName().equals("sendPacket") && m.getParameterCount() == 2
                            && m.getParameterTypes()[1] != Object.class
                            && m.getParameterTypes()[1].isAssignableFrom(wrapperBase)) {
                        sendPacket = m;
                        break;
                    }
                }
            }
            if (sendPacket != null) {
                sendPacket.setAccessible(true);
            }
            if (sendPacket == null) {
                throw new IllegalStateException("не найден PlayerManager#sendPacket");
            }
            this.pm = pm;

            Class<?> wrapper = Class.forName(PE + "wrapper.play.server.WrapperPlayServerWaypoint");
            Class<?> opClass = Class.forName(PE + "wrapper.play.server.WrapperPlayServerWaypoint$Operation");
            Class<?> tracked = Class.forName(PE + "protocol.world.waypoint.TrackedWaypoint");
            Class<?> infoBase = Class.forName(PE + "protocol.world.waypoint.WaypointInfo");
            Class<?> vecInfo = Class.forName(PE + "protocol.world.waypoint.Vec3iWaypointInfo");
            Class<?> icon = Class.forName(PE + "protocol.world.waypoint.WaypointIcon");
            Class<?> color = Class.forName(PE + "protocol.color.Color");
            Class<?> vec = Class.forName(PE + "util.Vector3i");
            Class<?> either = Class.forName(PE + "util.Either");
            Class<?> resLoc = Class.forName(PE + "resources.ResourceLocation");

            wrapperCtor = wrapper.getConstructor(opClass, tracked);
            opTrack = enumConst(opClass, "TRACK");
            opUpdate = enumConst(opClass, "UPDATE");
            opUntrack = enumConst(opClass, "UNTRACK");
            trackedCtor = tracked.getConstructor(either, icon, infoBase);
            vecCtor = vec.getConstructor(int.class, int.class, int.class);
            infoCtor = vecInfo.getConstructor(vec);
            iconCtor = icon.getConstructor(resLoc, color);
            colorCtor = color.getConstructor(int.class);
            eitherLeft = either.getMethod("createLeft", Object.class);
            defaultStyle = icon.getField("ICON_STYLE_DEFAULT").get(null);
            try {
                bowtieStyle = icon.getField("ICON_STYLE_BOWTIE").get(null);
            } catch (Throwable ignored) {
                bowtieStyle = defaultStyle;
            }
            ready = true;
            return true;
        } catch (Throwable t) {
            failed = true;
            log.warning("[GPS] LOCATOR недоступен (" + t.getClass().getSimpleName() + ": "
                    + t.getMessage() + "). GPS работает без локатора. "
                    + "Нужен плагин PacketEvents 2.9+ (поддержка waypoint, 1.21.6+).");
            return false;
        }
    }

    private static Object enumConst(Class<?> c, String name) {
        for (Object o : c.getEnumConstants()) {
            if (((Enum<?>) o).name().equals(name)) {
                return o;
            }
        }
        throw new IllegalStateException("нет " + c.getSimpleName() + "." + name);
    }

    /**
     * Отправить/обновить метку.
     *
     * @param first true — первый пакет (TRACK), иначе UPDATE
     * @param rgb   цвет 0xRRGGBB или -1 (по умолчанию клиента)
     */
    void send(Player viewer, UUID waypointId, int x, int y, int z, int rgb, boolean bowtie, boolean first) {
        if (!available()) {
            return;
        }
        try {
            packet(viewer, first ? opTrack : opUpdate, waypointId, x, y, z, rgb, bowtie);
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Убрать метку. */
    void remove(Player viewer, UUID waypointId) {
        if (!ready || viewer == null || !viewer.isOnline()) {
            return;
        }
        try {
            packet(viewer, opUntrack, waypointId, 0, 0, 0, -1, false);
        } catch (Throwable t) {
            fail(t);
        }
    }

    private void packet(Player viewer, Object op, UUID id, int x, int y, int z, int rgb, boolean bowtie)
            throws Throwable {
        Object pos = vecCtor.newInstance(x, y, z);
        Object info = infoCtor.newInstance(pos);
        Object col = rgb >= 0 ? colorCtor.newInstance(rgb) : null;
        Object icon = iconCtor.newInstance(bowtie ? bowtieStyle : defaultStyle, col);
        Object tracked = trackedCtor.newInstance(eitherLeft.invoke(null, id), icon, info);
        Object w = wrapperCtor.newInstance(op, tracked);
        sendPacket.invoke(pm, viewer, w);
    }

    private void fail(Throwable t) {
        if (!failed) {
            failed = true;
            ready = false;
            log.warning("[GPS] LOCATOR отключён после ошибки: " + t + ". GPS продолжит без локатора.");
        }
    }
}
