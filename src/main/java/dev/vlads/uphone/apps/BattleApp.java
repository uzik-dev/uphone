package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Sea battle against the phone: shoot at its sea above; yours is the small one below. */
public class BattleApp extends GameApp {
    private static final int N = 10;
    private static final int[] FLEET = {4, 3, 3, 2, 2, 2, 1, 1, 1, 1};
    private static final float CELL = 17, BX = (Phone.W - N * CELL) / 2f, BY = 74;
    private static final float SMALL = 9, SX = 12, SY = BY + N * CELL + 22;
    private static final float BUTTON_X = SX + N * SMALL + 12, BUTTON_W = Phone.W - BUTTON_X - 8;

    /** One side's sea: where the ships are and where the other has shot. */
    private static final class Sea {
        final int[] ship = new int[N * N]; // 0 water, else the ship's number + 1
        final boolean[] shot = new boolean[N * N];
        final int[] left = new int[FLEET.length]; // decks still afloat

        boolean sunk() {
            for (int n : left) if (n > 0) return false;
            return true;
        }
    }

    private final Random random = new Random();
    private Sea mine, theirs;
    private boolean started, myTurn, over, won, record;
    private int wait;

    public BattleApp() {
        super("seabattle");
        restart();
    }

    private void restart() {
        mine = fleet();
        theirs = fleet();
        started = over = won = record = false;
        myTurn = true;
        wait = 0;
    }

    /** The ships at random, none touching another, not even by a corner. */
    private Sea fleet() {
        while (true) {
            Sea sea = new Sea();
            if (place(sea)) return sea;
        }
    }

    private boolean place(Sea sea) {
        for (int s = 0; s < FLEET.length; s++) {
            int length = FLEET[s];
            boolean placed = false;
            for (int attempt = 0; attempt < 200 && !placed; attempt++) {
                boolean down = random.nextBoolean();
                int x = random.nextInt(down ? N : N - length + 1), y = random.nextInt(down ? N - length + 1 : N);
                boolean free = true;
                for (int k = 0; k < length; k++) free &= clear(sea, x + (down ? 0 : k), y + (down ? k : 0));
                if (!free) continue;
                for (int k = 0; k < length; k++) sea.ship[(y + (down ? k : 0)) * N + x + (down ? 0 : k)] = s + 1;
                sea.left[s] = length;
                placed = true;
            }
            if (!placed) return false;
        }
        return true;
    }

    private static boolean clear(Sea sea, int x, int y) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int cx = x + dx, cy = y + dy;
                if (cx >= 0 && cx < N && cy >= 0 && cy < N && sea.ship[cy * N + cx] != 0) return false;
            }
        }
        return true;
    }

    /** Shoots a cell not shot before; true when a deck was there. A sunk ship has the water round it marked. */
    private boolean fire(Sea sea, int i) {
        sea.shot[i] = true;
        int s = sea.ship[i] - 1;
        if (s < 0) {
            Phone.sound(SoundEvents.GENERIC_SPLASH, 1.4f, 0.25f);
            return false;
        }
        if (--sea.left[s] > 0) {
            Phone.sound(SoundEvents.GENERIC_EXPLODE.value(), 1.8f, 0.2f);
            return true;
        }
        Phone.sound(SoundEvents.GENERIC_EXPLODE.value(), 1.1f, 0.35f);
        for (int c = 0; c < N * N; c++) {
            if (sea.ship[c] != s + 1) continue;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int x = c % N + dx, y = c / N + dy;
                    if (x >= 0 && x < N && y >= 0 && y < N) sea.shot[y * N + x] = true;
                }
            }
        }
        return true;
    }

    /** The phone's shot: finishes off a ship it has hit, along its line once the line is known. */
    private int aim() {
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < N * N; i++) {
            if (mine.shot[i] && mine.ship[i] != 0 && mine.left[mine.ship[i] - 1] > 0) hits.add(i);
        }
        List<Integer> picks = new ArrayList<>();
        if (!hits.isEmpty()) {
            boolean across = hits.size() > 1 && hits.get(0) / N == hits.get(1) / N;
            boolean down = hits.size() > 1 && !across;
            for (int h : hits) {
                if (!down) {
                    if (h % N > 0) add(picks, h - 1);
                    if (h % N < N - 1) add(picks, h + 1);
                }
                if (!across) {
                    if (h >= N) add(picks, h - N);
                    if (h < N * N - N) add(picks, h + N);
                }
            }
        }
        if (picks.isEmpty()) for (int i = 0; i < N * N; i++) add(picks, i);
        return picks.get(random.nextInt(picks.size()));
    }

    private void add(List<Integer> picks, int i) {
        if (!mine.shot[i]) picks.add(i);
    }

    private void end(boolean victory) {
        over = true;
        won = victory;
        if (victory) record = record(best() + 1, false); // the record counts the wins
        Phone.sound(victory ? SoundEvents.PLAYER_LEVELUP : SoundEvents.NOTE_BLOCK_BASS.value(), victory ? 1.2f : 0.7f, 0.6f);
    }

    @Override
    public void backgroundTick() {
        if (!playing() || over || myTurn) return;
        if (++wait < 14) return; // it takes aim
        wait = 0;
        boolean hit = fire(mine, aim());
        if (mine.sunk()) end(false);
        else if (!hit) myTurn = true;
    }

    @Override
    public boolean click(double mx, double my) {
        if (over) {
            if (onAgain(mx, my)) {
                restart();
                phone.click();
            }
            return true;
        }
        if (!started && Draw.inside(mx, my, BUTTON_X, SY + 20, BUTTON_W, 24)) {
            mine = fleet();
            phone.click();
            return true;
        }
        int x = (int) Math.floor((mx - BX) / CELL), y = (int) Math.floor((my - BY) / CELL);
        if (!myTurn || x < 0 || x >= N || y < 0 || y >= N || theirs.shot[y * N + x]) return true;
        started = true;
        boolean hit = fire(theirs, y * N + x);
        if (theirs.sunk()) end(true);
        else if (!hit) {
            myTurn = false;
            wait = 0;
        }
        return true;
    }

    @Override
    public int background() {
        return 0xFF0E2238;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Draw.centered(g, title(), Phone.W / 2f, 40, 2, 0xFFFFFFFF);
        Draw.centered(g, tr(!started ? "uphone.game.fire" : myTurn ? "uphone.game.your_turn" : "uphone.game.their_turn"),
                Phone.W / 2f, 60, myTurn ? 0xFF7DE08A : 0xFFFFB04A);
        grid(g, theirs, BX, BY, CELL, false);
        int x = (int) Math.floor((mx - BX) / CELL), y = (int) Math.floor((my - BY) / CELL);
        if (myTurn && !over && x >= 0 && x < N && y >= 0 && y < N) Draw.rect(g, BX + x * CELL, BY + y * CELL, CELL, CELL, 0x33FFFFFF);
        grid(g, mine, SX, SY, SMALL, true);
        Draw.text(g, tr("uphone.game.ships_left", afloat(theirs)), BUTTON_X, SY + 2, 0xFFFFFFFF);
        if (!started) {
            Draw.roundRect(g, BUTTON_X, SY + 20, BUTTON_W, 24, 12, Draw.inside(mx, my, BUTTON_X, SY + 20, BUTTON_W, 24) ? 0xFF3C6FA8 : 0xFF2A527F);
            Draw.centered(g, tr("uphone.game.shuffle"), BUTTON_X + BUTTON_W / 2, SY + 28, 0xFFFFFFFF);
        }
        if (best() > 0) Draw.text(g, tr("uphone.game.wins", best()), BUTTON_X, SY + 54, 0xFFFFD23F);
        if (over) over(g, mx, my, tr(won ? "uphone.game.won" : "uphone.game.lost"), String.valueOf(best()), record);
    }

    private static int afloat(Sea sea) {
        int n = 0;
        for (int decks : sea.left) if (decks > 0) n++;
        return n;
    }

    private static void grid(GuiGraphicsExtractor g, Sea sea, float bx, float by, float cell, boolean own) {
        Draw.rect(g, bx - 1, by - 1, N * cell + 2, N * cell + 2, 0xFF4B7BB0);
        for (int i = 0; i < N * N; i++) {
            float x = bx + i % N * cell, y = by + i / N * cell, cx = x + cell / 2, cy = y + cell / 2;
            boolean ship = sea.ship[i] != 0, hit = sea.shot[i] && ship, sunk = hit && sea.left[sea.ship[i] - 1] == 0;
            Draw.rect(g, x + 0.5f, y + 0.5f, cell - 1, cell - 1, sunk ? 0xFF7A1F24 : own && ship ? 0xFF9AA7B8 : 0xFF17395E);
            if (hit) {
                float r = cell * 0.3f;
                for (float k = -r; k <= r; k += 0.8f) {
                    Draw.rect(g, cx + k - 0.6f, cy + k - 0.6f, 1.3f, 1.3f, 0xFFFF6B5E);
                    Draw.rect(g, cx + k - 0.6f, cy - k - 0.6f, 1.3f, 1.3f, 0xFFFF6B5E);
                }
            } else if (sea.shot[i]) {
                Draw.circle(g, cx, cy, cell * 0.12f, 0xFFB7D6F5);
            }
        }
    }
}
