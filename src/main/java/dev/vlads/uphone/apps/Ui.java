package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Pieces shared by the apps, in the look of a phone's system apps. */
final class Ui {
    static final int GROUP_BG = 0xFFF2F2F7, CELL = 0xFFFFFFFF, SEPARATOR = 0xFFDCDCE0;
    static final int LABEL = 0xFF000000, SECONDARY = 0xFF8A8A8E, BLUE = 0xFF0A84FF;

    private Ui() {
    }

    /** True on the open Duo: room for two columns side by side. */
    static boolean broad() {
        return Phone.W >= 500;
    }

    /** Draws a column of a wide screen as if it were the whole screen: from x, {@code width} wide. */
    static void column(GuiGraphicsExtractor g, float x, int width, Runnable drawing) {
        g.pose().pushMatrix();
        g.pose().translate(x, 0);
        g.enableScissor(0, 0, width, Phone.H);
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
        Draw.text(g, title, 16, Phone.STATUS + 14, 2, color);
    }

    /** A group of rows on a grey page. Returns the y under the group. */
    static float group(GuiGraphicsExtractor g, float y, int rows, float rowH) {
        Draw.roundRect(g, 12, y, Phone.W - 24, rows * rowH, 11, CELL);
        for (int i = 1; i < rows; i++) {
            Draw.rect(g, 24, y + i * rowH, Phone.W - 36, 0.5f, SEPARATOR);
        }
        return y + rows * rowH;
    }

    static void toggle(GuiGraphicsExtractor g, float x, float y, boolean on) {
        Draw.roundRect(g, x, y, 34, 20, 10, on ? 0xFF34C759 : 0xFFE5E5EA);
        Draw.circle(g, on ? x + 24 : x + 10, y + 10, 8.5f, 0xFFFFFFFF);
    }

    static void chevron(GuiGraphicsExtractor g, float x, float y) {
        Draw.text(g, ">", x, y, 0xFFC4C4C7);
    }
}
