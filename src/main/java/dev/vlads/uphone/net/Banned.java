package dev.vlads.uphone.net;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The relay can bar a player (by nick or by Minecraft account): it answers "banned" and the phone stops working for them.
 * It is remembered in the config, so the phone stays shut offline too; it keeps asking the relay now and then, and is
 * opened again when the relay lets the player in. A game server ({@link Relay#game}) can shut the phone only for as
 * long as the player stays on it, and can never lift the relay's ban. Nothing here can stop someone who edits the
 * mod's files.
 */
public final class Banned {
    /** Barred by the game server the phone is on; not written down. */
    private static boolean here;

    private Banned() {
    }

    public static boolean on() {
        return here || PhoneConfig.get().banned;
    }

    static void forgetSession() {
        here = false;
    }

    /** The relay said so: shut the phone (now, if it is out). */
    static void set() {
        PhoneConfig cfg = PhoneConfig.get();
        Minecraft mc = Minecraft.getInstance();
        boolean game = Relay.game();
        mc.execute(() -> {
            boolean was = on();
            if (game) {
                here = true;
            } else if (!cfg.banned) {
                cfg.banned = true;
                cfg.save(); // told once; the phone says so again when taken out
            }
            Phone.INSTANCE.putAway();
            if (!was && mc.player != null) mc.player.sendOverlayMessage(Component.translatable("uphone.banned"));
        });
    }

    /** The relay let the player in. */
    static void clear() {
        boolean game = Relay.game();
        Minecraft.getInstance().execute(() -> {
            if (game) {
                here = false;
                return;
            }
            PhoneConfig cfg = PhoneConfig.get();
            if (!cfg.banned) return;
            cfg.banned = false;
            cfg.save();
        });
    }

    /** Said when the phone is taken out while it is barred. */
    public static void tell() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.translatable("uphone.banned"));
    }
}
