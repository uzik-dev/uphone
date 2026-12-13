package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.FormattedText;

/**
 * Framing a photo for the round avatar: the photo is dragged under a circle and brought nearer with the wheel or the
 * buttons, and what is in the circle is what the others see. Phone units, on a page {@code Phone.W} wide.
 */
final class Crop {
    /** What a press did. */
    enum Tap { NONE, USED, CANCEL, DONE }

    private static final float MAX = 5, STEP = 1.25f, TOP = Phone.STATUS + 40, DONE_Y = Phone.H - 46, BUTTON = 13;
    final Gallery.Photo photo;
    private float zoom = 1;
    /** The middle of the circle, as shares of the picture. */
    private float cx = 0.5f, cy = 0.5f;
    /** The square around the circle, as drawn last. */
    private float left = 12, side = 176;
    private boolean held;
    private double lastX, lastY;

    Crop(Gallery.Photo photo) {
        this.photo = photo;
    }

    float zoom() {
        return zoom;
    }

    float cx() {
        return cx;
    }

    float cy() {
        return cy;
    }

    void render(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, I18n.get("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(I18n.get("uphone.crop.title"), w - 16), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        side = Math.min(w - 24, Phone.H - TOP - 130);
        left = (w - side) / 2;
        Gallery.want(photo);
        Draw.rect(g, left, TOP, side, side, Ui.TINT);
        if (photo.tex != null) {
            clamp();
            float k = scale();
            Draw.clip(g, Math.round(left), Math.round(TOP), Math.round(left + side), Math.round(TOP + side));
            Draw.image(g, photo.tex, left + side / 2 - cx * photo.w * k, TOP + side / 2 - cy * photo.h * k,
                    photo.w * k, photo.h * k, photo.w, photo.h);
            g.disableScissor();
            Draw.cornerMask(g, left, TOP, side, side, side / 2, 0xB0000000); // what will not be seen
        }
        float y = buttonsY();
        button(g, w / 2f - 30, y, false);
        button(g, w / 2f + 30, y, true);
        float line = y + BUTTON + 10;
        for (var part : Draw.font().split(FormattedText.of(I18n.get("uphone.crop.hint")), w - 24)) {
            g.text(Draw.font(), part, (w - Draw.font().width(part)) / 2, Math.round(line), Draw.ink(Ui.SECONDARY), false);
            line += 10;
        }
        Draw.roundRect(g, 12, DONE_Y, w - 24, 26, 10, photo.tex == null ? 0xFFC7C7CC : Ui.BLUE);
        Draw.centered(g, I18n.get("uphone.crop.done"), w / 2f, DONE_Y + 9, 0xFFFFFFFF);
    }

    private static void button(GuiGraphicsExtractor g, float x, float y, boolean plus) {
        Draw.circle(g, x, y, BUTTON, Ui.CELL);
        Draw.rect(g, x - 5, y - 0.75f, 10, 1.5f, Ui.LABEL);
        if (plus) Draw.rect(g, x - 0.75f, y - 5, 1.5f, 10, Ui.LABEL);
    }

    private float buttonsY() {
        return TOP + side + 8 + BUTTON;
    }

    /** Phone units for one pixel of the picture. */
    private float scale() {
        return side * zoom / Math.min(photo.w, photo.h);
    }

    /** The circle never leaves the picture. */
    private void clamp() {
        float half = Math.min(photo.w, photo.h) / zoom / 2;
        float hx = half / photo.w, hy = half / photo.h;
        cx = Math.max(hx, Math.min(1 - hx, cx));
        cy = Math.max(hy, Math.min(1 - hy, cy));
    }

    private void zoomBy(float by) {
        zoom = Math.max(1, Math.min(MAX, zoom * by));
        if (photo.tex != null) clamp();
    }

    Tap press(double mx, double my) {
        int w = Phone.W;
        if (my < TOP - 4) return mx < 70 ? Tap.CANCEL : Tap.NONE;
        if (photo.tex != null && Draw.inside(mx, my, 12, DONE_Y, w - 24, 26)) return Tap.DONE;
        for (int way = -1; way <= 1; way += 2) {
            if (Math.hypot(mx - (w / 2f + way * 30), my - buttonsY()) < BUTTON + 3) {
                zoomBy(way > 0 ? STEP : 1 / STEP);
                return Tap.USED;
            }
        }
        if (photo.tex == null || !Draw.inside(mx, my, left, TOP, side, side)) return Tap.NONE;
        held = true;
        lastX = mx;
        lastY = my;
        return Tap.USED;
    }

    void drag(double mx, double my) {
        if (!held || photo.tex == null) return;
        float k = scale();
        cx -= (float) (mx - lastX) / (photo.w * k);
        cy -= (float) (my - lastY) / (photo.h * k);
        lastX = mx;
        lastY = my;
        clamp();
    }

    void release() {
        held = false;
    }

    void wheel(double amount) {
        zoomBy((float) Math.pow(STEP, amount));
    }
}
