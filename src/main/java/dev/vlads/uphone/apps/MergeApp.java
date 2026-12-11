package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.Random;

/** 2048: swipe the tiles together, equal ones add up. */
public class MergeApp extends GameApp {
    private static final int[] COLORS = {0xFFEEE4DA, 0xFFEDE0C8, 0xFFF2B179, 0xFFF59563, 0xFFF67C5F, 0xFFF65E3B,
            0xFFEDCF72, 0xFFEDCC61, 0xFFEDC850, 0xFFEDC53F, 0xFFEDC22E};

    private final Random random = new Random();
    private final int[] cells = new int[16];
    private int score;
    private boolean over, record;

    public MergeApp() {
        super("g2048");
        restart();
    }

    // The open Duo has the same board, as big as the height lets it be.
    private static float tile() {
        return Ui.broad() ? 82 : 42;
    }

    private static float gap() {
        return Ui.broad() ? 5 : 3;
    }

    private void restart() {
        for (int i = 0; i < cells.length; i++) cells[i] = 0;
        score = 0;
        over = record = false;
        spawn();
        spawn();
    }

    private void spawn() {
        int free = 0;
        for (int v : cells) if (v == 0) free++;
        if (free == 0) return;
        int pick = random.nextInt(free);
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] != 0 || pick-- > 0) continue;
            cells[i] = random.nextInt(10) == 0 ? 4 : 2;
            return;
        }
    }

    @Override
    void turn(int dx, int dy) {
        if (over) return;
        boolean moved = false;
        for (int line = 0; line < 4; line++) {
            // The line's cells, starting at the side the tiles go to.
            int[] at = new int[4], next = new int[4];
            for (int i = 0; i < 4; i++) {
                at[i] = dx != 0 ? line * 4 + (dx < 0 ? i : 3 - i) : (dy < 0 ? i : 3 - i) * 4 + line;
            }
            int n = 0;
            boolean joined = false;
            for (int i : at) {
                int v = cells[i];
                if (v == 0) continue;
                if (n > 0 && !joined && next[n - 1] == v) {
                    next[n - 1] = v * 2;
                    score += v * 2;
                    joined = true;
                } else {
                    next[n++] = v;
                    joined = false;
                }
            }
            for (int i = 0; i < 4; i++) {
                moved |= cells[at[i]] != next[i];
                cells[at[i]] = next[i];
            }
        }
        if (!moved) return;
        phone.click();
        spawn();
        if (!canMove()) {
            over = true;
            record = record(score, false);
            Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.8f);
        }
    }

    /** Leaving the app keeps the score of the board that is still being played. */
    @Override
    public void hidden() {
        record(score, false);
    }

    private boolean canMove() {
        for (int i = 0; i < 16; i++) {
            if (cells[i] == 0) return true;
            if (i % 4 < 3 && cells[i] == cells[i + 1]) return true;
            if (i < 12 && cells[i] == cells[i + 4]) return true;
        }
        return false;
    }

    @Override
    void tap(double mx, double my) {
        if (over && onAgain(mx, my)) {
            restart();
            phone.click();
        }
    }

    @Override
    public int background() {
        return 0xFF2A2724;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        header(g, tr("uphone.game.score", score), tr("uphone.game.best", Math.max(best(), score)));
        float tile = tile(), gap = gap(), board = 4 * tile + 5 * gap;
        float bx = (Phone.W - board) / 2f, by = Ui.broad() ? 64 : 90;
        Draw.roundRect(g, bx, by, board, board, 8, 0xFF4A443D);
        for (int i = 0; i < 16; i++) {
            float x = bx + gap + (i % 4) * (tile + gap), y = by + gap + (i / 4) * (tile + gap);
            int v = cells[i];
            int color = v == 0 ? 0xFF5E574E : COLORS[Math.min(COLORS.length - 1, Integer.numberOfTrailingZeros(v) - 1)];
            Draw.roundRect(g, x, y, tile, tile, 5, color);
            if (v == 0) continue;
            float scale = (v < 1000 ? 2 : 1) * (Ui.broad() ? 2 : 1);
            Draw.centered(g, String.valueOf(v), x + tile / 2, y + tile / 2 - 4 * scale, scale, v < 8 ? 0xFF5A5048 : 0xFFFFFFFF);
        }
        // Under the board, or beside it where the board takes the whole height.
        Draw.centered(g, tr("uphone.game.swipe"), Ui.broad() ? bx / 2 : Phone.W / 2f, Ui.broad() ? 210 : by + board + 16,
                0xFF9A9288);
        if (over) over(g, mx, my, tr("uphone.game.over"), String.valueOf(score), record);
    }
}
