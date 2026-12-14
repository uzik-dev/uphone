package dev.vlads.uphone.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.Map;

/**
 * The charm of a phone: where it hangs and how it moves. The chain is a rope of short links with the charm as a heavy
 * end, moved by gravity, by looking round, walking, jumping and the cursor, lying against the body and never in it.
 * <p>
 * Its points are {@code x0, y0, x1, y1, ...} from the ring, in body units, x towards the phone's right and y down: the
 * anchor on the split ring, the {@link #LINKS} joints of the chain (the last one is where the charm hangs) and the
 * middle of the charm.
 */
public final class Dangle {
    /** How many pieces the chain bends in. */
    static final int LINKS = 5;
    private static final int POINTS = LINKS + 2, CHARM = LINKS + 1;
    /** Body units a second a second; a second of swing damps to about a tenth. */
    private static final float GRAVITY = 3000, DAMPING = 2.4f, STEP = 1 / 120f;
    /** How far under the charm's middle the chain ends, and where the chain starts from the ring. */
    private static final float UNDER = 42, ANCHOR_X = 9, ANCHOR_Y = 8;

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

    /** The own charm: where its points are and where they were a step ago. */
    private static final float[] at = new float[2 * POINTS], was = new float[2 * POINTS];
    private static final Map<String, float[]> RESTING = new HashMap<>();
    private static Hang hung;
    private static float hungSide, lastYaw, lastPitch, holdX, holdY, spare;
    private static double lastRise;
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

    /** Straight from the anchor down and a little out: where a chain starts before it has settled. */
    private static float[] straight(Hang hang, float side) {
        float[] p = new float[2 * POINTS];
        float x = side * ANCHOR_X, y = ANCHOR_Y, each = length(hang) / LINKS;
        for (int i = 0; i < POINTS; i++) {
            p[2 * i] = x;
            p[2 * i + 1] = y;
            float step = i == LINKS ? UNDER : each;
            x += side * step * 0.45f;
            y += step * 0.89f;
        }
        return p;
    }

    private static float length(Hang hang) {
        return (float) Math.hypot(hang.out - ANCHOR_X, hang.drop - UNDER - ANCHOR_Y);
    }

    /** One step of {@link #STEP} seconds: every free point keeps its speed, falls, and the chain is pulled to length. */
    private static void step(float[] p, float[] old, Hang hang, float bodyH, float side, float gx, float gy,
                             boolean held) {
        float keep = 1 - DAMPING * STEP;
        for (int i = 1; i < POINTS; i++) {
            int x = 2 * i, y = x + 1;
            float vx = (p[x] - old[x]) * keep, vy = (p[y] - old[y]) * keep;
            old[x] = p[x];
            old[y] = p[y];
            p[x] += vx + gx * STEP * STEP;
            p[y] += vy + gy * STEP * STEP;
        }
        if (held) {
            p[2 * CHARM] = holdX;
            p[2 * CHARM + 1] = holdY;
        }
        float each = length(hang) / LINKS;
        for (int round = 0; round < 8; round++) {
            for (int i = 0; i < POINTS - 1; i++) pull(p, i, i + 1, i == LINKS ? UNDER : each, held, 1);
            // A chain does not fold back on itself: points two apart are gently kept from coming close.
            for (int i = 0; i < LINKS - 1; i++) pull(p, i, i + 2, 2 * each, held, 0.08f);
            for (int i = 1; i < POINTS; i++) {
                if (!(held && i == CHARM)) keepOut(p, old, i, i == CHARM ? hang.radius : 3, hang, bodyH, side);
            }
        }
    }

    private static void pull(float[] p, int a, int b, float want, boolean held, float stiff) {
        float dx = p[2 * b] - p[2 * a], dy = p[2 * b + 1] - p[2 * a + 1];
        float length = (float) Math.max(0.001, Math.hypot(dx, dy));
        // The anchor and a held charm do not give; the charm is heavy, so the links move rather than it.
        float wa = a == 0 ? 0 : a == CHARM && held ? 0 : a == CHARM ? 0.2f : 1;
        float wb = b == CHARM && held ? 0 : b == CHARM ? 0.2f : 1;
        if (wa + wb == 0) return;
        float by = (length - want) / length * stiff / (wa + wb);
        p[2 * a] += dx * by * wa;
        p[2 * a + 1] += dy * by * wa;
        p[2 * b] -= dx * by * wb;
        p[2 * b + 1] -= dy * by * wb;
    }

    /** Pushes a point of that size out of the body of the phone; what it hits stops it. */
    private static void keepOut(float[] p, float[] old, int i, float r, Hang hang, float bodyH, float side) {
        float wall = hang.inset - hang.off, top = -hang.y, floor = bodyH - hang.y;
        float out = side * p[2 * i], y = p[2 * i + 1]; // out: away from the phone
        float dx = Math.max(0, out - wall), dy = y < top ? y - top : y > floor ? y - floor : 0;
        float distance = (float) Math.hypot(dx, dy);
        if (distance >= r) return;
        if (distance < 0.001f) { // inside: out through the edge it hangs on
            p[2 * i] = side * (wall + r);
            old[2 * i] = p[2 * i];
            return;
        }
        float push = (r - distance) / distance;
        p[2 * i] += side * dx * push;
        p[2 * i + 1] += dy * push;
        if (dx > 0) old[2 * i] = p[2 * i];
        if (dy != 0) old[2 * i + 1] = p[2 * i + 1];
    }

    /** How a charm hangs still: for phones that are not moved, worked out once for each way of hanging. */
    static float[] rest(Hang hang, float bodyH, float side) {
        return RESTING.computeIfAbsent(hang + " " + bodyH + " " + side, key -> {
            float[] p = straight(hang, side), old = p.clone();
            for (int i = 0; i < 480; i++) step(p, old, hang, bodyH, side, 0, GRAVITY, false);
            return p;
        });
    }

    /**
     * Moves the own charm on and returns its points. Call once a frame, from whoever draws it.
     *
     * @param side -1 or 1: the edge it hangs on
     * @param roll how far the phone is turned on its side, radians
     */
    static float[] swing(Hang hang, float bodyH, float side, float roll) {
        var player = Minecraft.getInstance().player;
        long now = System.nanoTime();
        float dt = (now - swungAt) / 1e9f;
        swungAt = now;
        double rise = player.getDeltaMovement().y;
        float yaw = player.getYRot(), pitch = player.getXRot();
        if (!hang.equals(hung) || side != hungSide || dt > 0.5f) { // another phone, or not looked at for a while
            hung = hang;
            hungSide = side;
            System.arraycopy(rest(hang, bodyH, side), 0, at, 0, at.length);
            System.arraycopy(at, 0, was, 0, at.length);
            lastYaw = yaw;
            lastPitch = pitch;
            lastRise = rise;
            spare = 0;
            dt = 0;
        }
        // What the phone's own movement gives the free points: looking round, up and down, jumping and landing.
        float turned = Mth.clamp(Mth.wrapDegrees(yaw - lastYaw), -20, 20);
        float tipped = Mth.clamp(pitch - lastPitch, -20, 20);
        float jolt = (float) Mth.clamp(rise - lastRise, -1, 1);
        lastYaw = yaw;
        lastPitch = pitch;
        lastRise = rise;
        float kickX = turned * 4, kickY = -tipped * 3 + jolt * 250;
        for (int i = 1; i < POINTS; i++) {
            was[2 * i] -= kickX * STEP * i / CHARM;
            was[2 * i + 1] -= kickY * STEP * i / CHARM;
        }
        float walk = (float) Math.min(1, player.getDeltaMovement().horizontalDistance() * 6);
        float push = (float) Math.sin(player.moveDist * Math.PI) * walk * 1100;
        float gx = -Mth.sin(roll) * GRAVITY + push, gy = Mth.cos(roll) * GRAVITY;
        spare = Math.min(spare + Math.min(dt, 0.05f), 6 * STEP);
        for (; spare >= STEP; spare -= STEP) step(at, was, hang, bodyH, side, gx, gy, grabbed);
        return at;
    }

    /** The cursor holds the charm at ({@code x}, {@code y}) from the ring, in body units; as far as the chain lets. */
    static void grab(Hang hang, float side, double x, double y) {
        double dx = x - side * ANCHOR_X, dy = y - ANCHOR_Y, far = Math.hypot(dx, dy);
        double most = length(hang) + UNDER, by = far > most ? most / far : 1;
        holdX = (float) (side * ANCHOR_X + dx * by);
        holdY = (float) (ANCHOR_Y + dy * by);
        float wall = hang.inset - hang.off;
        if (side * holdX < wall + hang.radius && holdY > -hang.y) holdX = side * (wall + hang.radius);
        grabbed = true;
    }

    static void letGo() {
        grabbed = false;
    }

    static boolean grabbed() {
        return grabbed;
    }

    /** Where the middle of the charm with these points is from the ring, in body units, y downwards. */
    static float[] middle(float[] points) {
        return new float[]{points[2 * CHARM], points[2 * CHARM + 1]};
    }

    /** How far the charm is turned from hanging straight down, radians, positive towards the phone's right. */
    static float lean(float[] points) {
        return (float) Math.atan2(points[2 * CHARM] - points[2 * LINKS], points[2 * CHARM + 1] - points[2 * LINKS + 1]);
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
