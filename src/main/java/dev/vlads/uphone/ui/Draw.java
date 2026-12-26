package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;
import org.joml.Vector2f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Drawing in the phone's own units. {@link #k} is how many real screen pixels one unit is right now; shapes
 * switch to pixel space so rounded corners stay smooth at any size, and their edge pixels are blended.
 */
public final class Draw {
    /** Real pixels per current unit. The phone screen sets it every frame. */
    public static float k = 1;
    /** Set while something light by itself is drawn and the phone's theme is dark: pale fills and dark text swap. */
    public static boolean night;

    private static boolean colourful(int argb) {
        int r = argb >>> 16 & 0xFF, g = argb >>> 8 & 0xFF, b = argb & 0xFF;
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 48;
    }

    private static int light(int argb) {
        return ((argb >>> 16 & 0xFF) + (argb >>> 8 & 0xFF) + (argb & 0xFF)) / 3;
    }

    private static int grey(int argb, int to) {
        return argb & 0xFF000000 | to * 0x010101;
    }

    /** The colour of a text in the theme. */
    public static int ink(int argb) {
        return !night || colourful(argb) || light(argb) > 100 ? argb : grey(argb, 255 - light(argb));
    }

    /** The colour of a whole screen's background in the theme. */
    public static int paper(int argb) {
        return dimmed(argb, 100, 100, 0);
    }

    /** The colour of a shape in the theme: cards and lines turn dark, small black signs turn light. */
    private static int dimmed(int argb, float w, float h, float radius) {
        if (!night || colourful(argb)) return argb;
        int l = light(argb);
        float thin = Math.min(w, h);
        if (thin <= 1.5f) return l >= 150 ? grey(argb, 0x3A) : argb; // separators
        boolean dot = Math.abs(w - h) < 0.5f && radius >= w / 2 - 0.5f && w < 30; // the knob of a switch stays
        if (thin >= 14 && !dot) return l >= 248 ? grey(argb, 0x2C) : l >= 236 ? grey(argb, 0x12) : l >= 190 ? grey(argb, 0x3A) : argb;
        return thin < 14 && l <= 70 ? grey(argb, 255 - l) : argb;
    }

    private Draw() {
    }

    /** Corner textures by radius in pixels; the key's low bit marks the inverse (outside the circle) one. */
    private static final int MAX_CORNER = 256;
    private static final Identifier[] CORNERS = new Identifier[2 * MAX_CORNER + 2];

    public static Font font() {
        return Minecraft.getInstance().font;
    }

    /**
     * A scissor box from (x0, y0) to (x1, y1) in the current units. The game's own enableScissor floors both the
     * corner and the size to whole GUI pixels, which cuts up to two of them off the right and bottom edges.
     */
    public static void clip(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1) {
        clip(g, x0, y0, x1, y1, false);
    }

    /** The same, never smaller than asked: whatever spills over is painted out by {@link #cornerMask}. */
    public static void clipOut(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1) {
        clip(g, x0, y0, x1, y1, true);
    }

    private static void clip(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, boolean outward) {
        Matrix3x2fStack pose = g.pose();
        Vector2f a = pose.transformPosition(x0, y0, new Vector2f()), b = pose.transformPosition(x1, y1, new Vector2f());
        float e = 0.001f; // a hair, so that a whole number is not pushed to the next one
        int left = outward ? (int) Math.floor(a.x + e) : Math.round(a.x), top = outward ? (int) Math.floor(a.y + e) : Math.round(a.y);
        int right = outward ? (int) Math.ceil(b.x - e) : Math.round(b.x), bottom = outward ? (int) Math.ceil(b.y - e) : Math.round(b.y);
        pose.pushMatrix();
        pose.identity();
        g.enableScissor(left, top, right, bottom);
        pose.popMatrix();
    }

    /**
     * Moves the current origin onto a whole screen pixel. Shapes are drawn in whole pixels from it and pictures at
     * their exact place, so from a fraction of a pixel a line of the picture shows past the rounded corners.
     */
    public static void snap(GuiGraphicsExtractor g) {
        Matrix3x2fStack pose = g.pose();
        float s = Minecraft.getInstance().getWindow().getGuiScale();
        pose.m20 = Math.round(pose.m20 * s) / s;
        pose.m21 = Math.round(pose.m21 * s) / s;
    }

    public static void rect(GuiGraphicsExtractor g, float x, float y, float w, float h, int argb) {
        roundRect(g, x, y, w, h, 0, argb);
    }

    public static void circle(GuiGraphicsExtractor g, float cx, float cy, float r, int argb) {
        roundRect(g, cx - r, cy - r, r * 2, r * 2, r, argb);
    }

    /**
     * Some servers' resource packs (NeftGames) replace the shader of flat colours and throw away near-white ones in
     * the middle of the screen, to hide their dialog frames. Our whites stay just below what they look for.
     */
    public static int safe(int argb) {
        boolean nearWhite = (argb >>> 16 & 0xFF) >= 250 && (argb >>> 8 & 0xFF) >= 250 && (argb & 0xFF) >= 250;
        return nearWhite ? argb & 0xFFFFFF00 | 249 : argb;
    }

    /**
     * A filled rectangle with soft round corners. Corners are one texture each: drawing them pixel row by pixel row
     * made hundreds of GUI elements per circle and cost most of the frame rate on screens full of round buttons.
     */
    public static void roundRect(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, int argb) {
        if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
        argb = safe(dimmed(argb, w, h, radius));
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(1 / k, 1 / k);
        int x0 = Math.round(x * k), y0 = Math.round(y * k);
        int x1 = Math.round((x + w) * k), y1 = Math.round((y + h) * k);
        // Corners never pass the middle: a pixel painted twice shows as a stripe on a see-through pill.
        int n = Math.min(Math.round(radius * k), Math.min(x1 - x0, y1 - y0) / 2);
        if (n <= 0) {
            g.fill(x0, y0, x1, y1, argb);
        } else {
            if (y0 + n < y1 - n) g.fill(x0, y0 + n, x1, y1 - n, argb);
            if (x0 + n < x1 - n) {
                g.fill(x0 + n, y0, x1 - n, y0 + n, argb);
                g.fill(x0 + n, y1 - n, x1 - n, y1, argb);
            }
            corners(g, x0, y0, x1, y1, n, false, argb);
        }
        pose.popMatrix();
    }

    /** The four n×n corners of the box, in pixel space. */
    private static void corners(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int n, boolean inverse, int argb) {
        // Past 64 px the sizes go in steps of 8, so a growing screen does not fill memory with textures.
        int m = n <= 64 ? n : Math.min(MAX_CORNER, (n + 7) / 8 * 8);
        Identifier tex = corner(m, inverse);
        region(g, tex, x0, y0, n, n, 0, 0, m, m, 2 * m, 2 * m, argb);
        region(g, tex, x1 - n, y0, n, n, m, 0, m, m, 2 * m, 2 * m, argb);
        region(g, tex, x0, y1 - n, n, n, 0, m, m, m, 2 * m, 2 * m, argb);
        region(g, tex, x1 - n, y1 - n, n, n, m, m, m, m, 2 * m, 2 * m, argb);
    }

    /** A white disc of radius r (or everything around it), with soft edge pixels. */
    private static Identifier corner(int r, boolean inverse) {
        int key = r * 2 + (inverse ? 1 : 0);
        if (CORNERS[key] == null) { // asked for by every rounded shape of every frame: no boxing, no lambda
            NativeImage img = new NativeImage(2 * r, 2 * r, false);
            for (int i = 0; i < r; i++) {
                float dy = r - (i + 0.5f);
                float inset = r - (float) Math.sqrt(Math.max(0, r * r - dy * dy));
                for (int j = 0; j < r; j++) {
                    float cover = Math.max(0, Math.min(1, j + 1 - inset));
                    int pixel = withAlpha(0xFFFFFF, inverse ? 1 - cover : cover);
                    img.setPixel(j, i, pixel);
                    img.setPixel(2 * r - 1 - j, i, pixel);
                    img.setPixel(j, 2 * r - 1 - i, pixel);
                    img.setPixel(2 * r - 1 - j, 2 * r - 1 - i, pixel);
                }
            }
            Identifier id = UPhone.id("corner/" + key);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone corner", img));
            CORNERS[key] = id;
        }
        return CORNERS[key];
    }

    /** Paints the area outside a rounded rectangle's corners, to round off content clipped by a square scissor. */
    public static void cornerMask(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, int argb) {
        cornerMask(g, x, y, w, h, radius, argb, null);
    }

    /**
     * Like {@link #cornerMask(GuiGraphicsExtractor, float, float, float, float, float, int)}, but never paints
     * outside {@code body} = {x, y, w, h, radius}: the mask of a display must stay inside the phone's rounded body.
     */
    public static void cornerMask(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, int argb, float[] body) {
        argb = safe(argb);
        // How far past the box an outward clip can reach: one GUI pixel, in screen pixels.
        int bleed = body == null ? 0 : Minecraft.getInstance().getWindow().getGuiScale();
        // The mask's thin rows have no size in whole GUI pixels, which the game sorts by: without a new stratum
        // some of them end up under the picture they should cover.
        if (body != null) g.nextStratum();
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(1 / k, 1 / k);
        int x0 = Math.round(x * k), y0 = Math.round(y * k);
        int x1 = Math.round((x + w) * k), y1 = Math.round((y + h) * k);
        float r = radius * k;
        int ri = (int) Math.ceil(r);
        if (body == null) {
            int n = Math.min(Math.round(r), Math.min(x1 - x0, y1 - y0) / 2);
            if (n > 0) corners(g, x0, y0, x1, y1, n, true, argb);
            ri = 0;
        }
        if (body != null) {
            // The straight stretches outside the box: above, below, left and right.
            for (int i = 1; i <= bleed; i++) {
                for (int yy : new int[]{y0 - i, y1 - 1 + i}) {
                    float bi = bodyInset(body, yy);
                    fillSpan(g, Math.max(x0 - bleed, Math.round(body[0] * k + bi)),
                            Math.min(x1 + bleed, Math.round((body[0] + body[2]) * k - bi)), yy, argb);
                }
            }
            int from = y0 + ri, to = y1 - ri;
            if (from < to) {
                g.fill(Math.max(x0 - bleed, Math.round(body[0] * k)), from, x0, to, argb);
                g.fill(x1, from, Math.min(x1 + bleed, Math.round((body[0] + body[2]) * k)), to, argb);
            }
        }
        if (ri > 0) maskCorners(g, x0, y0, x1, y1, r, bleed, body, argb);
        pose.popMatrix();
    }

    /** Where a display's corner lies inside the body: what its picture depends on, to a quarter of a pixel. */
    private record MaskKey(int r, int bleed, int bodyR, int left, int top, int right, int bottom) {
    }

    private static final int MASKS = 32;
    /** The four corners of a display's mask, as pictures: drawn row by row they were hundreds of elements a frame. */
    private static final Map<MaskKey, Identifier[]> MASK = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<MaskKey, Identifier[]> eldest) {
            if (size() <= MASKS) return false;
            for (Identifier id : eldest.getValue()) Minecraft.getInstance().getTextureManager().release(id);
            return true;
        }
    };
    private static int masks;

    private static void maskCorners(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, float r, int bleed,
                                    float[] body, int argb) {
        int ri = (int) Math.ceil(r), w = ri + bleed;
        MaskKey key = new MaskKey(Math.round(r * 4), bleed, Math.round(body[4] * k * 4),
                Math.round((body[0] * k - x0) * 4), Math.round((body[1] * k - y0) * 4),
                Math.round(((body[0] + body[2]) * k - x1) * 4), Math.round(((body[1] + body[3]) * k - y1) * 4));
        Identifier[] tex = MASK.get(key);
        if (tex == null) {
            tex = new Identifier[4];
            for (int c = 0; c < 4; c++) {
                boolean right = (c & 1) != 0, bottom = (c & 2) != 0;
                NativeImage img = new NativeImage(w, ri, true);
                int left = right ? x1 - ri : x0 - bleed;
                for (int i = 0; i < ri; i++) {
                    float dy = r - (i + 0.5f);
                    float inset = r - (float) Math.sqrt(Math.max(0, r * r - dy * dy));
                    int full = (int) Math.floor(inset);
                    float cover = inset - full; // share of the edge pixel outside the shape
                    int yy = bottom ? y1 - 1 - i : y0 + i;
                    float bi = bodyInset(body, yy);
                    int lo = Math.max(x0 - bleed, Math.round(body[0] * k + bi));
                    int hi = Math.min(x1 + bleed, Math.round((body[0] + body[2]) * k - bi));
                    for (int u = 0; u < w; u++) {
                        int x = left + u;
                        if (x < lo || x >= hi) continue;
                        int in = right ? x1 - 1 - x : x - x0; // how far inside the display's side this pixel is
                        float share = in < full ? 1 : in == full && cover > 0.02f ? cover : 0;
                        if (share > 0) img.setPixel(u, bottom ? ri - 1 - i : i, withAlpha(0xFFFFFF, share));
                    }
                }
                Identifier id = UPhone.id("mask/" + masks++);
                Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone mask", img));
                tex[c] = id;
            }
            MASK.put(key, tex);
        }
        for (int c = 0; c < 4; c++) {
            int x = (c & 1) != 0 ? x1 - ri : x0 - bleed, y = (c & 2) != 0 ? y1 - ri : y0;
            region(g, tex[c], x, y, w, ri, 0, 0, w, ri, w, ri, argb);
        }
    }

    private static void fillSpan(GuiGraphicsExtractor g, int a, int b, int y, int argb) {
        if (a < b) g.fill(a, y, b, y + 1, argb);
    }

    /** How far in from the left edge a rounded body starts on pixel row y. */
    private static float bodyInset(float[] body, int y) {
        float by0 = body[1] * k, by1 = (body[1] + body[3]) * k, r = body[4] * k;
        float c = y + 0.5f;
        float dy;
        if (c < by0 + r) dy = by0 + r - c;
        else if (c > by1 - r) dy = c - (by1 - r);
        else return 0;
        if (dy >= r) return r;
        return r - (float) Math.sqrt(r * r - dy * dy);
    }

    /** A whole texture stretched over the box. */
    public static void image(GuiGraphicsExtractor g, Identifier tex, float x, float y, float w, float h, int texW, int texH) {
        image(g, tex, x, y, w, h, texW, texH, 0xFFFFFFFF);
    }

    public static void image(GuiGraphicsExtractor g, Identifier tex, float x, float y, float w, float h, int texW, int texH, int color) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(w / texW, h / texH);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0, 0, texW, texH, texW, texH, color);
        pose.popMatrix();
    }

    /** A region of a texture (in texture pixels) stretched over the box. */
    public static void region(GuiGraphicsExtractor g, Identifier tex, float x, float y, float w, float h,
                              int u, int v, int rw, int rh, int texW, int texH, int color) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(w / rw, h / rh);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, u, v, rw, rh, texW, texH, color);
        pose.popMatrix();
    }

    public static void text(GuiGraphicsExtractor g, String s, float x, float y, int argb) {
        g.text(font(), s, Math.round(x), Math.round(y), ink(argb), false);
    }

    public static void text(GuiGraphicsExtractor g, String s, float x, float y, float scale, int argb) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);
        g.text(font(), s, 0, 0, ink(argb), false);
        pose.popMatrix();
    }

    public static void centered(GuiGraphicsExtractor g, String s, float cx, float y, int argb) {
        centered(g, s, cx, y, 1, argb);
    }

    public static void centered(GuiGraphicsExtractor g, String s, float cx, float y, float scale, int argb) {
        text(g, s, cx - font().width(s) * scale / 2f, y, scale, argb);
    }

    public static void right(GuiGraphicsExtractor g, String s, float rx, float y, int argb) {
        text(g, s, rx - font().width(s), y, argb);
    }

    /** That scale, or a smaller one where the text would not fit the width. */
    public static float shrink(String s, float scale, float width) {
        return Math.min(scale, width / Math.max(1, font().width(s)));
    }

    /** Cuts the text to fit the width, ending it with an ellipsis. */
    public static String fit(String s, float width) {
        Font f = font();
        if (f.width(s) <= width) return s;
        return f.plainSubstrByWidth(s, Math.max(0, (int) width - f.width("…"))) + "…";
    }

    public static int withAlpha(int argb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    /** Multiplies the colour's own alpha. */
    public static int fade(int argb, float alpha) {
        return withAlpha(argb, (argb >>> 24) / 255f * alpha);
    }

    public static int mix(int a, int b, float t) {
        int r = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            r |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return r;
    }

    public static boolean inside(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
