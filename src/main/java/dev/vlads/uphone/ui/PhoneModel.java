package dev.vlads.uphone.ui;

import static dev.vlads.uphone.ui.Phone.H;
import static dev.vlads.uphone.ui.Phone.COL;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Personal;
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
    NOVA("Samsuzh S25", 4, 4, 5, 9, 6, Cutout.PUNCH),
    /** A classic: wider top and bottom bezels, a round home button, square display. */
    RETRO("UPhone 6s", 14, 26, 38, 32, 3, Cutout.NONE),
    /** Even rounded bezels, a punch-hole camera and a camera bar across the back. */
    SLATE("Goozle Pix", 8, 8, 9, 26, 20, Cutout.PUNCH),
    /** The newest: thinner bezels and a camera plateau right across the back. */
    UPHONE18("UPhone 18", 7, 7, 7, 26, 22, Cutout.ISLAND),
    /** A book that opens: short and wide when shut, with a screen on the cover; one wide screen inside. */
    DUO("UPhone Duo", 8, 8, 8, 24, 20, Cutout.CORNER),
    /** A clamshell: folds across the middle, a small screen on the lid. */
    FLIP("Samsuzh Flip", 6, 7, 7, 20, 16, Cutout.PUNCH);

    public enum Cutout {ISLAND, PUNCH, CORNER, NONE}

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

    /** Not one of the UPhones: it runs the other system. */
    public boolean android() {
        return this == NOVA || this == SLATE || this == FLIP;
    }

    /** What the shop sells it as; the first four cost nothing. */
    public String item() {
        return "p" + ordinal();
    }

    /** The hinge of a folding one, peeking out round the body. */
    private void hinge(GuiGraphicsExtractor g, int color, boolean behind) {
        int dark = Draw.mix(color, 0xFF000000, 0.35f), bw = bodyW(), bh = bodyH();
        if (this == DUO) Draw.roundRect(g, behind ? bw - 3 : -2, 16, 5, bh - 32, 2, dark);
        if (this == FLIP) {
            Draw.roundRect(g, -1.5f, bh / 2f - 11, 4, 22, 1.5f, dark);
            Draw.roundRect(g, bw - 2.5f, bh / 2f - 11, 4, 22, 1.5f, dark);
        }
    }

    /** The display's width in units: apps are {@link Phone#COL} wide, the Duo's screens are wider than that. */
    public int screenW() {
        return this == DUO ? 300 : COL;
    }

    public int bodyW() {
        return screenW() + 2 * side;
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
        drawBody(g, color, style, true);
    }

    void drawBody(GuiGraphicsExtractor g, int color, PhoneStyle style, boolean spine) {
        drawBody(g, color, style, spine, bodyW());
    }

    /** The unfolded Duo: one body round both halves, the second one left of where the shut phone is. */
    void drawOpen(GuiGraphicsExtractor g, int color, PhoneStyle style) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(-screenW(), 0);
        drawBody(g, color, style, false, bodyW() + screenW());
        int dark = Draw.mix(color, 0xFF000000, 0.45f); // the hinge, seen in the frame above and below the screen
        Draw.rect(g, screenW() + side - 5, 0, 10, 2.2f, dark);
        Draw.rect(g, screenW() + side - 5, bodyH() - 2.2f, 10, 2.2f, dark);
        pose.popMatrix();
    }

    private void drawBody(GuiGraphicsExtractor g, int color, PhoneStyle style, boolean spine, int bw) {
        boolean night = Draw.night; // a white phone stays white in a dark theme
        Draw.night = false;
        drawShell(g, color, style, spine, bw);
        Draw.night = night;
    }

    private void drawShell(GuiGraphicsExtractor g, int color, PhoneStyle style, boolean spine, int bw) {
        int bh = bodyH();
        PhoneStyle.Case cover = style.cover();
        float e = cover == PhoneStyle.Case.NONE ? 0 : RIM; // buttons show through the case
        if (e > 0) shell(g, style, bw);
        buttons(g, e, buttonColor(color, cover), false, bw);
        if (spine) hinge(g, color, false);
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

    /** The side button of the shut clamshell, on the lid's right edge. */
    static final float LID_BUTTON_Y = 56, LID_BUTTON_H = 36;

    /**
     * The lid of the clamshell folded over its lower half, seen from outside: h tall, at (0, 0). Only the body and
     * the dark glass of its small screen: {@link FlipCover} fills that, then {@link #drawLidLenses} goes on top.
     */
    void drawLid(GuiGraphicsExtractor g, int color, float h) {
        Draw.roundRect(g, 3, 5, bodyW(), h, frameR, 0x70000000); // the thickness of the folded phone
        int bw = bodyW();
        Draw.roundRect(g, bw - 2, LID_BUTTON_Y, 3.5f, LID_BUTTON_H, 1.5f, Draw.mix(color, 0xFF000000, 0.25f));
        Draw.roundRect(g, 0, 0, bw, h, frameR, Draw.mix(color, 0xFFFFFFFF, 0.25f));
        Draw.roundRect(g, 1.5f, 1.5f, bw - 3, h - 3, frameR - 1.5f, color);
        Draw.roundRect(g, 14, 14, bw - 28, h - 28, 16, LENS);
    }

    void drawLidLenses(GuiGraphicsExtractor g, int color) {
        lens(g, bodyW() - 44, 44, 17, color);
        lens(g, bodyW() - 44, 86, 17, color);
    }

    /** The back of the phone as seen from behind, in the same box as {@link #drawBody}: the case and the camera. */
    public void drawBack(GuiGraphicsExtractor g, int color, PhoneStyle style) {
        int bw = bodyW(), bh = bodyH();
        PhoneStyle.Case cover = style.cover();
        float e = cover == PhoneStyle.Case.NONE ? 0 : RIM;
        buttons(g, e, buttonColor(color, cover), true, bw);
        hinge(g, color, true);
        Draw.roundRect(g, 0, 0, bw, bh, frameR, Draw.mix(color, 0xFFFFFFFF, 0.25f));
        Draw.roundRect(g, 1.5f, 1.5f, bw - 3, bh - 3, frameR - 1.5f, color);
        if (e > 0) {
            shell(g, style, bw);
        } else { // the bare back has our mark in the middle
            Draw.circle(g, bw / 2f, bh / 2f, 16, Draw.mix(color, 0xFFFFFFFF, 0.3f));
            Draw.circle(g, bw / 2f, bh / 2f, 13, color);
            Draw.circle(g, bw / 2f, bh / 2f, 5, Draw.mix(color, 0xFFFFFFFF, 0.3f));
        }
        for (int sticker : style.stickers()) sticker(g, sticker, style.owner(), bw, bh);
        camera(g, color, cover);
    }

    /** A sticker on a back drawn at (0, 0). */
    public static void sticker(GuiGraphicsExtractor g, int sticker, String owner, int bw, int bh) {
        Identifier picture = Stickers.texture(Stickers.picture(sticker), owner);
        if (picture == null) return;
        float size = bw * Stickers.SIZE;
        g.pose().pushMatrix();
        g.pose().translate(Stickers.x(sticker) * bw, Stickers.y(sticker) * bh);
        g.pose().rotate(Stickers.angle(sticker));
        Draw.image(g, smooth(picture), -size / 2, -size / 2, size, size, Stickers.PIXELS, Stickers.PIXELS);
        g.pose().popMatrix();
    }

    /** The case round the flat phone: its picture, out to the very edge. */
    private void shell(GuiGraphicsExtractor g, PhoneStyle style, int bw) {
        PhoneStyle.Case cover = style.cover();
        picture(g, style.texture(), -RIM, -RIM, bw + 2 * RIM, bodyH() + 2 * RIM, frameR + RIM, 0, 0, 1, 1);
    }

    private static int buttonColor(int color, PhoneStyle.Case cover) {
        return cover == PhoneStyle.Case.NONE || cover.seeThrough() ? Draw.mix(color, 0xFF000000, 0.25f)
                : Draw.mix(cover.color, 0xFF000000, 0.2f);
    }

    /** Side buttons: volume on the left and power on the right, or both on the right; from behind it is mirrored. */
    private void buttons(GuiGraphicsExtractor g, float e, int color, boolean behind, int bw) {
        int bh = bodyH();
        float left = -1.5f - e, right = bw - 0.5f + e;
        if (this == UPHONE || this == RETRO || this == UPHONE18) { // as on the 3D one
            float volume = behind ? right : left, power = behind ? left : right;
            float in = behind ? -1.2f : 1.2f; // a pressed button goes into the body
            Draw.roundRect(g, volume, bh * 0.14f, 2, bh * 0.05f, 1, color);
            Draw.roundRect(g, volume + in * Fx.depth(Fx.VOLUME_UP), bh * 0.23f, 2, bh * 0.08f, 1, color);
            Draw.roundRect(g, volume + in * Fx.depth(Fx.VOLUME_DOWN), bh * 0.33f, 2, bh * 0.08f, 1, color);
            Draw.roundRect(g, power - in * Fx.depth(Fx.POWER), bh * 0.25f, 2, bh * 0.13f, 1, color);
        } else {
            float x = behind ? left : right, in = behind ? 1.2f : -1.2f;
            Draw.roundRect(g, x + in * Fx.depth(Fx.VOLUME_UP), bh * 0.15f, 2, bh * 0.06f, 1, color);
            Draw.roundRect(g, x + in * Fx.depth(Fx.VOLUME_DOWN), bh * 0.21f, 2, bh * 0.06f, 1, color);
            Draw.roundRect(g, x + in * Fx.depth(Fx.POWER), bh * 0.30f, 2, bh * 0.07f, 1, color);
        }
    }

    /** Where the camera sits on the back, seen from behind: x0, y0, x1, y1 and the corner radius of its surround. */
    float[] cameraArea() {
        return switch (this) {
            case UPHONE -> new float[]{7, 7, 109, 109, 29};
            case NOVA -> new float[]{12, 12, 84, 152, 24};
            case SLATE -> new float[]{0, 49, bodyW(), 111, 18};
            case RETRO -> new float[]{12, 12, 82, 60, 24};
            case UPHONE18 -> new float[]{7, 7, bodyW() - 7, 99, 28};
            case DUO -> new float[]{12, 14, 166, 82, 34};
            case FLIP -> new float[]{11, 11, bodyW() - 11, bodyH() / 2f - 9, 18};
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
            case UPHONE18 -> {
                Draw.roundRect(g, 8, 8, bodyW() - 16, 90, 26, Draw.mix(color, 0xFF000000, 0.12f));
                lens(g, 34, 33, 19, color);
                lens(g, 34, 74, 19, color);
                lens(g, 74, 53, 19, color);
                Draw.circle(g, bodyW() - 30, 30, 6, FLASH);
            }
            case DUO -> { // a pill across: two lenses side by side and the flash
                Draw.roundRect(g, 14, 16, 150, 64, 32, Draw.mix(color, 0xFF000000, 0.12f));
                lens(g, 48, 48, 23, color);
                lens(g, 104, 48, 23, color);
                Draw.circle(g, 145, 48, 6, FLASH);
            }
            case FLIP -> {
                Draw.roundRect(g, 14, 14, bodyW() - 28, bodyH() / 2f - 26, 16, LENS);
                lens(g, bodyW() - 44, 44, 17, color);
                lens(g, bodyW() - 44, 86, 17, color);
                Draw.rect(g, 0, bodyH() / 2f - 1.5f, bodyW(), 3, Draw.mix(color, 0xFF000000, 0.35f));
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

    /** A charm's picture as a texture that is smoothed when drawn; the small one is for small drawings. */
    private static Identifier art(PhoneStyle.Charm charm, boolean small) {
        return smooth(UPhone.id("textures/charm/" + charm.file() + (small ? "_small" : "") + ".png"));
    }

    /** One of our pictures, smoothed when drawn. */
    public static Identifier smooth(Identifier from) {
        return PICTURES.computeIfAbsent(from.toString(), key -> {
            var resource = Minecraft.getInstance().getResourceManager().getResource(from);
            if (resource.isEmpty()) return from;
            try (InputStream in = resource.get().open()) {
                NativeImage all = NativeImage.read(in);
                for (int y = 0; y < all.getHeight(); y++) {
                    for (int x = 0; x < all.getWidth(); x++) all.setPixel(x, y, Draw.safe(all.getPixel(x, y)));
                }
                return register(all, FilterMode.LINEAR);
            } catch (IOException e) {
                UPhone.LOG.warn("Could not read the picture {}", from, e);
                return from;
            }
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

    /**
     * The charm hanging beside the flat phone, on its left or right edge: a split ring, a chain and the picture.
     * {@code live} is the player's own on the phone in hand, which swings; {@code roll} is how far that one is turned.
     */
    public void drawCharm(GuiGraphicsExtractor g, PhoneStyle style, boolean right, float roll, boolean live) {
        PhoneStyle.Charm charm = style.charm();
        if (charm == PhoneStyle.Charm.NONE) return;
        Dangle.Hang hang = Dangle.hang(this, style, false);
        float side = right ? 1 : -1;
        float x = right ? bodyW() + hang.off() - hang.inset() : hang.inset() - hang.off(), y = hang.y(), size = 100;
        float px = x + side * hang.out(), under = y + 64; // where the chain ends
        float angle = live ? Dangle.swing(hang, bodyH(), side, roll) : 0;
        boolean beating = style.beats();
        float beat = beating ? Dangle.beat() : 0;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.rotate(-angle);
        pose.translate(-x, -y);
        // The loop on the phone's edge and the split ring through it.
        Draw.roundRect(g, x - 3, y - 5, 6, 10, 3, METAL_DARK);
        ring(g, x + side * 6, y + 2, 6.5f);
        chain(g, x + side * 9, y + 7, px, under - 5);
        float top = under + 2;
        pose.pushMatrix();
        if (beating) { // it swells from the ring it hangs on
            pose.translate(px, top);
            pose.scale(1 + 0.18f * beat);
            pose.translate(-px, -top);
        }
        drawPendant(g, charm, px + 2.5f, top + 3.5f, size, 0x40000000, style.owner()); // its shadow
        if (style.glows()) { // a soft light round it
            int light = charm == PhoneStyle.Charm.GLOW_SKULL ? 0x007CFF9B : 0x00FF6F9C;
            for (int ring = 3; ring >= 1; ring--) Draw.circle(g, px, top + size * 0.4f, size * (0.18f + ring * 0.08f), light | 0x24000000);
        }
        drawPendant(g, charm, px, top, size, beating ? Draw.mix(0xFFB8B8B8, 0xFFFFFFFF, beat) : 0xFFFFFFFF, style.owner());
        pose.popMatrix();
        ring(g, px, under - 1, 4.5f);
        pose.popMatrix();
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

    /** A charm's picture, width units square (the charm itself fills about two thirds), hanging from (cx, hang). */
    public static void drawPendant(GuiGraphicsExtractor g, PhoneStyle.Charm charm, float cx, float hang, float width) {
        drawPendant(g, charm, cx, hang, width, 0xFFFFFFFF, "");
    }

    /** The same, tinted: black and see-through for its shadow; {@code owner} is whose picture a custom one has. */
    private static void drawPendant(GuiGraphicsExtractor g, PhoneStyle.Charm charm, float cx, float hang, float width,
                                    int tint, String owner) {
        if (charm == PhoneStyle.Charm.NONE) return;
        if (charm == PhoneStyle.Charm.CUSTOM) { // a clear plate with the picture in it
            float w = width * 0.62f, y = hang + width * 0.05f;
            if (tint != 0xFFFFFFFF) {
                Draw.roundRect(g, cx - w / 2, y, w, w, w / 6, tint);
                return;
            }
            Draw.roundRect(g, cx - w / 2, y, w, w, w / 6, 0xFFEFF4FF);
            var mine = Personal.CHARM.picture(owner);
            if (mine != null) picture(g, mine.tex(), cx - w * 0.43f, y + w * 0.07f, w * 0.86f, w * 0.86f, w / 8, 0, 0, 1, 1);
            else Draw.centered(g, "?", cx, y + w / 2 - 4, 0xFF8E8E93);
            return;
        }
        boolean small = width * Draw.k <= 96;
        int pixels = small ? 64 : 192;
        // The picture's frame is 112 units of the model, and the point it hangs by is 8 under its top.
        Draw.image(g, art(charm, small), cx - width / 2, hang - width * 8 / 112, width, width, pixels, pixels, tint);
    }

    /** Camera cut-out, drawn over the display in display units. */
    public void drawCutout(GuiGraphicsExtractor g) {
        switch (cutout) {
            case ISLAND -> Draw.roundRect(g, screenW() / 2f - 32, 9, 64, 16, 8, 0xFF000000);
            case PUNCH -> {
                Draw.circle(g, screenW() / 2f, 17, 6, 0xFF000000);
                Draw.circle(g, screenW() / 2f + 1.5f, 15.5f, 1.5f, 0xFF1B2A44);
            }
            case CORNER -> { // a small upright pill in the corner of the cover screen
                Draw.roundRect(g, screenW() - 23, 8, 12, 24, 6, 0xFF000000);
                Draw.circle(g, screenW() - 17, 14, 1.8f, 0xFF1B2A44);
            }
            case NONE -> {
            }
        }
    }

    public PhoneModel next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
