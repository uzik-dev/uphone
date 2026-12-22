package dev.vlads.uphone.ui;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * A skin put on for a while to look at from the third person. Only this game draws it: the server and the other players
 * see the player's own skin, and nothing is changed on the account.
 */
public final class SkinTryOn {
    public static final int SECONDS = 90;

    private static ClientAsset.Texture body;
    private static PlayerModelType model;
    private static long until;
    private static CameraType before;

    private SkinTryOn() {
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (body != null && (mc.player == null || System.currentTimeMillis() > until)) stop();
        });
    }

    public static void start(Identifier texture, boolean slim) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (body == null) before = mc.options.getCameraType();
        body = new ClientAsset.ResourceTexture(texture, texture);
        model = slim ? PlayerModelType.SLIM : PlayerModelType.WIDE;
        until = System.currentTimeMillis() + SECONDS * 1000L;
        mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        Phone.INSTANCE.putAway();
    }

    public static boolean on() {
        return body != null;
    }

    public static void stop() {
        if (body == null) return;
        body = null;
        // A view the player has chosen since is left as it is.
        Minecraft mc = Minecraft.getInstance();
        if (before != null && mc.options.getCameraType() == CameraType.THIRD_PERSON_FRONT) mc.options.setCameraType(before);
    }

    /** The player's skin with the one tried on over it; cape and wings stay. */
    public static PlayerSkin dress(PlayerSkin own) {
        return body == null ? own : new PlayerSkin(body, own.cape(), own.elytra(), model, false);
    }
}
