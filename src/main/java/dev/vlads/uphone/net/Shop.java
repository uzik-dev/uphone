package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.PhoneStyle;
import dev.vlads.uphone.ui.Stickers;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cases, charms, headphones, stickers and phone numbers sold for the game money of NeftGames. The buyer confirms a /pay to the seller; the
 * seller's mod reads the server's line about the money and tells the relay, which unlocks the item. An item is "c"
 * (case) or "h" (charm) and its number in {@code PhoneStyle}, "e" and a number in {@code ui.Buds}, "s" and a sticker's
 * number, or "n" and the digits of a phone number for sale
 * ({@link Numbers}). "m" and digits is another player's number: that money goes to its owner, whose mod
 * reports it the same way. The seller also changes prices, takes cases out of the shop, makes numbers to sell and
 * approves players' own cases ({@link Personal}). Game thread.
 */
public final class Shop {
    /** The author's nick: the one who is paid, and the only one the relay takes unlocks from. */
    public static final String SELLER = "UZIK";
    private static final String SERVER = "neft.games";
    /** A server with no /pay, where orders are paid with diamond ore handed over to the {@link Cashier}. */
    private static final String ORE_SERVER = "spm.spworlds.ru";
    /** A case with a picture approved for one player; its price is theirs. */
    public static final String PERSONAL = "c23";
    /** The same for a charm. */
    public static final String CUSTOM_CHARM = "h22";
    /** A sticker with the buyer's own picture: priced when the seller approves it. */
    public static final String CUSTOM_STICKER = "s99";
    private static final int MAX_PRICE = 1_000_000;

    /**
     * A purchase that is waiting for the seller to see the money; {@code price} is 0 while the relay has not said.
     * {@code away} is one asked for from another server: nothing is paid, the seller hands it over or not. With
     * {@code ores} above 0 it is one for ore, which the cashier may hand over too.
     */
    public record Order(String nick, String item, int price, boolean away, int ores) {
        public Order(String nick, String item) {
            this(nick, item, 0, false, 0);
        }
    }

    /**
     * The server's line about money received, alone on its line so that nothing typed in chat can pass for it:
     * " - Nick отправил вам 300.00 нефтей. Сообщение: uphone c7".
     */
    private static final String MONEY = "(?m)^[\\s◆•\\-]*(?:Игрок )?([A-Za-z0-9_]{1,16}) отправила? вам "
            + "([0-9][0-9 \\u00a0.,]*) нефт[а-яё]*\\.?";
    private static final Pattern PAID = Pattern.compile(MONEY
            + " *Сообщение: *uphone ([chpes][0-9]{1,2}|[nm][0-9]{1,15}|u1)\\s*$");
    /** The same line with any message or none, for the {@link Wallet}. */
    static final Pattern RECEIVED = Pattern.compile(MONEY + "(?: *Сообщение: *([^\\n]*?))?\\s*$");
    /** A cool number as it was paid for before numbers grew to eight digits: the relay takes it for the longer one. */
    private static final Pattern OLD_COOL = Pattern.compile("n([1-9])\\1{6}");
    /** Built in, for a relay that does not list them all: nothing that is sold ever turns free. */
    private static final Map<String, Integer> BUILT_IN = new HashMap<>();
    private static final Map<String, Integer> PRICES = new HashMap<>();
    /** What the relay in use sells; null until it says. An older one cannot unlock what it does not know. */
    private static Set<String> sold;
    /** Taken out of the shop by the seller; whoever bought one keeps it. */
    private static final Set<String> GONE = new HashSet<>();
    /** Taken out of the shop for good, whatever the relay says: the star, sun and moon halves, since only the hearts and the cat halves are left as pairs. Whoever bought one keeps it. */
    private static final Set<String> RETIRED = Set.of("h23", "h24", "h25", "h26");
    /** Numbers the seller made, on top of the nine of one digit. */
    private static final Set<String> EXTRA = new HashSet<>();
    private static final List<Order> ORDERS = new ArrayList<>();
    /** The relay takes orders without money: the seller's phone can tell them from paid ones. */
    private static boolean takesRequests;
    /** When the money for an item was last sent: a double click must not pay twice. */
    private static final Map<String, Long> SENT = new HashMap<>();
    private static final long AGAIN_MS = 15_000;
    /** The number the relay was asked for: its money goes once the relay answers, if that is soon. */
    private static String asked = "";
    private static long askedAt;
    private static String askedCommand = "";
    private static final long CONFIRM_MS = 10_000;

    static {
        for (int i : new int[]{3, 4, 5}) BUILT_IN.put("c" + i, 100); // plain colours
        for (int i : new int[]{6, 7, 8, 10, 11, 12}) BUILT_IN.put("c" + i, 250);
        for (int i : new int[]{9, 13, 14, 15, 16, 17}) BUILT_IN.put("c" + i, 350);
        for (int i = 18; i <= 21; i++) BUILT_IN.put("c" + i, 400); // hand-made designs
        BUILT_IN.put("c22", 500); // the buyer's own picture
        BUILT_IN.put("p4", 750); // phones: UPhone 18, UPhone Duo, Samsuzh Flip
        BUILT_IN.put("p5", 1500);
        BUILT_IN.put("p6", 1000);
        for (int i = 3; i <= 14; i++) BUILT_IN.put("h" + i, 150);
        for (int i : new int[]{15, 16, 17, 20, 21, 27, 28}) BUILT_IN.put("h" + i, 200); // New Year ones, halves of a heart, the cat halves
        for (int i : new int[]{18, 19}) BUILT_IN.put("h" + i, 300); // the rare ones
        for (int i = 23; i <= 26; i++) BUILT_IN.put("h" + i, 200); // star, sun and moon halves (h22 is the picture charm)
        BUILT_IN.put("e2", 250); // headphones: e1, the wired pair, is free
        BUILT_IN.put("e6", 150);
        BUILT_IN.put("e3", 500);
        BUILT_IN.put("e4", 250);
        BUILT_IN.put("e5", 200);
        for (int i = 1; i <= Stickers.COUNT; i++) BUILT_IN.put("s" + i, 50); // stickers
        for (int i = 1; i <= 9; i++) BUILT_IN.put("n" + String.valueOf(i).repeat(Numbers.DIGITS), 750);
        PRICES.putAll(BUILT_IN);
    }

    private Shop() {
    }

    public static void init() {
        Messenger.HANDLERS.put("owned", Shop::owned);
        Messenger.HANDLERS.put("shop", Shop::readShop);
        Messenger.HANDLERS.put("gift", m -> Banner.notify(Apps.SETTINGS, I18n.get("uphone.shop.title"),
                I18n.get("uphone.shop.gift_got", m.get("from").getAsString())));
        Messenger.HANDLERS.put("gift_sent", m -> Banner.notify(Apps.SETTINGS, I18n.get("uphone.shop.title"),
                I18n.get("uphone.shop.gift_sent", m.get("to").getAsString())));
        Cashier.init();
        Announce.init();
        Messenger.HANDLERS.put("shop_error", m -> Banner.notify(Apps.SETTINGS,
                I18n.get(seller() ? "uphone.admin.title" : "uphone.shop.title"),
                I18n.get("uphone.admin.error." + m.get("code").getAsString())));
        Personal.init();
        Messenger.HANDLERS.put("orders", m -> readOrders(m.getAsJsonArray("orders")));
        Messenger.HANDLERS.put("paid_ok", Shop::reported);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !onShopServer()) return;
            read(message.getString());
            Wallet.received(message.getString());
        });
        // A payment of the player's own, typed or confirmed on the phone.
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (onShopServer()) Wallet.sent(command);
        });
    }

    private static String nick() {
        return Minecraft.getInstance().getUser().getName();
    }

    public static boolean seller() {
        return SELLER.equalsIgnoreCase(nick());
    }

    /** Money can only be sent where the seller plays: elsewhere the same nick is a stranger. */
    public static boolean onShopServer() {
        return on(SERVER);
    }

    public static boolean onOreServer() {
        return on(ORE_SERVER);
    }

    /**
     * Things are sold only on the two servers of the shop (NeftGames, where money is sent, and SPMini, where it is ore);
     * everywhere else, and out of any server, every case, charm, sticker and pair of buds is free to wear.
     */
    public static boolean sellsHere() {
        return onShopServer() || onOreServer();
    }

    private static String hostOf, host;

    private static boolean on(String domain) {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        if (server == null) return false;
        if (!server.ip.equals(hostOf)) { // asked for every tick and frame, so the address is taken apart once
            host = server.ip.toLowerCase(Locale.ROOT).replaceFirst(":[0-9]*$", "").replaceFirst("\\.$", "");
            hostOf = server.ip;
        }
        return host.equals(domain) || host.endsWith("." + domain);
    }

    public static int price(String item) {
        return market(item) ? Numbers.MARKET_PRICE : PRICES.getOrDefault(item, 0);
    }

    /** Money for it would be taken note of: the relay in use knows the item. */
    public static boolean sold(String item) {
        return market(item) ? Numbers.marketAvailable() : sold == null || sold.contains(item);
    }

    /** A phone number rather than something worn. */
    private static boolean number(String item) {
        return item.startsWith("n") || market(item);
    }

    /** Another player's number, paid to them. */
    private static boolean market(String item) {
        return item.startsWith("m");
    }

    /** Whether that player is on this server, so that money sent now reaches them. */
    public static boolean here(String nick) {
        var net = Minecraft.getInstance().getConnection();
        return net != null && net.getPlayerInfo(nick) != null;
    }

    public static boolean locked(String item) {
        // Everything to wear is free now. Nothing of one's own picture until it is approved, not even for the seller.
        if (item.equals(PERSONAL) && !Personal.CASE.approved()) return true;
        if (item.equals(CUSTOM_CHARM)) return !Personal.CHARM.approved();
        if (item.equals(CUSTOM_STICKER)) return !Personal.STICKER.approved();
        for (PhoneStyle.Case c : PhoneStyle.Case.values()) if (c.ownerOnly() && item.equals("c" + c.ordinal())) return !seller();
        return false; // cases, charms, stickers, buds, phones: free; numbers are spun, not bought
    }

    /** Can be put on: paid for or free, and not taken out of the shop unless it was bought before. */
    public static boolean wearable(String item) {
        return !locked(item) && shown(item);
    }

    /** Has a place in the picker. */
    public static boolean shown(String item) {
        return !GONE.contains(item) && !RETIRED.contains(item) || PhoneConfig.get().owned.contains(item);
    }

    public static boolean gone(String item) {
        return GONE.contains(item);
    }

    /** A number the seller made, so one they can take off sale. */
    public static boolean extra(String number) {
        return EXTRA.contains(number);
    }

    // The seller's own changes; the relay takes them from nobody else.

    public static boolean setPrice(String item, int price) {
        JsonObject o = Relay.json("price");
        o.addProperty("item", item);
        o.addProperty("price", Math.max(0, Math.min(MAX_PRICE, price)));
        return Relay.send(o);
    }

    public static boolean hide(String item, boolean on) {
        JsonObject o = Relay.json("hide");
        o.addProperty("item", item);
        o.addProperty("on", on);
        return Relay.send(o);
    }

    public static boolean addNumber(String number, int price) {
        JsonObject o = Relay.json("number_add");
        o.addProperty("num", number);
        o.addProperty("price", price);
        return Relay.send(o);
    }

    /** The seller gives a player a number for nothing: it must be free; the one they had is let go. */
    public static boolean giveNumber(String nick, String number) {
        JsonObject o = Relay.json("number_give");
        o.addProperty("nick", nick);
        o.addProperty("num", number);
        return Relay.send(o);
    }

    public static boolean removeNumber(String number) {
        JsonObject o = Relay.json("number_del");
        o.addProperty("num", number);
        return Relay.send(o);
    }

    /** Money for it means something: it has a price, or it is somebody's own case with a price of its own. */
    private static boolean known(String item) {
        return item.equals(PERSONAL) || item.equals(CUSTOM_CHARM) || item.equals(CUSTOM_STICKER) || item.equals(Dark.TOPUP)
                || price(item) > 0 || OLD_COOL.matcher(item).matches();
    }

    public static boolean ordered(String item) {
        if (market(item)) return SENT.containsKey(item); // the relay keeps no order of these
        // Where money can be sent only an order with money counts as sent, elsewhere only a request, and where the
        // cashier takes ore only a request that the cashier sees.
        return ORDERS.stream().anyMatch(o -> o.item().equals(item) && o.nick().equalsIgnoreCase(nick())
                && o.away() != onShopServer() && (!Cashier.byOre() || o.ores() > 0));
    }

    /** On another server, where no money can reach the seller, things are only asked for. */
    public static boolean requests() {
        return Cashier.byOre();
    }

    /** The player pressed "order" on another server. */
    public static boolean request(String item) {
        if (!requests() || number(item) || !locked(item) || !sold(item) || price(item) <= 0 || GONE.contains(item)
                || ordered(item) || Relay.status() != Relay.Status.ONLINE) return false;
        JsonObject o = Relay.json("buy");
        o.addProperty("item", item);
        o.addProperty("away", true);
        boolean ore = Cashier.byOre();
        if (ore) o.addProperty("place", "spm");
        if (!Relay.send(o)) return false;
        ORDERS.removeIf(x -> x.item().equals(item) && x.nick().equalsIgnoreCase(nick()));
        ORDERS.add(new Order(nick(), item, 0, true, ore ? Cashier.oresOf(item) : 0));
        return true;
    }

    /** The command that pays for an item, without the slash. */
    public static String command(String item) {
        Numbers.Listing l = market(item) ? Numbers.listing(item.substring(1)) : null;
        return "pay " + (l == null ? SELLER : l.nick()) + " " + price(item) + " uphone " + item;
    }

    /** What can be bought as a gift for another player: priced things of the shop, in the order of their names. */
    public static List<String> giftable() {
        List<String> out = new ArrayList<>();
        for (var e : PRICES.entrySet()) {
            String item = e.getKey();
            if (e.getValue() > 0 && item.matches("[chpes][0-9]{1,2}") && !item.equals(PERSONAL) && !item.equals(CUSTOM_CHARM)
                    && !item.equals(CUSTOM_STICKER) && sold(item) && !GONE.contains(item)) out.add(item);
        }
        out.sort(java.util.Comparator.comparing((String s) -> s.charAt(0)).thenComparingInt(s -> Integer.parseInt(s.substring(1))));
        return out;
    }

    /** The player pressed "pay": the order is noted and the money sent in their name. */
    public static boolean pay(String item) {
        return pay(item, "");
    }

    /** The same for a gift: the relay gives the item to {@code gift} once the money is seen ("" is for oneself). */
    public static boolean pay(String item, String gift) {
        if (!gift.isEmpty() && (!Relay.gifts() || number(item) || item.equals(PERSONAL) || item.equals(CUSTOM_CHARM)
                || item.equals(CUSTOM_STICKER) || gift.equalsIgnoreCase(nick()))) return false;
        var net = Minecraft.getInstance().getConnection();
        if (net == null || !onShopServer() || !locked(item) || !sold(item) || price(item) <= 0 || GONE.contains(item)
                || Relay.status() != Relay.Status.ONLINE) return false;
        Numbers.Listing l = market(item) ? Numbers.listing(item.substring(1)) : null;
        if (market(item)) {
            if (l == null || l.reserved() || l.nick().equalsIgnoreCase(nick()) || !here(l.nick())) return false;
        } else if (number(item) && Numbers.state(item.substring(1)) != Numbers.State.FREE) {
            return false;
        }
        if (System.currentTimeMillis() - SENT.getOrDefault(item, 0L) < AGAIN_MS) return false;
        JsonObject o = Relay.json("buy");
        o.addProperty("item", item);
        if (l != null) o.addProperty("to", l.nick()); // the relay holds it only if they still own it
        if (!gift.isEmpty()) o.addProperty("gift", gift);
        if (!Relay.send(o)) return false;
        SENT.put(item, System.currentTimeMillis());
        if (number(item)) { // there is one of it: no money until the relay says it is still there
            asked = item;
            askedCommand = command(item); // as shown when the button was pressed
            askedAt = System.currentTimeMillis();
            return true;
        }
        ORDERS.add(new Order(nick(), item));
        net.sendCommand(command(item));
        return true;
    }

    /** The relay holds that number for us: now the money goes. */
    static void confirmed(String item) {
        if (!item.equals(asked) || System.currentTimeMillis() - askedAt > CONFIRM_MS) return;
        asked = "";
        var net = Minecraft.getInstance().getConnection();
        if (net == null || !onShopServer() || !locked(item)) return;
        if (!market(item) && !ordered(item)) ORDERS.add(new Order(nick(), item));
        net.sendCommand(askedCommand);
    }

    /** The relay would not hold it: nothing was paid, and asking again is free. */
    static void refused(String item) {
        if (item.equals(asked)) asked = "";
        SENT.remove(item);
    }

    /** Everyone's waiting purchases; only the seller is told of others'. */
    public static List<Order> orders() {
        return List.copyOf(ORDERS);
    }

    /** The seller hands an item over, or throws the order away. */
    public static void answer(Order order, boolean grant) {
        JsonObject o = Relay.json(grant ? "grant" : "dismiss");
        o.addProperty("nick", order.nick());
        o.addProperty("item", order.item());
        if (Relay.send(o)) ORDERS.remove(order);
    }

    // The seller's side: money seen in chat is kept until the relay has taken note, also over a restart.

    private static void read(String text) {
        Matcher m = PAID.matcher(text.replaceAll("§.", ""));
        while (m.find()) {
            double money = amount(m.group(2));
            if (money < 0) continue;
            // Nothing of that name is sold; money for the shop's items is only the seller's to report.
            if (!known(m.group(3)) || !seller() && !market(m.group(3))) continue;
            String line = m.group(1) + " " + m.group(3) + " " + (int) Math.min(money, 1_000_000);
            // Tells a second payment from a resent report, where paying twice is not the same as paying once.
            if (market(m.group(3)) || m.group(3).equals(Dark.TOPUP)) line += " " + System.currentTimeMillis();
            PhoneConfig.get().paid.add(line);
            PhoneConfig.get().save();
            report(line);
        }
    }

    /** The sum of a money line ("1,500.00", "1 500", "2,5"), or -1 when it is not a number. */
    static double amount(String text) {
        String sum = text.replace(" ", "").replace(" ", "");
        sum = sum.contains(".") ? sum.replace(",", "") : sum.replace(',', '.');
        try {
            return Double.parseDouble(sum);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void report(String line) {
        String[] part = line.split(" ");
        if (part.length < 3) return;
        JsonObject o = Relay.json("paid");
        o.addProperty("from", part[0]);
        o.addProperty("item", part[1]);
        o.addProperty("sum", Integer.parseInt(part[2]));
        if (part.length > 3) o.addProperty("id", part[3]);
        Relay.send(o);
    }

    private static void reported(JsonObject m) {
        String start = m.get("from").getAsString() + " " + m.get("item").getAsString() + " ";
        String end = m.has("id") ? " " + m.get("id").getAsString() : "";
        if (PhoneConfig.get().paid.removeIf(line -> line.startsWith(start) && line.endsWith(end))) PhoneConfig.get().save();
    }

    /** Another line: what the shop of the old one said is not the new one's. What was bought stays. */
    static void forget() {
        PRICES.clear();
        PRICES.putAll(BUILT_IN);
        sold = null;
        GONE.clear();
        EXTRA.clear();
        ORDERS.clear();
        SENT.clear();
        asked = "";
        takesRequests = false;
        Cashier.reset();
        Personal.CASE.forget();
        Personal.CHARM.forget();
        Personal.STICKER.forget();
    }

    /** Logged in. */
    static void welcome(JsonObject m) {
        asked = "";
        Cashier.reset();
        takesRequests = m.has("requests") && m.get("requests").getAsBoolean();
        if (!m.has("shop")) return; // an older relay
        readShop(m);
        keep(m.getAsJsonArray("owned"));
        readOrders(m.getAsJsonArray("orders"));
        if (PhoneConfig.get().paid.removeIf(line -> line.split(" ").length < 3 || !known(line.split(" ")[1]))) {
            PhoneConfig.get().save();
        }
        PhoneConfig.get().paid.stream().limit(20).toList().forEach(Shop::report);
    }

    /** The shop as the relay has it now: at login, and whenever the seller changes it. */
    private static void readShop(JsonObject m) {
        PRICES.clear();
        PRICES.putAll(BUILT_IN);
        sold = new HashSet<>();
        for (var e : m.getAsJsonObject("shop").entrySet()) {
            PRICES.put(e.getKey(), e.getValue().getAsInt());
            sold.add(e.getKey());
        }
        GONE.clear();
        if (m.has("gone")) for (JsonElement e : m.getAsJsonArray("gone")) GONE.add(e.getAsString());
        EXTRA.clear();
        if (m.has("extra")) for (JsonElement e : m.getAsJsonArray("extra")) EXTRA.add(e.getAsString());
        Personal.read(m);
        Cashier.read(m);
    }

    private static void keep(JsonArray items) {
        PhoneConfig cfg = PhoneConfig.get();
        cfg.owned.clear();
        for (JsonElement e : items) cfg.owned.add(e.getAsString());
        cfg.save();
    }

    private static void owned(JsonObject m) {
        keep(m.getAsJsonArray("items"));
        if (m.has("fresh")) Banner.notify(Apps.SETTINGS, I18n.get("uphone.shop.title"), I18n.get("uphone.shop.unlocked"));
    }

    private static void readOrders(JsonArray orders) {
        List<Order> before = List.copyOf(ORDERS);
        ORDERS.clear();
        for (JsonElement e : orders) {
            JsonObject o = e.getAsJsonObject();
            int price = o.has("price") && !o.get("price").isJsonNull() ? o.get("price").getAsInt() : 0;
            boolean away = o.has("away") && !o.get("away").isJsonNull() && o.get("away").getAsInt() == 1;
            int ores = o.has("ores") && !o.get("ores").isJsonNull() ? o.get("ores").getAsInt() : 0;
            ORDERS.add(new Order(o.get("nick").getAsString(), o.get("item").getAsString(), price, away, ores));
        }
        // Nobody pays for these in chat, so the seller would not notice one otherwise.
        if (!seller()) return;
        ORDERS.stream().filter(o -> o.away() && !before.contains(o)).reduce((a, b) -> b).ifPresent(o ->
                Banner.notify(Apps.SETTINGS, I18n.get("uphone.admin.title"), I18n.get("uphone.shop.new_request", o.nick())));
    }
}
