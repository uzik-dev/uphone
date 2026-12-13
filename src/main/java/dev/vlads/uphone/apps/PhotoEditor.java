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
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A marker and words over a photo. The photo stays as it was: what is saved is a new picture. */
final class PhotoEditor {
    private static final int[] INKS = {0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF0A84FF, 0xFFFFFFFF, 0xFF000000};
    /** The marker's width against the picture's, and the words' height against its height. */
    private static final float PEN = 0.012f, WORDS = 0.07f;
    private static final float TOP = Phone.STATUS + 46, BOTTOM = Phone.H - 82, FIELD_Y = Phone.H - 72, BUTTON_Y = Phone.H - 52;

    /** A line of the marker (points), or words standing at its one point. Coordinates are 0..1 of the picture. */
    private record Mark(int ink, String text, List<float[]> points) {
    }

    private final Gallery.Photo source;
    private final List<Mark> marks = new ArrayList<>();
    private final TextField words = new TextField(40);
    private int ink;
    private boolean writing, saving;
    private Mark stroke;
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
        for (Mark m : marks) draw(g, m);
        g.disableScissor();
        if (writing) {
            Draw.roundRect(g, 8, FIELD_Y - 6, w - 16, 20, 10, 0xFF2C2C2E);
            words.placeholder = App.tr("uphone.photos.words_hint");
            words.render(g, 16, FIELD_Y, w - 32, 0xFFFFFFFF, 0xFF8E8E93);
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

    private void draw(GuiGraphicsExtractor g, Mark m) {
        if (m.text() != null) {
            float[] at = m.points().getFirst();
            float scale = Math.max(0.4f, bh * WORDS / 8);
            float cx = bx + at[0] * bw, y = by + at[1] * bh - 4 * scale;
            Draw.centered(g, m.text(), cx + 0.6f, y + 0.6f, scale, m.ink() == 0xFF000000 ? 0xFFFFFFFF : 0xFF000000);
            Draw.centered(g, m.text(), cx, y, scale, m.ink());
            return;
        }
        float t = Math.max(1, PEN * bw);
        float[] last = null;
        for (float[] p : m.points()) {
            float x = bx + p[0] * bw, y = by + p[1] * bh;
            float fromX = last == null ? x : last[0], fromY = last == null ? y : last[1];
            int steps = Math.max(1, (int) (Math.hypot(x - fromX, y - fromY) / (t * 0.7f)));
            for (int i = 1; i <= steps; i++) {
                float px = fromX + (x - fromX) * i / steps, py = fromY + (y - fromY) * i / steps;
                Draw.roundRect(g, px - t / 2, py - t / 2, t, t, t / 2, m.ink());
            }
            last = new float[]{x, y};
        }
    }

    private float[] at(double mx, double my) {
        return new float[]{(float) Math.max(0, Math.min(1, (mx - bx) / bw)), (float) Math.max(0, Math.min(1, (my - by) / bh))};
    }

    /** A tap; {@code saved} is told about the new picture once it is on disk. */
    void press(double mx, double my, Consumer<Gallery.Photo> saved) {
        int w = Phone.W;
        if (my >= Phone.STATUS + 22 && my < TOP - 2) {
            ink = Math.max(0, Math.min(INKS.length - 1, (int) ((mx - 8) / ((w - 16f) / INKS.length))));
        } else if (my >= BUTTON_Y && my < BUTTON_Y + 24) {
            int i = Math.max(0, Math.min(2, (int) ((mx - 8) / ((w - 32) / 3f + 8))));
            if (i == 0) {
                if (!marks.isEmpty()) marks.removeLast();
            } else if (i == 1) {
                writing = !writing;
                words.focus(writing);
            } else {
                save(saved);
            }
        } else if (writing && my >= FIELD_Y - 6 && my < FIELD_Y + 14) {
            words.focus(true);
        } else if (bw > 0 && Draw.inside(mx, my, bx, by, bw, bh)) {
            if (!writing) {
                stroke = new Mark(INKS[ink], null, new ArrayList<>(List.of(at(mx, my))));
                marks.add(stroke);
            } else if (!words.value().isBlank()) {
                marks.add(new Mark(INKS[ink], words.value().strip(), List.of(at(mx, my))));
                words.set("");
            }
        }
    }

    void drag(double mx, double my) {
        if (stroke != null && stroke.points().size() < 2000) stroke.points().add(at(mx, my));
    }

    void release() {
        stroke = null;
    }

    boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            words.focus(false);
            return true;
        }
        return words.key(event);
    }

    boolean chr(CharacterEvent event) {
        return words.chr(event);
    }

    private void save(Consumer<Gallery.Photo> saved) {
        if (saving || marks.isEmpty()) return;
        saving = true;
        List<Mark> copy = marks.stream().map(m -> new Mark(m.ink(), m.text(), List.copyOf(m.points()))).toList();
        Util.ioPool().execute(() -> {
            NativeImage done = null;
            try (NativeImage img = Frames.decode(Files.readAllBytes(source.file), 2560)) {
                done = paint(img, copy);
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

    private static NativeImage paint(NativeImage img, List<Mark> marks) {
        int w = img.getWidth(), h = img.getHeight();
        BufferedImage picture = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        picture.setRGB(0, 0, w, h, img.getPixels(), 0, w);
        Graphics2D g = picture.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(Math.max(2, PEN * w), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(10, Math.round(WORDS * h))));
        for (Mark m : marks) {
            float[] first = m.points().getFirst();
            if (m.text() != null) {
                int x = Math.round(first[0] * w - g.getFontMetrics().stringWidth(m.text()) / 2f);
                int y = Math.round(first[1] * h + g.getFontMetrics().getAscent() * 0.35f);
                int shadow = Math.max(1, h / 300);
                g.setColor(m.ink() == 0xFF000000 ? Color.WHITE : Color.BLACK);
                g.drawString(m.text(), x + shadow, y + shadow);
                g.setColor(new Color(m.ink()));
                g.drawString(m.text(), x, y);
                continue;
            }
            g.setColor(new Color(m.ink()));
            float[] last = first;
            for (float[] p : m.points()) {
                g.drawLine(Math.round(last[0] * w), Math.round(last[1] * h), Math.round(p[0] * w), Math.round(p[1] * h));
                last = p;
            }
        }
        g.dispose();
        return Frames.toNative(picture, Math.max(w, h));
    }
}
