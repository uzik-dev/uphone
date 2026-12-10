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

import java.util.HashMap;
import java.util.Map;

/**
 * Drawing in the phone's own units. {@link #k} is how many real screen pixels one unit is right now; shapes
 * switch to pixel space so rounded corners stay smooth at any size, and their edge pixels are blended.
 */
public final class Draw {
    /** Real pixels per current unit. The phone screen sets it every frame. */
    public static float k = 1;

    private Draw() {
    }

    /** Corner textures by radius in pixels; the key's low bit marks the inverse (outside the circle) one. */
    private static final Map<Integer, Identifier> CORNERS = new HashMap<>();
    private static final int MAX_CORNER = 256;

    public static Font font() {
        return Minecraft.getInstance().font;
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
        argb = safe(argb);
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
        return CORNERS.computeIfAbsent(r * 2 + (inverse ? 1 : 0), key -> {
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
            return id;
        });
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
        for (int i = 0; i < ri; i++) {
            float dy = r - (i + 0.5f);
            float inset = r - (float) Math.sqrt(Math.max(0, r * r - dy * dy));
            int full = (int) Math.floor(inset);
            float cover = inset - full; // share of the edge pixel outside the shape
            for (int side = 0; side < 2; side++) {
                int yy = side == 0 ? y0 + i : y1 - 1 - i;
                int lo = x0, hi = x1;
                if (body != null) {
                    float bi = bodyInset(body, yy);
                    lo = Math.max(lo, Math.round(body[0] * k + bi));
                    hi = Math.min(hi, Math.round((body[0] + body[2]) * k - bi));
                }
                fillSpan(g, lo, Math.min(x0 + full, hi), yy, argb);
                fillSpan(g, Math.max(x1 - full, lo), hi, yy, argb);
                if (cover > 0.02f) {
                    int edge = fade(argb, cover);
                    if (x0 + full >= lo && x0 + full < hi) g.fill(x0 + full, yy, x0 + full + 1, yy + 1, edge);
                    if (x1 - full - 1 >= lo && x1 - full - 1 < hi) g.fill(x1 - full - 1, yy, x1 - full, yy + 1, edge);
                }
            }
        }
        pose.popMatrix();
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
        g.text(font(), s, Math.round(x), Math.round(y), argb, false);
    }

    public static void text(GuiGraphicsExtractor g, String s, float x, float y, float scale, int argb) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);
        g.text(font(), s, 0, 0, argb, false);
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
