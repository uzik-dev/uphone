package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Chess. Cells are numbered from a8 (0) along the rows to h1 (63); white is side 0. A move is {from, to, promotion},
 * the promotion being one of {@link #QUEEN}, {@link #ROOK}, {@link #BISHOP}, {@link #KNIGHT} or 0.
 */
final class ChessBoard implements DuelBoard {
    static final int PAWN = 1, KNIGHT = 2, BISHOP = 3, ROOK = 4, QUEEN = 5, KING = 6;
    private static final int[][] KNIGHT_STEPS = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
    private static final int[][] STRAIGHT = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAGONAL = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};
    private static final int MATE = 100_000, FAR = 1_000_000;

    /** White pieces are positive, black negative, 0 is empty. */
    private final int[] cells = new int[64];
    private int turn;
    /** Castling still allowed: 1 white short, 2 white long, 4 black short, 8 black long. */
    private int castling = 15;
    /** The cell a pawn has just jumped over, or -1. */
    private int passed = -1;
    /** Half moves since a pawn moved or a piece was taken. */
    private int quiet;
    private int lastFrom = -1, lastTo = -1;
    private int outcome = -1;
    private String reason = "";
    private final Map<String, Integer> seen = new HashMap<>();

    ChessBoard() {
        int[] back = {ROOK, KNIGHT, BISHOP, QUEEN, KING, BISHOP, KNIGHT, ROOK};
        for (int x = 0; x < 8; x++) {
            cells[x] = -back[x];
            cells[8 + x] = -PAWN;
            cells[48 + x] = PAWN;
            cells[56 + x] = back[x];
        }
        seen.put(position(), 1);
    }

    /** A position to try a move on, without its history. */
    private ChessBoard(ChessBoard o) {
        System.arraycopy(o.cells, 0, cells, 0, 64);
        turn = o.turn;
        castling = o.castling;
        passed = o.passed;
        quiet = o.quiet;
    }

    int piece(int cell) {
        return cells[cell];
    }

    boolean own(int cell) {
        return turn == 0 ? cells[cell] > 0 : cells[cell] < 0;
    }

    int lastFrom() {
        return lastFrom;
    }

    int lastTo() {
        return lastTo;
    }

    @Override
    public int turn() {
        return turn;
    }

    @Override
    public int outcome() {
        return outcome;
    }

    @Override
    public String reason() {
        return reason;
    }

    @Override
    public String warning() {
        return outcome < 0 && checked() >= 0 ? "uphone.chess.check" : "";
    }

    /** The cell of the king of the side to move while it is in check, or -1. */
    int checked() {
        int king = king(turn);
        return king >= 0 && attacked(king, 1 - turn) ? king : -1;
    }

    /** Where the piece on that cell may go now. */
    List<Integer> targets(int from) {
        List<Integer> to = new ArrayList<>();
        if (outcome >= 0) return to;
        for (int[] move : legal()) if (move[0] == from && !to.contains(move[1])) to.add(move[1]);
        return to;
    }

    /** A pawn that reaches the last row there, and so must become something. */
    boolean promotes(int from, int to) {
        return Math.abs(cells[from]) == PAWN && (to < 8 || to >= 56);
    }

    @Override
    public boolean play(int[] move) {
        if (outcome >= 0 || move.length != 3) return false;
        int[] found = null;
        for (int[] m : legal()) if (m[0] == move[0] && m[1] == move[1] && m[2] == move[2]) found = m;
        if (found == null) return false;
        apply(found);
        lastFrom = found[0];
        lastTo = found[1];
        int times = seen.merge(position(), 1, Integer::sum);
        if (legal().isEmpty()) {
            boolean mate = checked() >= 0;
            outcome = mate ? 1 - turn : DRAW;
            reason = mate ? "uphone.chess.mate" : "uphone.chess.stalemate";
        } else if (bare()) {
            outcome = DRAW;
            reason = "uphone.chess.material";
        } else if (times >= 3) {
            outcome = DRAW;
            reason = "uphone.chess.repeat";
        } else if (quiet >= 100) {
            outcome = DRAW;
            reason = "uphone.chess.fifty";
        }
        return true;
    }

    /** Moves without asking whether it may. */
    private void apply(int[] move) {
        int from = move[0], to = move[1], piece = cells[from], kind = Math.abs(piece);
        boolean taking = cells[to] != 0;
        if (kind == PAWN && to == passed) { // en passant: the pawn taken stands behind
            cells[to + (piece > 0 ? 8 : -8)] = 0;
            taking = true;
        }
        if (kind == KING && Math.abs(to - from) == 2) { // castling: the rook jumps over
            int rook = to > from ? from + 3 : from - 4;
            cells[(from + to) / 2] = cells[rook];
            cells[rook] = 0;
        }
        cells[to] = move[2] == 0 ? piece : Integer.signum(piece) * move[2];
        cells[from] = 0;
        passed = kind == PAWN && Math.abs(to - from) == 16 ? (from + to) / 2 : -1;
        castling &= keeps(from) & keeps(to);
        quiet = taking || kind == PAWN ? 0 : quiet + 1;
        turn = 1 - turn;
    }

    /** The castling rights left once something has left that cell or arrived on it. */
    private static int keeps(int cell) {
        return switch (cell) {
            case 60 -> ~3;
            case 63 -> ~1;
            case 56 -> ~2;
            case 4 -> ~12;
            case 7 -> ~4;
            case 0 -> ~8;
            default -> ~0;
        };
    }

    private int king(int side) {
        int king = side == 0 ? KING : -KING;
        for (int i = 0; i < 64; i++) if (cells[i] == king) return i;
        return -1;
    }

    /** The piece at a column and row, 0 when empty, 99 off the board. */
    private int at(int x, int y) {
        return x < 0 || x > 7 || y < 0 || y > 7 ? 99 : cells[y * 8 + x];
    }

    private boolean attacked(int cell, int by) {
        int x = cell % 8, y = cell / 8, sign = by == 0 ? 1 : -1;
        int pawnRow = by == 0 ? y + 1 : y - 1; // white pawns attack upwards
        if (at(x - 1, pawnRow) == sign * PAWN || at(x + 1, pawnRow) == sign * PAWN) return true;
        for (int[] d : KNIGHT_STEPS) if (at(x + d[0], y + d[1]) == sign * KNIGHT) return true;
        return along(x, y, STRAIGHT, sign * ROOK, sign) || along(x, y, DIAGONAL, sign * BISHOP, sign);
    }

    private boolean along(int x, int y, int[][] ways, int slider, int sign) {
        for (int[] d : ways) {
            for (int k = 1; k < 8; k++) {
                int p = at(x + d[0] * k, y + d[1] * k);
                if (p == 0) continue;
                if (p == slider || p == sign * QUEEN || k == 1 && p == sign * KING) return true;
                break;
            }
        }
        return false;
    }

    /** Every move of the side to move that does not leave its king in check. */
    private List<int[]> legal() {
        List<int[]> moves = pseudo();
        moves.removeIf(m -> !safe(m));
        return moves;
    }

    private boolean safe(int[] move) {
        ChessBoard next = new ChessBoard(this);
        next.apply(move);
        int king = next.king(turn);
        return king >= 0 && !next.attacked(king, next.turn);
    }

    private List<int[]> pseudo() {
        List<int[]> moves = new ArrayList<>(48);
        for (int from = 0; from < 64; from++) {
            if (!own(from)) continue;
            int x = from % 8, y = from / 8;
            switch (Math.abs(cells[from])) {
                case PAWN -> pawn(moves, from);
                case KNIGHT -> {
                    for (int[] d : KNIGHT_STEPS) step(moves, from, x + d[0], y + d[1]);
                }
                case BISHOP -> slide(moves, from, DIAGONAL);
                case ROOK -> slide(moves, from, STRAIGHT);
                case QUEEN -> {
                    slide(moves, from, STRAIGHT);
                    slide(moves, from, DIAGONAL);
                }
                case KING -> {
                    for (int[] d : STRAIGHT) step(moves, from, x + d[0], y + d[1]);
                    for (int[] d : DIAGONAL) step(moves, from, x + d[0], y + d[1]);
                    castle(moves, from);
                }
                default -> {
                }
            }
        }
        return moves;
    }

    private boolean step(List<int[]> moves, int from, int x, int y) {
        int p = at(x, y);
        if (p == 99) return false;
        int to = y * 8 + x;
        if (!own(to)) moves.add(new int[]{from, to, 0});
        return p == 0;
    }

    private void slide(List<int[]> moves, int from, int[][] ways) {
        for (int[] d : ways) {
            for (int k = 1; k < 8; k++) {
                if (!step(moves, from, from % 8 + d[0] * k, from / 8 + d[1] * k)) break;
            }
        }
    }

    private void pawn(List<int[]> moves, int from) {
        int x = from % 8, y = from / 8, dy = turn == 0 ? -1 : 1;
        if (at(x, y + dy) == 0) {
            advance(moves, from, from + dy * 8);
            if (y == (turn == 0 ? 6 : 1) && at(x, y + 2 * dy) == 0) advance(moves, from, from + dy * 16);
        }
        for (int dx = -1; dx <= 1; dx += 2) {
            int p = at(x + dx, y + dy);
            if (p == 99) continue;
            int to = (y + dy) * 8 + x + dx;
            if (p != 0 && !own(to) || to == passed) advance(moves, from, to);
        }
    }

    private static void advance(List<int[]> moves, int from, int to) {
        if (to >= 8 && to < 56) {
            moves.add(new int[]{from, to, 0});
            return;
        }
        for (int piece = QUEEN; piece >= KNIGHT; piece--) moves.add(new int[]{from, to, piece});
    }

    /** The king may not castle out of check, through it or (checked with every other move) into it. */
    private void castle(List<int[]> moves, int from) {
        int home = turn == 0 ? 60 : 4, rook = turn == 0 ? ROOK : -ROOK, enemy = 1 - turn;
        int rights = turn == 0 ? castling : castling >> 2;
        if (from != home || (rights & 3) == 0 || attacked(home, enemy)) return;
        if ((rights & 1) != 0 && cells[home + 3] == rook && cells[home + 1] == 0 && cells[home + 2] == 0
                && !attacked(home + 1, enemy)) {
            moves.add(new int[]{home, home + 2, 0});
        }
        if ((rights & 2) != 0 && cells[home - 4] == rook && cells[home - 1] == 0 && cells[home - 2] == 0 && cells[home - 3] == 0
                && !attacked(home - 1, enemy)) {
            moves.add(new int[]{home, home - 2, 0});
        }
    }

    /** All that makes two positions the same one, for the threefold repetition. */
    private String position() {
        StringBuilder s = new StringBuilder(70);
        for (int p : cells) s.append((char) ('g' + p));
        int pawnRow = passed + (turn == 0 ? 8 : -8), pawn = turn == 0 ? PAWN : -PAWN;
        boolean takeable = passed >= 0 && (passed % 8 > 0 && cells[pawnRow - 1] == pawn || passed % 8 < 7 && cells[pawnRow + 1] == pawn);
        return s.append(turn).append(',').append(castling).append(',').append(takeable ? passed : -1).toString();
    }

    /** Too little left for anyone to mate: bare kings, one minor piece, or bishops all on one colour. */
    private boolean bare() {
        int knights = 0, light = 0, dark = 0;
        for (int i = 0; i < 64; i++) {
            switch (Math.abs(cells[i])) {
                case 0, KING -> {
                }
                case KNIGHT -> knights++;
                case BISHOP -> {
                    if ((i / 8 + i % 8) % 2 == 0) light++;
                    else dark++;
                }
                default -> {
                    return false;
                }
            }
        }
        return knights + light + dark <= 1 || knights == 0 && (light == 0 || dark == 0);
    }

    // ---- the built-in opponent: two moves ahead, then the takes ----

    @Override
    public int[] think(Random random) {
        List<int[]> moves = legal();
        Collections.shuffle(moves, random);
        int[] pick = moves.get(0);
        int best = -FAR;
        for (int[] move : moves) {
            ChessBoard next = new ChessBoard(this);
            next.apply(move);
            int score = -next.search(1, -FAR, FAR) + random.nextInt(15);
            if (Math.abs(move[1] - move[0]) == 2 && Math.abs(cells[move[0]]) == KING) score += 40; // it likes to castle
            if (times(next) > 0) score -= 30; // and not to go back and forth
            if (score > best) {
                best = score;
                pick = move;
            }
        }
        return pick;
    }

    private int times(ChessBoard next) {
        return seen.getOrDefault(next.position(), 0);
    }

    private int search(int depth, int alpha, int beta) {
        if (depth == 0) return takes(3, alpha, beta);
        List<int[]> moves = legal();
        if (moves.isEmpty()) return checked() >= 0 ? -MATE - depth : 0;
        moves.sort((a, b) -> Math.abs(cells[b[1]]) - Math.abs(cells[a[1]]));
        for (int[] move : moves) {
            ChessBoard next = new ChessBoard(this);
            next.apply(move);
            alpha = Math.max(alpha, -next.search(depth - 1, -beta, -alpha));
            if (alpha >= beta) break;
        }
        return alpha;
    }

    /** The position once the exchanges on it are over, so that a piece is not left to be taken. */
    private int takes(int depth, int alpha, int beta) {
        if (depth == 3 && checked() >= 0 && legal().isEmpty()) return -MATE;
        alpha = Math.max(alpha, value());
        if (alpha >= beta || depth == 0) return alpha;
        List<int[]> moves = pseudo();
        moves.removeIf(m -> cells[m[1]] == 0);
        moves.sort((a, b) -> Math.abs(cells[b[1]]) - Math.abs(cells[a[1]]));
        for (int[] move : moves) {
            if (!safe(move)) continue;
            ChessBoard next = new ChessBoard(this);
            next.apply(move);
            alpha = Math.max(alpha, -next.takes(depth - 1, -beta, -alpha));
            if (alpha >= beta) break;
        }
        return alpha;
    }

    /** What the position is worth to the side to move: the pieces, and a little for standing well. */
    private int value() {
        int sum = 0;
        for (int i = 0; i < 64; i++) {
            int p = cells[i];
            if (p == 0) continue;
            int kind = Math.abs(p), x = i % 8, y = i / 8;
            int centre = 6 - (Math.abs(2 * x - 7) + Math.abs(2 * y - 7)) / 2; // 0 in a corner, 5 in the middle
            int worth = VALUE[kind];
            if (kind == KNIGHT || kind == BISHOP) worth += centre * 8;
            else if (kind == PAWN) worth += (p > 0 ? 6 - y : y - 1) * 6 + centre * 3;
            sum += p > 0 ? worth : -worth;
        }
        return turn == 0 ? sum : -sum;
    }
}
