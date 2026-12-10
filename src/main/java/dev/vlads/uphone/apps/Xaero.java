package dev.vlads.uphone.apps;

import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The waypoints of Xaero's Minimap (Xaero's World Map shows the same ones), when that mod is installed. Reached by
 * reflection, so the phone needs no copy of the mod to be built or to run; if the mod changes inside, the phone
 * falls back to its own places and says why in the log.
 */
final class Xaero {
    /** A waypoint as the phone sees it. {@code way} is Xaero's own object. */
    record Mark(Object way, String name, int x, int y, int z, boolean yKnown, boolean hidden) {
    }

    private static boolean broken;

    private Xaero() {
    }

    private static Object call(Object on, String method) throws ReflectiveOperationException {
        return on.getClass().getMethod(method).invoke(on);
    }

    private static Object session() throws ReflectiveOperationException {
        if (broken || !FabricLoader.getInstance().isModLoaded("xaerominimap")) return null;
        Object module = Class.forName("xaero.hud.minimap.BuiltInHudModules").getField("MINIMAP").get(null);
        return call(module, "getCurrentSession");
    }

    /** The world whose waypoints the minimap is showing, or null. */
    private static Object world(Object session) throws ReflectiveOperationException {
        return session == null ? null : call(call(session, "getWorldManager"), "getCurrentWorld");
    }

    private static void failed(Throwable e) {
        broken = true;
        UPhone.LOG.warn("Cannot reach Xaero's waypoints, using the phone's own places", e);
    }

    static boolean ready() {
        try {
            Object world = world(session());
            return world != null && call(world, "getCurrentWaypointSet") != null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            failed(e);
            return false;
        }
    }

    /** The dimension those waypoints belong to: the minimap can be switched to look at another one. */
    static String dimension(String mine) {
        try {
            Object world = world(session());
            Object key = world == null ? null : call(world, "getDimId");
            return key instanceof net.minecraft.resources.ResourceKey<?> k ? k.identifier().getPath() : mine;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            failed(e);
            return mine;
        }
    }

    static List<Mark> marks() {
        List<Mark> out = new ArrayList<>();
        try {
            Object world = world(session());
            Object set = world == null ? null : call(world, "getCurrentWaypointSet");
            if (set == null) return out;
            for (Object way : (Iterable<?>) call(set, "getWaypoints")) {
                if ((boolean) call(way, "isTemporary")) continue;
                out.add(new Mark(way, (String) call(way, "getLocalizedName"), (int) call(way, "getX"),
                        (int) call(way, "getY"), (int) call(way, "getZ"), (boolean) call(way, "isYIncluded"),
                        (boolean) call(way, "isDisabled")));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            failed(e);
        }
        return out;
    }

    private static String initial(String name) {
        return name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
    }

    private static void changed(Object session, Object world) throws ReflectiveOperationException {
        Object ways = call(session, "getWaypointSession");
        ways.getClass().getMethod("setSetChangedTime", long.class).invoke(ways, System.currentTimeMillis());
        Object io = call(session, "getWorldManagerIO");
        io.getClass().getMethod("saveWorld", Class.forName("xaero.hud.minimap.world.MinimapWorld")).invoke(io, world);
    }

    static boolean add(String name, int x, int y, int z) {
        try {
            Object session = session(), world = world(session);
            Object set = world == null ? null : call(world, "getCurrentWaypointSet");
            if (set == null) return false;
            Class<?> color = Class.forName("xaero.hud.minimap.waypoint.WaypointColor");
            Class<?> waypoint = Class.forName("xaero.common.minimap.waypoints.Waypoint");
            Object way = waypoint.getConstructor(int.class, int.class, int.class, String.class, String.class, color)
                    .newInstance(x, y, z, name, initial(name), color.getMethod("getRandom").invoke(null));
            set.getClass().getMethod("add", waypoint).invoke(set, way);
            changed(session, world);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            failed(e);
            return false;
        }
    }

    /** The waypoint is still one of the set on screen: the world or the set may have changed under an open page. */
    private static boolean holds(Object set, Object way) throws ReflectiveOperationException {
        for (Object other : (Iterable<?>) call(set, "getWaypoints")) if (other == way) return true;
        return false;
    }

    static void rename(Mark mark, String name) {
        try {
            Object session = session(), world = world(session);
            Object set = world == null ? null : call(world, "getCurrentWaypointSet");
            Object way = mark.way();
            if (set == null || !holds(set, way)) return;
            // The letter on the map follows the name, unless the player chose a symbol of their own.
            if (initial(mark.name()).equals(call(way, "getSymbol")))
                way.getClass().getMethod("setSymbol", String.class).invoke(way, initial(name));
            way.getClass().getMethod("setName", String.class).invoke(way, name);
            changed(session, world);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            failed(e);
        }
    }

    /** False when it was not there to remove. */
    static boolean remove(Mark mark) {
        try {
            Object session = session(), world = world(session);
            Object set = world == null ? null : call(world, "getCurrentWaypointSet");
            if (set == null || !holds(set, mark.way())) return false;
            set.getClass().getMethod("remove", Class.forName("xaero.common.minimap.waypoints.Waypoint"))
                    .invoke(set, mark.way());
            changed(session, world);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            failed(e);
            return false;
        }
    }
}
