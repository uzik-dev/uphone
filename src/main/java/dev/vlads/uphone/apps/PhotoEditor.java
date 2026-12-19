package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A marker and words over a photo. The photo stays as it was: what is saved is a new picture.
 * <p>
 * The marker is painted into a picture of its own as the hand moves, so a frame costs one quad however much is drawn.
 * Words stay objects: they can be moved and sized until the copy is saved, and lie over the marker.
 */
final class PhotoEditor {
    private static final int[] INKS = {0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF0A84FF, 0xFFFFFFFF, 0xFF000000};
    /** The marker's width against the picture's, and the words' height against its height. */
    private static final float PEN = 0.012f, WORDS = 0.07f;
    private static final float TOP = Phone.STATUS + 46, BOTTOM = Phone.H - 82, FIELD_Y = Phone.H - 72, BUTTON_Y = Phone.H - 52;
    /** The longer side of the picture the marker is painted into. */
    private static final int LAYER = 768;
    private static final float SMALLEST = 0.4f, LARGEST = 4;
    /** Width of the two small buttons that stand beside the field while words are picked. */
    private static final float CHIPS = 70;
    private static final Identifier PAINT = UPhone.id("editor/paint");

    /** A line of the marker: points 0..1 of the picture. */
    private record Stroke(int ink, List<float[]> points) {
    }

    /** Words standing with their middle at (x, y), 0..1 of the picture. */
    private static final class Words {
        int ink;
        String text;
        /** The ground behind the words: 0 none, 1 dark, 2 light, 3 the ink itself. */
        int back;
        float x, y, size = 1;

        Words(int ink, String text, float x, float y) {
            this.ink = ink;
            this.text = text;
            this.x = x;
            this.y = y;
        }

        Words copy() {
            Words w = new Words(ink, text, x, y);
            w.size = size;
            w.back = back;
            return w;
        }
    }

    private static double luma(int color) {
        return 0.299 * (color >> 16 & 0xFF) + 0.587 * (color >> 8 & 0xFF) + 0.114 * (color & 0xFF);
    }

    /** The colour of the letters: the ink, unless it would vanish into its own ground. */
    private static int letters(Words t) {
        return switch (t.back) {
            case 1 -> luma(t.ink) < 60 ? 0xFFFFFFFF : t.ink; // black ink on a dark ground
            case 2 -> luma(t.ink) > 200 ? 0xFF000000 : t.ink; // white or yellow ink on a light one
            case 3 -> luma(t.ink) > 150 ? 0xFF000000 : 0xFFFFFFFF; // on the ink's own colour
            default -> t.ink;
        };
    }

    /** The ground behind words, as ARGB; 0 for none. */
    private static int ground(Words t) {
        return switch (t.back) {
            case 1 -> 0xB3000000;
            case 2 -> 0xD9FFFFFF;
            case 3 -> t.ink;
            default -> 0;
        };
    }

    private final Gallery.Photo source;
    private final List<Stroke> strokes = new ArrayList<>();
    private final List<Words> texts = new ArrayList<>();
    /** What was added, oldest first: the Stroke or Words that "undo" takes off next. */
    private final List<Object> order = new ArrayList<>();
    private final TextField words = new TextField(40);
    private int ink;
    private boolean writing, saving;
    private Stroke stroke;
    private Words picked, held;
    private boolean sizing;
    private float grabX, grabY, grabSize, grabAway;
    private DynamicTexture layer;
    private boolean stale;
    private float bx, by, bw, bh; // the picture as drawn last

    PhotoEditor(Gallery.Photo source) {
        this.source = source;
    }

    boolean typing() {
        return words.focused();
    }

    void unfocus() {
        words.focus(false);
    }

    /** Frees the marker's picture; the editor is not used after this. */
    void close() {
        words.focus(false);
        if (layer != null) {
            Minecraft.getInstance().getTextureManager().release(PAINT);
            layer = null;
        }
    }

    void draw(GuiGraphicsExtractor g, double mx, double my, Identifier tex, int iw, int ih) {
        int w = Phone.W;
        float each = (w - 16f) / INKS.length;
        for (int i = 0; i < INKS.length; i++) {
            float cx = 8 + i * each + each / 2;
            if (i == ink) Draw.circle(g, cx, Phone.STATUS + 32, 9, 0xFF8E8E93);
            Draw.circle(g, cx, Phone.STATUS + 32, 7, INKS[i]);
        }
        float k = Math.min(w / (float) iw, (BOTTOM - TOP) / ih);
        bw = iw * k;
        bh = ih * k;
        bx = (w - bw) / 2;
        by = TOP + (BOTTOM - TOP - bh) / 2;
        Draw.image(g, tex, bx, by, bw, bh, iw, ih);
        Draw.clip(g, Math.round(bx), Math.round(by), Math.round(bx + bw), Math.round(by + bh));
        if (!strokes.isEmpty() && layer != null) {
            if (stale) { // at most one upload a frame, however often the mouse moved
                layer.upload();
                stale = false;
            }
            int lw = layer.getPixels().getWidth(), lh = layer.getPixels().getHeight();
            Draw.image(g, PAINT, bx, by, bw, bh, lw, lh);
        }
        for (Words t : texts) draw(g, t);
        if (writing && picked != null) {
            float[] box = box(picked);
            Draw.roundRect(g, box[0] - 3, box[1] - 3, box[2] + 6, box[3] + 6, 4, 0x33FFFFFF);
            Draw.circle(g, box[0] + box[2] + 3, box[1] + box[3] + 3, 5.5f, 0xFFFFFFFF);
            Draw.circle(g, box[0] + box[2] + 3, box[1] + box[3] + 3, 4.5f, 0xFF0A84FF);
        }
        g.disableScissor();
        if (writing) {
            float room = picked != null ? w - 16 - CHIPS : w - 16;
            Draw.roundRect(g, 8, FIELD_Y - 6, room, 20, 10, 0xFF2C2C2E);
            words.placeholder = App.tr(picked != null ? "uphone.photos.words_move" : "uphone.photos.words_hint");
            words.render(g, 16, FIELD_Y, room - 16, 0xFFFFFFFF, 0xFF8E8E93);
            if (picked != null) { // the ground behind the picked words, and taking them off
                float x = 8 + room + 4;
                Draw.roundRect(g, x, FIELD_Y - 6, 38, 20, 10, picked.back == 0 ? 0xFF2C2C2E : 0xFF0A84FF);
                Draw.centered(g, Draw.fit(App.tr("uphone.photos.back"), 34), x + 19, FIELD_Y, 0xFFFFFFFF);
                Draw.roundRect(g, x + 42, FIELD_Y - 6, 20, 20, 10, 0xFF2C2C2E);
                Draw.centered(g, "×", x + 52, FIELD_Y, 0xFFFF453A);
            }
        } else {
            Draw.centered(g, Draw.fit(App.tr("uphone.photos.draw_hint"), w - 16), w / 2f, FIELD_Y, 0xFF8E8E93);
        }
        String[] labels = {"uphone.photos.undo", writing ? "uphone.photos.marker" : "uphone.photos.words",
                saving ? "uphone.photos.saving" : "uphone.photos.save_copy"};
        float bwidth = (w - 32) / 3f;
        for (int i = 0; i < 3; i++) {
            float x = 8 + i * (bwidth + 8);
            Draw.roundRect(g, x, BUTTON_Y, bwidth, 24, 12, Draw.inside(mx, my, x, BUTTON_Y, bwidth, 24) ? 0xFF48484A : 0xFF2C2C2E);
            Draw.centered(g, Draw.fit(App.tr(labels[i]), bwidth - 4), x + bwidth / 2, BUTTON_Y + 8, i == 2 ? 0xFFFFD60A : 0xFFFFFFFF);
        }
    }

    private float scale(Words t) {
        return Math.max(0.4f, bh * WORDS / 8) * t.size;
    }

    /** Where words are on the screen: x, y, width, height. */
    private float[] box(Words t) {
        float s = scale(t), wide = Draw.font().width(t.text) * s;
        return new float[]{bx + t.x * bw - wide / 2, by + t.y * bh - 4 * s, wide, 8 * s};
    }

    private void draw(GuiGraphicsExtractor g, Words t) {
        float s = scale(t), cx = bx + t.x * bw, y = by + t.y * bh - 4 * s;
        int ground = ground(t), color = letters(t);
        if (ground != 0) {
            float[] box = box(t);
            float pad = 2.5f * s;
            Draw.roundRect(g, box[0] - pad, box[1] - pad, box[2] + 2 * pad, box[3] + 2 * pad, 3 * s, ground);
        } else {
            Draw.centered(g, t.text, cx + 0.6f, y + 0.6f, s, color == 0xFF000000 ? 0xFFFFFFFF : 0xFF000000);
        }
        Draw.centered(g, t.text, cx, y, s, color);
    }

    private float[] at(double mx, double my) {
        return new float[]{(float) Math.max(0, Math.min(1, (mx - bx) / bw)), (float) Math.max(0, Math.min(1, (my - by) / bh))};
    }

    /** A tap; {@code saved} is told about the new picture once it is on disk. */
    void press(double mx, double my, Consumer<Gallery.Photo> saved) {
        int w = Phone.W;
        if (my >= Phone.STATUS + 22 && my < TOP - 2) {
            ink = Math.max(0, Math.min(INKS.length - 1, (int) ((mx - 8) / ((w - 16f) / INKS.length))));
            if (writing && picked != null) picked.ink = INKS[ink]; // words that are already down change colour
        } else if (my >= BUTTON_Y && my < BUTTON_Y + 24) {
            int i = Math.max(0, Math.min(2, (int) ((mx - 8) / ((w - 32) / 3f + 8))));
            if (i == 0) {
                undo();
            } else if (i == 1) {
                writing = !writing;
                words.focus(writing);
                words.set("");
                picked = null;
            } else {
                save(saved);
            }
        } else if (writing && picked != null && my >= FIELD_Y - 6 && my < FIELD_Y + 14 && mx >= w - 8 - CHIPS) {
            if (mx < w - 8 - CHIPS + 42) {
                picked.back = (picked.back + 1) % 4;
            } else {
                texts.remove(picked);
                order.remove(picked);
                picked = null;
                words.set("");
            }
        } else if (writing && my >= FIELD_Y - 6 && my < FIELD_Y + 14) {
            words.focus(true);
        } else if (bw > 0 && writing) {
            pressWords(mx, my);
        } else if (bw > 0 && Draw.inside(mx, my, bx, by, bw, bh)) {
            stroke = new Stroke(INKS[ink], new ArrayList<>(List.of(at(mx, my))));
            strokes.add(stroke);
            order.add(stroke);
            float[] p = stroke.points().getFirst();
            paint(stroke.ink(), p, p);
        }
    }

    /** Takes hold of the words or the handle under the cursor; on an empty place puts down what is typed. */
    private void pressWords(double mx, double my) {
        if (picked != null) {
            float[] box = box(picked);
            if (Math.hypot(mx - (box[0] + box[2] + 3), my - (box[1] + box[3] + 3)) < 9) {
                held = picked;
                sizing = true;
                grabSize = picked.size;
                grabAway = (float) Math.max(1, Math.hypot(mx - (bx + picked.x * bw), my - (by + picked.y * bh)));
                return;
            }
        }
        for (int i = texts.size() - 1; i >= 0; i--) {
            float[] box = box(texts.get(i));
            if (!Draw.inside(mx, my, box[0] - 4, box[1] - 4, box[2] + 8, box[3] + 8)) continue;
            held = picked = texts.get(i);
            words.set(picked.text); // typing now changes these words
            words.focus(true);
            for (int k = 0; k < INKS.length; k++) if (INKS[k] == picked.ink) ink = k;
            sizing = false;
            grabX = (float) (mx - bx) / bw - held.x;
            grabY = (float) (my - by) / bh - held.y;
            return;
        }
        if (!Draw.inside(mx, my, bx, by, bw, bh)) return;
        if (picked != null) { // a tap beside picked words lets go of them, to type new ones
            picked = null;
            words.set("");
            return;
        }
        if (words.value().isBlank()) return;
        float[] p = at(mx, my);
        picked = new Words(INKS[ink], words.value().strip(), p[0], p[1]);
        texts.add(picked);
        order.add(picked);
    }

    void drag(double mx, double my) {
        if (stroke != null && stroke.points().size() < 2000) {
            float[] last = stroke.points().getLast(), next = at(mx, my);
            stroke.points().add(next);
            paint(stroke.ink(), last, next);
        } else if (held != null && sizing) {
            float away = (float) Math.hypot(mx - (bx + held.x * bw), my - (by + held.y * bh));
            held.size = Math.max(SMALLEST, Math.min(LARGEST, grabSize * away / grabAway));
        } else if (held != null) {
            held.x = Math.max(0, Math.min(1, (float) (mx - bx) / bw - grabX));
            held.y = Math.max(0, Math.min(1, (float) (my - by) / bh - grabY));
        }
    }

    void release() {
        stroke = null;
        held = null;
    }

    /** The wheel sizes the picked words. */
    boolean wheel(double amount) {
        if (!writing || picked == null || amount == 0) return false;
        picked.size = Math.max(SMALLEST, Math.min(LARGEST, picked.size * (amount > 0 ? 1.1f : 1 / 1.1f)));
        return true;
    }

    private void undo() {
        if (order.isEmpty()) return;
        Object last = order.removeLast();
        if (last instanceof Words t) {
            texts.remove(t);
            if (picked == t) picked = null;
        } else {
            strokes.removeLast();
            stroke = null;
            repaint();
        }
    }

    // ---- the marker's picture ----

    private void repaint() {
        if (layer == null) return;
        NativeImage into = layer.getPixels();
        into.fillRect(0, 0, into.getWidth(), into.getHeight(), 0);
        for (Stroke s : strokes) {
            float[] last = s.points().getFirst();
            for (float[] p : s.points()) {
                paint(s.ink(), last, p);
                last = p;
            }
        }
        stale = true;
    }

    /** One straight piece of a line with round ends, its edge smoothed. */
    private void paint(int color, float[] from, float[] to) {
        if (layer == null) {
            float shape = bw / bh;
            int lw = shape >= 1 ? LAYER : Math.max(1, Math.round(LAYER * shape));
            int lh = shape >= 1 ? Math.max(1, Math.round(LAYER / shape)) : LAYER;
            layer = new DynamicTexture(() -> "UPhone photo marker", new NativeImage(lw, lh, true));
            Minecraft.getInstance().getTextureManager().register(PAINT, layer);
        }
        NativeImage into = layer.getPixels();
        int w = into.getWidth(), h = into.getHeight();
        color = Draw.safe(color); // white as some servers' shaders leave it alone
        float ax = from[0] * w, ay = from[1] * h, dx = to[0] * w - ax, dy = to[1] * h - ay;
        float r = Math.max(0.75f, PEN * w / 2), length = dx * dx + dy * dy;
        int x0 = Math.max(0, (int) (Math.min(ax, ax + dx) - r - 1)), x1 = Math.min(w - 1, (int) (Math.max(ax, ax + dx) + r + 1));
        int y0 = Math.max(0, (int) (Math.min(ay, ay + dy) - r - 1)), y1 = Math.min(h - 1, (int) (Math.max(ay, ay + dy) + r + 1));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float px = x + 0.5f - ax, py = y + 0.5f - ay;
                float t = length == 0 ? 0 : Math.max(0, Math.min(1, (px * dx + py * dy) / length));
                float on = r + 0.5f - (float) Math.hypot(px - t * dx, py - t * dy);
                if (on <= 0) continue;
                int alpha = Math.round(255 * Math.min(1, on));
                int under = into.getPixel(x, y);
                // The newer ink over what is there: an edge keeps the stronger of the two covers.
                if (alpha >= 255 || (under >>> 24) == 0) into.setPixel(x, y, alpha << 24 | color & 0xFFFFFF);
                else into.setPixel(x, y, Math.max(alpha, under >>> 24) << 24 | blend(under, color, alpha));
            }
        }
        stale = true;
    }

    private static int blend(int under, int over, int alpha) {
        int red = ((under >> 16 & 0xFF) * (255 - alpha) + (over >> 16 & 0xFF) * alpha) / 255;
        int green = ((under >> 8 & 0xFF) * (255 - alpha) + (over >> 8 & 0xFF) * alpha) / 255;
        int blue = ((under & 0xFF) * (255 - alpha) + (over & 0xFF) * alpha) / 255;
        return red << 16 | green << 8 | blue;
    }

    // ---- keys and saving ----

    boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            words.focus(false);
            return true;
        }
        boolean used = words.key(event);
        edited();
        return used;
    }

    boolean chr(CharacterEvent event) {
        boolean used = words.chr(event);
        edited();
        return used;
    }

    /** What is typed goes into the picked words as it is typed; emptied, they keep what they had. */
    private void edited() {
        if (picked == null) return;
        String v = words.value().strip();
        if (!v.isEmpty()) picked.text = v;
    }

    private void save(Consumer<Gallery.Photo> saved) {
        if (saving || order.isEmpty()) return;
        saving = true;
        List<Stroke> lines = strokes.stream().map(s -> new Stroke(s.ink(), List.copyOf(s.points()))).toList();
        List<Words> said = texts.stream().map(Words::copy).toList();
        Util.ioPool().execute(() -> {
            NativeImage done = null;
            try (NativeImage img = Frames.decode(Files.readAllBytes(source.file), 2560)) {
                done = paint(img, lines, said);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not draw on {}", source.file, e);
            }
            NativeImage picture = done;
            Minecraft.getInstance().execute(() -> {
                if (picture == null) saving = false;
                else Gallery.save(picture, p -> {
                    saving = false;
                    if (p != null) saved.accept(p);
                });
            });
        });
    }

    private static NativeImage paint(NativeImage img, List<Stroke> lines, List<Words> said) {
        int w = img.getWidth(), h = img.getHeight();
        BufferedImage picture = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        picture.setRGB(0, 0, w, h, img.getPixels(), 0, w);
        Graphics2D g = picture.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(Math.max(2, PEN * w), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (Stroke s : lines) {
            g.setColor(new Color(s.ink()));
            float[] first = s.points().getFirst();
            Path2D.Float path = new Path2D.Float();
            path.moveTo(first[0] * w, first[1] * h);
            for (float[] p : s.points()) path.lineTo(p[0] * w, p[1] * h);
            g.draw(path);
        }
        for (Words t : said) {
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(10, Math.round(WORDS * h * t.size))));
            int x = Math.round(t.x * w - g.getFontMetrics().stringWidth(t.text) / 2f);
            int y = Math.round(t.y * h + g.getFontMetrics().getAscent() * 0.35f);
            int shadow = Math.max(1, h / 300), color = letters(t), ground = ground(t);
            if (ground != 0) {
                var m = g.getFontMetrics();
                int pad = Math.round(m.getHeight() * 0.22f);
                g.setColor(new Color(ground, true));
                g.fillRoundRect(x - pad, y - m.getAscent() - pad / 2, m.stringWidth(t.text) + 2 * pad, m.getHeight() + pad, pad, pad);
            } else {
                g.setColor(color == 0xFF000000 ? Color.WHITE : Color.BLACK);
                g.drawString(t.text, x + shadow, y + shadow);
            }
            g.setColor(new Color(color));
            g.drawString(t.text, x, y);
        }
        g.dispose();
        return Frames.toNative(picture, Math.max(w, h));
    }
}
