package dev.vlads.uphone.ui;

import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** Who holds a phone, and who holds it at arm's length (a selfie, a video call): that decides how the arm is drawn. */
public final class Selfie {
    /** How far the front camera is from the eyes, in blocks; the arm with the phone reaches towards it. */
    public static final float DISTANCE = 1.6f;
    private static boolean front;
    private static CameraType before = CameraType.FIRST_PERSON;
    private static Object owner;

    private Selfie() {
    }

    /** Our front camera is on: the game looks back at the player from arm's length. */
    public static boolean local() {
        return front;
    }

    /** The front camera on or off, for the camera app or a video call. */
    public static void flip(Object who) {
        if (front) {
            release(owner);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        before = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        front = true;
        owner = who;
    }

    /** Gives the view back, if this owner turned the front camera on. */
    public static void release(Object who) {
        if (!front || owner != who) return;
        front = false;
        Minecraft.getInstance().options.setCameraType(before);
    }

    /** The player's phone is out: they are drawn holding it in the off hand. */
    public static boolean holds(Player p) {
        if (p == Minecraft.getInstance().player) return Phone.INSTANCE.outAmount() > 0.5f;
        return Messenger.phoneLook(p.getGameProfile().name()) >= 0;
    }

    public static boolean of(Player p) {
        Minecraft mc = Minecraft.getInstance();
        if (p == mc.player) return local() && Phone.INSTANCE.outAmount() > 0.5f;
        return Messenger.phoneLook(p.getGameProfile().name()) >= 100;
    }
}
