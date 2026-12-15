package dev.vlads.uphone.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Frost on the glass, like the ice that grows on a window: fern-like crystals reach in from the corners and the edges
 * of the screen, whitish blue and see-through, with a light fog that is thickest at the edges. It is drawn in code
 * once for a size of screen (branching stems from fixed seeds) and kept as a few pictures, one for each stage of the
 * growth; the frost level fades from one stage to the next, so a frame costs a picture or two.
 */
final class Frost {
    /** Texture pixels to a display unit, and how many stages of growth are kept. */
    private static final int PPU = 2, STAGES = 4;
    private static final int[] CORE = {236, 246, 255}, HALO = {150, 200, 244}, FOG = {205, 228, 248};

    /** A screen of one size: its crystals, and the picture of each stage once it has been painted. */
    private static final class Size {
        final int w, h, radius;
        final List<float[]> segs = new ArrayList<>();
        final Identifier[] pictures = new Identifier[STAGES + 1];
        long used;

        Size(int w, int h, int radius) {
            this.w = w;
            this.h = h;
            this.radius = radius;
        }
    }

    private static final List<Size> SIZES = new ArrayList<>();

    private Frost() {
    }

    /** Over the screen at (x, y), w by h with corners of that radius, with the frost at that level (0..1). */
    static void draw(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, float level) {
        Size size = sizeFor(w, h, radius);
        float at = Math.max(0, Math.min(1, level)) * STAGES;
        int stage = Math.min(STAGES, (int) Math.floor(at));
        float into = stage >= STAGES ? 0 : at - stage;
        if (stage >= 1) show(g, size, stage, x, y, w, h, 1);
        if (into > 0.02f) show(g, size, stage + 1, x, y, w, h, into);
    }

    private static void show(GuiGraphicsExtractor g, Size size, int stage, float x, float y, float w, float h, float alpha) {
        if (size.pictures[stage] == null) {
            size.pictures[stage] = Bake.texture("frost", size.w * PPU, size.h * PPU, paint(size, stage));
        }
        Draw.image(g, size.pictures[stage], x, y, w, h, 1, 1, Draw.withAlpha(0xFFFFFF, alpha));
    }

    /** The pictures for a screen this big: the ones kept for a nearly equal size are stretched, so that a screen that is growing does not paint new ones every frame. */
    private static Size sizeFor(float w, float h, float radius) {
        long now = System.currentTimeMillis();
        for (Size s : SIZES) {
            if (Math.abs(s.w - w) <= w * 0.12f && Math.abs(s.h - h) <= h * 0.12f) {
                s.used = now;
                return s;
            }
        }
        if (SIZES.size() >= 2) {
            Size oldest = SIZES.get(0).used <= SIZES.get(1).used ? SIZES.get(0) : SIZES.get(1);
            SIZES.remove(oldest);
            for (Identifier id : oldest.pictures) if (id != null) Bake.release(id);
        }
        Size s = new Size(Math.max(8, Math.round(w / 4) * 4), Math.max(8, Math.round(h / 4) * 4), Math.round(radius));
        s.used = now;
        grow(s);
        SIZES.add(s);
        return s;
    }

    // ---- the crystals ----

    /** Plans the crystals: stems from the corners and along the edges, each with branches. A segment is x0, y0, x1, y1, width, and when it starts and ends growing (0..1). */
    private static void grow(Size s) {
        Random r = new Random(0x1CE5EED);
        float w = s.w, h = s.h;
        // Big fans from the corners, the first to grow.
        float quarter = (float) Math.PI / 4;
        float[] aims = {quarter, 3 * quarter, -quarter, -3 * quarter}; // top left, top right, bottom left, bottom right
        for (int k = 0; k < 4; k++) {
            float cx = k % 2 == 0 ? 0 : w, cy = k < 2 ? 0 : h;
            for (int i = 0; i < 5; i++) {
                float ang = aims[k] + ((i - 2) / 2f) * 0.7f + (r.nextFloat() - 0.5f) * 0.15f;
                float len = 45 + r.nextFloat() * 70;
                stem(s.segs, r, cx, cy, ang, len, 2.2f, r.nextFloat() * 0.15f, 0.55f / len, 0, 4.2f);
            }
        }
        // Smaller ones along every edge, starting one after another.
        for (int e = 0; e < 4; e++) {
            float along = e < 2 ? w : h;
            for (float p = 6; p < along - 6; p += 8 + r.nextFloat() * 6) {
                float ang = (e == 0 ? (float) Math.PI / 2 : e == 1 ? -(float) Math.PI / 2 : e == 2 ? 0 : (float) Math.PI) + (r.nextFloat() - 0.5f) * 0.8f;
                float sx = e < 2 ? p : e == 2 ? 0 : w, sy = e < 2 ? (e == 0 ? 0 : h) : p;
                float len = 10 + r.nextFloat() * 32;
                stem(s.segs, r, sx, sy, ang, len, 1.5f, 0.1f + r.nextFloat() * 0.55f, 0.35f / len, 0, 3.4f);
            }
        }
    }

    /** One stem with a branch at every step, alternating sides like a fern, and smaller branches on those. */
    private static void stem(List<float[]> out, Random r, float x, float y, float ang, float len, float width, float birth,
                             float rate, int depth, float step) {
        float travelled = 0, cx = x, cy = y;
        boolean side = r.nextBoolean();
        while (travelled < len && birth < 1) {
            float s = Math.min(step, len - travelled);
            ang += (r.nextFloat() - 0.5f) * 0.16f;
            float nx = cx + (float) Math.cos(ang) * s, ny = cy + (float) Math.sin(ang) * s;
            float next = birth + s * rate;
            out.add(new float[]{cx, cy, nx, ny, width * (1 - 0.55f * travelled / len), birth, next});
            cx = nx;
            cy = ny;
            travelled += s;
            birth = next;
            if (depth < 2) {
                float bl = len * (0.34f - 0.22f * travelled / len) * (0.7f + 0.5f * r.nextFloat());
                if (bl > 3.2f) {
                    float turn = (0.8f + 0.4f * r.nextFloat()) * (side ? 1 : -1);
                    stem(out, r, cx, cy, ang + turn, bl, width * 0.55f, birth, rate * 1.8f, depth + 1, Math.max(2f, step * 0.7f));
                    if (r.nextFloat() < 0.3f) stem(out, r, cx, cy, ang - turn, bl * 0.8f, width * 0.5f, birth, rate * 1.8f, depth + 1, Math.max(2f, step * 0.7f));
                }
                side = !side;
            }
        }
    }

    // ---- painting ----

    private static int[] paint(Size s, int stage) {
        int pw = s.w * PPU, ph = s.h * PPU;
        float level = stage / (float) STAGES;
        float[] core = new float[pw * ph], halo = new float[pw * ph];
        for (float[] seg : s.segs) {
            if (seg[5] > level) continue;
            float x1 = seg[2], y1 = seg[3];
            if (seg[6] > level) { // still growing: only as far as it has got
                float t = (level - seg[5]) / (seg[6] - seg[5]);
                x1 = seg[0] + (seg[2] - seg[0]) * t;
                y1 = seg[1] + (seg[3] - seg[1]) * t;
            }
            line(core, halo, pw, ph, seg[0] * PPU, seg[1] * PPU, x1 * PPU, y1 * PPU, Math.max(0.6f, seg[4] * PPU / 2));
        }
        int[] out = new int[pw * ph];
        for (int py = 0; py < ph; py++) {
            for (int px = 0; px < pw; px++) {
                int i = py * pw + px;
                float ux = (px + 0.5f) / PPU, uy = (py + 0.5f) / PPU;
                float depth = Bake.depth(ux, uy, s.w, s.h, s.radius);
                float cover = Math.max(0, Math.min(1, (depth - 1) * PPU + 0.5f));
                if (cover <= 0) continue;
                float cloud = 0.6f + 0.8f * (Bake.noise(ux / 7, uy / 7, 3) * 0.6f + Bake.noise(ux / 2.5f, uy / 2.5f, 4) * 0.4f);
                float fog = level * (0.03f + 0.18f * (float) Math.exp(-depth / (14 + 40 * level))) * cloud;
                float ca = core[i] * 0.72f, ha = halo[i] * 0.3f;
                float crystal = 1 - (1 - ca) * (1 - ha);
                float total = ca + ha * (1 - ca);
                float alpha = crystal + fog * (1 - crystal);
                if (alpha <= 0.001f) continue;
                int argb = (Math.round(Math.min(1, alpha * cover) * 255) << 24);
                for (int c = 0; c < 3; c++) {
                    float crystalColor = total > 0 ? (CORE[c] * ca + HALO[c] * ha * (1 - ca)) / total : 0;
                    float v = (crystalColor * crystal + FOG[c] * fog * (1 - crystal)) / alpha;
                    argb |= Math.round(Math.max(0, Math.min(255, v))) << (16 - 8 * c);
                }
                out[i] = argb;
            }
        }
        return out;
    }

    private static void line(float[] core, float[] halo, int pw, int ph, float x0, float y0, float x1, float y1, float radius) {
        float length = (float) Math.hypot(x1 - x0, y1 - y0);
        int n = Math.max(1, (int) Math.ceil(length * 1.5f));
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            stamp(core, halo, pw, ph, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, radius);
        }
    }

    private static void stamp(float[] core, float[] halo, int pw, int ph, float cx, float cy, float radius) {
        float reach = radius + 1.6f;
        int x0 = Math.max(0, (int) Math.floor(cx - reach)), x1 = Math.min(pw - 1, (int) Math.ceil(cx + reach));
        int y0 = Math.max(0, (int) Math.floor(cy - reach)), y1 = Math.min(ph - 1, (int) Math.ceil(cy + reach));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float d = (float) Math.hypot(x + 0.5f - cx, y + 0.5f - cy);
                int i = y * pw + x;
                float c = Math.max(0, Math.min(1, radius + 0.5f - d));
                if (c > core[i]) core[i] = c;
                float hv = Math.max(0, 1 - (d - radius) / 1.6f);
                hv *= hv;
                if (hv > halo[i]) halo[i] = hv;
            }
        }
    }
}
