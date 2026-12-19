package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Cashier;
import dev.vlads.uphone.net.Casino;
import dev.vlads.uphone.net.Numbers;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Anim;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The casino: slots, blackjack, roulette and video poker, playing on the balance of the server the player is on (the same one numbers are
 * spun with). The phone only draws: every draw of the cards, the reels and the wheel is made by the relay. Winnings are taken out by a request that the seller or the cashier pays by hand.
 */
public final class CasinoApp extends App {
    private enum Page {LOBBY, SLOTS, BJ, ROULETTE, POKER, CASH}

    private static final int BG = 0xFF1A0B12, PANEL = 0xFF2B1220, GOLD = 0xFFE9C46A, GOLD_DARK = 0xFF9A7A22, FELT = 0xFF14603A;
    private static final int GREEN = 0xFF34C759, RED = 0xFFFF453A, MUTED = 0xFFB9A3AE, INK = 0xFF2A1A06;
    private static final float TOP = Phone.STATUS + 24;

    private Page page = Page.LOBBY;
    private final TextField bet = new TextField(6), deposit = new TextField(6), withdraw = new TextField(6);
    /** When each dealt card was first seen, so that it flies in from the deck; and the hand they belong to. */
    private final Map<String, Long> seen = new HashMap<>();
    private final Map<String, Integer> shownValue = new HashMap<>();
    private final Map<String, Long> flipped = new HashMap<>();
    private String handSig = "";
    private long overSince;
    private String note = "";
    /** The bets on the roulette board (they stay for the next spin), and the cards held in the poker hand. */
    private final List<Casino.Bet> board = new ArrayList<>();
    private final boolean[] held = new boolean[5];
    private String pokerSig = "";
    private long pokerSince;

    CasinoApp() {
        super("casino");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        page = Page.LOBBY;
        note = "";
        board.clear();
        tab = Tab.SWAP;
        Casino.clearFail();
        Casino.refresh();
    }

    @Override
    public void unfocus() {
        swap.focus(false);
        bet.focus(false);
        deposit.focus(false);
        withdraw.focus(false);
    }

    @Override
    public boolean typing() {
        return bet.focused() || deposit.focused() || withdraw.focused() || swap.focused();
    }

    @Override
    public boolean back() {
        if (page == Page.LOBBY) return false;
        if ((page == Page.BJ || page == Page.POKER) && Casino.inPlay()) return true; // a hand in play is not left by a swipe
        page = Page.LOBBY;
        note = "";
        unfocus();
        return true;
    }

    private static boolean online() {
        return Relay.status() == Relay.Status.ONLINE;
    }

    private static String cur(String place) {
        return place.equals(Casino.UZHI) ? tr("uphone.casino.cur") : tr("uphone.spin.cur." + place);
    }

    private static long digits(String text) {
        String t = text.strip();
        return t.matches("[0-9]{1,6}") ? Long.parseLong(t) : -1;
    }

    // ---- common ----

    /** Why the casino cannot be played now, or empty when it can. */
    private static String closed(String place) {
        if (!online()) return "uphone.settings.offline";
        if (!Numbers.spinAvailable() || !Casino.known()) return "uphone.casino.old";
        return "";
    }

    private void header(GuiGraphicsExtractor g, String place) {
        Draw.text(g, page == Page.LOBBY ? title() : "< " + tr("uphone.casino." + (page == Page.BJ ? "bj" : page.name().toLowerCase())), 12, Phone.STATUS + 8, GOLD);
        if (!place.isEmpty()) {
            Draw.right(g, Draw.fit(Casino.shown() + " " + cur(place), Phone.W / 2f - 8), Phone.W - 10, Phone.STATUS + 8, 0xFFFFFFFF);
        }
    }

    private static void goldButton(GuiGraphicsExtractor g, float x, float y, float w, float h, String label, boolean on, boolean hover) {
        int base = on ? Draw.mix(GOLD, 0xFFFFFFFF, hover ? 0.22f : 0) : 0xFF5A4650;
        Draw.roundRect(g, x, y + 1.5f, w, h, h / 2, Draw.mix(base, 0xFF000000, 0.45f));
        Draw.roundRect(g, x, y, w, h, h / 2, base);
        Draw.centered(g, Draw.fit(label, w - 10), x + w / 2, y + h / 2 - 4, on ? INK : 0xFFD9CBD2);
    }

    private static void darkButton(GuiGraphicsExtractor g, float x, float y, float w, float h, String label, boolean hover) {
        Draw.roundRect(g, x, y, w, h, h / 2, Draw.mix(PANEL, 0xFFFFFFFF, hover ? 0.12f : 0));
        Draw.roundRect(g, x + 1, y + 1, w - 2, h - 2, h / 2 - 1, Draw.mix(PANEL, 0xFFFFFFFF, hover ? 0.12f : 0.04f));
        Draw.centered(g, Draw.fit(label, w - 8), x + w / 2, y + h / 2 - 4, GOLD);
    }

    private void message(GuiGraphicsExtractor g, String key, float y) {
        Pocket.wrap(g, tr(key), Phone.W / 2f, y, Phone.W - 32, 0xFFFF9500, true);
    }

    // ---- render ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Draw.rect(g, 0, 0, Phone.W, Phone.H, BG);
        String place = Casino.UZHI;
        if (online()) Casino.refreshIfUnknown();
        String why = closed(place);
        header(g, why.isEmpty() ? place : "");
        if (!why.isEmpty()) {
            message(g, why, 170);
            return;
        }
        if (Casino.top(place) < 1 && page != Page.CASH) page = Page.LOBBY; // shut while it was played
        switch (page) {
            case LOBBY -> lobby(g, place, mx, my);
            case SLOTS -> slots(g, place, mx, my);
            case BJ -> blackjack(g, place, mx, my);
            case ROULETTE -> roulette(g, place, mx, my);
            case POKER -> poker(g, place, mx, my);
            case CASH -> cash(g, place, mx, my);
        }
    }

    // ---- lobby ----

    private static final float TILE = 46, TILE_GAP = 6;

    private float tileY(int i) {
        return TOP + 30 + i * (TILE + TILE_GAP);
    }

    private void lobby(GuiGraphicsExtractor g, String place, double mx, double my) {
        int w = Phone.W;
        boolean shut = Casino.top(place) < 1;
        Draw.centered(g, Draw.fit(shut ? tr("uphone.casino.closed") : tr("uphone.casino.top", Casino.top(place)), w - 16), w / 2f, TOP + 6, shut ? 0xFFFF9500 : MUTED);
        String[] keys = {"slots", "bj", "roulette", "poker"};
        for (int i = 0; i < keys.length; i++) {
            float y = tileY(i);
            boolean live = !shut, hover = live && Draw.inside(mx, my, 10, y, w - 20, TILE);
            Draw.roundRect(g, 10, y, w - 20, TILE, 12, Draw.mix(PANEL, 0xFFFFFFFF, hover ? 0.1f : 0));
            Draw.roundRect(g, 10, y, 4, TILE, 2, live ? GOLD : 0xFF5A4650);
            tileIcon(g, i, 36, y + TILE / 2, live);
            Draw.text(g, Draw.fit(tr("uphone.casino." + keys[i]), w - 80), 58, y + 11, live ? 0xFFFFFFFF : 0xFF8F7C86);
            Draw.text(g, Draw.fit(tr(live ? "uphone.casino.about." + keys[i] : "uphone.casino.shut"), w - 80), 58, y + 25, live ? MUTED : 0xFF6E5C66);
        }
        float y = tileY(4) + 2;
        darkButton(g, 10, y, w - 20, 28, tr("uphone.casino.cash"), Draw.inside(mx, my, 10, y, w - 20, 28));
        long out = Casino.out(Casino.AR);
        if (out > 0) Draw.centered(g, Draw.fit(tr("uphone.casino.out", out, cur(Casino.AR)), w - 16), w / 2f, y + 34, 0xFFFF9500);
        Pocket.wrap(g, tr("uphone.casino.safe"), w / 2f, Phone.H - 46, w - 28, 0xFF7C6A74, true);
    }

    private static void tileIcon(GuiGraphicsExtractor g, int i, float cx, float cy, boolean live) {
        int a = live ? GOLD : 0xFF6E5C66;
        switch (i) {
            case 0 -> {
                Draw.roundRect(g, cx - 13, cy - 11, 26, 22, 4, live ? 0xFFF8F6F0 : 0xFF4A3A44);
                Draw.centered(g, "7", cx, cy - 7, 2, live ? 0xFFD0252F : 0xFF6E5C66);
            }
            case 1 -> {
                Draw.roundRect(g, cx - 14, cy - 11, 18, 24, 3, live ? 0xFFD9D6CE : 0xFF4A3A44);
                Draw.roundRect(g, cx - 4, cy - 14, 18, 24, 3, live ? 0xFFF8F6F0 : 0xFF5A4650);
                CardArt.shape(g, CardArt.HEART, cx + 5, cy - 2, 9, live ? 0xFFD0252F : 0xFF6E5C66);
            }
            case 2 -> {
                Draw.circle(g, cx, cy, 13, a);
                Draw.circle(g, cx, cy, 10, live ? 0xFF1B6B3A : 0xFF3A2C34);
                Draw.circle(g, cx, cy, 3, a);
            }
            default -> {
                Draw.roundRect(g, cx - 13, cy - 11, 26, 22, 4, live ? 0xFFF8F6F0 : 0xFF4A3A44);
                CardArt.shape(g, CardArt.SPADE, cx, cy, 14, live ? 0xFF1B1B22 : 0xFF6E5C66);
            }
        }
    }

    // ---- the bet ----

    private long betValue(String place) {
        return digits(bet.value());
    }

    private boolean betOk(String place) {
        long b = betValue(place);
        return b >= Casino.min() && b <= Casino.top(place) && b <= Casino.uzhi();
    }

    /** The field and the quick changes under it, from {@code y}; the same on both games. */
    private void betBlock(GuiGraphicsExtractor g, String place, float y, double mx, double my) {
        betBlock(g, place, y, mx, my, "uphone.casino.bet");
    }

    private void betBlock(GuiGraphicsExtractor g, String place, float y, double mx, double my, String label) {
        int w = Phone.W;
        Draw.text(g, tr(label), 14, y, MUTED);
        float fy = y + 11, fw = 64;
        Draw.roundRect(g, 10, fy, fw, 22, 11, PANEL);
        bet.placeholder = String.valueOf(Casino.min());
        bet.render(g, 20, fy + 7, fw - 20, 0xFFFFFFFF, 0xFF7C6A74);
        String[] chips = {"½", "×2", "MAX"};
        float cw = (w - 20 - fw - 6 - 8) / 3f;
        for (int i = 0; i < 3; i++) {
            float x = 10 + fw + 6 + i * (cw + 4);
            darkButton(g, x, fy, cw, 22, chips[i], Draw.inside(mx, my, x, fy, cw, 22));
        }
    }

    private boolean betClick(String place, double mx, double my, float y) {
        int w = Phone.W;
        float fy = y + 11, fw = 64;
        bet.focus(Draw.inside(mx, my, 10, fy, fw, 22));
        if (bet.focused()) return true;
        float cw = (w - 20 - fw - 6 - 8) / 3f;
        for (int i = 0; i < 3; i++) {
            float x = 10 + fw + 6 + i * (cw + 4);
            if (!Draw.inside(mx, my, x, fy, cw, 22)) continue;
            long now = Math.max(betValue(place), 0), cap = Math.max(Casino.min(), Math.min(Casino.top(place), Casino.uzhi()));
            long next = i == 0 ? now / 2 : i == 1 ? now * 2 : cap;
            bet.set(String.valueOf(Math.max(Casino.min(), Math.min(next == 0 ? Casino.min() : next, cap))));
            return true;
        }
        return false;
    }

    private String failText() {
        return Casino.fail().isEmpty() ? "" : tr("uphone.casino.fail." + Casino.fail());
    }

    // ---- slots ----

    private static final String[] PAY_LABEL = {"×6", "×10", "×16", "×30", "×100", "×250"};

    /** One of six symbols, centred on (cx, cy) and about {@code s} wide. */
    private static void symbol(GuiGraphicsExtractor g, int which, float cx, float cy, float s) {
        switch (which) {
            case 0 -> { // cherries on two stems that meet at the top
                float tx = cx + s * 0.06f, ty = cy - s * 0.42f;
                line(g, tx, ty, cx - s * 0.26f, cy + s * 0.04f, Math.max(1, s * 0.06f), 0xFF3C7A2A);
                line(g, tx, ty, cx + s * 0.22f, cy + s * 0.08f, Math.max(1, s * 0.06f), 0xFF3C7A2A);
                Draw.rect(g, tx, ty - Math.max(1, s * 0.03f), s * 0.2f, Math.max(1, s * 0.08f), 0xFF4FA03A);
                Draw.circle(g, cx - s * 0.26f, cy + s * 0.22f, s * 0.2f, 0xFFD0252F);
                Draw.circle(g, cx + s * 0.22f, cy + s * 0.26f, s * 0.2f, 0xFFB81E28);
                Draw.circle(g, cx - s * 0.32f, cy + s * 0.15f, s * 0.05f, 0xAAFFFFFF);
                Draw.circle(g, cx + s * 0.16f, cy + s * 0.19f, s * 0.05f, 0xAAFFFFFF);
            }
            case 1 -> { // lemon
                Draw.roundRect(g, cx - s * 0.42f, cy - s * 0.24f, s * 0.84f, s * 0.48f, s * 0.24f, 0xFFF2D13B);
                Draw.roundRect(g, cx - s * 0.46f, cy - s * 0.05f, s * 0.1f, s * 0.1f, s * 0.05f, 0xFFF2D13B);
                Draw.roundRect(g, cx + s * 0.36f, cy - s * 0.05f, s * 0.1f, s * 0.1f, s * 0.05f, 0xFFF2D13B);
                Draw.roundRect(g, cx - s * 0.26f, cy - s * 0.16f, s * 0.3f, s * 0.08f, s * 0.04f, 0x88FFFFFF);
                Draw.rect(g, cx - s * 0.04f, cy - s * 0.36f, s * 0.08f, s * 0.14f, 0xFF4FA03A);
            }
            case 2 -> { // plum
                Draw.circle(g, cx, cy + s * 0.04f, s * 0.36f, 0xFF7B3FA8);
                Draw.circle(g, cx - s * 0.12f, cy - s * 0.06f, s * 0.08f, 0x99FFFFFF);
                Draw.rect(g, cx - s * 0.03f, cy - s * 0.42f, Math.max(1, s * 0.06f), s * 0.14f, 0xFF3C7A2A);
                Draw.rect(g, cx, cy - s * 0.4f, s * 0.18f, Math.max(1, s * 0.07f), 0xFF4FA03A);
            }
            case 3 -> { // bell
                Draw.roundRect(g, cx - s * 0.3f, cy - s * 0.32f, s * 0.6f, s * 0.5f, s * 0.28f, 0xFFF2B632);
                Draw.rect(g, cx - s * 0.42f, cy + s * 0.12f, s * 0.84f, s * 0.12f, 0xFFF2B632);
                Draw.circle(g, cx, cy + s * 0.34f, s * 0.09f, 0xFFB87A12);
                Draw.rect(g, cx - s * 0.04f, cy - s * 0.42f, s * 0.08f, s * 0.12f, 0xFFB87A12);
                Draw.rect(g, cx - s * 0.18f, cy - s * 0.2f, Math.max(1, s * 0.07f), s * 0.24f, 0x88FFFFFF);
            }
            case 4 -> { // a four-pointed star
                float r = s * 0.46f;
                for (int dy = -(int) r; dy <= r; dy++) {
                    float a = 1 - Math.abs(dy) / r;
                    Draw.rect(g, cx - r * a * 0.32f, cy + dy, r * a * 0.64f, 1, 0xFF4FC3F7);
                    Draw.rect(g, cx - r * a, cy + dy * 0.28f, r * a * 2, Math.max(1, 0.5f), 0xFF4FC3F7);
                }
                Draw.circle(g, cx, cy, s * 0.1f, 0xFFE1F5FE);
            }
            default -> { // the seven: a bar and a stroke, with a shadow under them
                for (int pass = 0; pass < 2; pass++) {
                    float o = pass == 0 ? Math.max(1, s * 0.05f) : 0;
                    int c = pass == 0 ? 0xFF5A0A12 : 0xFFFF3B3B;
                    float left = cx - s * 0.3f + o, top = cy - s * 0.36f + o, t = s * 0.15f;
                    Draw.rect(g, left, top, s * 0.6f, t, c);
                    line(g, cx + s * 0.22f + o, top + t, cx - s * 0.08f + o, cy + s * 0.38f + o, t * 1.1f, c);
                }
            }
        }
    }

    /** A thick straight line, built of small squares. */
    private static void line(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, float thick, int color) {
        int steps = (int) Math.max(1, Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            Draw.rect(g, x0 + (x1 - x0) * t - thick / 2, y0 + (y1 - y0) * t - thick / 2, thick, thick, color);
        }
    }

    private void slots(GuiGraphicsExtractor g, String place, double mx, double my) {
        int w = Phone.W;
        float py = TOP + 4, ph = 124;
        Draw.roundRect(g, 8, py, w - 16, ph, 14, GOLD_DARK);
        Draw.roundRect(g, 10, py + 2, w - 20, ph - 4, 12, 0xFF3A1626);
        float rw = Math.min(52, (w - 20 - 28) / 3f), rh = 66, gap = 6, x0 = (w - 3 * rw - 2 * gap) / 2, ry = py + 14;
        Casino.Spin spin = Casino.spin();
        long now = System.currentTimeMillis();
        boolean reeling = Casino.reeling();
        for (int i = 0; i < 3; i++) {
            float x = x0 + i * (rw + gap);
            Draw.roundRect(g, x - 2, ry - 2, rw + 4, rh + 4, 8, GOLD_DARK);
            Draw.roundRect(g, x, ry, rw, rh, 7, 0xFFFDF8EC);
            Draw.clip(g, x, ry, x + rw, ry + rh);
            long stopAt = spin == null ? 0 : spin.at() + 800 + i * 350L;
            if (spin != null && now < stopAt) {
                float pos = (now - spin.at()) / 70f + i * 2.3f, frac = pos - (float) Math.floor(pos);
                int base = (int) Math.floor(pos);
                for (int k = -1; k <= 1; k++) {
                    symbol(g, Math.floorMod(base * 5 + k * 5 + i, 6), x + rw / 2, ry + rh / 2 + (k + frac) * 30, rw * 0.7f);
                }
                Draw.rect(g, x, ry, rw, rh, 0x18000000);
            } else {
                int s = spin == null ? (i == 1 ? 4 : i == 0 ? 0 : 5) : spin.reels()[i];
                symbol(g, s, x + rw / 2, ry + rh / 2, rw * 0.78f);
            }
            g.disableScissor();
        }
        // the winning line
        Draw.rect(g, x0 - 5, ry + rh / 2f - 0.5f, 3 * rw + 2 * gap + 10, 1, Draw.withAlpha(0xFFFF453A, 0.55f));
        float ty = py + ph - 24;
        if (spin != null && !reeling) {
            boolean win = spin.win() > 0;
            boolean flash = win && (now / 220) % 2 == 0;
            Draw.centered(g, Draw.fit(win ? tr("uphone.casino.won", spin.win()) : tr("uphone.casino.lost"), w - 24), w / 2f, ty, win ? (flash ? 0xFFFFFFFF : GOLD) : 0xFF9C8791);
        } else {
            Draw.centered(g, reeling ? "···" : tr("uphone.casino.try"), w / 2f, ty, MUTED);
        }
        // the table of prizes
        float y = py + ph + 8;
        Draw.text(g, tr("uphone.casino.pays"), 12, y, MUTED);
        y += 12;
        float cw = (w - 20) / 3f;
        for (int i = 0; i < 6; i++) {
            float x = 10 + (i % 3) * cw, yy = y + (i / 3) * 20;
            symbol(g, i, x + 10, yy + 8, 15);
            Draw.text(g, PAY_LABEL[i], x + 22, yy + 4, 0xFFFFFFFF);
        }
        Draw.text(g, Draw.fit(tr("uphone.casino.twocherry"), w - 24), 12, y + 42, MUTED);
        float by = y + 62;
        betBlock(g, place, by, mx, my);
        boolean can = betOk(place) && !Casino.waiting() && !reeling && !Casino.inPlay();
        float sy = by + 40;
        goldButton(g, 10, sy, w - 20, 30, tr("uphone.casino.spin"), can, can && Draw.inside(mx, my, 10, sy, w - 20, 30));
        String bad = failText();
        if (Casino.inPlay()) bad = tr("uphone.casino.fail.busy");
        if (!bad.isEmpty()) Draw.centered(g, Draw.fit(bad, w - 20), w / 2f, sy + 36, 0xFFFF9500);
        Draw.centered(g, Draw.fit(tr("uphone.casino.rtp"), w - 20), w / 2f, Phone.H - 36, 0xFF7C6A74);
    }

    private float slotsBetY() {
        float py = TOP + 4, ph = 124, y = py + ph + 8 + 12;
        return y + 62;
    }

    // ---- blackjack ----

    private static final float CW = 34, CH = 48;

    private static int total(List<Integer> cards) {
        int sum = 0, aces = 0;
        for (int c : cards) {
            if (c < 0) continue;
            int r = c % 13 + 1;
            sum += r == 1 ? 11 : Math.min(r, 10);
            if (r == 1) aces++;
        }
        while (sum > 21 && aces > 0) {
            sum -= 10;
            aces--;
        }
        return sum;
    }

    private static void face(GuiGraphicsExtractor g, int card, float x, float y, float w, float h) {
        int suit = card / 13, r = card % 13 + 1, ink = suit >= CardArt.DIAMOND ? 0xFFD0252F : 0xFF1B1B22;
        Draw.roundRect(g, x - 0.5f, y - 0.5f, w + 1, h + 1, 4, 0x66000000);
        Draw.roundRect(g, x + 0.5f, y + 0.5f, w - 1, h - 1, 3.5f, 0xFFF8F6F0);
        String label = r == 1 ? tr("uphone.durak.rank8") : r > 10 ? tr("uphone.durak.rank" + (r - 6)) : Integer.toString(r);
        Draw.text(g, label, x + 3, y + 3, 1, ink);
        CardArt.shape(g, suit, x + w - 7, y + 8, 8, ink);
        CardArt.shape(g, suit, x + w / 2, y + h * 0.64f, w * 0.55f, ink);
    }

    /** Where the first card of a row sits and how far apart they are, for {@code n} cards. */
    private static float rowX(int n, int i) {
        int w = Phone.W;
        float step = n <= 1 ? 0 : Math.min(24, (w - 24 - CW) / (n - 1f));
        return (w - (CW + step * (n - 1))) / 2 + i * step;
    }

    private void card(GuiGraphicsExtractor g, String key, int card, float x, float y, long now, long delay) {
        long first = seen.computeIfAbsent(key, k -> now + delay);
        Integer before = shownValue.put(key, card);
        if (before != null && before < 0 && card >= 0) flipped.put(key, now);
        float t = Math.min(1, Math.max(0, (now - first) / 280f));
        if (now < first) return; // not dealt yet
        float e = Anim.easeOutCubic(t), deckX = Phone.W - CW - 10, deckY = TOP + 2;
        float cx = Anim.lerp(deckX, x, e), cy = Anim.lerp(deckY, y, e);
        long fl = flipped.getOrDefault(key, 0L);
        float f = fl == 0 ? 1 : Math.min(1, (now - fl) / 320f);
        if (card < 0 || f < 0.5f) {
            float s = card < 0 ? 1 : 1 - f * 2;
            CardArt.playingBack(g, cx + CW * (1 - s) / 2, cy, CW * s, CH);
        } else {
            float s = fl == 0 ? 1 : (f - 0.5f) * 2;
            face(g, card, cx + CW * (1 - s) / 2, cy, CW * s, CH);
        }
    }

    private void blackjack(GuiGraphicsExtractor g, String place, double mx, double my) {
        int w = Phone.W;
        long now = System.currentTimeMillis();
        Casino.Hand hand = Casino.hand();
        Draw.roundRect(g, 4, TOP - 4, w - 8, 252, 30, Draw.mix(FELT, 0xFF000000, 0.2f));
        Draw.roundRect(g, 6, TOP - 2, w - 12, 248, 28, FELT);
        for (float x = 16; x < w - 16; x += 6) Draw.rect(g, x, TOP + 10, 1, 224, (int) (x / 6) % 2 == 0 ? 0x0CFFFFFF : 0x08000000);
        String sig = hand == null ? "" : hand.place() + hand.player().get(0) + "," + hand.player().get(1) + "," + hand.dealer().get(0);
        if (!sig.equals(handSig)) {
            if (hand != null) {
                seen.clear();
                shownValue.clear();
                flipped.clear();
            }
            handSig = sig;
            overSince = 0;
        }
        Draw.text(g, tr("uphone.casino.dealer"), 14, TOP + 6, 0xFFB7E4C7);
        Draw.text(g, tr("uphone.casino.you"), 14, TOP + 106, 0xFFB7E4C7);
        if (hand != null) {
            int shown = hand.dealer().size();
            for (int i = 0; i < shown; i++) card(g, "d" + i, hand.dealer().get(i), rowX(shown, i), TOP + 24, now, i == 0 ? 380L : i == 1 ? 1140L : 380L * (i - 1));
            for (int i = 0; i < hand.player().size(); i++) card(g, "p" + i, hand.player().get(i), rowX(hand.player().size(), i), TOP + 124, now, i == 1 ? 760L : 0L);
            Draw.right(g, String.valueOf(total(hand.dealer())) + (hand.over() ? "" : "+"), w - 12, TOP + 6, 0xFFFFFFFF);
            Draw.right(g, String.valueOf(total(hand.player())), w - 12, TOP + 106, 0xFFFFFFFF);
            Draw.centered(g, Draw.fit(tr(hand.doubled() ? "uphone.casino.stake2" : "uphone.casino.stake", hand.bet(), cur(place)), w - 20), w / 2f, TOP + 182, GOLD);
            if (hand.over() && overSince == 0) overSince = now;
            if (hand.over() && now - overSince > 900) {
                boolean win = hand.result().equals("win") || hand.result().equals("blackjack");
                String text = tr("uphone.casino.res." + hand.result(), hand.payout());
                Draw.roundRect(g, 14, TOP + 196, w - 28, 26, 13, win ? 0xFF1F8A43 : hand.result().equals("push") ? 0xFF5A4650 : 0xFF8A1F2B);
                Draw.centered(g, Draw.fit(text, w - 40), w / 2f, TOP + 205, 0xFFFFFFFF);
            }
        } else {
            Draw.centered(g, Draw.fit(tr("uphone.casino.bj.rules"), w - 24), w / 2f, TOP + 70, 0xFFB7E4C7);
            Draw.centered(g, Draw.fit(tr("uphone.casino.bj.rules2"), w - 24), w / 2f, TOP + 84, 0xFFB7E4C7);
        }
        float y = TOP + 264;
        boolean playing = hand != null && !hand.over();
        if (playing) {
            float bw = (w - 20 - 8) / 3f;
            String[] keys = {"hit", "stand", "double"};
            boolean[] can = {true, true, hand.player().size() == 2 && !hand.doubled() && Casino.uzhi() >= hand.bet()};
            for (int i = 0; i < 3; i++) {
                float x = 10 + i * (bw + 4);
                boolean on = can[i] && !Casino.waiting();
                if (i == 1) goldButton(g, x, y, bw, 28, tr("uphone.casino." + keys[i]), on, on && Draw.inside(mx, my, x, y, bw, 28));
                else darkButton(g, x, y, bw, 28, tr("uphone.casino." + keys[i]), on && Draw.inside(mx, my, x, y, bw, 28));
            }
        } else {
            betBlock(g, place, y - 4, mx, my);
            boolean can = betOk(place) && !Casino.waiting() && !Casino.reeling();
            float by = y + 34;
            goldButton(g, 10, by, w - 20, 28, tr(hand != null ? "uphone.casino.again" : "uphone.casino.deal"), can, can && Draw.inside(mx, my, 10, by, w - 20, 28));
        }
        String bad = failText();
        if (!bad.isEmpty()) Draw.centered(g, Draw.fit(bad, w - 20), w / 2f, Phone.H - 22, 0xFFFF9500);
    }

    // ---- roulette ----

    /** The pockets in the order they sit on a European wheel. */
    private static final int[] WHEEL = {0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26};
    private static final Set<Integer> REDS = Set.of(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36);
    private static final int RL_RED = 0xFFC4262E, RL_BLACK = 0xFF26262F, RL_GREEN = 0xFF1F8A43, RL_PLAIN = 0xFF3A1F2E;
    private static final float RL_BOARD = TOP + 162, RL_ROW = 15, RL_BET = TOP + 263, RL_BUTTONS = TOP + 303;
    private static final float WHEEL_R = 70, WHEEL_CY = TOP + 74;

    private record Cell(float x, float y, float w, float h, String kind, int value, String label, int color) {
    }

    private static int pocketColor(int n) {
        return n == 0 ? RL_GREEN : REDS.contains(n) ? RL_RED : RL_BLACK;
    }

    /** Every place on the board where a chip can go. */
    private static List<Cell> cells() {
        List<Cell> list = new ArrayList<>();
        int w = Phone.W;
        float zw = 14, cw = (w - 20 - zw) / 12f;
        list.add(new Cell(10, RL_BOARD, zw - 1, RL_ROW * 3 - 1, "n", 0, "0", RL_GREEN));
        for (int n = 1; n <= 36; n++) {
            list.add(new Cell(10 + zw + (n - 1) / 3 * cw, RL_BOARD + (2 - (n - 1) % 3) * RL_ROW, cw - 1, RL_ROW - 1, "n", n, Integer.toString(n), pocketColor(n)));
        }
        float dy = RL_BOARD + RL_ROW * 3 + 3, dw = (w - 20) / 3f;
        String[] dozens = {"1-12", "13-24", "25-36"};
        for (int i = 0; i < 3; i++) list.add(new Cell(10 + i * dw, dy, dw - 2, RL_ROW, "dozen", i, dozens[i], RL_PLAIN));
        float oy = dy + RL_ROW + 3, ow = (w - 20) / 6f;
        String[] kinds = {"low", "even", "red", "black", "odd", "high"};
        String[] labels = {"1-18", tr("uphone.casino.rl.even"), "", "", tr("uphone.casino.rl.odd"), "19-36"};
        int[] colors = {RL_PLAIN, RL_PLAIN, RL_RED, RL_BLACK, RL_PLAIN, RL_PLAIN};
        for (int i = 0; i < 6; i++) list.add(new Cell(10 + i * ow, oy, ow - 2, RL_ROW, kinds[i], 0, labels[i], colors[i]));
        return list;
    }

    private long boardTotal() {
        long sum = 0;
        for (Casino.Bet b : board) sum += b.amount();
        return sum;
    }

    private long chip() {
        return digits(bet.value());
    }

    /** Whether the bets on the board can be spun now. */
    private boolean spinnable(String place) {
        long total = boardTotal();
        return !board.isEmpty() && total <= Casino.top(place) && total <= Casino.uzhi() && !Casino.waiting() && !Casino.rolling() && !Casino.inPlay();
    }

    /** A rectangle turned by {@code angle} (clockwise from up) about (cx, cy), its inner edge {@code from} out, {@code to} out, {@code width} wide. */
    private static void spoke(GuiGraphicsExtractor g, float cx, float cy, double angle, float from, float to, float width, int color) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.rotate((float) angle);
        Draw.rect(g, -width / 2, -to, width, to - from, color);
        pose.popMatrix();
    }

    /** The wheel: a black rim, a wooden track for the ball, the ring of pockets with their numbers set along the radius, a wooden cone with golden spokes and a hub. */
    private void wheel(GuiGraphicsExtractor g, float cx, float cy, long now) {
        Casino.Roulette r = Casino.roulette();
        float rad = WHEEL_R, ringOut = 60, ringIn = 41, mid = 50.5f;
        Draw.circle(g, cx, cy + 1.5f, rad + 1, 0x66000000);
        Draw.circle(g, cx, cy, rad, 0xFF0F0F13);
        Draw.circle(g, cx, cy, rad - 1.2f, 0xFF2B2B33);
        Draw.circle(g, cx, cy, rad - 2.6f, 0xFF121216);
        Draw.circle(g, cx, cy, 66.5f, 0xFF3E200E);
        Draw.circle(g, cx, cy, 64.5f, 0xFF6B3A1E);
        Draw.circle(g, cx, cy, 63.5f, 0xFF7C4724);
        Draw.circle(g, cx, cy, ringOut + 1, 0xFFC9A24A);
        Draw.circle(g, cx, cy, ringOut, 0xFF1A1010);
        double t = r == null ? 0 : Math.min(now - r.at(), Casino.BALL_MS + 800);
        double rot = t * 0.0006, step = 2 * Math.PI / WHEEL.length;
        for (int k = 0; k < WHEEL.length; k++) {
            double a = rot + k * step;
            int color = pocketColor(WHEEL[k]);
            for (int sl = 0; sl < 4; sl++) { // a wedge, as four slices that widen outwards
                float from = ringIn + (ringOut - ringIn) * sl / 4f, to = ringIn + (ringOut - ringIn) * (sl + 1) / 4f;
                spoke(g, cx, cy, a, from, to + 0.4f, (float) (step * to) - 0.5f, color);
            }
        }
        for (int k = 0; k < WHEEL.length; k++) { // the dividers
            spoke(g, cx, cy, rot + (k + 0.5) * step, ringIn, ringOut, 0.9f, 0xFFC9A24A);
        }
        for (int k = 0; k < WHEEL.length; k++) { // the numbers: upright at the sides, turned to read upwards at the top and bottom, so that every pixel stays sharp
            double a = rot + k * step, d = ((a % (2 * Math.PI)) + 2 * Math.PI) % (2 * Math.PI);
            boolean vertical = d < Math.PI / 4 || d > 7 * Math.PI / 4 || (d > 3 * Math.PI / 4 && d < 5 * Math.PI / 4);
            String label = Integer.toString(WHEEL[k]);
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(Math.round(cx + (float) Math.sin(a) * mid), Math.round(cy - (float) Math.cos(a) * mid));
            if (vertical) pose.rotate((float) (-Math.PI / 2));
            Draw.text(g, label, -Math.round(net.minecraft.client.Minecraft.getInstance().font.width(label) / 2f), -4, 0xFFFFFFFF);
            pose.popMatrix();
        }
        Draw.circle(g, cx, cy, ringIn, 0xFFC9A24A);
        Draw.circle(g, cx, cy, ringIn - 0.8f, 0xFF6B3A1E);
        Draw.circle(g, cx, cy, 36, 0xFF7C4724);
        Draw.circle(g, cx, cy, 26, 0xFF8A5530);
        Draw.circle(g, cx, cy, 25, 0xFF744222);
        for (int i = 0; i < 4; i++) spoke(g, cx, cy, rot + i * Math.PI / 2 + Math.PI / 4, 6, 39, 2.2f, 0xFFB98A24);
        for (int i = 0; i < 4; i++) spoke(g, cx, cy, rot + i * Math.PI / 2 + Math.PI / 4, 6, 39, 0.9f, 0xFFF2D77A);
        Draw.circle(g, cx, cy, 9, 0xFF8A6418);
        Draw.circle(g, cx, cy, 8, 0xFFE9C46A);
        Draw.circle(g, cx, cy, 5, 0xFFB98A24);
        Draw.circle(g, cx, cy, 3, 0xFFF2D77A);
        Draw.circle(g, cx - 1, cy - 1, 1, 0xFFFFFFFF);
        Draw.circle(g, cx, cy - rad + 4.5f, 1.8f, 0xFFE9C46A); // the mark at the top
        if (r == null) return;
        int k = 0;
        while (k < WHEEL.length && WHEEL[k] != r.number()) k++;
        double p = (now - r.at()) / (double) Casino.BALL_MS, target = rot + k * step;
        double a = target + (1 - Anim.easeOutCubic((float) Math.min(p, 1))) * 2 * Math.PI * 4;
        float br = p < 0.75 ? 62 : Anim.lerp(62, 58, (float) Math.min(1, (p - 0.75) / 0.25));
        float bx = cx + (float) Math.sin(a) * br, by = cy - (float) Math.cos(a) * br;
        Draw.circle(g, bx + 0.6f, by + 0.9f, 3, 0x77000000);
        Draw.circle(g, bx, by, 2.8f, 0xFFF4F4F4);
        Draw.circle(g, bx - 0.8f, by - 0.8f, 0.9f, 0xFFFFFFFF);
    }

    private void roulette(GuiGraphicsExtractor g, String place, double mx, double my) {
        int w = Phone.W;
        long now = System.currentTimeMillis();
        wheel(g, w / 2f, WHEEL_CY, now);
        Casino.Roulette r = Casino.roulette();
        float ry = TOP + 148;
        if (r == null) {
            Draw.centered(g, Draw.fit(tr("uphone.casino.rl.hint"), w - 16), w / 2f, ry, MUTED);
        } else if (Casino.rolling()) {
            Draw.centered(g, "···", w / 2f, ry, MUTED);
        } else {
            String color = tr(r.number() == 0 ? "uphone.casino.rl.zero" : REDS.contains(r.number()) ? "uphone.casino.rl.red" : "uphone.casino.rl.black");
            boolean win = r.win() > 0;
            String text = tr(win ? "uphone.casino.rl.won" : "uphone.casino.rl.lost", r.number(), color, r.win());
            Draw.centered(g, Draw.fit(text, w - 16), w / 2f, ry, win ? ((now / 220) % 2 == 0 ? 0xFFFFFFFF : GOLD) : 0xFF9C8791);
        }
        boolean editable = !Casino.rolling();
        for (Cell c : cells()) {
            boolean hover = editable && Draw.inside(mx, my, c.x(), c.y(), c.w() + 1, c.h() + 1);
            Draw.rect(g, c.x(), c.y(), c.w(), c.h(), Draw.mix(c.color(), 0xFFFFFFFF, hover ? 0.25f : 0));
            if (!c.label().isEmpty()) Draw.centered(g, c.label(), c.x() + c.w() / 2, c.y() + c.h() / 2 - 4, 0xFFFFFFFF);
        }
        for (Casino.Bet b : board) {
            for (Cell c : cells()) {
                if (!c.kind().equals(b.kind()) || c.value() != b.value()) continue;
                float chx = c.x() + c.w() - 3.5f, chy = c.y() + c.h() - 3.5f;
                Draw.circle(g, chx, chy, 3.6f, 0xFF2A1A06);
                Draw.circle(g, chx, chy, 2.8f, GOLD);
                break;
            }
        }
        float sy = RL_BOARD + RL_ROW * 3 + 3 + (RL_ROW + 3) * 2 + 3;
        Draw.centered(g, Draw.fit(board.isEmpty() ? tr("uphone.casino.rl.none") : tr("uphone.casino.rl.bets", board.size(), boardTotal(), cur(place)), w - 16), w / 2f, sy, board.isEmpty() ? MUTED : GOLD);
        betBlock(g, place, RL_BET, mx, my, "uphone.casino.chip");
        boolean can = spinnable(place);
        float clearW = 62;
        darkButton(g, 10, RL_BUTTONS, clearW, 28, tr("uphone.casino.clear"), !board.isEmpty() && editable && Draw.inside(mx, my, 10, RL_BUTTONS, clearW, 28));
        goldButton(g, 10 + clearW + 6, RL_BUTTONS, w - 26 - clearW, 28, tr("uphone.casino.spin"), can, can && Draw.inside(mx, my, 10 + clearW + 6, RL_BUTTONS, w - 26 - clearW, 28));
        String bad = failText();
        if (Casino.inPlay()) bad = tr("uphone.casino.fail.busy");
        else if (bad.isEmpty() && boardTotal() > Casino.top(place)) bad = tr("uphone.casino.fail.top");
        else if (bad.isEmpty() && boardTotal() > Casino.uzhi()) bad = tr("uphone.casino.fail.poor");
        if (!bad.isEmpty()) Draw.centered(g, Draw.fit(bad, w - 20), w / 2f, RL_BUTTONS + 34, 0xFFFF9500);
        Draw.centered(g, Draw.fit(tr("uphone.casino.rl.rtp"), w - 20), w / 2f, Phone.H - 26, 0xFF7C6A74);
    }

    private boolean clickRoulette(String place, double mx, double my) {
        int w = Phone.W;
        if (betClick(place, mx, my, RL_BET)) return true;
        float clearW = 62;
        if (Draw.inside(mx, my, 10, RL_BUTTONS, clearW, 28)) {
            if (!Casino.rolling() && !board.isEmpty()) {
                board.clear();
                phone.click();
            }
            return true;
        }
        if (Draw.inside(mx, my, 10 + clearW + 6, RL_BUTTONS, w - 26 - clearW, 28)) {
            if (spinnable(place) && Casino.spinWheel(place, List.copyOf(board))) {
                unfocus();
                phone.click();
            }
            return true;
        }
        if (Casino.rolling()) return false;
        for (Cell c : cells()) {
            if (!Draw.inside(mx, my, c.x(), c.y(), c.w() + 1, c.h() + 1)) continue;
            unfocus();
            long amount = chip();
            if (amount < Casino.min()) return true;
            int at = -1;
            for (int i = 0; i < board.size(); i++) if (board.get(i).kind().equals(c.kind()) && board.get(i).value() == c.value()) at = i;
            if (at < 0 && board.size() >= 12) return true;
            if (boardTotal() + amount > Casino.top(place) || boardTotal() + amount > Casino.uzhi()) return true;
            if (at < 0) board.add(new Casino.Bet(c.kind(), c.value(), amount));
            else board.set(at, new Casino.Bet(c.kind(), c.value(), board.get(at).amount() + amount));
            phone.click();
            return true;
        }
        return false;
    }

    // ---- video poker ----

    private static final String[] PK_RANKS = {"royal", "sflush", "quads", "full", "flush", "straight", "trips", "twopair", "jacks"};
    private static final String[] PK_PAYS = {"×250", "×50", "×25", "×8", "×5", "×4", "×3", "×2", "×1"};
    private static final float PK_CARDS = TOP + 112, PK_CONTROLS = TOP + 264;

    private static float pokerX(int i) {
        float step = CW + 4;
        return (Phone.W - (CW + step * 4)) / 2 + i * step;
    }

    private void poker(GuiGraphicsExtractor g, String place, double mx, double my) {
        int w = Phone.W;
        long now = System.currentTimeMillis();
        Casino.Poker hand = Casino.poker();
        Draw.roundRect(g, 4, TOP - 4, w - 8, 252, 30, Draw.mix(FELT, 0xFF000000, 0.2f));
        Draw.roundRect(g, 6, TOP - 2, w - 12, 248, 28, FELT);
        for (float x = 16; x < w - 16; x += 6) Draw.rect(g, x, TOP + 10, 1, 224, (int) (x / 6) % 2 == 0 ? 0x0CFFFFFF : 0x08000000);
        boolean open = hand != null && !hand.over();
        if (open) {
            String sig = hand.hand().toString();
            if (!sig.equals(pokerSig)) { // a new deal: the cards fly in again and nothing is held
                pokerSig = sig;
                seen.clear();
                shownValue.clear();
                flipped.clear();
                java.util.Arrays.fill(held, false);
                pokerSince = 0;
            }
        }
        if (hand != null && hand.over() && pokerSince == 0) pokerSince = now;
        for (int i = 0; i < PK_RANKS.length; i++) {
            boolean won = hand != null && hand.over() && PK_RANKS[i].equals(hand.rank()) && now - pokerSince > 600;
            float y = TOP + 6 + i * 10.5f;
            Draw.text(g, Draw.fit(tr("uphone.casino.pk.rank." + PK_RANKS[i]), w - 70), 16, y, won ? GOLD : 0xFFB7E4C7);
            Draw.right(g, PK_PAYS[i], w - 16, y, won ? GOLD : 0xFFB7E4C7);
        }
        if (hand != null) {
            for (int i = 0; i < 5; i++) {
                int c = hand.hand().get(i);
                if (open && held[i]) Draw.roundRect(g, pokerX(i) - 2, PK_CARDS - 2, CW + 4, CH + 4, 6, GOLD);
                card(g, "v" + i + "_" + c, c, pokerX(i), PK_CARDS, now, hand.over() ? 0L : i * 110L);
                if (open && held[i]) {
                    Draw.rect(g, pokerX(i) - 1, PK_CARDS + CH + 3, CW + 2, 2, GOLD);
                    Draw.centered(g, tr("uphone.casino.pk.held"), pokerX(i) + CW / 2, PK_CARDS + CH + 7, GOLD);
                }
            }
            Draw.centered(g, Draw.fit(tr("uphone.casino.stake", hand.bet(), cur(place)), w - 20), w / 2f, TOP + 182, GOLD);
            if (open) {
                Draw.centered(g, Draw.fit(tr("uphone.casino.pk.hint"), w - 20), w / 2f, TOP + 200, 0xFFB7E4C7);
            } else {
                if (now - pokerSince > 600) {
                    boolean win = hand.payout() > 0;
                    String text = win ? tr("uphone.casino.pk.won", tr("uphone.casino.pk.rank." + hand.rank()), hand.payout()) : tr("uphone.casino.lost");
                    Draw.roundRect(g, 14, TOP + 196, w - 28, 26, 13, win ? 0xFF1F8A43 : 0xFF8A1F2B);
                    Draw.centered(g, Draw.fit(text, w - 40), w / 2f, TOP + 205, 0xFFFFFFFF);
                }
            }
        } else {
            Draw.centered(g, Draw.fit(tr("uphone.casino.pk.rules"), w - 24), w / 2f, TOP + 130, 0xFFB7E4C7);
            Draw.centered(g, Draw.fit(tr("uphone.casino.pk.rules2"), w - 24), w / 2f, TOP + 144, 0xFFB7E4C7);
        }
        float y = PK_CONTROLS;
        if (open) {
            boolean on = !Casino.waiting();
            goldButton(g, 10, y, w - 20, 28, tr("uphone.casino.pk.draw"), on, on && Draw.inside(mx, my, 10, y, w - 20, 28));
        } else {
            betBlock(g, place, y - 4, mx, my);
            boolean can = betOk(place) && !Casino.waiting() && !Casino.inPlay();
            float by = y + 34;
            goldButton(g, 10, by, w - 20, 28, tr(hand != null ? "uphone.casino.again" : "uphone.casino.deal"), can, can && Draw.inside(mx, my, 10, by, w - 20, 28));
        }
        String bad = failText();
        if (!bad.isEmpty()) Draw.centered(g, Draw.fit(bad, w - 20), w / 2f, Phone.H - 22, 0xFFFF9500);
    }

    private boolean clickPoker(String place, double mx, double my) {
        int w = Phone.W;
        Casino.Poker hand = Casino.poker();
        boolean open = hand != null && !hand.over();
        float y = PK_CONTROLS;
        if (open) {
            for (int i = 0; i < 5; i++) {
                if (Draw.inside(mx, my, pokerX(i), PK_CARDS, CW, CH + 12)) {
                    held[i] = !held[i];
                    phone.click();
                    return true;
                }
            }
            if (Draw.inside(mx, my, 10, y, w - 20, 28)) {
                if (Casino.pokerDraw(held.clone())) phone.click();
                return true;
            }
            return false;
        }
        if (betClick(place, mx, my, y - 4)) return true;
        if (Draw.inside(mx, my, 10, y + 34, w - 20, 28)) {
            if (betOk(place) && !Casino.inPlay() && Casino.pokerDeal(place, betValue(place))) {
                unfocus();
                phone.click();
            }
            return true;
        }
        return false;
    }

    // ---- the cash desk ----

    private enum Tab {SWAP, PAYIN, PAYOUT}

    private static final float TAB_Y = TOP + 22, BODY_Y = TOP + 54;

    private Tab tab = Tab.SWAP;
    private final TextField swap = new TextField(6);

    private void tabs(GuiGraphicsExtractor g, double mx, double my) {
        float tw = (Phone.W - 20 - 8) / 3f;
        for (int i = 0; i < 3; i++) {
            float x = 10 + i * (tw + 4);
            boolean on = tab.ordinal() == i;
            Draw.roundRect(g, x, TAB_Y, tw, 22, 11, on ? GOLD : Draw.mix(PANEL, 0xFFFFFFFF, Draw.inside(mx, my, x, TAB_Y, tw, 22) ? 0.1f : 0));
            Draw.centered(g, Draw.fit(tr("uphone.casino.tab." + Tab.values()[i].name().toLowerCase()), tw - 6), x + tw / 2, TAB_Y + 7, on ? INK : MUTED);
        }
    }

    private void cash(GuiGraphicsExtractor g, String place, double mx, double my) {
        int w = Phone.W;
        Draw.centered(g, Draw.fit(tr("uphone.casino.bal2", Numbers.balance(Casino.AR), Casino.uzhi()), w - 16), w / 2f, TOP + 6, 0xFFFFFFFF);
        tabs(g, mx, my);
        float y = BODY_Y;
        String ar = tr("uphone.spin.cur.spm");
        switch (tab) {
            case SWAP -> {
                long rate = Casino.rate();
                Pocket.wrap(g, rate > 0 ? tr("uphone.casino.rate", rate) : tr("uphone.casino.norate"), w / 2f, y, w - 24, rate > 0 ? GOLD : 0xFFFF9500, true);
                float fy = y + 26;
                Draw.roundRect(g, 10, fy, 70, 22, 11, PANEL);
                swap.placeholder = ar;
                swap.render(g, 20, fy + 7, 54, 0xFFFFFFFF, 0xFF7C6A74);
                long n = digits(swap.value());
                if (n > 0 && rate > 0) Draw.text(g, Draw.fit("= " + n * rate + " " + cur(place), w - 96), 88, fy + 7, MUTED);
                boolean buy = n > 0 && rate > 0 && n <= Numbers.balance(Casino.AR) && !Casino.waiting();
                boolean sell = n > 0 && rate > 0 && n * rate <= Casino.uzhi() && !Casino.waiting();
                float bw = (w - 20 - 6) / 2f, by = fy + 32;
                goldButton(g, 10, by, bw, 26, tr("uphone.casino.buy"), buy, buy && Draw.inside(mx, my, 10, by, bw, 26));
                goldButton(g, 10 + bw + 6, by, bw, 26, tr("uphone.casino.sell"), sell, sell && Draw.inside(mx, my, 10 + bw + 6, by, bw, 26));
                String bad = failText();
                if (!bad.isEmpty()) Draw.centered(g, Draw.fit(bad, w - 20), w / 2f, by + 34, 0xFFFF9500);
                Pocket.wrap(g, tr("uphone.casino.swaphow"), w / 2f, by + 56, w - 28, 0xFF7C6A74, true);
            }
            case PAYIN -> {
                Pocket.wrap(g, tr("uphone.casino.payin.how", Cashier.to().isEmpty() ? tr("uphone.topup.cashier") : Cashier.to()), w / 2f, y, w - 24, MUTED, true);
                y += 52;
                long waiting = Numbers.asked(Casino.AR);
                if (waiting > 0) {
                    Draw.centered(g, Draw.fit(tr("uphone.topup.waiting", waiting, ar), w - 24), w / 2f, y + 4, 0xFFFFFFFF);
                    darkButton(g, 20, y + 18, w - 40, 22, tr("uphone.topup.cancel"), Draw.inside(mx, my, 20, y + 18, w - 40, 22));
                } else {
                    Draw.roundRect(g, 10, y, 70, 22, 11, PANEL);
                    deposit.placeholder = tr("uphone.spin.amount");
                    deposit.render(g, 20, y + 7, 54, 0xFFFFFFFF, 0xFF7C6A74);
                    boolean ready = digits(deposit.value()) > 0;
                    goldButton(g, 86, y, w - 96, 22, tr("uphone.topup.ask"), ready, ready && Draw.inside(mx, my, 86, y, w - 96, 22));
                    if (!Numbers.topupFail().isEmpty()) Draw.centered(g, Draw.fit(tr("uphone.topup.fail." + Numbers.topupFail()), w - 24), w / 2f, y + 28, 0xFFFF9500);
                }
            }
            case PAYOUT -> {
                long out = Casino.out(Casino.AR);
                if (out > 0) {
                    Draw.centered(g, Draw.fit(tr("uphone.casino.out", out, ar), w - 24), w / 2f, y + 8, 0xFFFF9500);
                    darkButton(g, 20, y + 24, w - 40, 22, tr("uphone.casino.wd.cancel"), Draw.inside(mx, my, 20, y + 24, w - 40, 22));
                } else {
                    Pocket.wrap(g, tr("uphone.casino.wd.how"), w / 2f, y, w - 24, MUTED, true);
                    float fy = y + 52;
                    Draw.roundRect(g, 10, fy, 70, 22, 11, PANEL);
                    withdraw.placeholder = tr("uphone.spin.amount");
                    withdraw.render(g, 20, fy + 7, 54, 0xFFFFFFFF, 0xFF7C6A74);
                    long amount = digits(withdraw.value());
                    boolean ready = amount >= 1 && amount <= Numbers.balance(Casino.AR) && amount <= Casino.withdrawMax();
                    goldButton(g, 86, fy, w - 96, 22, tr("uphone.casino.wd.ask"), ready, ready && Draw.inside(mx, my, 86, fy, w - 96, 22));
                    if (!Casino.withdrawFail().isEmpty()) Draw.centered(g, Draw.fit(tr("uphone.casino.wd.fail." + Casino.withdrawFail()), w - 24), w / 2f, fy + 28, 0xFFFF9500);
                }
            }
        }
    }

    private boolean clickCash(double mx, double my) {
        int w = Phone.W;
        unfocus();
        float tw = (w - 20 - 8) / 3f;
        for (int i = 0; i < 3; i++) {
            if (Draw.inside(mx, my, 10 + i * (tw + 4), TAB_Y, tw, 22)) {
                tab = Tab.values()[i];
                swap.focus(false);
                phone.click();
                return true;
            }
        }
        float y = BODY_Y;
        switch (tab) {
            case SWAP -> {
                float fy = y + 26, bw = (w - 20 - 6) / 2f, by = fy + 32;
                long n = digits(swap.value());
                if (Draw.inside(mx, my, 10, fy, 70, 22)) {
                    swap.focus(true);
                    return true;
                }
                for (int i = 0; i < 2; i++) {
                    if (!Draw.inside(mx, my, 10 + i * (bw + 6), by, bw, 26)) continue;
                    boolean ok = n > 0 && Casino.rate() > 0 && (i == 0 ? n <= Numbers.balance(Casino.AR) : n * Casino.rate() <= Casino.uzhi());
                    if (ok && Casino.swap(i == 0, n)) {
                        swap.set("");
                        phone.click();
                    }
                    return true;
                }
            }
            case PAYIN -> {
                y += 52;
                if (Numbers.asked(Casino.AR) > 0) {
                    if (Draw.inside(mx, my, 20, y + 18, w - 40, 22) && Numbers.cancelTopup(Casino.AR)) phone.click();
                } else if (Draw.inside(mx, my, 10, y, 70, 22)) {
                    deposit.focus(true);
                    return true;
                } else if (Draw.inside(mx, my, 86, y, w - 96, 22)) {
                    long sum = digits(deposit.value());
                    if (sum > 0 && Numbers.askTopup(Casino.AR, sum)) {
                        deposit.set("");
                        phone.click();
                    }
                    return true;
                }
            }
            case PAYOUT -> {
                if (Casino.out(Casino.AR) > 0) {
                    if (Draw.inside(mx, my, 20, y + 24, w - 40, 22) && Casino.cancelWithdraw(Casino.AR)) phone.click();
                } else {
                    float fy = y + 52;
                    if (Draw.inside(mx, my, 10, fy, 70, 22)) {
                        withdraw.focus(true);
                        return true;
                    }
                    if (Draw.inside(mx, my, 86, fy, w - 96, 22)) {
                        long amount = digits(withdraw.value());
                        if (amount >= 1 && amount <= Numbers.balance(Casino.AR) && Casino.withdraw(Casino.AR, amount)) {
                            withdraw.set("");
                            phone.click();
                        }
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        String place = Casino.UZHI;
        if (my < Phone.STATUS + 22 && mx < 110) {
            if (page == Page.LOBBY) return false;
            if (back()) phone.click();
            return true;
        }
        if (!closed(place).isEmpty()) return false;
        int w = Phone.W;
        Casino.clearFail();
        switch (page) {
            case LOBBY -> {
                for (int i = 0; i < 4; i++) {
                    if (Casino.top(place) >= 1 && Draw.inside(mx, my, 10, tileY(i), w - 20, TILE)) {
                        page = new Page[]{Page.SLOTS, Page.BJ, Page.ROULETTE, Page.POKER}[i];
                        if (bet.value().isEmpty()) bet.set(String.valueOf(Math.max(Casino.min(), Math.min(Casino.top(place), Casino.uzhi() > 0 ? Math.min(10, Casino.uzhi()) : 10))));
                        phone.click();
                        return true;
                    }
                }
                if (Draw.inside(mx, my, 10, tileY(4) + 2, w - 20, 28)) {
                    page = Page.CASH;
                    phone.click();
                    return true;
                }
            }
            case SLOTS -> {
                if (betClick(place, mx, my, slotsBetY())) return true;
                float sy = slotsBetY() + 40;
                if (Draw.inside(mx, my, 10, sy, w - 20, 30)) {
                    if (betOk(place) && !Casino.reeling() && !Casino.inPlay() && Casino.spin(place, betValue(place))) {
                        unfocus();
                        phone.click();
                    }
                    return true;
                }
            }
            case BJ -> {
                Casino.Hand hand = Casino.hand();
                float y = TOP + 264;
                if (hand != null && !hand.over()) {
                    float bw = (w - 20 - 8) / 3f;
                    String[] acts = {"hit", "stand", "double"};
                    for (int i = 0; i < 3; i++) {
                        if (!Draw.inside(mx, my, 10 + i * (bw + 4), y, bw, 28)) continue;
                        if (i == 2 && !(hand.player().size() == 2 && !hand.doubled() && Casino.uzhi() >= hand.bet())) return true;
                        if (Casino.act(acts[i])) phone.click();
                        return true;
                    }
                } else {
                    if (betClick(place, mx, my, y - 4)) return true;
                    if (Draw.inside(mx, my, 10, y + 34, w - 20, 28)) {
                        if (betOk(place) && Casino.deal(place, betValue(place))) {
                            unfocus();
                            phone.click();
                        }
                        return true;
                    }
                }
            }
            case ROULETTE -> {
                if (clickRoulette(place, mx, my)) return true;
            }
            case POKER -> {
                if (clickPoker(place, mx, my)) return true;
            }
            case CASH -> {
                return clickCash(mx, my);
            }
        }
        unfocus();
        return false;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            unfocus();
            return true;
        }
        return field().key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        String c = event.codepointAsString(); // digits only
        return c.length() != 1 || c.charAt(0) < '0' || c.charAt(0) > '9' || field().chr(event);
    }

    private TextField field() {
        return deposit.focused() ? deposit : withdraw.focused() ? withdraw : swap.focused() ? swap : bet;
    }
}
