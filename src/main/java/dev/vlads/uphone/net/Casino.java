package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The casino, as the relay plays it: every draw happens there and the phone only asks and shows. It plays on the same
 * balances as spinning a number ({@link Numbers}), and winnings leave by a request that the seller or the cashier pays
 * by hand. Game thread.
 */
public final class Casino {
    /** A hand of blackjack; {@code dealer} holds -1 for the hidden card; {@code result} is empty while it is played. */
    public record Hand(String place, long bet, List<Integer> player, List<Integer> dealer, boolean doubled, String result, long payout) {
        public boolean over() {
            return !result.isEmpty();
        }
    }

    /** A spin of the slots, and what was on the balance before it, which the screen shows until the reels stop. */
    public record Spin(String place, int[] reels, long bet, long win, long before, long at) {
    }

    /** One bet on the roulette board: "n" (a number, {@code value} 0..36), "dozen" (0..2), or "red", "black", "odd", "even", "low", "high". */
    public record Bet(String kind, int value, long amount) {
    }

    /** A spin of the roulette: what fell, the stake and the win, and what was on the balance before, shown until the ball stops. */
    public record Roulette(String place, int number, long bet, long win, long before, long at) {
    }

    /** A hand of video poker: five cards; {@code rank} and {@code payout} are known once it is over. */
    public record Poker(String place, long bet, List<Integer> hand, boolean over, String rank, long payout, long at) {
    }

    /** The casino's own currency (ужи), and the AR it is swapped for, which is the balance "spm" and is paid in and out by hand. */
    public static final String UZHI = "uzhi", AR = "spm";

    /** How long the reels turn before they show what fell. */
    public static final long REELS_MS = 1500;
    /** How long the ball runs before it settles. */
    public static final long BALL_MS = 3200;
    private static final long WAIT_MS = 8000;

    private static final Map<String, Long> TOP = new HashMap<>(), OUT = new HashMap<>();
    private static final List<Numbers.Topup> WITHDRAWALS = new ArrayList<>();
    private static List<Integer> seenWithdrawals = List.of();
    private static boolean known;
    private static long min = 1, withdrawMax = 100_000, uzhi, rate;
    private static Hand hand;
    private static Spin spin;
    private static Roulette roulette;
    private static Poker poker;
    private static String fail = "", withdrawFail = "";
    private static boolean waiting;
    private static long waitSince;

    private Casino() {
    }

    /** The relay in use has a casino. */
    public static boolean known() {
        return known;
    }

    /** The top bet on a server; 0 where the casino is shut. */
    public static long top(String place) {
        return TOP.getOrDefault(place, 0L);
    }

    /** What the player has in uzhi. */
    public static long uzhi() {
        return uzhi;
    }

    /** Uzhi for one AR; 0 while swapping is off. */
    public static long rate() {
        return rate;
    }

    public static long min() {
        return min;
    }

    public static long withdrawMax() {
        return withdrawMax;
    }

    /** What the player asked to take out of a server's balance and has not been paid yet. */
    public static long out(String place) {
        return OUT.getOrDefault(place, 0L);
    }

    public static Hand hand() {
        return hand;
    }

    public static Spin spin() {
        return spin;
    }

    public static boolean reeling() {
        return spin != null && System.currentTimeMillis() - spin.at() < REELS_MS;
    }

    /** A hand of blackjack or poker is open, so nothing else can be played until it ends. */
    public static boolean inPlay() {
        return hand != null && !hand.over() || poker != null && !poker.over();
    }

    public static Roulette roulette() {
        return roulette;
    }

    /** The ball is still running. */
    public static boolean rolling() {
        return roulette != null && System.currentTimeMillis() - roulette.at() < BALL_MS;
    }

    public static Poker poker() {
        return poker;
    }

    /** The uzhi the screen shows: the ones from before a spin until its reels or ball stop. */
    public static long shown() {
        return reeling() ? spin.before() : rolling() ? roulette.before() : uzhi;
    }

    public static String fail() {
        return fail;
    }

    public static String withdrawFail() {
        return withdrawFail;
    }

    public static void clearFail() {
        fail = "";
        withdrawFail = "";
    }

    /** A request has gone out and the answer has not come. */
    public static boolean waiting() {
        return waiting && System.currentTimeMillis() - waitSince < WAIT_MS;
    }

    /** What waits for the seller or cashier: withdrawals to pay by hand. */
    public static List<Numbers.Topup> withdrawals() {
        return List.copyOf(WITHDRAWALS);
    }

    private static boolean send(JsonObject o) {
        if (waiting()) return false;
        if (!Relay.send(o)) return false;
        waiting = true;
        waitSince = System.currentTimeMillis();
        fail = "";
        return true;
    }

    /** Asks for the casino's state: top bets, the withdrawal asked for, a hand in play. */
    public static boolean refresh() {
        return Relay.send(Relay.json("casino_get"));
    }

    private static long refreshedAt;

    /** For a screen that is open: asks again when the state is unknown (after a reconnect), at most every few seconds. */
    public static void refreshIfUnknown() {
        long now = System.currentTimeMillis();
        if (known || now - refreshedAt < 3000) return;
        refreshedAt = now;
        refresh();
    }

    public static boolean spin(String place, long bet) {
        JsonObject o = Relay.json("slots");
        o.addProperty("place", place);
        o.addProperty("bet", bet);
        return send(o);
    }

    public static boolean deal(String place, long bet) {
        JsonObject o = Relay.json("bj_deal");
        o.addProperty("place", place);
        o.addProperty("bet", bet);
        return send(o);
    }

    /** One spin of the wheel with the bets on the board; the sum of them is the stake. */
    public static boolean spinWheel(String place, List<Bet> bets) {
        if (bets.isEmpty()) return false;
        JsonObject o = Relay.json("roulette");
        o.addProperty("place", place);
        com.google.gson.JsonArray list = new com.google.gson.JsonArray();
        for (Bet b : bets) {
            JsonObject j = new JsonObject();
            j.addProperty("k", b.kind());
            j.addProperty("v", b.value());
            j.addProperty("a", b.amount());
            list.add(j);
        }
        o.add("bets", list);
        return send(o);
    }

    public static boolean pokerDeal(String place, long bet) {
        JsonObject o = Relay.json("vp_deal");
        o.addProperty("place", place);
        o.addProperty("bet", bet);
        return send(o);
    }

    /** The draw: {@code hold[i]} keeps card i, the others are replaced. */
    public static boolean pokerDraw(boolean[] hold) {
        if (hold.length != 5) return false;
        JsonObject o = Relay.json("vp_draw");
        com.google.gson.JsonArray list = new com.google.gson.JsonArray();
        for (boolean h : hold) list.add(h);
        o.add("hold", list);
        return send(o);
    }

    /** "hit", "stand" or "double". */
    public static boolean act(String action) {
        JsonObject o = Relay.json("bj_act");
        o.addProperty("action", action);
        return send(o);
    }

    /** AR for uzhi ({@code buy}) or uzhi for AR, a whole number of AR at the seller's rate. */
    public static boolean swap(boolean buy, long ar) {
        if (ar < 1 || rate < 1) return false;
        JsonObject o = Relay.json("casino_swap");
        o.addProperty("dir", buy ? "buy" : "sell");
        o.addProperty("ar", ar);
        return send(o);
    }

    /** The seller sets what one AR is worth in uzhi; 0 switches swapping off. */
    public static boolean setRate(long uzhiPerAr) {
        JsonObject o = Relay.json("casino_rate");
        o.addProperty("rate", uzhiPerAr);
        return Relay.send(o);
    }

    public static boolean withdraw(String place, long amount) {
        if (place.isEmpty() || amount < 1 || amount > withdrawMax) return false;
        JsonObject o = Relay.json("wd_ask");
        o.addProperty("place", place);
        o.addProperty("amount", amount);
        withdrawFail = "";
        return Relay.send(o);
    }

    public static boolean cancelWithdraw(String place) {
        JsonObject o = Relay.json("wd_cancel");
        o.addProperty("place", place);
        return Relay.send(o);
    }

    /** The seller sets the top bet in uzhi; 0 shuts the casino. */
    public static boolean setTop(long max) {
        JsonObject o = Relay.json("casino_limit");
        o.addProperty("place", UZHI);
        o.addProperty("max", max);
        return Relay.send(o);
    }

    /** Says yes (it was paid) or no (the sum goes back to the player) to a withdrawal. */
    public static boolean answer(Numbers.Topup t, boolean ok) {
        JsonObject o = Relay.json("wd_answer");
        o.addProperty("id", t.id());
        o.addProperty("ok", ok);
        if (!Relay.send(o)) return false;
        WITHDRAWALS.remove(t);
        return true;
    }

    static void clear() {
        TOP.clear();
        OUT.clear();
        WITHDRAWALS.clear();
        seenWithdrawals = List.of();
        known = false;
        uzhi = rate = 0;
        hand = null;
        spin = null;
        roulette = null;
        poker = null;
        fail = withdrawFail = "";
        waiting = false;
    }

    private static List<Integer> cards(JsonObject o, String key) {
        List<Integer> list = new ArrayList<>();
        if (o.has(key) && o.get(key).isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray(key)) {
                int c = e.getAsInt();
                if (c >= -1 && c < 52) list.add(c);
            }
        }
        return list;
    }

    private static Hand hand(JsonObject m) {
        String place = Numbers.str(m, "place");
        if (!place.equals(UZHI)) return null;
        return new Hand(place, m.get("bet").getAsLong(), cards(m, "player"), cards(m, "dealer"),
                m.has("doubled") && m.get("doubled").getAsBoolean(), Numbers.str(m, "result"),
                m.has("payout") ? m.get("payout").getAsLong() : 0);
    }

    private static void balance(JsonObject m) {
        if (m.has("balance") && m.get("balance").isJsonPrimitive()) uzhi = Math.max(0, m.get("balance").getAsLong());
    }

    private static Poker poker(JsonObject m) {
        String place = Numbers.str(m, "place");
        List<Integer> cards = cards(m, "hand");
        if (!place.equals(UZHI) || cards.size() != 5 || cards.contains(-1) || !m.has("bet")) return null;
        return new Poker(place, m.get("bet").getAsLong(), cards, m.has("over") && m.get("over").getAsBoolean(),
                Numbers.str(m, "rank"), m.has("payout") ? m.get("payout").getAsLong() : 0, System.currentTimeMillis());
    }

    static void init() {
        Messenger.HANDLERS.put("casino", m -> {
            known = true;
            waiting = false;
            if (!m.has("casino") || !m.get("casino").isJsonObject()) return;
            JsonObject c = m.getAsJsonObject("casino");
            TOP.put(UZHI, c.has("max") && c.getAsJsonObject("max").has(UZHI) ? c.getAsJsonObject("max").get(UZHI).getAsLong() : 0);
            OUT.put(AR, c.has("out") && c.getAsJsonObject("out").has(AR) ? c.getAsJsonObject("out").get(AR).getAsLong() : 0);
            if (m.has("balance") && m.get("balance").isJsonObject()) {
                JsonObject b = m.getAsJsonObject("balance");
                for (String place : new String[]{"neft", "spm"}) if (b.has(place)) Numbers.setBalance(place, b.get(place).getAsLong());
                if (b.has(UZHI)) uzhi = Math.max(0, b.get(UZHI).getAsLong());
            }
            rate = c.has("rate") ? Math.max(0, c.get("rate").getAsLong()) : 0;
            if (c.has("min")) min = Math.max(1, c.get("min").getAsLong());
            if (c.has("wmax")) withdrawMax = Math.max(1, c.get("wmax").getAsLong());
            hand = c.has("bj") && c.get("bj").isJsonObject() ? hand(c.getAsJsonObject("bj")) : null;
            Poker open = c.has("vp") && c.get("vp").isJsonObject() ? poker(c.getAsJsonObject("vp")) : null;
            if (open != null || poker == null || !poker.over()) poker = open; // a finished hand stays on the table until the next deal
        });
        Messenger.HANDLERS.put("casino_fail", m -> {
            waiting = false;
            fail = Numbers.str(m, "reason");
        });
        Messenger.HANDLERS.put("slots", m -> {
            waiting = false;
            String place = Numbers.str(m, "place");
            if (!place.equals(UZHI) || !m.has("reels") || m.getAsJsonArray("reels").size() != 3) return;
            int[] reels = new int[3];
            for (int i = 0; i < 3; i++) reels[i] = Math.floorMod(m.getAsJsonArray("reels").get(i).getAsInt(), 6);
            long before = uzhi;
            spin = new Spin(place, reels, m.get("bet").getAsLong(), m.get("win").getAsLong(), before, System.currentTimeMillis());
            balance(m);
        });
        Messenger.HANDLERS.put("roulette", m -> {
            waiting = false;
            String place = Numbers.str(m, "place");
            if (!place.equals(UZHI) || !m.has("number") || !m.has("bet") || !m.has("win")) return;
            int number = m.get("number").getAsInt();
            if (number < 0 || number > 36) return;
            roulette = new Roulette(place, number, m.get("bet").getAsLong(), m.get("win").getAsLong(), uzhi, System.currentTimeMillis());
            balance(m);
        });
        Messenger.HANDLERS.put("vp", m -> {
            waiting = false;
            Poker p = poker(m);
            if (p == null) return;
            poker = p;
            balance(m);
        });
        Messenger.HANDLERS.put("bj", m -> {
            waiting = false;
            Hand h = hand(m);
            if (h == null) return;
            hand = h;
            balance(m);
        });
        Messenger.HANDLERS.put("wd_fail", m -> withdrawFail = Numbers.str(m, "reason"));
        Messenger.HANDLERS.put("wd_done", m -> {
            String place = Numbers.str(m, "place");
            if (!place.equals(AR)) return;
            long amount = m.has("amount") ? m.get("amount").getAsLong() : 0;
            boolean ok = m.has("ok") && m.get("ok").getAsBoolean();
            Banner.notify(Apps.CASINO, I18n.get("app.uphone.casino"),
                    I18n.get(ok ? "uphone.casino.wd.done" : "uphone.casino.wd.refused", amount, I18n.get("uphone.spin.cur." + place)));
        });
        Messenger.HANDLERS.put("wd_list", m -> {
            WITHDRAWALS.clear();
            if (!m.has("list") || !m.get("list").isJsonArray()) return;
            for (JsonElement e : m.getAsJsonArray("list")) {
                JsonObject o = e.getAsJsonObject();
                String place = Numbers.str(o, "place"), nick = Numbers.str(o, "nick");
                if (!Numbers.nick(nick) || !place.equals(AR)) continue;
                WITHDRAWALS.add(new Numbers.Topup(o.get("id").getAsInt(), nick, place, o.get("amount").getAsLong(),
                        o.has("ts") ? o.get("ts").getAsLong() : 0, true));
            }
            List<Integer> before = seenWithdrawals;
            seenWithdrawals = WITHDRAWALS.stream().map(Numbers.Topup::id).toList();
            WITHDRAWALS.stream().filter(t -> !before.contains(t.id())).reduce((a, c) -> c).ifPresent(t ->
                    Banner.notify(Apps.SHOP, I18n.get("uphone.topup.tab"),
                            I18n.get("uphone.casino.wd.new", t.nick(), t.amount(), I18n.get("uphone.spin.cur." + t.place()))));
        });
    }
}
