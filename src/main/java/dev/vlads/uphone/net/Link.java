package dev.vlads.uphone.net;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Devices;
import net.minecraft.client.Minecraft;

/**
 * The phone's connection to the world. Mobile internet is free for everyone but does not reach below Y=0; Wi-Fi comes
 * from a router, the player's own or a friend's that is shared with them, within {@link #RANGE} blocks. Flight mode
 * cuts both. The relay is connected only while one of them is there, and holds messages for the phone until it is back.
 */
public final class Link {
    /** How far a router reaches, in blocks. */
    public static final double RANGE = 32;
    /** The line is kept this long after the signal goes, so that walking along its edge does not drop and redial. */
    private static final long GRACE_MS = 5000;

    public enum Source {NONE, MOBILE, WIFI}

    private static Source source = Source.NONE;
    private static long goodAt;
    private static boolean seen;

    private Link() {
    }

    /** Mobile internet: on in the control centre, not in flight mode, and not below Y=0. */
    static boolean mobile(boolean switchedOn, boolean airplane, double y) {
        return switchedOn && !airplane && y >= 0;
    }

    /** Wi-Fi: on in the control centre, not in flight mode, and a router near enough. */
    static boolean wifi(boolean switchedOn, boolean airplane, double distanceToRouter) {
        return switchedOn && !airplane && distanceToRouter <= RANGE;
    }

    /** Every client tick: what the phone catches now. */
    public static void tick(Minecraft mc) {
        PhoneConfig cfg = PhoneConfig.get();
        if (mc.player == null || mc.level == null) {
            source = Source.NONE;
            return;
        }
        if (wifi(cfg.wifi, cfg.airplane, Devices.routerDistance(mc))) source = Source.WIFI;
        else if (mobile(cfg.mobile, cfg.airplane, mc.player.getY())) source = Source.MOBILE;
        else source = Source.NONE;
        if (source != Source.NONE) {
            goodAt = System.currentTimeMillis();
            seen = true;
        }
    }

    /** Where the signal comes from this moment. */
    public static Source source() {
        return source;
    }

    /** Whether the phone is on the network: a signal now, or one that went only a moment ago. */
    public static boolean online() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.airplane) return false;
        if (source != Source.NONE) return true;
        return seen && System.currentTimeMillis() - goodAt < GRACE_MS;
    }

    /** The opposite, for the places that wait for the network. */
    public static boolean down() {
        return !online();
    }
}
