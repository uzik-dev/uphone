package dev.vlads.uphone.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

import java.util.Random;

/**
 * Water on the glass as beads, like drops on a phone in a photo: round and oval beads of every size at fixed places,
 * each a dark clear body with a bright spot of light, a lighter edge on the far side and a soft shadow. The small ones
 * dry first. While the phone is very wet a few drops slowly slide down and gather the beads on their way. One picture
 * of a bead is painted once; the beads are that picture, placed and stretched.
 */
final class Beads {
    /** The picture is SIZE pixels square, and the bead in it has the radius BODY. */
    private static final int SIZE = 64, BODY = 24;
    private static final int POOL = 220;
    private static Identifier bead;
    /** x and y in 0..1, radius, how much longer than wide, which way it points, and how wet the phone must be for it to stay. */
    private static final float[][] BEADS = plan();
    /** The sliding drops: start x and y in 0..1, how far it goes in units, how fast, and where in its round it is at time 0. */
    private static final float[][] SLIDERS = {
            {0.18f, 0.10f, 90, 2.2f, 0.0f}, {0.46f, 0.22f, 110, 1.6f, 0.37f}, {0.72f, 0.08f, 80, 2.6f, 0.71f},
            {0.33f, 0.45f, 100, 1.9f, 0.52f}, {0.85f, 0.38f, 70, 1.4f, 0.14f}};

    private Beads() {
    }

    private static float[][] plan() {
        Random r = new Random(0xBEAD5);
        float[][] out = new float[POOL][];
        for (int i = 0; i < POOL; i++) {
            float kind = r.nextFloat(), radius;
            if (kind < 0.65f) radius = 0.9f + r.nextFloat() * 1.1f;
            else if (kind < 0.92f) radius = 2.2f + r.nextFloat() * 2f;
            else radius = 4.5f + r.nextFloat() * 3.5f;
            float size = (radius - 0.9f) / 7.1f;
            float stretch = radius > 2.5f ? 1 + r.nextFloat() * 0.45f : 1 + r.nextFloat() * 0.15f;
            float angle = (r.nextFloat() - 0.5f) * 1.2f; // mostly upright: the water has run down a little
            float stays = (1 - (float) Math.sqrt(size)) * 0.8f + r.nextFloat() * 0.05f;
            out[i] = new float[]{r.nextFloat(), r.nextFloat(), radius, stretch, angle, stays};
        }
        return out;
    }

    /** Over the screen at (x, y), w by h with corners of that radius, as wet as {@code wet} (0..1). */
    static void draw(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, float wet, boolean slow) {
        if (bead == null) bead = Bake.texture("bead", SIZE, SIZE, paint());
        int count = Math.min(POOL, Math.round((slow ? 80 : 150) * w * h / (200f * 434f)));
        for (int i = 0; i < count; i++) {
            float[] b = BEADS[i];
            float alpha = Math.min(1, (wet - b[5]) / 0.12f);
            if (alpha <= 0) continue;
            float cx = b[0] * w, cy = b[1] * h;
            if (Bake.depth(cx, cy, w, h, radius) < b[2] * b[3] + 1.5f) continue; // not in the corners, not over the edge
            drop(g, x + cx, y + cy, b[2], b[2] * b[3], b[4], alpha);
        }
        float soaked = (wet - 0.55f) / 0.2f;
        if (soaked > 0 && !slow) slide(g, x, y, w, h, radius, Math.min(1, soaked));
    }

    /** A few drops that run down the glass, growing as they take up the beads they meet, and a faint wet line behind. */
    private static void slide(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, float alpha) {
        double t = System.currentTimeMillis() / 1000.0;
        for (float[] s : SLIDERS) {
            float length = s[2], travel = length / s[3], round = travel + 3; // seconds on the way, and a pause at the end
            float at = (float) (((t / round) + s[4]) % 1) * round;
            float run = Math.min(length, at * s[3]), done = run / length;
            float fade = at > travel ? Math.max(0, 1 - (at - travel) * 2) : Math.min(1, done * 10);
            if (fade <= 0.02f) continue;
            float cx = s[0] * w + (float) Math.sin(at * 0.6 + s[4] * 9) * 1.2f, top = s[1] * h, cy = top + run;
            float r = 2.4f + 2.2f * done;
            if (Bake.depth(cx, cy, w, h, radius) < r * 1.3f + 1.5f) continue;
            Draw.rect(g, x + cx - 0.45f, y + top, 0.9f, run, Draw.withAlpha(0x14284C, 0.16f * fade * alpha));
            drop(g, x + cx, y + cy, r, r * 1.35f, 0, fade * alpha);
        }
    }

    /** One bead: its picture, rx wide and ry tall in units, turned by the angle. */
    private static void drop(GuiGraphicsExtractor g, float cx, float cy, float rx, float ry, float angle, float alpha) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        if (angle != 0) pose.rotate(angle);
        pose.scale(rx / BODY, ry / BODY);
        pose.translate(-SIZE / 2f, -SIZE / 2f);
        g.blit(RenderPipelines.GUI_TEXTURED, bead, 0, 0, 0, 0, SIZE, SIZE, SIZE, SIZE, Draw.withAlpha(0xFFFFFF, alpha));
        pose.popMatrix();
    }

    // ---- the picture of a bead ----

    private static float smooth(float a, float b, float v) {
        float t = Math.max(0, Math.min(1, (v - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** The bead lit from the top left: a dark body with a lighter edge on the far side, a spot of light and a shadow. */
    private static int[] paint() {
        int[] out = new int[SIZE * SIZE];
        for (int py = 0; py < SIZE; py++) {
            for (int px = 0; px < SIZE; px++) {
                float dx = (px + 0.5f - SIZE / 2f) / BODY, dy = (py + 0.5f - SIZE / 2f) / BODY;
                float r = (float) Math.hypot(dx, dy);
                float[] c = {0, 0, 0, 0}; // r, g, b, a, painted over from below
                float rs = (float) Math.hypot(dx - 0.10f, dy - 0.15f);
                float shadow = 0.34f * (float) Math.pow(Math.max(0, 1 - Math.max(0, rs - 0.9f) / 0.4f), 2);
                over(c, 4, 10, 24, shadow);
                float cover = Math.max(0, Math.min(1, (1 - r) * BODY + 0.5f));
                if (cover > 0) {
                    float dark = 0.34f + 0.40f * smooth(0.4f, 1f, r);
                    over(c, 14, 30, 62, dark * cover);
                    float lean = r > 0 ? (dx * 0.62f + dy * 0.78f) / r : 0; // towards the lower right, away from the light
                    over(c, 150, 205, 255, 0.5f * smooth(0.3f, 0.92f, r) * smooth(0.25f, 0.95f, lean) * (1 - smooth(0.93f, 1f, r)) * cover);
                    float lit = r > 0 ? (-dx * 0.62f - dy * 0.78f) / r : 0;
                    over(c, 225, 238, 255, 0.4f * smooth(0.84f, 0.97f, r) * smooth(0.3f, 0.9f, lit) * cover);
                    float spot = (float) Math.hypot(dx + 0.36f, dy + 0.42f);
                    over(c, 255, 255, 255, 0.95f * (float) Math.pow(Math.max(0, 1 - spot / 0.2f), 1.4) * cover);
                    float spark = (float) Math.hypot(dx - 0.36f, dy - 0.4f);
                    over(c, 255, 255, 255, 0.45f * Math.max(0, 1 - spark / 0.08f) * cover);
                }
                if (c[3] <= 0.002f) continue;
                out[py * SIZE + px] = Math.round(Math.min(1, c[3]) * 255) << 24 | Math.round(c[0]) << 16 | Math.round(c[1]) << 8 | Math.round(c[2]);
            }
        }
        return out;
    }

    /** Paints a colour over what is there; c holds the colour as it is (not premultiplied) and its alpha. */
    private static void over(float[] c, float r, float g, float b, float a) {
        if (a <= 0) return;
        float na = a + c[3] * (1 - a);
        c[0] = (r * a + c[0] * c[3] * (1 - a)) / na;
        c[1] = (g * a + c[1] * c[3] * (1 - a)) / na;
        c[2] = (b * a + c[2] * c[3] * (1 - a)) / na;
        c[3] = na;
    }
}
