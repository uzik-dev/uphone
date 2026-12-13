package dev.vlads.uphone.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;

/**
 * The charm on the player's own phone: where it hangs and how it swings. It is a pendulum in the phone's own frame,
 * pushed by steps, turning round and the cursor, that rests against the body and does not go into it.
 */
public final class Dangle {
    /** Where on the edge the ring is. Saved by number, so new places only ever go at the end. */
    public enum Spot {
        UPPER, CORNER, MIDDLE, LOWER;

        public static Spot of(int n) {
            return n >= 0 && n < values().length ? values()[n] : UPPER;
        }
    }

    /**
     * @param inset  how far in from the body's side edge the ring is
     * @param y      how far under the body's top edge
     * @param out    how far outwards the chain ends from the ring
     * @param drop   how far under the ring the middle of the charm is
     * @param radius of the charm, round that middle
     * @param off    how far the ring stands off the side of the body
     */
    record Hang(float inset, float y, float out, float drop, float radius, float off) {
    }

    /** From hanging straight down, in the phone's own frame; positive towards the phone's right. */
    private static float angle, spin, lastYaw;
    private static long swungAt;
    private static boolean grabbed;

    private Dangle() {
    }

    /** The charm of the flat phone drawn on the screen, or ({@code solid}) of the one drawn with the world. */
    static Hang hang(PhoneModel model, PhoneStyle style, boolean solid) {
        float inset = 0, y = 40;
        switch (style.spot()) {
            case CORNER -> inset = y = model.frameR * 0.3f;
            case MIDDLE -> y = model.bodyH() * 0.46f;
            case LOWER -> y = model.bodyH() - 80;
            default -> {
            }
        }
        boolean cased = style.cover() != PhoneStyle.Case.NONE;
        return solid ? new Hang(inset, y, 62 + inset, 111, 30, (cased ? PhoneMesh.CASE : 0) + 3)
                : new Hang(inset, y, 40 + inset, 106, 27, cased ? PhoneModel.RIM : 0);
    }

    /** How far the charm may swing from straight down towards the phone before it would reach into it, radians. */
    private static float room(Hang hang, float bodyH) {
        float wall = hang.inset - hang.off, floor = bodyH - hang.y;
        for (float a = 0; a < 1.6f; a += 0.02f) {
            float cx = hang.out * Mth.cos(a) - hang.drop * Mth.sin(a), cy = hang.out * Mth.sin(a) + hang.drop * Mth.cos(a);
            float dx = Math.max(0, cx - wall), dy = Math.max(0, cy - floor);
            if (dx * dx + dy * dy < hang.radius * hang.radius) return Math.max(0, a - 0.02f);
        }
        return 1.6f;
    }

    /**
     * Moves the charm on and returns its angle. Call once a frame, from whoever draws it.
     *
     * @param side -1 or 1: the edge it hangs on
     * @param roll how far the phone is turned on its side, radians
     */
    static float swing(Hang hang, float bodyH, float side, float roll) {
        var player = Minecraft.getInstance().player;
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - swungAt) / 1e9f);
        swungAt = now;
        float yaw = player.getYRot(), turned = Mth.wrapDegrees(yaw - lastYaw);
        lastYaw = yaw;
        if (!grabbed) {
            float walk = (float) Math.min(1, player.getDeltaMovement().horizontalDistance() * 6);
            float push = (float) Math.sin(player.moveDist * Math.PI) * walk * 12;
            spin += (push - 40 * Mth.sin(angle + roll) - 3 * spin) * dt + Mth.clamp(turned, -20, 20) * 0.03f;
            angle += spin * dt;
        }
        stop(hang, bodyH, side);
        return angle;
    }

    /** The body and the furthest it can fly out. A soft stop: most of the speed is lost, and a slow touch just rests. */
    private static void stop(Hang hang, float bodyH, float side) {
        float out = side * angle, least = -room(hang, bodyH), most = 1.2f;
        if (out >= least && out <= most) return;
        angle = side * Mth.clamp(out, least, most);
        if (side * spin * (out < least ? 1 : -1) < 0) spin = Math.abs(spin) > 1.5f ? -spin * 0.15f : 0;
    }

    /** The cursor holds the charm at ({@code x}, {@code y}) from the ring, in body units. */
    static void grab(Hang hang, float bodyH, float side, float roll, double x, double y) {
        float wanted = (float) Math.atan2(x, Math.max(1, y)) - (float) Math.atan2(side * hang.out, hang.drop);
        long now = System.nanoTime();
        float dt = Math.max(0.008f, Math.min(0.05f, (now - swungAt) / 1e9f));
        if (grabbed) spin = Mth.clamp((wanted - angle) / dt, -9, 9);
        grabbed = true;
        angle = wanted;
        stop(hang, bodyH, side);
    }

    static void letGo() {
        grabbed = false;
    }

    static boolean grabbed() {
        return grabbed;
    }

    /** Where the middle of the charm is from the ring, in body units, y downwards. */
    static float[] middle(Hang hang, float side) {
        float x = side * hang.out, cos = Mth.cos(angle), sin = Mth.sin(angle);
        return new float[]{x * cos + hang.drop * sin, -x * sin + hang.drop * cos};
    }

    // ---- the heartbeat of a paired heart ----

    /** 0 to 1: two quick beats, then a rest. */
    public static float beat() {
        float p = System.currentTimeMillis() % 1200 / 1200f;
        return Math.min(1, bump(p, 0.12f) + 0.65f * bump(p, 0.36f));
    }

    private static float bump(float p, float at) {
        float d = (p - at) / 0.075f;
        return (float) Math.exp(-d * d);
    }

    /** The light on a beating charm: the world's, up to full with each beat. */
    static int beatLight(int light, float beat) {
        return LightCoordsUtil.pack(Math.round(Mth.lerp(beat, LightCoordsUtil.block(light), 15)), LightCoordsUtil.sky(light));
    }
}
