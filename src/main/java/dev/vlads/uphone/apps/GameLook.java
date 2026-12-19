package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The buttons of the games: each game has its own, so that they do not all look alike. */
final class GameLook {
    /** Wood for chess, neon for noughts and crosses, steel for the sea battle, felt for the fool, cards for UNO, paper and ink for puzzles. */
    enum Kind {WOOD, NEON, STEEL, FELT, UNO, INK}

    private GameLook() {
    }

    /** A button in {@code b} (x, y, width, height); {@code main} is the one to press first. */
    static void button(GuiGraphicsExtractor g, float[] b, String label, Kind kind, boolean main, boolean hover) {
        float x = b[0], y = b[1], w = b[2], h = b[3];
        float cx = x + w / 2, ty = y + h / 2 - 4;
        String text = Draw.fit(label, w - 8);
        switch (kind) {
            case WOOD -> {
                int base = Draw.mix(main ? 0xFFB5793F : 0xFF6B4A2E, 0xFFFFFFFF, hover ? 0.14f : 0);
                Draw.roundRect(g, x, y, w, h, 4, Draw.mix(base, 0xFF000000, 0.5f));
                Draw.roundRect(g, x, y, w, h - 2, 4, base);
                Draw.rect(g, x + 3, y + 1, w - 6, 1, Draw.mix(base, 0xFFFFFFFF, 0.35f));
                Draw.rect(g, x + 4, y + h * 0.38f, w - 8, 0.8f, Draw.withAlpha(0x000000, 0.14f)); // the grain
                Draw.rect(g, x + 7, y + h * 0.62f, w - 20, 0.8f, Draw.withAlpha(0x000000, 0.1f));
                Draw.centered(g, text, cx, ty - 1, main ? 0xFF2A1A0C : 0xFFF2E2C4);
            }
            case NEON -> {
                int c = main ? 0xFFFF6B5E : 0xFF6CC7FF, fill = Draw.mix(0xFF0F1228, c, hover ? 0.18f : 0.04f);
                float r = h / 2;
                Draw.roundRect(g, x - 1.5f, y - 1.5f, w + 3, h + 3, r + 1.5f, Draw.withAlpha(c, 0.22f)); // the glow
                Draw.roundRect(g, x, y, w, h, r, c);
                Draw.roundRect(g, x + 1.5f, y + 1.5f, w - 3, h - 3, r - 1.5f, fill);
                Draw.centered(g, text, cx, ty, hover ? 0xFFFFFFFF : c);
            }
            case STEEL -> {
                int base = Draw.mix(main ? 0xFFD9822B : 0xFF566A82, 0xFFFFFFFF, hover ? 0.14f : 0);
                Draw.roundRect(g, x, y, w, h, 3, Draw.mix(base, 0xFF000000, 0.55f));
                Draw.roundRect(g, x + 1, y + 1, w - 2, h - 3, 2.5f, base);
                Draw.rect(g, x + 2, y + 1.5f, w - 4, 1, Draw.mix(base, 0xFFFFFFFF, 0.4f));
                int rivet = Draw.mix(base, 0xFF000000, 0.4f);
                for (int i = 0; i < 4; i++) Draw.circle(g, x + (i % 2 == 0 ? 4 : w - 4), y + (i < 2 ? 4 : h - 5), 1.1f, rivet);
                Draw.centered(g, text, cx, ty - 0.5f, main ? 0xFF2A1604 : 0xFFFFFFFF);
            }
            case FELT -> {
                int gold = 0xFFE8C25A;
                Draw.roundRect(g, x, y, w, h, 6, Draw.mix(gold, 0xFF000000, main ? 0.35f : 0));
                Draw.roundRect(g, x + 1, y + 1, w - 2, h - 2, 5, main ? Draw.mix(gold, 0xFFFFFFFF, hover ? 0.25f : 0) : Draw.mix(0xFF0F3E28, 0xFFFFFFFF, hover ? 0.1f : 0));
                Draw.centered(g, text, cx, ty, main ? 0xFF3A2A06 : 0xFFF2D37A);
            }
            case UNO -> {
                int c = Draw.mix(main ? 0xFFE53935 : 0xFF1E6FD9, 0xFFFFFFFF, hover ? 0.18f : 0);
                Draw.roundRect(g, x, y + 1, w, h, 8, 0x66000000);
                Draw.roundRect(g, x, y, w, h, 8, 0xFFFFFFFF);
                Draw.roundRect(g, x + 2, y + 2, w - 4, h - 4, 6, c);
                Draw.centered(g, text, cx, ty, 0xFFFFFFFF);
            }
            case INK -> {
                Draw.rect(g, x + 2, y + 2, w, h, Draw.withAlpha(0x000000, 0.45f)); // a hard shadow
                Draw.rect(g, x, y, w, h, 0xFF2B2B33);
                Draw.rect(g, x + 1, y + 1, w - 2, h - 2, main ? (hover ? 0xFFFFEBA8 : 0xFFFFE08A) : (hover ? 0xFFFFF6E0 : 0xFFF1E8D2));
                Draw.centered(g, text, cx, ty, 0xFF22252E);
            }
        }
    }
}
