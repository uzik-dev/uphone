package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Where the player died, for the way back to the dropped things: the last few are kept and shown in the Places and
 * Maps apps, and a banner says so after coming back to life. Nothing leaves this computer. Game thread.
 */
final class Deaths {
    private static final int KEEP = 3;
    private static boolean dead;
    /** Recorded but not told yet: the death screen hides banners. */
    private static PhoneConfig.Death untold;

    private Deaths() {
    }

    /** The server's address; one's own worlds are told apart by name. */
    static String world() {
        Minecraft mc = Minecraft.getInstance();
        var own = mc.getSingleplayerServer();
        return own == null ? Locations.server(mc) : "local:" + own.getWorldData().getLevelName();
    }

    /** The deaths of the server or world the player is in, newest first. */
    static List<PhoneConfig.Death> here() {
        String world = world();
        return PhoneConfig.get().deaths.stream().filter(d -> d.server.equals(world)).toList();
    }

    static void remove(PhoneConfig.Death death) {
        PhoneConfig.get().deaths.remove(death);
        PhoneConfig.get().save();
    }

    /** "14:05" for today's, "3 Dec" for an older one. */
    static String when(long at) {
        ZonedDateTime time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault());
        boolean today = time.toLocalDate().equals(LocalDate.now(time.getZone()));
        return DateTimeFormatter.ofPattern(today ? "HH:mm" : "d MMM", Phone.locale()).format(time);
    }

    /** Every tick. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            dead = false;
            untold = null;
            return;
        }
        if (mc.player.isDeadOrDying()) {
            if (!dead) record(mc);
            dead = true;
            return;
        }
        dead = false;
        if (untold != null && mc.gui.screen() == null) {
            Banner.notify(Apps.PLACES, I18n.get("uphone.death.title"),
                    I18n.get("uphone.death.saved", untold.x, untold.y, untold.z));
            untold = null;
        }
    }

    private static void record(Minecraft mc) {
        PhoneConfig.Death d = new PhoneConfig.Death();
        d.server = world();
        d.dim = mc.level.dimension().identifier().getPath();
        d.x = mc.player.getBlockX();
        d.y = mc.player.getBlockY();
        d.z = mc.player.getBlockZ();
        d.at = System.currentTimeMillis();
        List<PhoneConfig.Death> deaths = PhoneConfig.get().deaths;
        // Joining again while still dead is the same death.
        if (!deaths.isEmpty()) {
            PhoneConfig.Death last = deaths.getFirst();
            if (last.x == d.x && last.y == d.y && last.z == d.z && last.dim.equals(d.dim) && last.server.equals(d.server)) return;
        }
        deaths.add(0, d);
        while (deaths.size() > KEEP) deaths.removeLast();
        PhoneConfig.get().save();
        untold = d;
    }
}
