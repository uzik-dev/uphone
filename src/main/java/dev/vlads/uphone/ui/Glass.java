package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * A pane of liquid glass over the home screen: what is under it (the wallpaper and the icons) is blurred, bent at the
 * rounded edge as through a thick lens, and lit along the rim. The GUI has no shader for that, so the pane is painted
 * on the CPU into one texture and painted again only when what is under it changes.
 */
final class Glass {
    /** An icon on the home screen under the pane; a null texture is a see-through white plate. */
    record Piece(Identifier tex, float x, float y, float size) {
    }

    /** Texture pixels per display unit. */
    private static final int SCALE = 2;
    /** How far in from the edge the glass bends what is behind it, and by how much. */
    private static final float BEVEL = 18, BEND = 16;

    private static Identifier made;
    private static String madeFor = "";
    private static int count;

    private Glass() {
    }

    /** The pane at {@code (px, py, pw, ph)} in display units; {@code key} names everything seen through it. */
    static Identifier pane(String key, Identifier wallpaper, List<Piece> pieces, float px, float py, float pw, float ph, float radius) {
        if (key.equals(madeFor)) return made;
        madeFor = key;
        if (made != null) Minecraft.getInstance().getTextureManager().release(made);
        made = null;

        int[] home = home(wallpaper, pieces);
        int[] sharp = blur(home, Phone.COL, Phone.H, 2), soft = blur(home, Phone.COL, Phone.H, 7);

        int w = Math.round(pw * SCALE), h = Math.round(ph * SCALE);
        NativeImage out = new NativeImage(w, h, false);
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                float x = (i + 0.5f) / SCALE, y = (j + 0.5f) / SCALE;
                // Distance to the rounded edge, negative inside, and the way out from the nearest point of it.
                float cx = x - pw / 2, cy = y - ph / 2;
                float qx = Math.abs(cx) - (pw / 2 - radius), qy = Math.abs(cy) - (ph / 2 - radius);
                float ox = Math.max(qx, 0), oy = Math.max(qy, 0);
                float len = (float) Math.sqrt(ox * ox + oy * oy);
                float d = len + Math.min(Math.max(qx, qy), 0) - radius;
                float cover = Math.max(0, Math.min(1, 0.5f - d * SCALE));
                if (cover <= 0) {
                    out.setPixel(i, j, 0);
                    continue;
                }
                float nx, ny;
                if (len > 0) {
                    nx = Math.signum(cx) * ox / len;
                    ny = Math.signum(cy) * oy / len;
                } else if (qx > qy) {
                    nx = Math.signum(cx);
                    ny = 0;
                } else {
                    nx = 0;
                    ny = Math.signum(cy);
                }
                float depth = Math.max(0, -d);
                float edge = Math.max(0, 1 - depth / BEVEL);
                float sx = px + x + nx * edge * edge * BEND, sy = py + y + ny * edge * edge * BEND;
                int a = sample(soft, sx, sy), b = sample(sharp, sx, sy);
                float r = Draw.mix(a, b, edge) >>> 16 & 0xFF, gr = Draw.mix(a, b, edge) >>> 8 & 0xFF, bl = Draw.mix(a, b, edge) & 0xFF;
                // Richer colours and a milky veil, as glass over a bright picture has.
                float grey = 0.3f * r + 0.59f * gr + 0.11f * bl;
                r = grey + (r - grey) * 1.35f;
                gr = grey + (gr - grey) * 1.35f;
                bl = grey + (bl - grey) * 1.35f;
                // Light: along the rim, strongest where it faces up-left or down-right, and a sheen from the top.
                float facing = Math.abs(nx * 0.58f + ny * 0.81f);
                float rim = Math.max(0, 1 - depth / 1.5f) * (0.22f + 0.6f * facing * facing);
                float sheen = Math.max(0, 1 - y / (ph * 0.45f)) * 0.07f;
                float white = Math.min(1, 0.15f + rim + sheen + edge * edge * edge * 0.12f);
                int red = channel(r + (255 - r) * white), green = channel(gr + (255 - gr) * white), blue = channel(bl + (255 - bl) * white);
                out.setPixel(i, j, Draw.safe(Math.round(cover * 255) << 24 | red << 16 | green << 8 | blue));
            }
        }
        made = UPhone.id("glass/" + (count++));
        Minecraft.getInstance().getTextureManager().register(made, new DynamicTexture(() -> "UPhone glass", out) {
            {
                sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            }
        });
        return made;
    }

    private static int channel(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    /** The home screen as far as the glass cares: one pixel to a display unit. */
    private static int[] home(Identifier wallpaper, List<Piece> pieces) {
        int[] canvas = new int[Phone.COL * Phone.H];
        java.util.Arrays.fill(canvas, 0xFF2B3442); // should the wallpaper not be readable
        paint(canvas, wallpaper, 0, 0, Phone.COL, Phone.H);
        for (Piece p : pieces) {
            if (p.tex() != null) {
                paint(canvas, p.tex(), p.x(), p.y(), p.size(), p.size());
                continue;
            }
            for (int y = Math.max(0, (int) p.y()); y < Math.min(Phone.H, (int) (p.y() + p.size())); y++) {
                for (int x = Math.max(0, (int) p.x()); x < Math.min(Phone.COL, (int) (p.x() + p.size())); x++) {
                    canvas[y * Phone.COL + x] = Draw.mix(canvas[y * Phone.COL + x], 0xFFFFFFFF, 0.4f);
                }
            }
        }
        return canvas;
    }

    /** A texture, a pack's or one made at run time, laid over the box. */
    private static void paint(int[] canvas, Identifier tex, float x, float y, float w, float h) {
        var resource = Minecraft.getInstance().getResourceManager().getResource(tex);
        if (resource.isEmpty()) {
            if (Minecraft.getInstance().getTextureManager().getTexture(tex) instanceof DynamicTexture made && made.getPixels() != null) {
                paint(canvas, made.getPixels(), x, y, w, h);
            }
            return;
        }
        try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
            paint(canvas, image, x, y, w, h);
        } catch (IOException e) {
            UPhone.LOG.warn("Could not read {} for the glass", tex, e);
        }
    }

    private static void paint(int[] canvas, NativeImage image, float x, float y, float w, float h) {
        for (int cy = Math.max(0, (int) y); cy < Math.min(Phone.H, (int) (y + h)); cy++) {
            for (int cx = Math.max(0, (int) x); cx < Math.min(Phone.COL, (int) (x + w)); cx++) {
                int ix = Math.min(image.getWidth() - 1, Math.max(0, (int) ((cx + 0.5f - x) / w * image.getWidth())));
                int iy = Math.min(image.getHeight() - 1, Math.max(0, (int) ((cy + 0.5f - y) / h * image.getHeight())));
                int p = image.getPixel(ix, iy);
                int i = cy * Phone.COL + cx;
                canvas[i] = Draw.mix(canvas[i], p | 0xFF000000, (p >>> 24) / 255f);
            }
        }
    }

    /** Three passes of a box blur, near enough to a gaussian. */
    private static int[] blur(int[] source, int w, int h, int radius) {
        int[] a = source.clone(), b = new int[source.length];
        for (int pass = 0; pass < 3; pass++) {
            line(a, b, w, h, radius, 1, w);
            line(b, a, h, w, radius, w, 1);
        }
        return a;
    }

    /** Averages along lines of {@code length} pixels, {@code step} apart; the lines start {@code next} apart. */
    private static void line(int[] from, int[] to, int length, int lines, int radius, int step, int next) {
        int n = 2 * radius + 1;
        for (int l = 0; l < lines; l++) {
            int start = l * next, r = 0, g = 0, b = 0;
            for (int k = -radius; k <= radius; k++) {
                int p = from[start + Math.max(0, Math.min(length - 1, k)) * step];
                r += p >>> 16 & 0xFF;
                g += p >>> 8 & 0xFF;
                b += p & 0xFF;
            }
            for (int i = 0; i < length; i++) {
                to[start + i * step] = 0xFF000000 | r / n << 16 | g / n << 8 | b / n;
                int in = from[start + Math.min(length - 1, i + radius + 1) * step], out = from[start + Math.max(0, i - radius) * step];
                r += (in >>> 16 & 0xFF) - (out >>> 16 & 0xFF);
                g += (in >>> 8 & 0xFF) - (out >>> 8 & 0xFF);
                b += (in & 0xFF) - (out & 0xFF);
            }
        }
    }

    /** The colour at a point of the canvas, blended between its pixels; outside it, the nearest. */
    private static int sample(int[] canvas, float x, float y) {
        float fx = Math.max(0, Math.min(Phone.COL - 1.001f, x - 0.5f)), fy = Math.max(0, Math.min(Phone.H - 1.001f, y - 0.5f));
        int ix = (int) fx, iy = (int) fy, i = iy * Phone.COL + ix;
        int top = Draw.mix(canvas[i], canvas[i + 1], fx - ix), bottom = Draw.mix(canvas[i + Phone.COL], canvas[i + Phone.COL + 1], fx - ix);
        return Draw.mix(top, bottom, fy - iy);
    }
}
