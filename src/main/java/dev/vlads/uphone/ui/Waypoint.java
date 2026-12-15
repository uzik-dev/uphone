package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.net.Locations;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;

/**
 * An arrow at the top of the game that leads to a chosen spot, with the way left under it. The spot is a saved place
 * or a point sent in a chat; in a message it is written as "⚑ x y z dimension name", which reads well enough on a
 * phone that does not know it.
 */
public final class Waypoint {
    private static final String MARK = "⚑ ";
    private static final int ARRIVED = 4;
    /** On elytra one passes high over the spot and covers some blocks a tick. */
    private static final int ARRIVED_FLYING = 24;
    /** Where the player was a tick ago: a fast flyer may jump over the spot between two looks. */
    private static double lastX = Double.NaN, lastZ;

    public static final class Target {
        public String server = "", dim = "", name = "";
        public int x, y, z;
        /** False for a spot saved without a height. */
        public boolean height = true;
    }

    private Waypoint() {
    }

    /** The server's address; one's own worlds are told apart by name. */
    private static String world() {
        Minecraft mc = Minecraft.getInstance();
        var own = mc.getSingleplayerServer();
        return own == null ? Locations.server(mc) : "local:" + own.getWorldData().getLevelName();
    }

    public static Target target(String name, String dim, int x, int y, int z, boolean height) {
        Target t = new Target();
        t.name = name;
        t.dim = dim;
        t.x = x;
        t.y = y;
        t.z = z;
        t.height = height;
        return t;
    }

    public static void set(Target t) {
        t.server = world();
        PhoneConfig.get().waypoint = t;
        PhoneConfig.get().save();
    }

    public static void clear() {
        PhoneConfig.get().waypoint = null;
        PhoneConfig.get().save();
    }

    /** Whether the arrow leads there now. */
    public static boolean leadsTo(String dim, int x, int z) {
        Target t = PhoneConfig.get().waypoint;
        return t != null && t.dim.equals(dim) && t.x == x && t.z == z && t.server.equals(world());
    }

    /** A spot as a message. */
    public static String message(Target t) {
        String name = t.name.replaceAll("\\s+", " ").strip();
        if (name.length() > 40) name = name.substring(0, 40);
        return MARK + t.x + " " + (t.height ? String.valueOf(t.y) : "~") + " " + t.z + " " + t.dim + (name.isEmpty() ? "" : " " + name);
    }

    /** The spot a message holds, or null when it is ordinary words. Another player wrote it: everything is checked. */
    public static Target parse(String text) {
        if (text == null || !text.startsWith(MARK) || text.length() > 120) return null;
        String[] p = text.substring(MARK.length()).split(" ", 5);
        if (p.length < 4 || !p[3].matches("[a-z0-9_./:-]{1,48}")) return null;
        try {
            boolean height = !p[1].equals("~");
            int x = Integer.parseInt(p[0]), y = height ? Integer.parseInt(p[1]) : 0, z = Integer.parseInt(p[2]);
            if (Math.abs((long) x) > 30_000_000 || Math.abs((long) z) > 30_000_000 || Math.abs((long) y) > 4096) return null;
            return target(p.length > 4 ? p[4] : "", p[3], x, y, z, height);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Every tick: the arrow goes once the player is there. */
    public static void tick(Minecraft mc) {
        Target t = PhoneConfig.get().waypoint;
        if (t == null || mc.player == null || mc.level == null || !t.server.equals(world())
                || !t.dim.equals(mc.level.dimension().identifier().getPath())) {
            lastX = Double.NaN;
            return;
        }
        double x = mc.player.getX(), z = mc.player.getZ(), tx = t.x + 0.5, tz = t.z + 0.5;
        double fromX = lastX, fromZ = lastZ;
        lastX = x;
        lastZ = z;
        boolean flying = mc.player.isFallFlying() || mc.player.getAbilities().flying;
        // The nearest point of the way walked or flown since the last look; a long jump is a teleport, not a way.
        double nearX = x, nearZ = z;
        if (!Double.isNaN(fromX) && Math.hypot(x - fromX, z - fromZ) < 40) {
            double dx = x - fromX, dz = z - fromZ, length = dx * dx + dz * dz;
            double k = length == 0 ? 0 : Math.max(0, Math.min(1, ((tx - fromX) * dx + (tz - fromZ) * dz) / length));
            nearX = fromX + dx * k;
            nearZ = fromZ + dz * k;
        }
        if (Math.hypot(tx - nearX, tz - nearZ) > (flying ? ARRIVED_FLYING : ARRIVED)) return;
        if (!flying && t.height && Math.abs(t.y - mc.player.getY()) > 8) return;
        lastX = Double.NaN;
        clear();
        Banner.notify(Apps.PLACES, I18n.get("uphone.waypoint.arrived"), t.name);
        Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.7f);
    }

    /** The HUD element. */
    public static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        Target t = PhoneConfig.get().waypoint;
        if (t == null || mc.player == null || mc.level == null || mc.gui.screen() != null || !t.server.equals(world())) return;
        String dim = mc.level.dimension().identifier().getPath();
        double x = t.x + 0.5, z = t.z + 0.5;
        String note = null;
        if (!t.dim.equals(dim)) {
            // The Nether is the overworld eight times over, so the way there can still be shown.
            if (t.dim.equals("overworld") && dim.equals("the_nether")) {
                x /= 8;
                z /= 8;
                note = I18n.get("uphone.waypoint.through_nether");
            } else if (t.dim.equals("the_nether") && dim.equals("overworld")) {
                x *= 8;
                z *= 8;
                note = I18n.get("uphone.waypoint.through_overworld");
            } else {
                note = I18n.get("uphone.waypoint.other");
            }
        }
        boolean arrow = note == null || dim.equals("overworld") || dim.equals("the_nether");
        double dx = x - mc.player.getX(), dz = z - mc.player.getZ();
        float turn = (float) (Math.toDegrees(Math.atan2(-dx, dz)) - mc.player.getViewYRot(delta.getGameTimeDeltaPartialTick(true)));
        int middle = g.guiWidth() / 2, top = 34;
        if (arrow) {
            g.pose().pushMatrix();
            g.pose().translate(middle, top);
            g.pose().rotate((float) Math.toRadians(turn));
            for (int i = 0; i < 8; i++) g.fill(-i - 2, -9 + i, i + 2, -8 + i, 0x90000000); // shadow under the head
            for (int i = 0; i < 7; i++) g.fill(-i - 1, -8 + i, i + 1, -7 + i, 0xFFFFD60A);
            g.fill(-3, -1, 3, 9, 0x90000000);
            g.fill(-2, -1, 2, 8, 0xFFFFD60A);
            g.pose().popMatrix();
        }
        String way = (arrow ? (int) Math.hypot(dx, dz) + " " + I18n.get("uphone.waypoint.blocks") : "");
        if (note == null && t.height) {
            int up = (int) Math.round(t.y - mc.player.getY());
            if (Math.abs(up) > 3) way += (up > 0 ? "  ↑" : "  ↓") + Math.abs(up);
        }
        String head = t.name.isEmpty() ? way : way.isEmpty() ? t.name : t.name + " · " + way;
        line(g, mc, head, middle, top + 12, 0xFFFFFFFF);
        if (note != null) line(g, mc, note, middle, top + 22, 0xFFFFD60A);
    }

    private static void line(GuiGraphicsExtractor g, Minecraft mc, String s, int middle, int y, int color) {
        g.text(mc.font, s, middle - mc.font.width(s) / 2, y, color, true);
    }
}
