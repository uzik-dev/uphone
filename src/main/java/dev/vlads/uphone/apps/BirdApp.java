package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.Random;

/** Birdie: tap (or the up arrow) to flap and get through the gaps. Pixel art of our own. */
public class BirdApp extends GameApp {
    private static final float P = 2; // one pixel of the art, in display units
    private static final float GROUND = Phone.H - 68, X = 56, R = 8, GRAVITY = 520, FLAP = -170, SPEED = 68;
    private static final float PIPE = 32, CAP = 14, GAP = 92, SPACING = 112;
    private static final int PIPES = 7, INK = 0xFF533846; // pipes enough in a row for the open Duo

    // The bird: o outline, y body, l light, w white, k pupil, r beak, d shade.
    private static final String[] BIRD = {
            "...o.o..........",
            "....ooooooo.....",
            "..ooyyyyoowwo...",
            ".oyyyyyyowwwwo..",
            "oyyyyyyyowwwko..",
            "oyyyyyyyowwwko..",
            "oyyyyyyyyowwwwo.",
            "odyyyyyyyyoooooo",
            "oddyyyyyyorrrrro",
            ".oddddddorooooo.",
            "..odddddddorrro.",
            "...oooooooooo..."};
    // The wing, drawn over the body: up, level, down.
    private static final String[][] WINGS = {
            {".oooo..", "olllwo.", "olllllo", ".ooooo."},
            {".......", "oooooo.", "olllllo", ".ooooo."},
            {".......", "ooooo..", "olllllo", "ollloo.", ".ooo..."}};

    private final Random random = new Random();
    private final float[] pipeX = new float[PIPES], gapY = new float[PIPES];
    private final boolean[] passed = new boolean[PIPES];
    private final EndScreen party = new EndScreen();
    private float y, speed, scroll, clock;
    private int score;
    private boolean started, over, record;

    public BirdApp() {
        super("bird");
        restart();
    }

    private void restart() {
        y = Phone.H / 2f - 30;
        speed = 0;
        scroll = 0; // a new flight begins in the day
        score = 0;
        started = over = record = false;
        for (int i = 0; i < PIPES; i++) place(i, Phone.COL + 40 + i * SPACING);
    }

    private void place(int i, float x) {
        pipeX[i] = x;
        gapY[i] = 80 + random.nextFloat() * (GROUND - GAP - 120);
        passed[i] = false;
    }

    private void flap() {
        if (over) return;
        started = true;
        speed = FLAP;
        phone.click();
    }

    @Override
    void turn(int dx, int dy) {
        if (dy < 0) flap();
    }

    @Override
    public boolean click(double mx, double my) {
        // The flap comes with the press, not with letting go.
        if (!over) flap();
        else if (onAgain(mx, my)) {
            restart();
            phone.click();
        }
        return true;
    }

    private void move(float dt) {
        speed += GRAVITY * dt;
        y += speed * dt;
        if (y < R) {
            y = R;
            speed = 0;
        }
        for (int i = 0; i < PIPES; i++) {
            pipeX[i] -= SPEED * dt;
            if (pipeX[i] < -PIPE - 2) place(i, pipeX[i] + PIPES * SPACING);
            if (!passed[i] && pipeX[i] + PIPE < X - R) {
                passed[i] = true;
                score++;
                Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.6f, 0.4f);
            }
            if (X + R - 2 > pipeX[i] && X - R + 2 < pipeX[i] + PIPE && (y - R + 2 < gapY[i] || y + R - 2 > gapY[i] + GAP)) end();
        }
        if (y + R > GROUND) {
            y = GROUND - R;
            end();
        }
    }

    private void end() {
        if (over) return;
        over = true;
        record = record(score, false);
        Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.8f);
    }

    @Override
    public int background() {
        return 0xFF70C5CE;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        float dt = step();
        if (started && !over) move(dt);
        if (!over && playing()) {
            clock += dt;
            scroll += SPEED * dt;
        }

        skyline(g);
        for (int i = 0; i < PIPES; i++) {
            float x = Math.round(pipeX[i] / P) * P, top = Math.round(gapY[i] / P) * P;
            pipe(g, x, 0, top - CAP);
            cap(g, x, top - CAP);
            cap(g, x, top + GAP);
            pipe(g, x, top + GAP + CAP, GROUND);
        }
        ground(g);
        // Dusk and night darken the whole scene but the bird.
        float dark = night();
        if (dark > 0.02f) Draw.rect(g, 0, 0, Phone.W, Phone.H, Draw.withAlpha(0x0A0E2E, dark * 0.4f));

        float bob = !started ? (float) Math.round(Math.sin(System.currentTimeMillis() / 220.0) * 2) * P : 0;
        int wing = over ? 1 : (int) ((clock * 10 + (started ? 0 : System.currentTimeMillis() / 120 % 3)) % 3);
        bird(g, X - BIRD[0].length() * P / 2, y + bob - BIRD.length * P / 2, wing);

        if (!over) outlined(g, String.valueOf(score), Phone.W / 2f, 46, 4, 0xFFFFFFFF);
        if (!started) {
            outlined(g, tr("uphone.game.ready"), Phone.W / 2f, 110, 2, 0xFFFFD23F);
            outlined(g, tr("uphone.game.tap"), Phone.W / 2f, Phone.H / 2f + 20, 1, 0xFFFFFFFF);
        }
        if (over) {
            if (record) EndScreen.confetti(g, party.age(), 56);
            board(g, mx, my);
        }
    }

    /** The time of day, 0 noon to 1 midnight, moving as the bird flies: a day and a night in about 2600 units of the way. */
    private float night() {
        float p = (0.2f + scroll / 2600f) % 1;
        float daylight = (float) Math.sin(p * Math.PI * 2);
        return Math.max(0, Math.min(1, 0.5f - daylight * 0.9f));
    }

    private static final int SKY_DAY = 0xFF70C5CE, SKY_NIGHT = 0xFF14183A, SKY_DUSK = 0xFFE8825A;

    /** The sky colour at that time of day, with an orange between day and night. */
    private static int sky(float night) {
        float dusk = 1 - Math.abs(2 * night - 1);
        return Draw.mix(Draw.mix(SKY_DAY, SKY_NIGHT, night), SKY_DUSK, dusk * 0.45f);
    }

    /** The sun by day and the moon by night, crossing the sky, and stars that come out when it is dark. */
    private void heavens(GuiGraphicsExtractor g, float night) {
        float p = (0.2f + scroll / 2600f) % 1;
        boolean day = p < 0.5f;
        float q = (p % 0.5f) / 0.5f;
        float x = Phone.W * (0.1f + 0.8f * q), y = GROUND - 60 - 120 * (float) Math.sin(q * Math.PI);
        if (night > 0.35f) {
            for (int i = 0; i < 16; i++) {
                float tw = 0.6f + 0.4f * (float) Math.sin(clock * 3 + i * 1.7);
                Draw.rect(g, EndScreen.unit(i, 7) * Phone.W, 10 + EndScreen.unit(i, 8) * (GROUND - 90), 1.5f, 1.5f,
                        Draw.withAlpha(0xFFFFFF, Math.min(1, (night - 0.35f) * 2) * tw));
            }
        }
        if (day) {
            Draw.circle(g, x, y, 13, Draw.withAlpha(0xFFE066, 0.3f));
            Draw.circle(g, x, y, 9, 0xFFFFE066);
        } else {
            Draw.circle(g, x, y, 9, 0xFFEFF3FF);
            Draw.circle(g, x + 3, y - 2, 8, sky(night)); // a bite out of it: the crescent
        }
    }

    /** Hills far away, which hardly move. */
    private void hills(GuiGraphicsExtractor g, float base) {
        float shift = scroll * 0.05f % 120;
        int color = Draw.mix(0xFF8FD3B0, SKY_NIGHT, 0.0f);
        for (int i = -1; i < Phone.W / 120 + 2; i++) {
            float x = i * 120 - shift;
            Draw.circle(g, x + 40, base + 8, 44, color);
            Draw.circle(g, x + 96, base + 14, 34, Draw.mix(color, 0xFF000000, 0.06f));
        }
    }

    /** Clouds, a far town and bushes, repeating, moving slower than the pipes. */
    private void skyline(GuiGraphicsExtractor g) {
        float base = GROUND - 22, cloud = scroll * 0.1f % 52, town = scroll * 0.2f % 60, bush = scroll * 0.35f % 22;
        // Layers, far to near: the sky and what crosses it, hills, clouds, the town, the bushes.
        float night = night();
        Draw.rect(g, 0, 0, Phone.W, GROUND, sky(night));
        heavens(g, night);
        hills(g, base - 30);
        for (int i = 0; i < Phone.W / 52 + 3; i++) {
            float x = i * 52 - cloud;
            Draw.circle(g, x + 10, base - 26, 13, 0xFFEAF9E0);
            Draw.circle(g, x + 28, base - 32, 17, 0xFFEAF9E0);
            Draw.circle(g, x + 44, base - 24, 12, 0xFFEAF9E0);
        }
        Draw.rect(g, 0, base - 22, Phone.W, 22, 0xFFEAF9E0);
        for (int i = 0; i < Phone.W / 60 + 2; i++) {
            float x = i * 60 - town;
            building(g, x, base - 30, 14, 30);
            building(g, x + 18, base - 20, 12, 20);
            building(g, x + 34, base - 36, 10, 36);
            building(g, x + 47, base - 24, 11, 24);
        }
        for (int i = 0; i < Phone.W / 22 + 2; i++) {
            float x = i * 22 - bush;
            Draw.circle(g, x + 11, base + 2, 13, 0xFF6AC77A);
            Draw.circle(g, x + 11, base + 2, 11, 0xFF80D98C);
        }
        Draw.rect(g, 0, base + 4, Phone.W, GROUND - base - 4, 0xFF80D98C);
    }

    private static void building(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        clipped(g, x, y, w, h, 0xFFA9DDCF);
        clipped(g, x + 1, y + 1, w - 2, h - 1, 0xFFCDEFE0);
        for (float wy = y + 4; wy < y + h - 3; wy += 6) {
            for (float wx = x + 3; wx < x + w - 3; wx += 4) clipped(g, wx, wy, 2, 3, 0xFF9FD6CC);
        }
    }

    private static void clipped(GuiGraphicsExtractor g, float x, float y, float w, float h, int color) {
        float from = Math.max(0, x), to = Math.min(Phone.W, x + w);
        if (to > from) Draw.rect(g, from, y, to - from, h, color);
    }

    /** A green tube: dark edges, a broad light stripe on the left, a shaded right side. */
    private static void pipe(GuiGraphicsExtractor g, float x, float from, float to) {
        float h = to - from;
        if (h <= 0) return;
        clipped(g, x, from, PIPE, h, INK);
        clipped(g, x + 2, from, PIPE - 4, h, 0xFF73BF2E);
        clipped(g, x + 4, from, 6, h, 0xFF9CE659);
        clipped(g, x + 12, from, 2, h, 0xFF9CE659);
        clipped(g, x + PIPE - 10, from, 4, h, 0xFF5AA027);
        clipped(g, x + PIPE - 4, from, 2, h, 0xFF558022);
    }

    private static void cap(GuiGraphicsExtractor g, float x, float y) {
        clipped(g, x - 2, y, PIPE + 4, CAP, INK);
        clipped(g, x, y + 2, PIPE, CAP - 4, 0xFF73BF2E);
        clipped(g, x + 2, y + 2, 8, CAP - 4, 0xFF9CE659);
        clipped(g, x + 12, y + 2, 2, CAP - 4, 0xFF9CE659);
        clipped(g, x + PIPE - 8, y + 2, 6, CAP - 4, 0xFF5AA027);
        clipped(g, x, y + 2, PIPE, 2, 0xFFC4F58A);
    }

    private void ground(GuiGraphicsExtractor g) {
        Draw.rect(g, 0, GROUND, Phone.W, 2, INK);
        Draw.rect(g, 0, GROUND + 2, Phone.W, 12, 0xFF9CE659);
        float shift = scroll % 16;
        for (float x = -16 - shift; x < Phone.W; x += 16) {
            for (int k = 0; k < 5; k++) clipped(g, x + 8 - k * 2, GROUND + 4 + k * 2, 8, 2, 0xFF73BF2E);
        }
        Draw.rect(g, 0, GROUND + 14, Phone.W, 3, 0xFF558022);
        Draw.rect(g, 0, GROUND + 17, Phone.W, 3, 0xFFD7A84C);
        Draw.rect(g, 0, GROUND + 20, Phone.W, Phone.H - GROUND - 20, 0xFFDED895);
    }

    private static int ink(char c) {
        return switch (c) {
            case 'o' -> INK;
            case 'y' -> 0xFFFF8A5B;
            case 'd' -> 0xFFE0603C;
            case 'l' -> 0xFFFFF1C9;
            case 'w' -> 0xFFFFFFFF;
            case 'k' -> 0xFF1E1E28;
            case 'r' -> 0xFFFFC93C;
            default -> 0;
        };
    }

    private static void sprite(GuiGraphicsExtractor g, String[] rows, float x, float y) {
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < rows[row].length(); col++) {
                int color = ink(rows[row].charAt(col));
                if (color != 0) Draw.rect(g, x + col * P, y + row * P, P, P, color);
            }
        }
    }

    private static void bird(GuiGraphicsExtractor g, float x, float y, int wing) {
        sprite(g, BIRD, x, y);
        sprite(g, WINGS[wing], x - P, y + 5 * P);
    }

    private static void outlined(GuiGraphicsExtractor g, String s, float cx, float y, float scale, int color) {
        float o = Math.max(1, scale * 0.6f);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx != 0 || dy != 0) Draw.centered(g, s, cx + dx * o, y + dy * o, scale, INK);
            }
        }
        Draw.centered(g, s, cx, y, scale, color);
    }

    /** The result: a card with a medal for 10, 20, 30 and 40, and the button under it. */
    private void board(GuiGraphicsExtractor g, double mx, double my) {
        outlined(g, tr("uphone.game.over"), Phone.W / 2f, 112, 2, 0xFFFFA23A);
        float width = Math.min(Phone.W, 300), left = (Phone.W - width) / 2, right = left + width;
        Draw.roundRect(g, left + 16, 146, width - 32, 82, 8, INK);
        Draw.roundRect(g, left + 18, 148, width - 36, 78, 7, 0xFFDED895);
        Draw.text(g, tr("uphone.game.medal"), left + 30, 158, 0xFFE06A3A);
        int medal = score >= 40 ? 0xFFE6F2FF : score >= 30 ? 0xFFFFD23F : score >= 20 ? 0xFFC8CCD4 : score >= 10 ? 0xFFD08A4E : 0;
        Draw.circle(g, left + 48, 192, 17, medal == 0 ? 0xFFCBBF7C : INK);
        Draw.circle(g, left + 48, 192, 15, medal == 0 ? 0xFFD3C888 : medal);
        if (medal != 0) Draw.circle(g, left + 48, 192, 9, Draw.mix(medal, 0xFF000000, 0.15f));
        Draw.right(g, tr("uphone.game.score_label"), right - 30, 156, 0xFFE06A3A);
        outlined(g, String.valueOf(score), right - 44, 168, 2, 0xFFFFFFFF);
        Draw.right(g, tr(record ? "uphone.game.record" : "uphone.game.best_label"), right - 30, 192, record ? 0xFFE0303A : 0xFFE06A3A);
        outlined(g, String.valueOf(best()), right - 44, 204, 2, 0xFFFFFFFF);
        Draw.roundRect(g, againX(), 250, againW(), 32, 8, INK);
        Draw.roundRect(g, againX() + 2, 252, againW() - 4, 28, 7, onAgain(mx, my) ? 0xFFFFB04A : 0xFFE8821E);
        outlined(g, tr("uphone.game.again"), Phone.W / 2f, 262, 1, 0xFFFFFFFF);
    }
}
