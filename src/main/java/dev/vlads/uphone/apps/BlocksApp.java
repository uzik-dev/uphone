package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Block puzzle: drag the three pieces onto the board, full lines burst. The game is kept between launches. */
public class BlocksApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-blocks.json");
    private static final float SLOT_W = 64, LIFT = 30;
    private static final int BG = 0xFF3B4C86, BOARD_BG = 0xFF161D3A, HOLE = 0xFF2B3764;
    private static final int[] COLORS = {0xFFFF5A5F, 0xFFFF9F1C, 0xFFFFD23F, 0xFF3DDC84, 0xFF35C6FF, 0xFFB46CFF};
    private static final long BURST_MS = 520, FLOAT_MS = 900, SHAKE_MS = 320;

    private final Random random = new Random();
    private BlockBoard board;
    private int held = -1;
    /** The width of the screen when the piece was picked up: folding the Duo puts it back. */
    private int heldW;
    private double heldX, heldY;
    private final List<int[]> burst = new ArrayList<>();
    private final EndScreen end = new EndScreen();
    private long burstAt, floatAt, shakeAt;
    /** How hard the board shakes: grows with the lines cleared at once. */
    private float shakePower;
    private String floatText = "", floatSub = "";
    private float floatY;
    /** The score as shown: it runs up to the real one. */
    private float shown;

    public BlocksApp() {
        super("blocks");
    }

    private BlockBoard board() {
        if (board != null) return board;
        try {
            if (Files.exists(FILE)) {
                BlockBoard read = new Gson().fromJson(Files.readString(FILE), BlockBoard.class);
                if (read != null && read.valid()) board = read;
            }
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read {}", FILE, e);
        }
        if (board == null) board = new BlockBoard();
        if (board.empty()) board.deal(random);
        shown = board.score;
        return board;
    }

    private void save() {
        try {
            Files.writeString(FILE, new Gson().toJson(board));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    private void restart() {
        int best = board().best;
        board = new BlockBoard();
        board.best = best;
        board.deal(random);
        burst.clear();
        floatAt = 0;
        shown = 0;
        save();
    }

    @Override
    public int background() {
        return BG;
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public void unfocus() {
        held = -1;
    }

    @Override
    public void hidden() {
        held = -1;
    }

    // ---- layout: the open Duo has a bigger board in the middle and the pieces down its right side ----

    private static float cell() {
        return Ui.broad() ? 40 : 22;
    }

    private static float boardSize() {
        return cell() * BlockBoard.N;
    }

    private static float boardX() {
        return (Phone.W - boardSize()) / 2f;
    }

    private static float boardY() {
        return Ui.broad() ? 70 : 98;
    }

    private static float slotX(int i) {
        return Ui.broad() ? Phone.W - boardX() / 2 : Phone.W / 2f + (i - 1) * SLOT_W;
    }

    private static float slotY(int i) {
        return Ui.broad() ? boardY() + boardSize() * (2 * i + 1) / 6 : boardY() + boardSize() + 68;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        BlockBoard b = board();
        int w = Phone.W;
        long now = System.currentTimeMillis();
        shown += Math.min(b.score - shown, Math.max(0.5f, (b.score - shown) * 0.12f));

        Draw.text(g, "★ " + b.best, 14, Phone.STATUS + 8, 0xFFFFD23F);
        float size = cell(), span = boardSize(), bx = boardX(), by = boardY();
        boolean broad = Ui.broad();
        Draw.centered(g, String.valueOf(Math.round(shown)), broad ? bx / 2 : w / 2f, broad ? 170 : 56, broad ? 4 : 3, 0xFFFFFFFF);
        if (b.combo > 1) {
            String combo = tr("uphone.blocks.combo", b.combo);
            if (broad) Draw.centered(g, combo, bx / 2, 220, 0xFFFF9F1C);
            else Draw.right(g, combo, w - 14, Phone.STATUS + 8, 0xFFFF9F1C);
        }
        if (held >= 0 && heldW != w) held = -1;

        // A shake of the board when lines burst: a few twitches that die down.
        var pose = g.pose();
        pose.pushMatrix();
        long shaking = now - shakeAt;
        if (shaking < SHAKE_MS) {
            float amp = shakePower * 4.5f * (1 - shaking / (float) SHAKE_MS);
            int slot = (int) (shaking / 45);
            pose.translate((EndScreen.unit(slot, 11) - 0.5f) * 2 * amp, (EndScreen.unit(slot, 12) - 0.5f) * 2 * amp);
        }
        Draw.roundRect(g, bx - 4, by - 4, span + 8, span + 8, 7, BOARD_BG);
        for (int r = 0; r < BlockBoard.N; r++)
            for (int c = 0; c < BlockBoard.N; c++) {
                float x = bx + c * size, y = by + r * size;
                if (b.cells[r][c] == 0) Draw.roundRect(g, x + 0.5f, y + 0.5f, size - 1, size - 1, 2, HOLE);
                else block(g, x, y, size, COLORS[b.cells[r][c] - 1], 1);
            }

        // Where the held piece would land, and which lines it would clear.
        int[][] piece = held >= 0 ? b.piece(held) : null;
        if (piece != null) {
            int[] at = target(piece);
            if (at != null) preview(g, b, piece, at, COLORS[b.tray[held][2] - 1]);
        }

        // A tray under the three pieces.
        if (!broad) Draw.roundRect(g, 8, slotY(0) - 40, w - 16, 80, 12, Draw.withAlpha(0x0F1430, 0.45f));
        for (int i = 0; i < 3; i++) {
            int[][] p = b.piece(i);
            if (p == null || i == held) continue;
            float s = Math.min(broad ? 22 : 15, (broad ? 96f : 60f) / Math.max(BlockBoard.cols(p), BlockBoard.rows(p)));
            float cx = slotX(i), x = cx - BlockBoard.cols(p) * s / 2f, y = slotY(i) - BlockBoard.rows(p) * s / 2f;
            boolean fits = b.fitsAnywhere(p);
            for (int[] q : p) block(g, x + q[1] * s, y + q[0] * s, s, COLORS[b.tray[i][2] - 1], fits ? 1 : 0.35f);
        }

        long age = now - burstAt;
        if (age < BURST_MS) {
            float t = age / (float) BURST_MS;
            for (int[] c : burst) {
                float x = bx + c[1] * size + size / 2, y = by + c[0] * size + size / 2, s = size * (1 - t);
                Draw.roundRect(g, x - s / 2, y - s / 2, s, s, 3, Draw.mix(COLORS[c[2] - 1], 0xFFFFFFFF, 1 - t));
                int seed = c[0] * 8 + c[1];
                for (int k = 0; k < 7; k++) { // sparks and chips flying out of the cell, falling as they go
                    double a = (k + EndScreen.unit(seed, k)) * Math.PI * 2 / 7;
                    float reach = 14 + EndScreen.unit(seed, 20 + k) * 26, bit = 1.5f + EndScreen.unit(seed, 40 + k) * 2.5f;
                    Draw.rect(g, x + (float) Math.cos(a) * t * reach - bit / 2, y + (float) Math.sin(a) * t * reach + t * t * 34 - bit / 2,
                            bit, bit, Draw.withAlpha(k % 3 == 0 ? 0xFFFFFF : COLORS[c[2] - 1], 1 - t));
                }
            }
        }

        if (piece != null) {
            float x = (float) heldX - BlockBoard.cols(piece) * size / 2f, y = (float) heldY - LIFT - BlockBoard.rows(piece) * size / 2f;
            for (int[] q : piece) block(g, x + q[1] * size, y + q[0] * size, size, COLORS[b.tray[held][2] - 1], 0.96f);
        }

        pose.popMatrix();

        long up = now - floatAt;
        if (up < FLOAT_MS) {
            float a = Math.min(1, (FLOAT_MS - up) / 300f), y = floatY - up / 40f;
            Draw.centered(g, floatText, w / 2f + 1, y + 1, 2, Draw.withAlpha(0x101830, a));
            Draw.centered(g, floatText, w / 2f, y, 2, Draw.withAlpha(0xFFFFFF, a));
            if (!floatSub.isEmpty()) Draw.centered(g, floatSub, w / 2f, y + 18, Draw.withAlpha(0xFFD23F, a));
        }

        if (b.over() && age >= BURST_MS) {
            boolean record = b.score >= b.best && b.score > 0;
            end.draw(g, mx, my, tr("uphone.blocks.over"), String.valueOf(b.score),
                    !record && b.best > 0 ? tr("uphone.game.best", b.best) : null, record, record);
        }
    }

    /** One beveled block. */
    private static void block(GuiGraphicsExtractor g, float x, float y, float size, int color, float alpha) {
        float s = size - 1, e = Math.max(1.5f, size * 0.13f);
        Draw.roundRect(g, x + 0.5f, y + 0.5f, s, s, size * 0.14f, Draw.withAlpha(Draw.mix(color, 0xFF000000, 0.3f), alpha));
        Draw.rect(g, x + 0.5f + e / 2, y + 0.5f, s - e, e, Draw.withAlpha(Draw.mix(color, 0xFFFFFFFF, 0.5f), alpha));
        Draw.rect(g, x + 0.5f + e, y + 0.5f + e, s - 2 * e, s - 2 * e, Draw.withAlpha(color, alpha));
        Draw.rect(g, x + 0.5f + e * 1.6f, y + 0.5f + e * 1.6f, Math.max(1, s * 0.2f), Math.max(1, s * 0.2f), Draw.withAlpha(0xFFFFFF, 0.4f * alpha));
    }

    private void preview(GuiGraphicsExtractor g, BlockBoard b, int[][] piece, int[] at, int color) {
        float size = cell(), span = boardSize(), bx = boardX(), by = boardY();
        for (int r = 0; r < BlockBoard.N; r++) {
            boolean row = true, col = true;
            for (int c = 0; c < BlockBoard.N; c++) {
                row &= b.cells[r][c] != 0 || covers(piece, at, r, c);
                col &= b.cells[c][r] != 0 || covers(piece, at, c, r);
            }
            if (row) Draw.rect(g, bx, by + r * size, span, size, Draw.withAlpha(color, 0.45f));
            if (col) Draw.rect(g, bx + r * size, by, size, span, Draw.withAlpha(color, 0.45f));
        }
        for (int[] q : piece) block(g, bx + (at[1] + q[1]) * size, by + (at[0] + q[0]) * size, size, color, 0.4f);
    }

    private static boolean covers(int[][] piece, int[] at, int r, int c) {
        for (int[] q : piece) if (at[0] + q[0] == r && at[1] + q[1] == c) return true;
        return false;
    }

    /** The board cell under the held piece, or null when it does not fit there. */
    private int[] target(int[][] piece) {
        float size = cell();
        double left = heldX - BlockBoard.cols(piece) * size / 2.0, top = heldY - LIFT - BlockBoard.rows(piece) * size / 2.0;
        int col = (int) Math.round((left - boardX()) / size), row = (int) Math.round((top - boardY()) / size);
        return board().fits(piece, row, col) ? new int[]{row, col} : null;
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        BlockBoard b = board();
        if (b.over()) {
            if (Draw.inside(mx, my, GameApp.againX(), 250, GameApp.againW(), 32)) {
                restart();
                phone.click();
            }
            return true;
        }
        float slotW = Ui.broad() ? 120 : SLOT_W, slotH = Ui.broad() ? 100 : 80;
        for (int i = 0; i < 3; i++) {
            if (b.piece(i) != null && Draw.inside(mx, my, slotX(i) - slotW / 2, slotY(i) - slotH / 2, slotW, slotH)) {
                held = i;
                heldW = Phone.W;
                heldX = mx;
                heldY = my;
                Phone.sound(SoundEvents.UI_BUTTON_CLICK.value(), 1.9f, 0.15f);
                return true;
            }
        }
        return false;
    }

    @Override
    public void drag(double mx, double my) {
        heldX = mx;
        heldY = my;
    }

    @Override
    public void release(double mx, double my) {
        if (held < 0) return;
        heldX = mx;
        heldY = my;
        int slot = held;
        held = -1;
        BlockBoard b = board();
        int[][] piece = b.piece(slot);
        if (piece == null || heldW != Phone.W) return;
        float size = cell();
        int col = (int) Math.round((mx - BlockBoard.cols(piece) * size / 2.0 - boardX()) / size);
        int row = (int) Math.round((my - LIFT - BlockBoard.rows(piece) * size / 2.0 - boardY()) / size);
        put(slot, row, col);
    }

    private void put(int slot, int row, int col) {
        BlockBoard b = board();
        BlockBoard.Move move = b.place(slot, row, col);
        if (move == null) return;
        if (move.lines() > 0) {
            burst.clear();
            burst.addAll(move.cleared());
            burstAt = floatAt = shakeAt = System.currentTimeMillis();
            shakePower = Math.min(1, 0.3f * move.lines() + (move.clean() ? 0.3f : 0));
            floatText = "+" + move.points();
            floatSub = move.clean() ? tr("uphone.blocks.clean") : b.combo > 1 ? tr("uphone.blocks.combo", b.combo) : "";
            floatY = boardY() + Math.max(1, row) * cell();
            // The chime climbs with the combo.
            Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), Math.min(2f, 0.9f + b.combo * 0.12f), 0.7f);
            if (move.lines() > 1) Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 0.8f, 0.5f);
        } else {
            Phone.sound(SoundEvents.UI_BUTTON_CLICK.value(), 0.9f, 0.3f);
        }
        if (b.empty()) b.deal(random);
        if (b.over()) Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.8f);
        save();
    }
}
