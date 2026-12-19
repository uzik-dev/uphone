package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/** Chess: pick a piece, then where it goes. The rules are in {@link ChessBoard}. */
public class ChessApp extends DuelApp<ChessBoard> {
    private static final float TOP = 74;
    private static final int LIGHT = 0xFFEBD8B0, DARK = 0xFFA87650;
    /** The pieces as boxes on a 16 by 16 square, by kind: pawn, knight, bishop, rook, queen, king. */
    private static final float[][][] SHAPES = {
            {{6, 3, 4, 4}, {5, 7, 6, 1.5f}, {6.5f, 8, 3, 4}, {4.5f, 11, 7, 2}, {3.5f, 12.5f, 9, 2}},
            {{7, 1.5f, 2, 3}, {5, 3.5f, 6, 3}, {2.5f, 5, 5, 3.5f}, {8, 5, 4, 5}, {6.5f, 8.5f, 5, 2}, {5, 10, 7, 3}, {3.5f, 12.5f, 10, 2}},
            {{7, 1, 2, 2.5f}, {6, 3, 4, 2.5f}, {5, 5, 6, 4}, {6, 9, 4, 3}, {4.5f, 11, 7, 2}, {3, 12.5f, 10, 2}},
            {{3, 2.5f, 2.5f, 4}, {6.75f, 2.5f, 2.5f, 4}, {10.5f, 2.5f, 2.5f, 4}, {3, 5, 10, 2}, {4.5f, 6.5f, 7, 5}, {4, 11, 8, 2}, {3, 12.5f, 10, 2}},
            {{1.5f, 2.5f, 2, 5}, {4.25f, 1.5f, 2, 6}, {7, 1, 2, 6}, {9.75f, 1.5f, 2, 6}, {12.5f, 2.5f, 2, 5}, {2.5f, 6.5f, 11, 2},
                    {4.5f, 8, 7, 4}, {4, 11, 8, 2}, {3, 12.5f, 10, 2}},
            {{7, 0.5f, 2, 5}, {5.5f, 1.75f, 5, 1.75f}, {3, 5, 10, 4}, {4.5f, 8.5f, 7, 3}, {4, 11, 8, 2}, {3, 12.5f, 10, 2}},
    };
    private static final int[] CHOICES = {ChessBoard.QUEEN, ChessBoard.ROOK, ChessBoard.BISHOP, ChessBoard.KNIGHT};

    /** The piece picked up, or -1; and where a pawn is going while what it becomes is asked, or -1. */
    private int from = -1, promoting = -1;
    /** The board {@code from} was picked on: another one has come, and the choice is void. */
    private ChessBoard picked;
    /** The move last shown and when the piece began to slide: a piece goes over to its cell, it does not jump. */
    private ChessBoard seen;
    private int seenFrom = -1, seenTo = -1, seenPiece;
    private long slideAt;
    private static final long SLIDE_MS = 220, BACK_MS = 170;
    /** The own piece the press took (its cell), whether it is being carried, where the mouse is, and the way back of one let go. */
    private int grabbed = -1, backAt = -1;
    private boolean carrying, skipSlide, lastFlip;
    private double pressX, pressY, carryX, carryY, backX, backY;
    private long backSince;

    public ChessApp() {
        super("chess", "chess-");
    }

    @Override
    ChessBoard newBoard() {
        return new ChessBoard();
    }

    @Override
    void forget() {
        from = promoting = -1;
        picked = null;
        grabbed = -1;
        carrying = false;
    }

    /** The cell under (mx, my) as the board counts it (turned round for the black side), or -1. */
    private int cellUnder(double mx, double my) {
        float c = cell(), x = left();
        if (!Draw.inside(mx, my, x, TOP, 8 * c, 8 * c)) return -1;
        int at = Math.min(7, (int) ((my - TOP) / c)) * 8 + Math.min(7, (int) ((mx - x) / c));
        return lastFlip ? 63 - at : at;
    }

    @Override
    void carryTo(double mx, double my) {
        carryX = mx;
        carryY = my;
        if (grabbed >= 0 && !carrying && picked != null && Math.hypot(mx - pressX, my - pressY) >= 5) {
            carrying = true;
            from = grabbed; // taken, even if the press had just put it down
        }
    }

    @Override
    void drop(double mx, double my) {
        if (!carrying) {
            grabbed = -1;
            return;
        }
        carrying = false;
        int at = cellUnder(mx, my), was = grabbed;
        grabbed = -1;
        if (picked != null && from >= 0 && at >= 0 && at != from && picked.targets(from).contains(at)) {
            skipSlide = true; // it is already where it goes: no slide from the cell it left
            click(mx, my); // the move, as a press on that cell makes it
            return;
        }
        backAt = was;
        backX = mx;
        backY = my;
        backSince = System.currentTimeMillis();
    }

    @Override
    boolean cancel() {
        if (promoting < 0) return false;
        forget();
        return true;
    }

    // ---- layout, from Phone.W every time ----

    private static float cell() {
        return (float) Math.floor(Math.min(Phone.W - 14, 304) / 8f);
    }

    private static float left() {
        return (Phone.W - 8 * cell()) / 2;
    }

    /** The i-th of the four things a pawn may become, across the middle of the board. */
    private static float[] choice(int i) {
        float size = Math.min(48, (Phone.W - 24) / 4f);
        return new float[]{Phone.W / 2f - 2 * size + i * size, TOP + 4 * cell() - size / 2, size, size};
    }

    @Override
    int[] pick(ChessBoard board, boolean flip, double mx, double my) {
        if (picked != board) forget();
        if (promoting >= 0) {
            int[] move = null;
            for (int i = 0; i < CHOICES.length; i++) {
                float[] b = choice(i);
                if (Draw.inside(mx, my, b[0], b[1], b[2], b[3])) move = new int[]{from, promoting, CHOICES[i]};
            }
            forget(); // a tap elsewhere takes the move back
            return move;
        }
        float c = cell(), x = left();
        if (!Draw.inside(mx, my, x, TOP, 8 * c, 8 * c)) return null;
        int at = Math.min(7, (int) ((my - TOP) / c)) * 8 + Math.min(7, (int) ((mx - x) / c));
        if (flip) at = 63 - at;
        if (board.own(at)) {
            grabbed = at;
            pressX = carryX = mx;
            pressY = carryY = my;
            carrying = false;
            from = from == at ? -1 : at;
            picked = board;
            phone.click();
            return null;
        }
        if (from < 0 || !board.targets(from).contains(at)) return null;
        if (board.promotes(from, at)) {
            promoting = at;
            phone.click();
            return null;
        }
        int[] move = {from, at, 0};
        forget();
        return move;
    }

    @Override
    void drawBoard(GuiGraphicsExtractor g, ChessBoard board, boolean flip, double mx, double my, boolean canMove) {
        float c = cell(), x0 = left();
        lastFlip = flip;
        boolean choosing = canMove && picked == board && from >= 0 && board.own(from);
        List<Integer> targets = choosing ? board.targets(from) : List.of();
        int check = board.checked();
        // A new move: its piece slides from the cell it left to the one it reached.
        int lastFrom = board.lastFrom(), lastTo = board.lastTo();
        long now = System.currentTimeMillis();
        if (board != seen || lastFrom != seenFrom || lastTo != seenTo || lastTo >= 0 && board.piece(lastTo) != seenPiece) {
            slideAt = seen != null && lastFrom >= 0 && lastTo >= 0 && !skipSlide ? now : 0;
            skipSlide = false;
            seen = board;
            seenFrom = lastFrom;
            seenTo = lastTo;
            seenPiece = lastTo >= 0 ? board.piece(lastTo) : 0;
        }
        float slide = slideAt == 0 ? 1 : Math.min(1, (now - slideAt) / (float) SLIDE_MS);
        boolean sliding = slide < 1 && lastTo >= 0 && board.piece(lastTo) != 0;
        Draw.rect(g, x0 - 2, TOP - 2, 8 * c + 4, 8 * c + 4, 0xFF5A3A22);
        for (int shown = 0; shown < 64; shown++) {
            int at = flip ? 63 - shown : shown;
            float x = x0 + shown % 8 * c, y = TOP + shown / 8 * c;
            Draw.rect(g, x, y, c, c, (shown / 8 + shown % 8) % 2 == 0 ? LIGHT : DARK);
            if (at == board.lastFrom() || at == board.lastTo()) Draw.rect(g, x, y, c, c, 0x66E8D13A);
            if (at == check) Draw.rect(g, x, y, c, c, 0x99E0332B);
            if (choosing && at == from) Draw.rect(g, x, y, c, c, 0x993DBE6A);
            boolean target = targets.contains(at);
            if (target && board.piece(at) != 0) Draw.rect(g, x, y, c, c, 0x993A7FD0);
            if (canMove && promoting < 0 && (target || board.own(at)) && Draw.inside(mx, my, x, y, c, c)) {
                Draw.rect(g, x, y, c, c, 0x44FFFFFF);
            }
            if (sliding && at == lastTo) continue; // drawn below, on its way
            boolean held = carrying && at == from || backAt == at && now - backSince < BACK_MS;
            if (held) {
                Draw.circle(g, x + c / 2, y + c / 2, c * 0.38f, 0x22000000); // the empty place of the piece in the hand
            } else if (board.piece(at) != 0) {
                boolean lifted = choosing && at == from;
                if (lifted) Draw.circle(g, x + c / 2, y + c * 0.86f, c * 0.3f, 0x44000000); // a shadow under the raised piece
                piece(g, board.piece(at), x, lifted ? y - c * 0.09f : y, c);
            } else if (target) {
                Draw.circle(g, x + c / 2, y + c / 2, c * 0.16f, 0xAA2D6B3F);
            }
        }
        if (carrying && from >= 0 && board.piece(from) != 0) {
            float px = (float) carryX - c / 2, py = (float) carryY - c / 2 - c * 0.3f;
            Draw.circle(g, px + c / 2, py + c * 1.1f, c * 0.3f, 0x44000000);
            piece(g, board.piece(from), px, py, c);
        } else if (backAt >= 0) {
            float t = (now - backSince) / (float) BACK_MS;
            if (t >= 1 || board.piece(backAt) == 0) {
                backAt = -1;
            } else {
                int shown = flip ? 63 - backAt : backAt;
                float e = 1 - (1 - t) * (1 - t) * (1 - t);
                float sx = (float) backX - c / 2, sy = (float) backY - c / 2 - c * 0.3f;
                float hx = x0 + shown % 8 * c, hy = TOP + shown / 8 * c;
                piece(g, board.piece(backAt), sx + (hx - sx) * e, sy + (hy - sy) * e, c);
            }
        }
        if (sliding) {
            int a = flip ? 63 - lastFrom : lastFrom, b = flip ? 63 - lastTo : lastTo;
            float t = 1 - (1 - slide) * (1 - slide) * (1 - slide); // it slows as it arrives
            float fx = x0 + a % 8 * c, fy = TOP + a / 8 * c, tx = x0 + b % 8 * c, ty = TOP + b / 8 * c;
            // A little lift in the middle of the way, and a knight really does jump.
            float arc = (float) Math.sin(slide * Math.PI) * c * (Math.abs(board.piece(lastTo)) == ChessBoard.KNIGHT ? 0.3f : 0.1f);
            piece(g, board.piece(lastTo), fx + (tx - fx) * t, fy + (ty - fy) * t - arc, c);
        }
        if (!choosing || promoting < 0) return;
        Draw.rect(g, x0, TOP, 8 * c, 8 * c, 0x99101018);
        int sign = board.turn() == 0 ? 1 : -1;
        for (int i = 0; i < CHOICES.length; i++) {
            float[] b = choice(i);
            Draw.roundRect(g, b[0] + 1, b[1], b[2] - 2, b[3], 6, Draw.inside(mx, my, b[0], b[1], b[2], b[3]) ? 0xFFFFFFFF : LIGHT);
            piece(g, sign * CHOICES[i], b[0], b[1], b[2]);
        }
    }

    @Override
    GameLook.Kind look() {
        return GameLook.Kind.WOOD;
    }

    @Override
    public int background() {
        return 0xFF2B2018;
    }

    @Override
    void menuArt(GuiGraphicsExtractor g, float cx, float top) {
        // A strip of the board with a few pieces on it, as on the box of the game.
        float c = 21;
        int[][] row = {{-ChessBoard.ROOK, 0, ChessBoard.QUEEN, 0, 0, -ChessBoard.KNIGHT}, {0, ChessBoard.PAWN, 0, -ChessBoard.KING, ChessBoard.BISHOP, 0}, {ChessBoard.KING, 0, 0, 0, -ChessBoard.PAWN, ChessBoard.ROOK}};
        float x0 = cx - 3 * c;
        Draw.roundRect(g, x0 - 3, top - 3, 6 * c + 6, 3 * c + 6, 4, 0xFF5A3A22);
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 6; k++) {
                Draw.rect(g, x0 + k * c, top + r * c, c, c, (r + k) % 2 == 0 ? LIGHT : DARK);
                if (row[r][k] != 0) piece(g, row[r][k], x0 + k * c, top + r * c, c);
            }
        }
    }

    /** The outline first, each box a little larger, then the boxes themselves. */
    private static void piece(GuiGraphicsExtractor g, int piece, float x, float y, float size) {
        float u = size / 16, edge = Math.max(0.6f, u * 0.7f);
        float[][] boxes = SHAPES[Math.abs(piece) - 1];
        int line = piece > 0 ? 0xFF2A2118 : 0xFFE9DFC8, fill = piece > 0 ? 0xFFF8F6F0 : 0xFF26242B;
        for (float[] b : boxes) Draw.rect(g, x + b[0] * u - edge, y + b[1] * u - edge, b[2] * u + 2 * edge, b[3] * u + 2 * edge, line);
        for (float[] b : boxes) Draw.rect(g, x + b[0] * u, y + b[1] * u, b[2] * u, b[3] * u, fill);
    }
}
