package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Style;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Pieces shared by the apps, in the look of the phone's own system (see {@link Style}). */
public final class Ui {
    /** The system's colours; {@link #restyle} sets them to the phone in the hand before every frame. */
    static int GROUP_BG = 0xFFF2F2F7, CELL = 0xFFFFFFFF, SEPARATOR = 0xFFDCDCE0;
    static int LABEL = 0xFF000000, SECONDARY = 0xFF8A8A8E, BLUE = 0xFF0A84FF, TINT = 0xFFE5E5EA;
    static int RADIUS = 11;

    private Ui() {
    }

    public static void restyle() {
        GROUP_BG = Style.page();
        CELL = Style.cardColor();
        SEPARATOR = Style.separator();
        LABEL = Style.text();
        SECONDARY = Style.faint();
        BLUE = Style.accent();
        TINT = Style.tint();
        RADIUS = Style.radius();
    }

    /** True on the open Duo: room for two columns side by side. */
    static boolean broad() {
        return Phone.W >= 500;
    }

    /** Draws a column of a wide screen as if it were the whole screen: from x, {@code width} wide. */
    static void column(GuiGraphicsExtractor g, float x, int width, Runnable drawing) {
        g.pose().pushMatrix();
        g.pose().translate(x, 0);
        Draw.clip(g, 0, 0, width, Phone.H);
        column(width, drawing);
        g.disableScissor();
        g.pose().popMatrix();
    }

    /** The same for a tap, drag or scroll: pass it the column's own coordinates (mx - x). */
    static void column(int width, Runnable work) {
        int full = Phone.W;
        Phone.W = width;
        try {
            work.run();
        } finally {
            Phone.W = full;
        }
    }

    /** A large page title under the status bar, as in the system apps. */
    static void largeTitle(GuiGraphicsExtractor g, String title, int color) {
        Style.title(g, title, color);
    }

    /** A group of rows on a card. Returns the y under the group. */
    static float group(GuiGraphicsExtractor g, float y, int rows, float rowH) {
        Style.card(g, 12, y, Phone.W - 24, rows * rowH);
        for (int i = 1; i < rows; i++) {
            Draw.rect(g, 24, y + i * rowH, Phone.W - 36, 0.5f, SEPARATOR);
        }
        return y + rows * rowH;
    }

    static void toggle(GuiGraphicsExtractor g, float x, float y, boolean on) {
        Style.toggle(g, x, y, on);
    }

    static void chevron(GuiGraphicsExtractor g, float x, float y) {
        if (!Style.android()) Draw.text(g, ">", x, y, 0xFFC4C4C7); // Android rows are tapped without one
    }
}
