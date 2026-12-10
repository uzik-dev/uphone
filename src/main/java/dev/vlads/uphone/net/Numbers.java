package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Phone numbers, as the relay hands them out: every player has a random one, the nine made of one digit are sold
 * through {@link Shop}, and players put their own up for sale to each other. Nothing is saved on the phone: the relay
 * says it all again at login. Game thread.
 */
public final class Numbers {
    public static final int DIGITS = 8;
    /** All an older relay knows. */
    private static final int OLD_DIGITS = 7;
    /** The longest number the seller can make. */
    public static final int MAX_DIGITS = 15;

    public enum State {FREE, TAKEN, RESERVED, MINE}

    /** One of the cool numbers; {@code until} is when a hold on it runs out. */
    public record Cool(String number, State state, long until) {
    }

    /** A number its owner sells; somebody else is paying for it until {@code until}. */
    public record Listing(String nick, String number, long until) {
        public boolean reserved() {
            return System.currentTimeMillis() < until;
        }
    }

    /** What a player's number costs, paid straight to its owner. */
    public static final int MARKET_PRICE = 500;

    /**
     * Money sent for a number that could not be had: {@code nick} paid it, and {@code payee} owes it back, or the
     * shop's seller when that is empty.
     */
    public record Refund(String nick, String item, String payee) {
    }

    private static final long ASK_MS = 60_000;
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern ITEM = Pattern.compile("[nm][0-9]{1," + MAX_DIGITS + "}");
    private static String mine = "";
    private static final List<Cool> COOL = new ArrayList<>();
    private static final List<Refund> REFUNDS = new ArrayList<>();
    private static final List<Listing> MARKET = new ArrayList<>();
    /** The own number is up for sale; the relay in use lets players sell theirs at all. */
    private static boolean selling, market;
    /** Numbers of other players (lower-case nick) and when each was last asked for. */
    private static final Map<String, String> OF = new HashMap<>();
    private static final Map<String, Long> ASKED = new HashMap<>();
    /** Numbers dialled and who has them; empty for nobody. */
    private static final Map<String, String> DIALED = new HashMap<>();

    private Numbers() {
    }

    public static void init() {
        Messenger.HANDLERS.put("numbers", Numbers::read);
        Messenger.HANDLERS.put("number_of", m -> OF.put(key(str(m, "nick")), str(m, "number")));
        Messenger.HANDLERS.put("dial", m -> {
            String who = str(m, "nick");
            DIALED.put(str(m, "number"), nick(who) ? who : ""); // a call may be started to it
        });
        Messenger.HANDLERS.put("number_ok", m -> Shop.confirmed(str(m, "item")));
        Messenger.HANDLERS.put("number_busy", Numbers::busy);
        Messenger.HANDLERS.put("number_taken", Numbers::taken);
        Messenger.HANDLERS.put("number_bought", Numbers::bought);
        Messenger.HANDLERS.put("number_sold", m -> notify(I18n.get("uphone.market.sold", format(str(m, "number")), str(m, "nick"))));
    }

    /** The own number, or empty while the relay has not said. */
    public static String mine() {
        return mine;
    }

    /** The relay knows about numbers (and we are logged in to it). */
    public static boolean available() {
        return !COOL.isEmpty();
    }

    /** "12345678" as "1234-5678"; a number of another length, made by the seller, stays as typed. */
    public static String format(String number) {
        if (number.length() != DIGITS && number.length() != 12) return number;
        return number.replaceAll("(.{4})(?=.)", "$1-");
    }

    public static List<Cool> cool() {
        return List.copyOf(COOL);
    }

    /** A cool number as it is now; one the relay has not listed counts as taken, so nothing is paid for it. */
    public static State state(String number) {
        if (number.equals(mine)) return State.MINE;
        for (Cool c : COOL) {
            if (!c.number().equals(number)) continue;
            return c.state() == State.RESERVED && System.currentTimeMillis() >= c.until() ? State.FREE : c.state();
        }
        return State.TAKEN;
    }

    public static List<Refund> refunds() {
        return List.copyOf(REFUNDS);
    }

    public static boolean marketAvailable() {
        return market;
    }

    /** The numbers players sell, the own one among them. */
    public static List<Listing> market() {
        return List.copyOf(MARKET);
    }

    /** Who sells that number, or null. */
    public static Listing listing(String number) {
        for (Listing l : MARKET) if (l.number().equals(number)) return l;
        return null;
    }

    public static boolean selling() {
        return selling;
    }

    /** Puts the own number up for sale, or takes it down. */
    public static boolean sell(boolean on) {
        JsonObject o = Relay.json("sell");
        o.addProperty("on", on);
        return market && Relay.send(o);
    }

    /** Asks for the numbers again. */
    public static void refresh() {
        if (available()) Relay.send(Relay.json("numbers"));
    }

    /** That player's number, or empty while it is not known. Asked once a minute at most. */
    public static String of(String nick) {
        if (!nick(nick)) return "";
        String key = key(nick);
        long now = System.currentTimeMillis();
        if (available() && now - ASKED.getOrDefault(key, 0L) > ASK_MS) {
            JsonObject o = Relay.json("number_of");
            o.addProperty("nick", nick);
            if (Relay.send(o)) ASKED.put(key, now);
        }
        return OF.getOrDefault(key, "");
    }

    /** Dials: ask whose number it is; {@link #owner} has the answer when it comes. */
    public static boolean lookup(String number) {
        if (!available()) return false;
        DIALED.remove(number);
        // An older relay answers any other length with an error that names no number: nobody has it there.
        if (number.length() != OLD_DIGITS && COOL.stream().noneMatch(c -> c.number().length() == DIGITS)) {
            DIALED.put(number, "");
            return true;
        }
        JsonObject o = Relay.json("dial");
        o.addProperty("number", number);
        return Relay.send(o);
    }

    /** Who has a dialled number: null until the relay answers, empty when nobody has it. */
    public static String owner(String number) {
        return DIALED.get(number);
    }

    // ---- frames from the relay ----

    static void welcome(JsonObject m) {
        clear();
        if (m.has("numbers") && m.get("numbers").isJsonObject()) read(m.getAsJsonObject("numbers"));
    }

    static void clear() {
        mine = "";
        COOL.clear();
        REFUNDS.clear();
        MARKET.clear();
        selling = market = false;
        OF.clear();
        ASKED.clear();
        DIALED.clear();
    }

    private static void read(JsonObject m) {
        mine = str(m, "mine");
        COOL.clear();
        REFUNDS.clear();
        long now = System.currentTimeMillis();
        for (JsonElement e : m.getAsJsonArray("cool")) {
            JsonObject o = e.getAsJsonObject();
            State state = switch (str(o, "state")) {
                case "free" -> State.FREE;
                case "mine" -> State.MINE;
                case "reserved" -> State.RESERVED;
                default -> State.TAKEN;
            };
            COOL.add(new Cool(str(o, "num"), state, o.has("ms") ? now + o.get("ms").getAsLong() : 0));
        }
        for (JsonElement e : m.getAsJsonArray("refunds")) {
            JsonObject o = e.getAsJsonObject();
            String nick = str(o, "nick"), item = str(o, "item");
            if (nick(nick) && ITEM.matcher(item).matches()) REFUNDS.add(new Refund(nick, item, str(o, "payee")));
        }
        MARKET.clear();
        market = m.has("market");
        selling = market && m.get("selling").getAsBoolean();
        if (!market) return;
        for (JsonElement e : m.getAsJsonArray("market")) {
            JsonObject o = e.getAsJsonObject();
            String nick = str(o, "nick"), number = str(o, "num");
            if (nick(nick) && number.matches("[0-9]{1," + MAX_DIGITS + "}")) {
                MARKET.add(new Listing(nick, number, o.has("ms") ? now + o.get("ms").getAsLong() : 0));
            }
        }
    }

    /** Someone else is paying for it right now, or our own hold ran out and a new one has to wait. */
    private static void busy(JsonObject m) {
        String item = str(m, "item");
        Shop.refused(item);
        notify(m.has("wait") ? I18n.get("uphone.number.wait_hold", shown(item), (m.get("wait").getAsLong() + 59_999) / 60_000)
                : I18n.get(m.has("old") ? "uphone.number.seller_old" : "uphone.number.busy", shown(item)));
    }

    private static void taken(JsonObject m) {
        String item = str(m, "item"), nick = str(m, "nick");
        boolean paid = m.has("paid") && m.get("paid").getAsBoolean();
        if (!nick.equalsIgnoreCase(Messenger.me())) { // the seller is told about another's
            notify(I18n.get(paid ? "uphone.number.refund_banner" : "uphone.number.gone", paid ? nick : shown(item)));
            return;
        }
        Shop.refused(item);
        String back = item.startsWith("m") ? "uphone.market.gone_paid" : "uphone.number.gone_paid"; // who owes the money
        notify(I18n.get(paid ? back : "uphone.number.gone", shown(item)));
    }

    private static void bought(JsonObject m) {
        mine = str(m, "number");
        notify(I18n.get("uphone.number.bought", format(mine)));
    }

    /** The number of a shop item, "n8888888", as it is written. */
    private static String shown(String item) {
        return item.isEmpty() ? item : format(item.substring(1));
    }

    private static void notify(String text) {
        Banner.notify(Apps.CONTACTS, I18n.get("uphone.number.cool"), text);
    }

    private static boolean nick(String nick) {
        return NICK.matcher(nick).matches();
    }

    private static String key(String nick) {
        return nick.toLowerCase(Locale.ROOT);
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }
}
