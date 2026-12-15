package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The card over a finished game, the same in every game: the title, the result, the best one (or "New record!") with
 * confetti, and the button for another go. It fades in; the confetti falls once. The button keeps its place
 * ({@link GameApp#againX()}, {@link GameApp#AGAIN_Y}), as the games' clicks look for it there.
 */
final class EndScreen {
    /** The card counts as a new one when it was not drawn for this long. */
    private static final long NEW_AFTER_MS = 300;
    private static final long FADE_MS = 260;
    private static final int[] CONFETTI = {0xFFFF5A5F, 0xFFFFD23F, 0xFF3DDC84, 0xFF35C6FF, 0xFFB46CFF, 0xFFFF9F1C};

    private long drawnAt, since;

    /** Milliseconds since the card appeared; a card not drawn for a moment starts again. */
    long age() {
        long now = System.currentTimeMillis();
        if (now - drawnAt > NEW_AFTER_MS) since = now;
        drawnAt = now;
        return now - since;
    }

    /**
     * Draws the card over the whole screen.
     *
     * @param bestLine the best result as a line, or null for none
     * @param party    a record or a win: the confetti falls
     */
    void draw(GuiGraphicsExtractor g, double mx, double my, String title, String result, String bestLine, boolean record,
              boolean party) {
        long age = age();
        float fade = Math.min(1, age / (float) FADE_MS);
        int w = Phone.W;
        Draw.rect(g, 0, 0, w, Phone.H, Draw.withAlpha(0xC0101018, fade * 0.75f));
        if (party) confetti(g, age, record ? 56 : 36);
        // The text settles from a little above.
        float drop = (1 - fade) * -10;
        Draw.centered(g, title, w / 2f, 150 + drop, 2, Draw.withAlpha(0xFFFFFF, fade));
        Draw.centered(g, result, w / 2f, 182 + drop, 3, Draw.withAlpha(0xFFD23F, fade));
        if (record) {
            // The record line breathes a little.
            float pulse = 0.75f + 0.25f * (float) Math.sin(age / 180.0);
            Draw.centered(g, App.tr("uphone.game.record"), w / 2f, 220 + drop, Draw.withAlpha(0x3DDC84, fade * pulse));
        } else if (bestLine != null) {
            Draw.centered(g, bestLine, w / 2f, 220 + drop, Draw.withAlpha(0x9AA0B8, fade));
        }
        float y = GameApp.AGAIN_Y + (1 - fade) * 14;
        boolean hover = Draw.inside(mx, my, GameApp.againX(), GameApp.AGAIN_Y, GameApp.againW(), 32);
        Draw.roundRect(g, GameApp.againX(), y, GameApp.againW(), 32, 16, Draw.withAlpha(hover ? 0x55E89A : 0x3DDC84, fade));
        Draw.centered(g, App.tr("uphone.game.again"), w / 2f, y + 12, Draw.withAlpha(0x0B2A18, fade));
    }

    /** Pieces of paper falling from above, once, {@code count} of them: the same for the same age. */
    static void confetti(GuiGraphicsExtractor g, long ageMs, int count) {
        float t = ageMs / 1000f;
        if (t > 6) return;
        int w = Phone.W, h = Phone.H;
        for (int i = 0; i < count; i++) {
            float t0 = t - unit(i, 4) * 0.9f; // each starts a little later
            if (t0 <= 0) continue;
            float x = unit(i, 1) * w + (float) Math.sin(t0 * 3 + i) * 14;
            float y = -8 + t0 * (70 + unit(i, 2) * 90);
            if (y > h) continue;
            // Turning in the air: the paper is seen flat, then on its edge.
            float turn = Math.abs((float) Math.cos(t0 * 7 + i));
            float size = 3 + unit(i, 3) * 3;
            Draw.rect(g, x, y, Math.max(0.8f, size * turn), size * 0.7f + 1, CONFETTI[i % CONFETTI.length]);
        }
    }

    /** A number of 0..1 that stays the same for the same piece and kind. */
    static float unit(int i, int kind) {
        int n = i * 73856093 ^ kind * 19349663;
        n ^= n >>> 13;
        n *= 0x5bd1e995;
        n ^= n >>> 15;
        return (n & 0xFFFF) / 65536f;
    }
}
