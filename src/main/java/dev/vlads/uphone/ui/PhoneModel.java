package dev.vlads.uphone.ui;

import static dev.vlads.uphone.ui.Phone.H;
import static dev.vlads.uphone.ui.Phone.W;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Phone makes. Every make has the same display (so apps look the same) in its own body: bezels, corners, the
 * camera cut-out and buttons.
 */
public enum PhoneModel {
    // The bezel must be wide enough for the frame radius, (frameR - 2.2) <= 3.4 * side: else the square corners
    // of the display stick out past the rounded body.
    /** Thin even bezels, very round corners, a pill-shaped camera island. */
    UPHONE("UPhone 16", 9, 9, 9, 30, 27, Cutout.ISLAND),
    /** Very thin bezels, a round punch-hole camera, almost square corners. */
    NOVA("Nova X", 4, 4, 5, 9, 6, Cutout.PUNCH),
    /** A classic: wider top and bottom bezels, a round home button, square display. */
    RETRO("Retro S", 14, 26, 38, 32, 3, Cutout.NONE),
    /** Even rounded bezels, a punch-hole camera and a camera bar across the back. */
    SLATE("Slate", 8, 8, 9, 26, 20, Cutout.PUNCH);

    public enum Cutout {ISLAND, PUNCH, NONE}

    public static final int[] COLORS = {0xFF3A3A3F, 0xFFD9D9DE, 0xFFE6CBA5, 0xFF2F4566, 0xFFF0C4CF, 0xFF55715E};
    public static final String[] COLOR_KEYS = {"graphite", "silver", "gold", "blue", "pink", "green"};

    public final String title;
    public final int side, top, bottom, frameR, screenR;
    public final Cutout cutout;

    PhoneModel(String title, int side, int top, int bottom, int frameR, int screenR, Cutout cutout) {
        this.title = title;
        this.side = side;
        this.top = top;
        this.bottom = bottom;
        this.frameR = frameR;
        this.screenR = screenR;
        this.cutout = cutout;
    }

    public int bodyW() {
        return W + 2 * side;
    }

    public int bodyH() {
        return H + top + bottom;
    }

    /** How far a case shows round the flat phone. */
    public static final float RIM = 4;
    private static final int METAL = 0xFFB9BDC9, METAL_DARK = 0xFF6C707D, METAL_LIGHT = 0xFFE9EBF2;
    private static final int LENS = 0xFF101218, GLINT = 0xFF3A5890, FLASH = 0xFFF5EBC0;

    /** The body in its case, drawn at (0, 0) in phone units. The display goes at (side, top). */
    public void drawBody(GuiGraphicsExtractor g, int color, PhoneStyle style) {
        int bw = bodyW(), bh = bodyH();
        PhoneStyle.Case cover = style.cover();
        float e = cover == PhoneStyle.Case.NONE ? 0 : RIM; // buttons show through the case
        if (e > 0) shell(g, style);
        buttons(g, e, buttonColor(color, cover), false);
        // Metal rim with a lighter edge, then the black glass.
        Draw.roundRect(g, 0, 0, bw, bh, frameR, Draw.mix(color, 0xFFFFFFFF, 0.18f));
        Draw.roundRect(g, 0.8f, 0.8f, bw - 1.6f, bh - 1.6f, frameR - 0.8f, color);
        Draw.roundRect(g, 2.2f, 2.2f, bw - 4.4f, bh - 4.4f, frameR - 2.2f, Phone.GLASS);
        if (this == RETRO) {
            // Earpiece, front camera, home button.
            Draw.roundRect(g, bw / 2f - 18, top / 2f - 2, 36, 4, 2, 0xFF2A2A2E);
            Draw.circle(g, bw / 2f - 30, top / 2f, 3, 0xFF1E2A3A);
            float cy = bh - bottom / 2f;
            Draw.circle(g, bw / 2f, cy, 15, 0xFF2A2A2E);
            Draw.circle(g, bw / 2f, cy, 13.5f, Phone.GLASS);
            Draw.roundRect(g, bw / 2f - 5, cy - 5, 10, 10, 3, 0xFF2A2A2E);
            Draw.roundRect(g, bw / 2f - 4, cy - 4, 8, 8, 2.5f, Phone.GLASS);
        }
    }

    /** The back of the phone as seen from behind, in the same box as {@link #drawBody}: the case and the camera. */
    public void drawBack(GuiGraphicsExtractor g, int color, PhoneStyle style) {
        int bw = bodyW(), bh = bodyH();
        PhoneStyle.Case cover = style.cover();
        float e = cover == PhoneStyle.Case.NONE ? 0 : RIM;
        buttons(g, e, buttonColor(color, cover), true);
        Draw.roundRect(g, 0, 0, bw, bh, frameR, Draw.mix(color, 0xFFFFFFFF, 0.25f));
        Draw.roundRect(g, 1.5f, 1.5f, bw - 3, bh - 3, frameR - 1.5f, color);
        if (e > 0) {
            shell(g, style);
        } else { // the bare back has our mark in the middle
            Draw.circle(g, bw / 2f, bh / 2f, 16, Draw.mix(color, 0xFFFFFFFF, 0.3f));
            Draw.circle(g, bw / 2f, bh / 2f, 13, color);
            Draw.circle(g, bw / 2f, bh / 2f, 5, Draw.mix(color, 0xFFFFFFFF, 0.3f));
        }
        camera(g, color, cover);
    }

    /** The case round the flat phone: a dark edge and its picture. */
    private void shell(GuiGraphicsExtractor g, PhoneStyle style) {
        PhoneStyle.Case cover = style.cover();
        float x = -RIM, y = -RIM, w = bodyW() + 2 * RIM, h = bodyH() + 2 * RIM, r = frameR + RIM;
        float in = cover.seeThrough() || cover.cutout ? 0 : 1; // through a see-through or cut case a dark fill would show
        if (in > 0) Draw.roundRect(g, x, y, w, h, r, Draw.mix(cover.color, 0xFF000000, 0.35f));
        picture(g, style.texture(), x + in, y + in, w - 2 * in, h - 2 * in, r - in, 0, 0, 1, 1);
    }

    private static int buttonColor(int color, PhoneStyle.Case cover) {
        return cover == PhoneStyle.Case.NONE || cover.seeThrough() ? Draw.mix(color, 0xFF000000, 0.25f)
                : Draw.mix(cover.color, 0xFF000000, 0.2f);
    }

    /** Side buttons: volume on the left and power on the right, or both on the right; from behind it is mirrored. */
    private void buttons(GuiGraphicsExtractor g, float e, int color, boolean behind) {
        int bw = bodyW(), bh = bodyH();
        float left = -1.5f - e, right = bw - 0.5f + e;
        if (this == UPHONE || this == RETRO) { // as on the 3D one
            float volume = behind ? right : left, power = behind ? left : right;
            Draw.roundRect(g, volume, bh * 0.14f, 2, bh * 0.05f, 1, color);
            Draw.roundRect(g, volume, bh * 0.23f, 2, bh * 0.08f, 1, color);
            Draw.roundRect(g, volume, bh * 0.33f, 2, bh * 0.08f, 1, color);
            Draw.roundRect(g, power, bh * 0.25f, 2, bh * 0.13f, 1, color);
        } else {
            float x = behind ? left : right;
            Draw.roundRect(g, x, bh * 0.15f, 2, bh * 0.12f, 1, color);
            Draw.roundRect(g, x, bh * 0.30f, 2, bh * 0.07f, 1, color);
        }
    }

    /** Where the camera sits on the back, seen from behind: x0, y0, x1, y1 and the corner radius of its surround. */
    float[] cameraArea() {
        return switch (this) {
            case UPHONE -> new float[]{7, 7, 109, 109, 29};
            case NOVA -> new float[]{12, 12, 84, 152, 24};
            case SLATE -> new float[]{0, 49, bodyW(), 111, 18};
            case RETRO -> new float[]{12, 12, 82, 60, 24};
        };
    }

    /** The camera as seen from behind, matching the 3D one; a case has a raised edge round it. */
    private void camera(GuiGraphicsExtractor g, int color, PhoneStyle.Case cover) {
        if (cover != PhoneStyle.Case.NONE) {
            float[] a = cameraArea();
            float x = a[0], y = a[1], w = a[2] - a[0], h = a[3] - a[1], r = a[4];
            Draw.roundRect(g, x, y + 2, w, h, r, 0x50000000);
            Draw.roundRect(g, x, y, w, h, r, cover.seeThrough() ? 0xA0FFFFFF : Draw.mix(cover.color, 0xFFFFFFFF, 0.28f));
            Draw.roundRect(g, x + 2.5f, y + 2.5f, w - 5, h - 5, r - 2.5f,
                    cover.seeThrough() ? color : Draw.mix(cover.color, 0xFF000000, 0.4f));
        }
        float hw = bodyW() / 2f;
        switch (this) {
            case UPHONE -> {
                Draw.roundRect(g, 10, 10, 96, 96, 26, Draw.mix(color, 0xFFFFFFFF, 0.2f));
                Draw.roundRect(g, 11.5f, 11.5f, 93, 93, 24.5f, Draw.mix(color, 0xFF000000, 0.08f));
                lens(g, 34, 35, 20, color);
                lens(g, 34, 81, 20, color);
                lens(g, 79, 58, 20, color);
                Draw.circle(g, 82, 25, 6, FLASH);
            }
            case NOVA -> {
                lens(g, 36, 36, 19, color);
                lens(g, 36, 82, 19, color);
                lens(g, 36, 128, 19, color);
                Draw.circle(g, 72, 36, 6, FLASH);
            }
            case SLATE -> {
                Draw.roundRect(g, 1, 52, bodyW() - 2, 56, 16, Draw.mix(color, 0xFF000000, 0.28f));
                Draw.roundRect(g, 18, 61, hw + 8, 38, 19, LENS);
                lens(g, 40, 80, 14, color);
                lens(g, 82, 80, 14, color);
                Draw.circle(g, hw + 50, 80, 6, FLASH);
            }
            case RETRO -> {
                lens(g, 36, 36, 18, color);
                Draw.circle(g, 70, 36, 6, FLASH);
            }
        }
    }

    private static void lens(GuiGraphicsExtractor g, float x, float y, float r, int color) {
        Draw.circle(g, x, y, r, Draw.mix(color, 0xFFFFFFFF, 0.35f));
        Draw.circle(g, x, y, r - 2.5f, 0xFF2A2C34);
        Draw.circle(g, x, y, r - 4, LENS);
        Draw.circle(g, x, y, r * 0.45f, 0xFF18233F);
        Draw.circle(g, x - r * 0.2f, y - r * 0.2f, r * 0.2f, GLINT);
        Draw.circle(g, x + r * 0.22f, y + r * 0.22f, r * 0.08f, 0xFFB8D0F0);
    }

    /** Case pictures cut to rounded shapes and charm pictures, one texture each, made when first drawn. */
    private static final Map<String, Identifier> PICTURES = new HashMap<>();
    /** Names those textures; forgotten ones leave gaps, so the size of PICTURES could name two the same. */
    private static int named;

    /** A rounded rectangle filled with a part of a case's picture (u0, v0 to u1, v1 as shares of it). */
    public static void picture(GuiGraphicsExtractor g, Identifier from, float x, float y, float w, float h, float radius,
                               float u0, float v0, float u1, float v1) {
        // Three pixels of the cut to a unit, but never more than the picture has across.
        int tw = Math.min(384, Math.round(w * 3)), th = Math.round(tw * h / w);
        String key = from + " " + tw + " " + th + " " + radius + " " + u0 + " " + v0;
        Identifier tex = PICTURES.get(key);
        if (tex == null) PICTURES.put(key, tex = cut(from, tw, th, radius * tw / w, u0, v0, u1, v1));
        Draw.image(g, tex, x, y, w, h, tw, th);
    }

    /** Forgets the cuts made of a picture that is going away (an own case picture, see net.Avatars), and their textures. */
    public static void forget(Identifier from) {
        PICTURES.entrySet().removeIf(e -> {
            if (!e.getKey().startsWith(from + " ")) return false;
            if (!e.getValue().equals(from)) Minecraft.getInstance().getTextureManager().release(e.getValue());
            return true;
        });
    }

    /** One quad for a rounded picture: the corners are cut off the texture itself, with soft edge pixels. */
    private static Identifier cut(Identifier from, int tw, int th, float r, float u0, float v0, float u1, float v1) {
        var resource = Minecraft.getInstance().getResourceManager().getResource(from);
        if (resource.isEmpty()) {
            // An own picture is a texture made at run time, not a pack file: its pixels are read, and stay its own.
            if (Minecraft.getInstance().getTextureManager().getTexture(from) instanceof DynamicTexture made && made.getPixels() != null) {
                return cut(made.getPixels(), tw, th, r, u0, v0, u1, v1);
            }
            UPhone.LOG.warn("No case picture {}", from);
            return from; // uncut is better than nothing
        }
        try (InputStream in = resource.get().open(); NativeImage all = NativeImage.read(in)) {
            return cut(all, tw, th, r, u0, v0, u1, v1);
        } catch (IOException e) {
            UPhone.LOG.warn("Could not read the case picture {}", from, e);
            return from; // uncut is better than nothing
        }
    }

    /** The cut itself; {@code all} is only read, its owner closes it. */
    private static Identifier cut(NativeImage all, int tw, int th, float r, float u0, float v0, float u1, float v1) {
        NativeImage out = new NativeImage(tw, th, false);
        float left = u0 * all.getWidth(), top = v0 * all.getHeight();
        float sx = (u1 - u0) * all.getWidth() / tw, sy = (v1 - v0) * all.getHeight() / th;
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                // The average of the pixels this one stands for.
                int ax = Math.min(all.getWidth() - 1, (int) (left + x * sx)), ay = Math.min(all.getHeight() - 1, (int) (top + y * sy));
                int bx = Math.max(ax + 1, Math.min(all.getWidth(), (int) (left + (x + 1) * sx)));
                int by = Math.max(ay + 1, Math.min(all.getHeight(), (int) (top + (y + 1) * sy)));
                int alpha = 0, red = 0, green = 0, blue = 0;
                for (int j = ay; j < by; j++) {
                    for (int i = ax; i < bx; i++) {
                        int p = all.getPixel(i, j);
                        alpha += p >>> 24;
                        red += p >>> 16 & 0xFF;
                        green += p >>> 8 & 0xFF;
                        blue += p & 0xFF;
                    }
                }
                int n = (bx - ax) * (by - ay);
                float cx = Math.max(0, Math.max(r - x - 0.5f, x + 0.5f - (tw - r)));
                float cy = Math.max(0, Math.max(r - y - 0.5f, y + 0.5f - (th - r)));
                float inside = cx > 0 && cy > 0 ? Math.max(0, Math.min(1, r + 0.5f - (float) Math.hypot(cx, cy))) : 1;
                out.setPixel(x, y, Math.round(alpha / n * inside) << 24 | red / n << 16 | green / n << 8 | blue / n);
            }
        }
        return register(out, FilterMode.LINEAR);
    }

    /** A charm's picture as a texture of its own, one texture pixel to a pixel of the art. */
    private static Identifier art(PhoneStyle.Charm charm) {
        return PICTURES.computeIfAbsent("charm " + charm.ordinal(), key -> {
            NativeImage out = new NativeImage(charm.rows[0].length(), charm.rows.length, false);
            for (int y = 0; y < out.getHeight(); y++) {
                for (int x = 0; x < out.getWidth(); x++) out.setPixel(x, y, Draw.safe(charm.colorAt(x, y)));
            }
            return register(out, FilterMode.NEAREST);
        });
    }

    private static Identifier register(NativeImage image, FilterMode filter) {
        Identifier id = UPhone.id("style/" + (named++));
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone case or charm", image) {
            {
                sampler = RenderSystem.getSamplerCache().getClampToEdge(filter);
            }
        });
        return id;
    }

    /** The charm hanging beside the flat phone, on its left or right edge: a split ring, a chain and the picture. */
    public void drawCharm(GuiGraphicsExtractor g, PhoneStyle style, boolean right) {
        PhoneStyle.Charm charm = style.charm();
        if (charm == PhoneStyle.Charm.NONE) return;
        float side = right ? 1 : -1, e = style.cover() == PhoneStyle.Case.NONE ? 0 : RIM;
        float x = right ? bodyW() + e : -e, y = 40, size = 5.5f;
        float px = x + side * 40, under = y + 64; // where the chain ends
        // The loop on the phone's edge and the split ring through it.
        Draw.roundRect(g, x - 3, y - 5, 6, 10, 3, METAL_DARK);
        ring(g, x + side * 6, y + 2, 6.5f);
        chain(g, x + side * 9, y + 7, px, under - 5);
        float dot = pixel(size), hang = under + 2 - charm.hangRow() * dot;
        drawPendant(g, charm, px + 2.5f, hang + 3.5f, size, 0x40000000); // its shadow
        drawPendant(g, charm, px, hang, size);
        ring(g, px, under - 1, 4.5f);
    }

    /** A straight piece of wire, w long and h thick, centred on (cx, cy) and turned by angle. */
    private static void wire(GuiGraphicsExtractor g, float cx, float cy, double angle, float along, float across,
                             float w, float h, int color) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.rotate((float) angle);
        Draw.rect(g, along - w / 2, across - h / 2, w, h, color);
        pose.popMatrix();
    }

    /** A ring of wire, lit from above. */
    private static void ring(GuiGraphicsExtractor g, float cx, float cy, float r) {
        float piece = (float) (Math.PI * 2 * r / 12) + 0.8f;
        for (int i = 0; i < 12; i++) {
            double a = Math.PI * 2 * i / 12;
            double sin = Math.sin(a);
            int color = sin < -0.4 ? METAL_LIGHT : sin > 0.5 ? METAL_DARK : METAL;
            wire(g, cx + (float) Math.cos(a) * r, cy + (float) sin * r, a + Math.PI / 2, 0, 0, piece, 2.2f, color);
        }
    }

    /** Links one after the other from (x0, y0) to (x1, y1), sagging a little: open ones and ones seen edge on. */
    private static void chain(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1) {
        float bx = (x0 + x1) / 2 + (x1 - x0) * 0.18f, by = (y0 + y1) / 2 - (y1 - y0) * 0.12f;
        int links = Math.max(2, Math.round((float) Math.hypot(x1 - x0, y1 - y0) / 7.5f));
        for (int i = 0; i < links; i++) {
            float t = (i + 0.5f) / links, s = 1 - t;
            float cx = s * s * x0 + 2 * s * t * bx + t * t * x1, cy = s * s * y0 + 2 * s * t * by + t * t * y1;
            double angle = Math.atan2(2 * s * (by - y0) + 2 * t * (y1 - by), 2 * s * (bx - x0) + 2 * t * (x1 - bx));
            if (i % 2 == 0) {
                wire(g, cx, cy, angle, 0, -2.4f, 8, 1.5f, METAL_LIGHT);
                wire(g, cx, cy, angle, 0, 2.4f, 8, 1.5f, METAL_DARK);
                wire(g, cx, cy, angle, -4.3f, 0, 1.5f, 4.6f, METAL);
                wire(g, cx, cy, angle, 4.3f, 0, 1.5f, 4.6f, METAL);
            } else {
                wire(g, cx, cy, angle, 0, 0, 10, 2.4f, METAL);
            }
        }
    }

    /** One pixel of a charm picture in the current units, a whole number of screen pixels so that all are alike. */
    public static float pixel(float size) {
        return Math.max(1, Math.round(size * Draw.k)) / Draw.k;
    }

    /** A charm's picture, centred on cx, about size units to a pixel (see {@link #pixel}). */
    public static void drawPendant(GuiGraphicsExtractor g, PhoneStyle.Charm charm, float cx, float top, float size) {
        drawPendant(g, charm, cx, top, size, 0xFFFFFFFF);
    }

    /** The same, tinted: black and see-through for its shadow. */
    private static void drawPendant(GuiGraphicsExtractor g, PhoneStyle.Charm charm, float cx, float top, float size, int tint) {
        if (charm.rows.length == 0) return;
        float dot = pixel(size);
        int columns = charm.rows[0].length(), rows = charm.rows.length;
        float left = Math.round((cx - columns * dot / 2) * Draw.k) / Draw.k;
        top = Math.round(top * Draw.k) / Draw.k;
        Draw.image(g, art(charm), left, top, columns * dot, rows * dot, columns, rows, tint);
    }

    /** Camera cut-out, drawn over the display in display units. */
    public void drawCutout(GuiGraphicsExtractor g) {
        switch (cutout) {
            case ISLAND -> Draw.roundRect(g, W / 2f - 32, 7, 64, 16, 8, 0xFF000000);
            case PUNCH -> {
                Draw.circle(g, W / 2f, 15, 6, 0xFF000000);
                Draw.circle(g, W / 2f + 1.5f, 13.5f, 1.5f, 0xFF1B2A44);
            }
            case NONE -> {
            }
        }
    }

    public PhoneModel next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
