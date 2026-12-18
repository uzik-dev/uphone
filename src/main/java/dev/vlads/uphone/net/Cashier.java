package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The cashier for ore. On a server with no /pay a shop order is paid with diamond ore handed to one player, whom the
 * seller names by nick and gives a key. The relay grants the right only to that nick with that key, and only over orders
 * for ore. This holds all three sides of it: what buyers are told, what the cashier sees and what the seller manages.
 * Game thread.
 */
public final class Cashier {
    /** A waiting order for ore, as the cashier sees it. */
    public record Order(String nick, String item, int ores) {
    }

    /** What the seller has set up; {@code nick} is empty when nobody is named. */
    public record Post(String nick, boolean on, int rate, int sold, int ores) {
    }

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{43}");

    /** Whom buyers hand the ore to; empty while there is no cashier. */
    private static String to = "";
    private static int rate = 1;
    /** The seller's view, or null: not the seller, or a relay with no cashiers. */
    private static Post post;
    /** The seller just made this key; held only until the page is left, never written down. */
    private static String madeFor = "", made = "";
    /** This player is named, and the relay took this phone's key. */
    private static boolean named, on, rejected;
    /** The key already sent on this connection, so that a wrong one is not sent over and over. */
    private static String tried = "";
    private static final List<Order> ORDERS = new ArrayList<>();
    /** The prices that stand for ore alone, in the money of the shop; an item left out costs what it usually does. */
    private static final Map<String, Integer> PRICES = new HashMap<>();

    private Cashier() {
    }

    static void init() {
        Messenger.HANDLERS.put("cashier", Cashier::state);
        Messenger.HANDLERS.put("cashier_orders", Cashier::orders);
        Messenger.HANDLERS.put("cashier_key", m -> {
            madeFor = m.get("nick").getAsString();
            made = m.get("key").getAsString();
        });
    }

    /** A new connection: nothing is known until the relay says. */
    static void reset() {
        to = "";
        post = null;
        madeFor = made = tried = "";
        named = on = rejected = false;
        ORDERS.clear();
        PRICES.clear();
    }

    /** The part of a "shop" frame that is about the cashier. A relay without one sends nothing, and nothing changes. */
    static void read(JsonObject m) {
        to = "";
        rate = 1;
        PRICES.clear();
        if (m.has("ore")) {
            JsonObject ore = m.getAsJsonObject("ore");
            to = ore.get("to").getAsString();
            rate = Math.max(1, ore.get("rate").getAsInt());
            readPrices(ore);
        }
        post = null;
        if (m.has("cashier")) {
            JsonObject c = m.getAsJsonObject("cashier");
            post = new Post(c.get("nick").getAsString(), c.get("on").getAsBoolean(), c.get("rate").getAsInt(),
                    c.get("sold").getAsInt(), c.get("ores").getAsInt());
            readPrices(c);
        }
    }

    private static void readPrices(JsonObject from) {
        if (!from.has("prices") || !from.get("prices").isJsonObject()) return; // a relay with one price for every server
        for (var e : from.getAsJsonObject("prices").entrySet()) PRICES.put(e.getKey(), e.getValue().getAsInt());
    }

    // ---- the buyer ----

    /** An order made here and now is paid with ore. */
    public static boolean byOre() {
        return !to.isEmpty() && Shop.onOreServer();
    }

    public static String to() {
        return to;
    }

    /** What the item costs in ore money: the price set for ore, or the usual one. */
    public static int orePrice(String item) {
        return PRICES.getOrDefault(item, Shop.price(item));
    }

    /** Whether the price for ore was set apart from the usual one. */
    public static boolean ownPrice(String item) {
        return PRICES.containsKey(item);
    }

    /** Pieces of ore the item costs. */
    public static int oresOf(String item) {
        return ores(orePrice(item));
    }

    /** Pieces of ore for a price in money, rounded up. */
    public static int ores(int price) {
        return (price + rate - 1) / rate;
    }

    // ---- the cashier ----

    /** The seller named this player, and they are where the orders are: elsewhere there is nothing of this to see. */
    public static boolean here() {
        return named && !Shop.seller() && Shop.onOreServer();
    }

    /** This phone's key was taken. */
    public static boolean on() {
        return on;
    }

    /** This phone's key was sent and refused. */
    public static boolean rejected() {
        return rejected;
    }

    public static List<Order> orders() {
        return List.copyOf(ORDERS);
    }

    /** A key as the seller copied it. It is kept for the relay in use now and sent to no other. */
    public static boolean enter(String text) {
        String key = text == null ? "" : text.strip();
        if (!KEY.matcher(key).matches()) return false;
        PhoneConfig cfg = PhoneConfig.get();
        cfg.shopKey = key;
        cfg.shopKeyServer = cfg.server;
        cfg.save();
        tried = "";
        rejected = false;
        login();
        return true;
    }

    /** Takes the key out of this phone. */
    public static void forget() {
        PhoneConfig cfg = PhoneConfig.get();
        cfg.shopKey = cfg.shopKeyServer = tried = "";
        cfg.save();
        on = rejected = false;
        ORDERS.clear();
        Relay.reconnect(); // the connection that showed the key holds the right until it closes
    }

    private static void login() {
        PhoneConfig cfg = PhoneConfig.get();
        if (!named || on || cfg.shopKey.isEmpty() || cfg.shopKey.equals(tried) || !cfg.shopKeyServer.equals(cfg.server)) return;
        JsonObject o = Relay.json("cashier_login");
        o.addProperty("key", cfg.shopKey);
        if (Relay.send(o)) tried = cfg.shopKey;
    }

    private static void state(JsonObject m) {
        boolean was = named, held = on;
        named = m.get("named").getAsBoolean();
        on = m.get("on").getAsBoolean();
        if (held && !on) tried = ""; // the relay lost the right on this connection: the key is shown once more
        if (on) {
            rejected = false;
            return;
        }
        ORDERS.clear();
        rejected = named && !tried.isEmpty();
        if (!was && here() && PhoneConfig.get().shopKey.isEmpty()) {
            Banner.notify(Apps.SHOP, I18n.get("uphone.cashier.title"), I18n.get("uphone.cashier.named"));
        }
        login();
    }

    private static void orders(JsonObject m) {
        List<Order> before = List.copyOf(ORDERS);
        ORDERS.clear();
        for (JsonElement e : m.getAsJsonArray("orders")) {
            JsonObject o = e.getAsJsonObject();
            int ores = o.get("ores").isJsonNull() ? 0 : o.get("ores").getAsInt();
            ORDERS.add(new Order(o.get("nick").getAsString(), o.get("item").getAsString(), ores));
        }
        if (!here()) return;
        ORDERS.stream().filter(o -> !before.contains(o)).reduce((a, b) -> b).ifPresent(o ->
                Banner.notify(Apps.SHOP, I18n.get("uphone.cashier.title"), I18n.get("uphone.cashier.new_order", o.nick())));
    }

    public static void answer(Order order, boolean grant) {
        JsonObject o = Relay.json("cashier_answer");
        o.addProperty("nick", order.nick());
        o.addProperty("item", order.item());
        o.addProperty("ok", grant);
        if (Relay.send(o)) ORDERS.remove(order);
    }

    // ---- the seller ----

    public static Post post() {
        return post;
    }

    /** Names a player; the relay answers with their key. */
    public static boolean name(String nick) {
        JsonObject o = Relay.json("cashier_set");
        o.addProperty("nick", nick);
        return Relay.send(o);
    }

    /** A price for ore alone; null takes it back to the usual one. The cashier and the seller may both send it. */
    public static boolean setPrice(String item, Integer money) {
        JsonObject o = Relay.json("place_price");
        o.addProperty("place", "spm");
        o.addProperty("item", item);
        o.add("price", money == null ? com.google.gson.JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(money));
        return Relay.send(o);
    }

    public static boolean revoke() {
        dropKey();
        return Relay.send(Relay.json("cashier_revoke"));
    }

    public static boolean setRate(int money) {
        JsonObject o = Relay.json("cashier_rate");
        o.addProperty("rate", money);
        return Relay.send(o);
    }

    /** The key just made, or empty. */
    public static String madeKey() {
        return made;
    }

    public static String madeFor() {
        return madeFor;
    }

    public static void dropKey() {
        madeFor = made = "";
    }
}
