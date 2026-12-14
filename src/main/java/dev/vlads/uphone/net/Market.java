package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The marketplace as the phone knows it: listings, auctions and the reviews of deals, all kept by the relay, which holds
 * no money and no items. What comes in is other players' writing and is read with care. Game thread only.
 */
public final class Market {
    public static final int MAX_TITLE = 40, MAX_TEXT = 200, MAX_REVIEW = 140, MAX_SUM = 100_000_000;
    private static final int MAX_ROWS = 600;
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{1,16}");

    /** A review of one deal: {@code id} is the listing it was about, {@code from} the buyer who wrote it. */
    public record Review(long id, String from, int stars, String text, long ts) {
    }

    /**
     * A listing or an auction. {@code ends} is when an open auction ends by this computer's clock, else 0;
     * {@code sold} says a finished one went to someone, and {@code buyer} to whom, empty also when that player is not to be
     * shown; {@code offer} is who the seller named and has not answered yet, known to the two alone.
     * {@code rating} and {@code reviews} are the seller's.
     */
    public record Listing(long id, String from, String title, String text, int price, String item, boolean auction,
                          long ends, int bid, String bidder, int bids, String buyer, boolean done, long ts,
                          float rating, int reviews, Review review, boolean sold, String offer, boolean service) {
        /** What the thing costs now, or went for. */
        public int sum() {
            return auction && bids > 0 ? bid : price;
        }

        /** The least that can be bid. */
        public int minBid() {
            return bids > 0 ? bid + 1 : price;
        }

        public boolean mine() {
            return from.equalsIgnoreCase(Messenger.me());
        }

        public boolean bought() {
            return done && buyer.equalsIgnoreCase(Messenger.me());
        }

        /** The seller says this player bought it, and waits for a yes or a no. */
        public boolean offered() {
            return !done && offer.equalsIgnoreCase(Messenger.me());
        }
    }

    /** What this player has not heard of: kind "sold", "unsold", "won", "offer" or "confirmed", and the other one in it. */
    public record News(long id, String kind, String title, int sum, String nick) {
    }

    public interface Events {
        void posted(String nonce);

        /** The relay refused something; {@code nonce} is set when it was a new listing. */
        void failed(String code, String nonce);

        void news(List<News> news);
    }

    private static final List<Listing> LIST = new ArrayList<>();
    private static boolean mine, more, loaded;
    /** When a page was asked for; 0 once it came. */
    private static long askedAt;

    private static long openId;
    private static Listing open;
    private static boolean gone;

    private static String seller = "";
    private static final List<Review> REVIEWS = new ArrayList<>();
    private static float rating;
    private static int reviews;
    private static boolean sellerMore, sellerLoaded;
    private static long sellerAskedAt;

    private static boolean newsAsked;
    private static Events events;

    private Market() {
    }

    public static void init(Events listener) {
        events = listener;
        Messenger.HANDLERS.put("market", Market::onList);
        Messenger.HANDLERS.put("market_item", m -> {
            if (m.get("item") instanceof JsonObject o) update(read(o));
        });
        Messenger.HANDLERS.put("market_posted", m -> {
            if (m.get("item") instanceof JsonObject o) {
                Listing l = read(o);
                LIST.removeIf(x -> x.id == l.id);
                LIST.addFirst(l);
            }
            events.posted(str(m, "nonce", 40));
        });
        Messenger.HANDLERS.put("market_deal", m -> {
            // A service was ordered: it stays up, and the order is a deal of its own, shown instead of it.
            if (!(m.get("item") instanceof JsonObject o)) return;
            Listing l = read(o);
            if (mine) {
                LIST.removeIf(x -> x.id == l.id);
                LIST.addFirst(l);
            }
            if (openId == whole(m, "from")) {
                openId = l.id;
                open = l;
            }
        });
        Messenger.HANDLERS.put("market_gone", m -> {
            long id = whole(m, "id");
            LIST.removeIf(x -> x.id == id);
            if (id == openId) {
                open = null;
                gone = true;
            }
        });
        Messenger.HANDLERS.put("market_error", m -> events.failed(str(m, "code", 20), str(m, "nonce", 40)));
        Messenger.HANDLERS.put("market_seller", Market::onSeller);
        Messenger.HANDLERS.put("market_review_gone", m -> {
            long id = whole(m, "id");
            if (REVIEWS.removeIf(r -> r.id == id)) showSeller(seller); // the average changed
            if (id == openId) refresh();
        });
        Messenger.HANDLERS.put("market_news", m -> {
            List<News> list = new ArrayList<>();
            if (m.get("items") instanceof com.google.gson.JsonArray items) {
                for (JsonElement e : items) {
                    if (!(e instanceof JsonObject o) || list.size() >= 20) continue;
                    list.add(new News(whole(o, "id"), str(o, "kind", 10), str(o, "title", MAX_TITLE), money(o, "sum"), nick(o, "nick")));
                }
            }
            if (!list.isEmpty()) events.news(list);
        });
    }

    /** Called every tick: after each login the phone asks for the deals it has not heard of. */
    public static void tick() {
        if (!Relay.market()) newsAsked = false;
        else if (!newsAsked) newsAsked = Relay.send(Relay.json("market_news"));
    }

    // ---- the list ----

    /** Forgets the list, to be read anew: all the open listings, or "mine". */
    public static void reload(boolean own) {
        mine = own;
        LIST.clear();
        loaded = more = false;
        askedAt = 0;
    }

    /** Asks again on the next tick, keeping what is shown meanwhile. */
    public static void stale() {
        loaded = false;
        askedAt = 0;
    }

    /** Asks for the listings older than that one, or for the newest with 0. */
    public static void load(long before) {
        JsonObject o = Relay.json("market");
        o.addProperty("scope", mine ? "mine" : "all");
        if (before > 0) o.addProperty("before", before);
        if (Relay.send(o)) askedAt = System.currentTimeMillis();
    }

    public static boolean mine() {
        return mine;
    }

    public static boolean loaded() {
        return loaded;
    }

    public static boolean more() {
        return more;
    }

    public static long askedAt() {
        return askedAt;
    }

    /** The listings to show: those of blocked players only where this player made the deal. */
    public static List<Listing> list() {
        return LIST.stream().filter(l -> l.mine() || l.bought()
                || !Messenger.blocked(l.from) && !Messenger.hidFromMe(l.from)).toList();
    }

    /** The id of the oldest listing read, for the next page. */
    public static long last() {
        return LIST.isEmpty() ? 0 : LIST.getLast().id;
    }

    private static void onList(JsonObject m) {
        if (!str(m, "scope", 5).equals(mine ? "mine" : "all")) return;
        long before = whole(m, "before");
        askedAt = 0;
        if (before == 0) LIST.clear();
        else if (LIST.isEmpty() || LIST.getLast().id != before) return; // an answer to a list that has changed
        if (m.get("items") instanceof com.google.gson.JsonArray items) {
            for (JsonElement e : items) if (e instanceof JsonObject o && LIST.size() < MAX_ROWS) LIST.add(read(o));
        }
        more = flag(m, "more") && LIST.size() < MAX_ROWS;
        loaded = true;
    }

    // ---- one listing ----

    public static void show(Listing l) {
        openId = l.id;
        open = l;
        gone = false;
        refresh();
    }

    /** The listing on its page, or null when it is gone. */
    public static Listing open() {
        return open;
    }

    public static boolean gone() {
        return gone;
    }

    public static void refresh() {
        if (openId > 0) send("market_get", openId);
    }

    private static void update(Listing l) {
        LIST.replaceAll(x -> x.id == l.id ? l : x);
        if (l.id == openId) open = l;
    }

    // ---- a seller ----

    public static void showSeller(String nick) {
        if (!nick.equalsIgnoreCase(seller)) {
            seller = nick;
            REVIEWS.clear();
            rating = 0;
            reviews = 0;
            sellerMore = sellerLoaded = false;
        }
        loadSeller(0);
    }

    public static void loadSeller(long before) {
        JsonObject o = Relay.json("market_seller");
        o.addProperty("nick", seller);
        if (before > 0) o.addProperty("before", before);
        if (Relay.send(o)) sellerAskedAt = System.currentTimeMillis();
    }

    public static String seller() {
        return seller;
    }

    public static List<Review> reviewList() {
        return REVIEWS;
    }

    public static float sellerRating() {
        return rating;
    }

    public static int sellerReviews() {
        return reviews;
    }

    public static boolean sellerMore() {
        return sellerMore;
    }

    public static boolean sellerLoaded() {
        return sellerLoaded;
    }

    public static long sellerAskedAt() {
        return sellerAskedAt;
    }

    private static void onSeller(JsonObject m) {
        if (!str(m, "nick", 16).equalsIgnoreCase(seller)) return;
        long before = whole(m, "before");
        sellerAskedAt = 0;
        if (before == 0) REVIEWS.clear();
        else if (REVIEWS.isEmpty() || REVIEWS.getLast().id != before) return;
        if (m.get("list") instanceof com.google.gson.JsonArray list) {
            for (JsonElement e : list) {
                if (!(e instanceof JsonObject o) || REVIEWS.size() >= MAX_ROWS) continue;
                REVIEWS.add(new Review(whole(o, "id"), nick(o, "from"), stars(o), str(o, "text", MAX_REVIEW), whole(o, "ts")));
            }
        }
        rating = stars(m.get("rating"));
        reviews = (int) whole(m, "reviews");
        sellerMore = flag(m, "more") && REVIEWS.size() < MAX_ROWS;
        sellerLoaded = true;
    }

    // ---- actions ----

    /** A new listing; {@code hours} is 0 for a plain sale, else the length of an auction. */
    public static boolean post(String title, String text, int price, int hours, String item, boolean service, String nonce) {
        JsonObject o = Relay.json("market_post");
        if (service) o.addProperty("service", true);
        o.addProperty("title", title);
        o.addProperty("text", text);
        o.addProperty("price", price);
        o.addProperty("hours", hours);
        o.addProperty("item", item);
        o.addProperty("nonce", nonce);
        return Relay.send(o);
    }

    public static void bid(long id, int sum) {
        JsonObject o = Relay.json("market_bid");
        o.addProperty("id", id);
        o.addProperty("sum", sum);
        Relay.send(o);
    }

    public static void sold(long id, String buyer) {
        JsonObject o = Relay.json("market_sold");
        o.addProperty("id", id);
        o.addProperty("buyer", buyer);
        Relay.send(o);
    }

    /** Whether this player did buy what the seller says they did. */
    public static void answer(long id, boolean yes) {
        JsonObject o = Relay.json("market_answer");
        o.addProperty("id", id);
        o.addProperty("yes", yes);
        Relay.send(o);
    }

    public static void delete(long id) {
        send("market_delete", id);
    }

    public static void review(long id, int stars, String text) {
        JsonObject o = Relay.json("market_review");
        o.addProperty("id", id);
        o.addProperty("stars", stars);
        o.addProperty("text", text);
        Relay.send(o);
    }

    public static void deleteReview(long id) {
        send("market_review_delete", id);
    }

    private static void send(String type, long id) {
        JsonObject o = Relay.json(type);
        o.addProperty("id", id);
        Relay.send(o);
    }

    // ---- reading ----

    private static Listing read(JsonObject o) {
        long id = whole(o, "id"), ts = whole(o, "ts"), left = whole(o, "left");
        String buyer = nick(o, "buyer");
        Review review = null;
        if (o.get("review") instanceof JsonObject r) {
            review = new Review(id, buyer, stars(r), str(r, "text", MAX_REVIEW), ts);
        }
        return new Listing(id, nick(o, "from"), str(o, "title", MAX_TITLE), str(o, "text", MAX_TEXT), money(o, "price"),
                str(o, "item", 100), flag(o, "auction"), left > 0 ? System.currentTimeMillis() + left : 0, money(o, "bid"),
                nick(o, "bidder"), (int) whole(o, "bids"), buyer, flag(o, "done"), ts, stars(o.get("rating")),
                (int) whole(o, "reviews"), review, flag(o, "sold"), nick(o, "offer"), flag(o, "service"));
    }

    private static String str(JsonObject o, String key, int max) {
        if (!(o.get(key) instanceof JsonPrimitive p) || !p.isString()) return "";
        String s = p.getAsString().replaceAll("[\\p{Cntrl}&&[^\\n]]|§", "");
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String nick(JsonObject o, String key) {
        String s = str(o, key, 16);
        return NICK.matcher(s).matches() ? s : "";
    }

    private static long whole(JsonObject o, String key) {
        return o.get(key) instanceof JsonPrimitive p && p.isNumber() ? Math.max(0, p.getAsLong()) : 0;
    }

    private static int money(JsonObject o, String key) {
        return (int) Math.min(MAX_SUM, whole(o, key));
    }

    private static int stars(JsonObject o) {
        return (int) Math.min(5, whole(o, "stars"));
    }

    private static float stars(JsonElement e) {
        return e instanceof JsonPrimitive p && p.isNumber() ? Math.max(0, Math.min(5, p.getAsFloat())) : 0;
    }

    private static boolean flag(JsonObject o, String key) {
        return o.get(key) instanceof JsonPrimitive p && p.isBoolean() && p.getAsBoolean();
    }
}
