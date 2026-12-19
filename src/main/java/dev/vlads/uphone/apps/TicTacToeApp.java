package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

/** Noughts and crosses. The rules are in {@link TicTacToeBoard}. */
public class TicTacToeApp extends DuelApp<TicTacToeBoard> {
    private static final float TOP = 86, GAP = 4;
    private static final int TILE = 0xFF22364A, HOVER = 0xFF30506E, WON = 0xFF2F6B47, LAST = 0xFF2C4660;
    private static final int CROSS = 0xFFFF6B5E, NOUGHT = 0xFF6CC7FF;

    public TicTacToeApp() {
        super("tictactoe", "ttt-");
    }

    @Override
    TicTacToeBoard newBoard() {
        return new TicTacToeBoard();
    }

    // ---- layout, from Phone.W every time ----

    private static float cell() {
        return (float) Math.floor(Math.min(Phone.W - 24, 270) / 3f);
    }

    private static float left() {
        return (Phone.W - 3 * cell()) / 2;
    }

    @Override
    int[] pick(TicTacToeBoard board, boolean flip, double mx, double my) {
        float c = cell(), x = left();
        if (!Draw.inside(mx, my, x, TOP, 3 * c, 3 * c)) return null;
        int at = Math.min(2, (int) ((my - TOP) / c)) * 3 + Math.min(2, (int) ((mx - x) / c));
        return board.mark(at) == 0 ? new int[]{at} : null;
    }

    @Override
    void drawBoard(GuiGraphicsExtractor g, TicTacToeBoard board, boolean flip, double mx, double my, boolean canMove) {
        float c = cell(), x0 = left();
        int[] line = board.line();
        for (int at = 0; at < 9; at++) {
            float x = x0 + at % 3 * c, y = TOP + at / 3 * c;
            boolean won = line != null && (at == line[0] || at == line[1] || at == line[2]);
            boolean hover = canMove && board.mark(at) == 0 && Draw.inside(mx, my, x, y, c, c);
            int tile = won ? WON : hover ? HOVER : at == board.last() ? LAST : TILE;
            Draw.roundRect(g, x + GAP / 2, y + GAP / 2, c - GAP, c - GAP, 8, tile);
            float cx = x + c / 2, cy = y + c / 2;
            if (board.mark(at) == 1) {
                cross(g, cx, cy, c);
            } else if (board.mark(at) == 2) {
                Draw.circle(g, cx, cy, c * 0.31f, NOUGHT);
                Draw.circle(g, cx, cy, c * 0.21f, tile);
            }
        }
    }

    @Override
    GameLook.Kind look() {
        return GameLook.Kind.NEON;
    }

    @Override
    public int background() {
        return 0xFF14122B;
    }

    @Override
    void menuArt(GuiGraphicsExtractor g, float cx, float top) {
        float c = 25;
        int[] marks = {1, 0, 2, 0, 1, 2, 2, 0, 1};
        float x0 = cx - 1.5f * c;
        for (int at = 0; at < 9; at++) {
            float x = x0 + at % 3 * c, y = top + at / 3 * c;
            Draw.roundRect(g, x + 1.5f, y + 1.5f, c - 3, c - 3, 6, at % 4 == 0 ? WON : TILE);
            if (marks[at] == 1) cross(g, x + c / 2, y + c / 2, c);
            else if (marks[at] == 2) {
                Draw.circle(g, x + c / 2, y + c / 2, c * 0.31f, NOUGHT);
                Draw.circle(g, x + c / 2, y + c / 2, c * 0.21f, at % 4 == 0 ? WON : TILE);
            }
        }
    }

    private static void cross(GuiGraphicsExtractor g, float cx, float cy, float c) {
        float length = c * 0.72f, thick = c * 0.11f;
        Matrix3x2fStack pose = g.pose();
        for (int way = -1; way <= 1; way += 2) {
            pose.pushMatrix();
            pose.translate(cx, cy);
            pose.rotate(way * (float) Math.PI / 4);
            Draw.roundRect(g, -length / 2, -thick / 2, length, thick, thick / 2, CROSS);
            pose.popMatrix();
        }
    }
}
