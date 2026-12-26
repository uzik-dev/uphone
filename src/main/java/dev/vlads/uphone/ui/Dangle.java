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

    /**
     * Where the ring is. Saved by number: 0 to 3 are the first four places on the side edge, so they keep their
     * numbers; from {@link #FREE} on the player put it anywhere along the side and the bottom edge, the number
     * counting {@link #STEPS} steps along that way. Never on the top edge.
     */
    public record Spot(int code) {
        public static final Spot UPPER = new Spot(0), CORNER = new Spot(1), MIDDLE = new Spot(2), LOWER = new Spot(3);
        public static final int FREE = 4, STEPS = 1000;

        public static Spot of(int n) {
            return n >= 0 && n <= FREE + STEPS ? new Spot(n) : UPPER;
        }

        /** The ring that far along the way, 0 (high on the side) to 1 (far end of the bottom edge). */
        public static Spot at(float t) {
            return new Spot(FREE + Math.round(Mth.clamp(t, 0, 1) * STEPS));
        }

        /** The number it is saved and sent by. */
        public int ordinal() {
            return code;
        }

        public boolean free() {
            return code >= FREE;
        }

        public float t() {
            return (code - FREE) / (float) STEPS;
        }

        public String name() {
            return switch (code) {
                case 0 -> "UPPER";
                case 1 -> "CORNER";
                case 2 -> "MIDDLE";
                case 3 -> "LOWER";
                default -> "FREE";
            };
        }
    }

    /** The highest the ring goes on the side edge, under the top of the body. */
    private static final float HIGHEST = 40;

    /** The two stretches of the way: down the side edge, then along the bottom edge; so far in from each corner. */
    private static float[] stretches(PhoneModel model) {
        float corner = model.frameR;
        return new float[]{Math.max(1, model.bodyH() - corner - HIGHEST), Math.max(1, model.bodyW() - 2 * corner), corner};
    }

    /**
     * The ring at that point of the way, on the edge it hangs from (the right one): how far in from the side edge,
     * how far under the top of the body, and whether it is on the bottom edge. The bottom is the body's own height.
     */
    public static float[] ringAt(PhoneModel model, float t) {
        float[] way = stretches(model);
        float along = Mth.clamp(t, 0, 1) * (way[0] + way[1]);
        if (along <= way[0]) return new float[]{0, HIGHEST + along, 0};
        return new float[]{way[2] + along - way[0], model.bodyH(), 1};
    }

    /** Where the ring of that style is on the right edge: how far in from the side edge, and how far under the body's top. */
    public static float[] ringOf(PhoneModel model, PhoneStyle style) {
        Hang hang = hang(model, style, false);
        return new float[]{hang.inset, hang.bottom ? model.bodyH() : hang.y};
    }

    /** The point of the way nearest to a point of the body (x from its left edge, y from its top): {@code t} for {@link Spot#at}. */
    public static float nearest(PhoneModel model, float x, float y) {
        float[] way = stretches(model);
        float side = Mth.clamp(y, HIGHEST, HIGHEST + way[0]);
        float low = Mth.clamp(x, model.bodyW() - way[2] - way[1], model.bodyW() - way[2]);
        double toSide = Math.hypot(x - model.bodyW(), y - side), toBottom = Math.hypot(x - low, y - model.bodyH());
        float along = toSide <= toBottom ? side - HIGHEST : way[0] + (model.bodyW() - way[2] - low);
        return along / (way[0] + way[1]);
    }

    /**
     * @param inset  how far in from the body's side edge the ring is
     * @param y      how far under the body's top edge
     * @param out    how far outwards the chain ends from the ring
     * @param drop   how far under the ring the middle of the charm is
     * @param radius of the charm, round that middle
     * @param off    how far the ring stands off the side of the body (or under its bottom edge, on that one)
     * @param floor  how far under the ring the body's bottom edge is; negative on the bottom edge
     * @param bottom the ring is on the bottom edge, not the side
     */
    record Hang(float inset, float y, float out, float drop, float radius, float off, float floor, boolean bottom) {
    }

    /** The own charm: where its points are and where they were a step ago. */
    private static final float[] at = new float[2 * POINTS], was = new float[2 * POINTS];
    private static final Map<Resting, float[]> RESTING = new HashMap<>();

    private record Resting(Hang hang, float bodyH, float side) {
    }

    private static Hang hung;
    private static float hungSide, lastYaw, lastPitch, holdX, holdY, spare;
    private static double lastRise;
    private static long swungAt;
    private static boolean grabbed;

    private Dangle() {
    }

    /** The charm of the flat phone drawn on the screen, or ({@code solid}) of the one drawn with the world. */
    static Hang hang(PhoneModel model, PhoneStyle style, boolean solid) {
        float inset = 0, y = HIGHEST;
        boolean cased = style.cover() != PhoneStyle.Case.NONE;
        float off = solid ? (cased ? PhoneMesh.CASE : 0) + 3 : cased ? PhoneModel.RIM : 0;
        boolean free = style.spot().free(), bottom = false;
        if (free) { // the chain is as long wherever the ring is
            float[] at = ringAt(model, style.spot().t());
            inset = at[0];
            bottom = at[2] > 0;
            y = bottom ? model.bodyH() + off : at[1];
        } else {
            switch (style.spot().code()) {
                case 1 -> inset = y = model.frameR * 0.3f;
                case 2 -> y = model.bodyH() * 0.46f;
                case 3 -> y = model.bodyH() - 80;
                default -> {
                }
            }
        }
        float reach = free ? 0 : inset, floor = model.bodyH() - y;
        return solid ? new Hang(inset, y, 62 + reach, 111, 30, off, floor, bottom)
                : new Hang(inset, y, 40 + reach, 106, 27, off, floor, bottom);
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
        float wall = hang.inset - hang.off, top = -hang.y, floor = hang.floor;
        float out = side * p[2 * i], y = p[2 * i + 1]; // out: away from the phone
        float dx = Math.max(0, out - wall), dy = y < top ? y - top : y > floor ? y - floor : 0;
        float distance = (float) Math.hypot(dx, dy);
        if (distance >= r) return;
        if (distance < 0.001f) { // inside: out through the edge it hangs on
            if (hang.bottom && floor + r - y < wall + r - out) { // a ring on the bottom edge: down, not across
                p[2 * i + 1] = floor + r;
                old[2 * i + 1] = p[2 * i + 1];
                return;
            }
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
        Resting key = new Resting(hang, bodyH, side);
        float[] p = RESTING.get(key);
        if (p == null) {
            p = straight(hang, side);
            float[] old = p.clone();
            for (int i = 0; i < 480; i++) step(p, old, hang, bodyH, side, 0, GRAVITY, false);
            RESTING.put(key, p);
        }
        return p;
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
        // A cat half of a pair is drawn to the other half when it is near: it leans towards it and floats a little.
        float near = CharmLink.closeness();
        if (near > 0.01f) {
            gx += CharmLink.sideways() * near * GRAVITY * 0.9f;
            gy -= near * GRAVITY * 0.35f;
        }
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
        if (side * holdX < wall + hang.radius && holdY > -hang.y && holdY < hang.floor + hang.radius) holdX = side * (wall + hang.radius);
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
