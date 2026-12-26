package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import org.joml.Matrix3x2fStack;

import java.util.Random;

/**
 * A wet phone: after the player has been in water the screen glitches (it jitters, and bars of colour smear across it)
 * and beads of water sit on the glass ({@link Beads}) until it dries. In water it stays wet; out of it it dries in
 * about two and a half minutes, half as fast in the rain. A small card at the bottom of the screen says how long that
 * will take, and has a "Wipe" button: while it is on, a finger (the mouse in touch mode) dragged over the screen dries
 * it faster, and the drags are not passed to the app. Nothing is told to the relay and nothing is saved: a new game
 * starts dry.
 */
public final class Wet {
    /** Seconds from soaked to dry out of water; in the rain it takes twice as long. */
    private static final float DRY_SECONDS = 150;
    /** How far a drag (in display units) has to go to dry the phone from soaked, with the cloth. */
    private static final float WIPE_UNITS = 700;
    private static float wet;
    /** How much it dries a tick as things are now (0 in water), and whether the player is wiping. */
    private static float perTick;
    private static boolean inWater, wiping;
    private static double lastX, lastY;
    /** Where the card's button was drawn last: x, y, width, height, and when. */
    private static final float[] BUTTON = new float[4];
    private static long buttonAt;

    private Wet() {
    }

    /** 0 dry, 1 soaked. */
    public static float level() {
        return wet;
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        var p = mc.player;
        boolean hazards = PhoneConfig.get().hazards;
        inWater = hazards && p != null && p.isInWater();
        perTick = p == null || inWater ? 0 : 1 / (DRY_SECONDS * 20) / (p.isInWaterOrRain() ? 2 : 1);
        if (p == null || !hazards) {
            wet = 0;
        } else if (inWater) {
            wet = 1;
        } else if (wet > 0) {
            wet = Math.max(0, wet - perTick);
        }
        if (wet < 0.04f || inWater) wiping = false;
    }

    /** Whole minutes until it is dry on its own, at least one; 0 when it will not dry now (in water). */
    public static int minutesLeft() {
        return perTick <= 0 ? 0 : Math.max(1, (int) Math.ceil(wet / perTick / 20 / 60));
    }

    public static boolean wiping() {
        return wiping;
    }

    /** A press at (x, y) in display units: true when it was on the card's button, which turns wiping on or off. */
    static boolean tap(double x, double y) {
        if (wet < 0.04f || inWater || System.currentTimeMillis() - buttonAt > 300 || !Draw.inside(x, y, BUTTON[0], BUTTON[1], BUTTON[2], BUTTON[3])) {
            return false;
        }
        wiping = !wiping;
        return true;
    }

    /** The finger came down on the glass while wiping. */
    static void wipeFrom(double x, double y) {
        lastX = x;
        lastY = y;
    }

    /** The finger moved while wiping: the way it went dries the screen. */
    static void wipeTo(double x, double y) {
        if (!wiping || inWater) return;
        wet = Math.max(0, wet - (float) Math.hypot(x - lastX, y - lastY) / WIPE_UNITS);
        lastX = x;
        lastY = y;
    }

    /** The glitch changes about eleven times a second. */
    private static long slot() {
        return System.currentTimeMillis() / 90;
    }

    /** Shakes the screen a little, now and then: call with the pose pushed, before drawing the display. */
    static void shake(Matrix3x2fStack pose) {
        if (wet < 0.04f) return;
        Random r = new Random(slot() * 17 + 3);
        if (r.nextFloat() > 0.15f + 0.5f * wet) return; // a twitch, not a constant tremble
        pose.translate((r.nextFloat() - 0.5f) * 2.4f * wet, (r.nextFloat() - 0.5f) * 1.2f * wet);
    }

    private static int fade(int argb, float by) {
        int a = Math.round((argb >>> 24) * Math.max(0, Math.min(1, by)));
        return a << 24 | argb & 0xFFFFFF;
    }

    /** The card at the bottom of the screen: how it is, how long it takes, and the button to wipe. */
    private static void card(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        float cw = w - 16, ch = 26, cx = x + 8, cy = y + h - 88; // over the dock and under the tab bars of the apps (they start 52 from the bottom)
        Draw.roundRect(g, cx, cy, cw, ch, 9, 0xD0141A22);
        float bw = inWater ? 0 : 52;
        float room = cw - bw - 16;
        String second = inWater ? I18n.get("uphone.wet.water") : wiping ? I18n.get("uphone.wet.wiping")
                : I18n.get("uphone.wet.dry", minutesLeft());
        Draw.text(g, Draw.fit(I18n.get("uphone.wet.title"), room), cx + 8, cy + 4, 0xFFFFFFFF);
        Draw.text(g, Draw.fit(second, room), cx + 8, cy + 14, 0xFFB4BDC9);
        if (inWater) {
            buttonAt = 0;
            return;
        }
        BUTTON[0] = cx + cw - bw - 4;
        BUTTON[1] = cy + 4;
        BUTTON[2] = bw;
        BUTTON[3] = ch - 8;
        buttonAt = System.currentTimeMillis();
        Draw.roundRect(g, BUTTON[0], BUTTON[1], bw, BUTTON[3], BUTTON[3] / 2, wiping ? 0xFF34C759 : 0xFF0A84FF);
        String label = I18n.get(wiping ? "uphone.wet.done" : "uphone.wet.wipe");
        Draw.centered(g, label, BUTTON[0] + bw / 2, BUTTON[1] + 5, Draw.shrink(label, 1, bw - 6), 0xFFFFFFFF);
    }

    /** Smeared colour and beads of water over the screen at (x, y), and the card that says how to dry it. */
    static void draw(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        float a = wet;
        if (a < 0.04f) return;
        Draw.rect(g, x + 1, y + 1, w - 2, h - 2, fade(0x143A8CFF, a)); // a faint wash of water
        Random r = new Random(slot());
        int bars = 2 + (int) (a * 7);
        int[] colors = {0x66FF2A6D, 0x6600E5FF, 0x44FFFFFF};
        for (int i = 0; i < bars; i++) {
            float bw = w * (0.3f + 0.6f * r.nextFloat()), bx = x + 2 + (w - 4 - bw) * r.nextFloat();
            float bh = 1 + r.nextFloat() * (2 + 8 * a), by = y + 2 + (h - 4 - bh) * r.nextFloat();
            Draw.rect(g, bx, by, bw, bh, fade(colors[r.nextInt(colors.length)], 0.25f + a * 0.5f));
            // The same bar shifted and in another colour: a smear.
            Draw.rect(g, Math.min(x + w - 2 - bw, bx + 2 + 3 * a), by, bw, Math.max(1, bh * 0.6f), fade(colors[r.nextInt(colors.length)], 0.2f + a * 0.4f));
        }
        Beads.draw(g, x, y, w, h, Phone.INSTANCE.model().screenR, a, Fx.slow());
        card(g, x, y, w, h);
    }
}
