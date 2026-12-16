package dev.vlads.uphone.net;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The relay can bar a player (by nick or by Minecraft account): it answers "banned" and the phone stops working for them.
 * It is remembered in the config, so the phone stays shut offline too; it keeps asking the relay now and then, and is
 * opened again when the relay lets the player in. Nothing here can stop someone who edits the mod's files.
 */
public final class Banned {
    private Banned() {
    }

    public static boolean on() {
        return PhoneConfig.get().banned;
    }

    /** The relay said so: shut the phone (now, if it is out). */
    static void set() {
        PhoneConfig cfg = PhoneConfig.get();
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            boolean was = cfg.banned;
            cfg.banned = true;
            if (!was) cfg.save(); // told once; the phone says so again when taken out
            Phone.INSTANCE.putAway();
            if (!was && mc.player != null) mc.player.sendOverlayMessage(Component.translatable("uphone.banned"));
        });
    }

    /** The relay let the player in. */
    static void clear() {
        Minecraft.getInstance().execute(() -> {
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
