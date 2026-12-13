package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The painted backgrounds of a video call: a forest, the Nether, the End and a night, drawn with rectangles. */
final class Backdrop {
    static final int COUNT = 4;

    private Backdrop() {
    }

    /** {@code which} from 1; the picture fills the box and keeps to it. */
    static void draw(GuiGraphicsExtractor g, int which, float x, float y, float w, float h) {
        Draw.clip(g, x, y, x + w, y + h);
        switch (which) {
            case 1 -> forest(g, x, y, w, h);
            case 2 -> nether(g, x, y, w, h);
            case 3 -> end(g, x, y, w, h);
            default -> night(g, x, y, w, h);
        }
        g.disableScissor();
    }

    private static void sky(GuiGraphicsExtractor g, float x, float y, float w, float h, int top, int bottom) {
        for (int i = 0; i < 12; i++) {
            Draw.rect(g, x, y + h * i / 12f, w, h / 12f + 0.5f, Draw.mix(top, bottom, i / 11f));
        }
    }

    /** A number that looks random but is the same every frame. */
    private static float spot(int i, int salt) {
        return Math.floorMod((i * 7919 + salt * 104_729) ^ (i << 3), 997) / 997f;
    }

    private static void pine(GuiGraphicsExtractor g, float cx, float ground, float tall, int color) {
        Draw.rect(g, cx - tall * 0.04f, ground - tall * 0.2f, tall * 0.08f, tall * 0.2f, 0xFF5C3A1E);
        for (int i = 0; i < 4; i++) {
            float wide = tall * (0.46f - i * 0.085f);
            Draw.rect(g, cx - wide / 2, ground - tall * (0.34f + i * 0.17f), wide, tall * 0.18f, color);
        }
    }

    private static void forest(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        sky(g, x, y, w, h, 0xFF78A7FF, 0xFFBFD8FF);
        float unit = w / 8;
        for (int i = 0; i < 10; i++) pine(g, x + (i - 0.5f) * unit, y + h * 0.66f, h * (0.2f + 0.1f * spot(i, 1)), 0xFF2E6B2E);
        Draw.rect(g, x, y + h * 0.64f, w, h * 0.36f, 0xFF5B8C3A);
        for (int i = 0; i < 6; i++) pine(g, x + (i + 0.2f) * w / 5.5f, y + h * (0.72f + 0.08f * spot(i, 2)), h * 0.3f, 0xFF1F5222);
    }

    private static void nether(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        sky(g, x, y, w, h, 0xFF200606, 0xFF6E1B12);
        float unit = Math.max(6, w / 14);
        for (int i = 0; i < 24; i++) {
            float bx = x + (i % 14) * unit, tall = unit * (1 + (int) (spot(i, 3) * 3));
            if (i < 14) Draw.rect(g, bx, y, unit, tall, i % 3 == 0 ? 0xFF6B2523 : 0xFF54201E);
        }
        for (int i = 0; i < 5; i++) {
            Draw.rect(g, x + spot(i, 4) * w, y + h * (0.12f + 0.2f * spot(i, 5)), unit * 0.7f, unit * 0.7f, 0xFFF9D162);
        }
        Draw.rect(g, x, y + h * 0.68f, w, h * 0.32f, 0xFFD45A12);
        for (int i = 0; i < 18; i++) {
            Draw.rect(g, x + spot(i, 6) * w, y + h * (0.7f + 0.28f * spot(i, 7)), unit, 2.5f, 0xFFFFA726);
        }
        for (int i = 0; i < 16; i++) {
            float tall = h * (0.06f + 0.1f * spot(i, 8));
            if (i < 4 || i > 10) Draw.rect(g, x + i * unit, y + h * 0.72f - tall, unit, tall + h * 0.05f, 0xFF4A1C1A);
        }
    }

    private static void end(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        sky(g, x, y, w, h, 0xFF07030D, 0xFF1D1030);
        for (int i = 0; i < 60; i++) {
            Draw.rect(g, x + spot(i, 9) * w, y + spot(i, 10) * h * 0.7f, 1, 1, i % 4 == 0 ? 0xFFCF9BFF : 0xFF7E6A99);
        }
        for (int i = 0; i < 3; i++) {
            float wide = w * 0.09f, tall = h * (0.24f + 0.12f * spot(i, 11)), px = x + w * (0.08f + 0.38f * i);
            Draw.rect(g, px, y + h * 0.72f - tall, wide, tall, 0xFF140E1E);
            Draw.rect(g, px + wide / 2 - 2, y + h * 0.72f - tall - 6, 4, 4, 0xFFE06CFF);
        }
        Draw.rect(g, x, y + h * 0.72f, w, h * 0.28f, 0xFFDBDE9E);
        for (int i = 0; i < 30; i++) {
            Draw.rect(g, x + spot(i, 12) * w, y + h * (0.73f + 0.26f * spot(i, 13)), 5, 3, 0xFFC5C886);
        }
    }

    private static void night(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        sky(g, x, y, w, h, 0xFF050A1C, 0xFF1C2A52);
        for (int i = 0; i < 50; i++) {
            Draw.rect(g, x + spot(i, 14) * w, y + spot(i, 15) * h * 0.6f, 1.2f, 1.2f, 0xFFDDE6FF);
        }
        float moon = Math.min(w, h) * 0.13f;
        Draw.rect(g, x + w * 0.14f, y + h * 0.12f, moon, moon, 0xFFEDEBD8);
        Draw.rect(g, x + w * 0.14f + moon * 0.25f, y + h * 0.12f + moon * 0.3f, moon * 0.22f, moon * 0.22f, 0xFFCFCDB9);
        float unit = w / 10;
        for (int i = 0; i < 10; i++) {
            float tall = h * (0.08f + 0.12f * spot(i, 16));
            Draw.rect(g, x + i * unit, y + h * 0.74f - tall, unit + 0.5f, tall + h * 0.02f, 0xFF10201C);
        }
        Draw.rect(g, x, y + h * 0.74f, w, h * 0.26f, 0xFF0C1814);
    }
}
