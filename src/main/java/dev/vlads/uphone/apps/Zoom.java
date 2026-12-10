package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * An opened picture that can be brought closer: the wheel zooms at the cursor, dragging moves the picture, a tap
 * goes closer and back. Phone units.
 */
final class Zoom {
    private static final float MAX = 6, TAP = 2.5f;

    private float scale = 1, offX, offY; // offset of the picture's middle from the box's middle
    private float bx, by, bw, bh, fitW, fitH; // as drawn last
    private double lastX, lastY, startX, startY;
    private boolean held, moved;

    void reset() {
        scale = 1;
        offX = offY = 0;
        held = false;
    }

    float scale() {
        return scale;
    }

    /** Draws the picture fitted into the box, then zoomed, cut to the box. */
    void draw(GuiGraphicsExtractor g, Identifier tex, int iw, int ih, float x, float y, float w, float h) {
        bx = x;
        by = y;
        bw = w;
        bh = h;
        float k = Math.min(w / iw, h / ih);
        fitW = iw * k;
        fitH = ih * k;
        clamp();
        float pw = fitW * scale, ph = fitH * scale;
        g.enableScissor(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h));
        Draw.image(g, tex, x + (w - pw) / 2 + offX, y + (h - ph) / 2 + offY, pw, ph, iw, ih);
        g.disableScissor();
    }

    private boolean inside(double mx, double my) {
        return Draw.inside(mx, my, bx, by, bw, bh);
    }

    /** Zooms keeping the point under the cursor where it is. */
    private void to(float next, double mx, double my) {
        next = Math.max(1, Math.min(MAX, next));
        float k = next / scale;
        double cx = mx - (bx + bw / 2), cy = my - (by + bh / 2);
        offX = (float) (cx - (cx - offX) * k);
        offY = (float) (cy - (cy - offY) * k);
        scale = next;
        clamp();
    }

    private void clamp() {
        float maxX = Math.max(0, (fitW * scale - bw) / 2), maxY = Math.max(0, (fitH * scale - bh) / 2);
        offX = Math.max(-maxX, Math.min(maxX, offX));
        offY = Math.max(-maxY, Math.min(maxY, offY));
    }

    boolean wheel(double mx, double my, double amount) {
        to(scale * (float) Math.pow(1.3, amount), inside(mx, my) ? mx : bx + bw / 2, inside(mx, my) ? my : by + bh / 2);
        return true;
    }

    /** A press on the picture; false when it was elsewhere. */
    boolean press(double mx, double my) {
        if (!inside(mx, my)) return false;
        held = true;
        moved = false;
        lastX = startX = mx;
        lastY = startY = my;
        return true;
    }

    void drag(double mx, double my) {
        if (!held) return;
        if (Math.hypot(mx - startX, my - startY) > 3) moved = true;
        if (!moved) return;
        offX += (float) (mx - lastX);
        offY += (float) (my - lastY);
        lastX = mx;
        lastY = my;
        clamp();
    }

    /** True when this was a tap, which switched between near and whole. */
    boolean release(double mx, double my) {
        if (!held) return false;
        held = false;
        if (moved) return false;
        if (scale > 1.01f) reset();
        else to(TAP, mx, my);
        return true;
    }
}
