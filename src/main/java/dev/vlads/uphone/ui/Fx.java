package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;

/**
 * What the body of the phone does by itself: its side buttons go in, it leans under a finger, trembles with a
 * notification, gets wet under water, and calms down when the game runs slowly.
 */
public final class Fx {
    public static final int POWER = 0, VOLUME_UP = 1, VOLUME_DOWN = 2;
    private static final long PRESS_MS = 240, LEAN_MS = 260, SHAKE_MS = 450, VOLUME_MS = 1600;
    /** Ticks of drying from soaked to dry. */
    private static final float DRY = 25 * 20;

    private static final long[] pressed = new long[3];
    private static long leanAt, buzzAt, volumeAt;
    private static float leanX, leanY;
    private static float wet;
    private static boolean under, slow;
    private static int slowFor, fastFor;

    private Fx() {
    }

    /** A side button was pressed: it goes in, and the phone leans away from the finger. */
    public static void press(int button) {
        pressed[button] = System.currentTimeMillis();
        lean(button == POWER ? 1 : -1, -0.4f);
    }

    /** How far a side button is in, 0 to 1. */
    static float depth(int button) {
        long age = System.currentTimeMillis() - pressed[button];
        return age < 0 || age >= PRESS_MS ? 0 : (float) Math.sin(Math.PI * age / PRESS_MS);
    }

    static float[] depths() {
        return new float[]{depth(POWER), depth(VOLUME_UP), depth(VOLUME_DOWN)};
    }

    /** A finger on the phone at x, y, each -1 to 1 from the middle. */
    static void lean(float x, float y) {
        leanAt = System.currentTimeMillis();
        leanX = Math.max(-1, Math.min(1, x));
        leanY = Math.max(-1, Math.min(1, y));
    }

    /** {@code {x, y}} of the lean right now: where the finger is times how far it has gone. */
    static float[] leaning() {
        long age = System.currentTimeMillis() - leanAt;
        float a = age >= LEAN_MS || slow ? 0 : (float) Math.sin(Math.PI * age / LEAN_MS);
        return new float[]{leanX * a, leanY * a};
    }

    /** The motor: a notification shakes the phone in the hand. */
    public static void buzz() {
        if (PhoneConfig.get().vibration && !PhoneConfig.get().dnd) buzzAt = System.currentTimeMillis();
    }

    /** How far to the side the shaking has the phone now, in GUI units. */
    static float shake() {
        long age = System.currentTimeMillis() - buzzAt;
        return age >= SHAKE_MS ? 0 : (float) Math.sin(age / 14.0) * 2.4f * (1 - age / (float) SHAKE_MS);
    }

    // ---- water ----

    /** The eyes are under water: the screen is out. */
    public static boolean underWater() {
        return under;
    }

    public static float wetness() {
        return wet;
    }

    /** Drops on the glass, fewer as it dries. */
    static void drops(GuiGraphicsExtractor g, float x, float w, float h) {
        if (wet <= 0) return;
        for (int i = 0; i < 26; i++) {
            if (i / 26f > wet) break;
            float dx = x + 8 + (i * 61 % 97) / 97f * (w - 16), dy = 14 + (i * 43 % 89) / 89f * (h - 30);
            float r = 2 + i * 7 % 4;
            Draw.circle(g, dx, dy, r, 0x3399D6FF);
            Draw.circle(g, dx - r * 0.3f, dy - r * 0.3f, r * 0.32f, 0xAAFFFFFF);
        }
    }

    // ---- the volume bar ----

    public static void showVolume() {
        volumeAt = System.currentTimeMillis();
    }

    /** Beside the buttons for a moment after one was pressed. */
    static void volume(GuiGraphicsExtractor g, float x) {
        if (System.currentTimeMillis() - volumeAt > VOLUME_MS) return;
        float h = 90, top = 90, full = h * PhoneConfig.get().phoneVolume / 100f;
        Draw.roundRect(g, x + 6, top, 12, h, 6, 0xCC3A3A3C);
        if (full > 0) Draw.roundRect(g, x + 6, top + h - Math.max(6, full), 12, Math.max(6, full), 6, 0xFFF0F0F0);
        Draw.centered(g, PhoneConfig.get().phoneVolume + "%", x + 14, top + h + 4, 0xFFFFFFFF);
    }

    // ---- a slow game ----

    /** The game runs too slowly: no animations and no solid arm until it picks up. */
    public static boolean slow() {
        return slow;
    }

    static void tick(Minecraft mc, boolean phoneOut) {
        LocalPlayer p = mc.player;
        boolean hazards = PhoneConfig.get().hazards;
        boolean submerged = hazards && p != null && phoneOut && p.isUnderWater();
        under = submerged;
        if (p == null || !hazards) wet = 0;
        else if (submerged) wet = 1;
        else if (wet > 0) wet = Math.max(0, wet - 1 / DRY);

        if (!PhoneConfig.get().lowFpsSaver || p == null) {
            slow = false;
            slowFor = fastFor = 0;
        } else if (mc.isWindowActive() && !mc.isPaused()) { // the game holds itself back in the background
            int fps = mc.getFps(), cap = mc.options.framerateLimit().get();
            int low = Math.min(30, cap - 8), good = Math.min(50, cap - 3);
            slowFor = fps > 0 && fps < low ? slowFor + 1 : 0;
            fastFor = fps >= good ? fastFor + 1 : 0;
            if (slowFor > 60) slow = true;
            else if (fastFor > 200) slow = false;
        }
        Anim.instant = slow;
    }

    // ---- the screen going off ----

    /**
     * A screen {@code off} of the way out, as an old television: the picture closes to a bright line, the line to a
     * dot, and the dot goes.
     */
    static void screenOff(GuiGraphicsExtractor g, float x, float w, float h, float off) {
        if (off <= 0.001f) return;
        if (off >= 0.999f) {
            Draw.rect(g, x, 0, w, h, 0xFF000000);
            return;
        }
        float tall = Math.min(1, off / 0.65f), thin = Math.max(0, (off - 0.65f) / 0.35f);
        float band = Math.max(3, h * (1 - tall) * (1 - tall)), across = Math.max(3, w * (1 - thin) * (1 - thin));
        float top = (h - band) / 2, left = x + (w - across) / 2;
        Draw.rect(g, x, 0, w, top, 0xFF000000);
        Draw.rect(g, x, top + band, w, h - top - band, 0xFF000000);
        Draw.rect(g, x, top, left - x, band, 0xFF000000);
        Draw.rect(g, left + across, top, x + w - left - across, band, 0xFF000000);
        Draw.roundRect(g, left, top, across, band, Math.min(across, band) / 2, Draw.withAlpha(0xFFFFFF, tall * 0.95f));
        if (thin > 0) Draw.circle(g, x + w / 2, h / 2, 2 + 5 * (1 - thin), Draw.withAlpha(0xFFFFFF, 0.5f));
    }
}
