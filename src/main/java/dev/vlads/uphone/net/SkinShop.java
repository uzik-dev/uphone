package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the relay knows of the skins app: hearts, reviews, and the artist's notice of orders and the queue. The works
 * themselves ship inside the mod, so without a network the showcase still works.
 */
public final class SkinShop {
    public record Review(int id, String work, String nick, String text, long ts) {
    }

    private static Map<String, Integer> likes = new HashMap<>();
    private static Set<String> mine = new HashSet<>();
    private static List<Review> reviews = List.of();
    private static boolean artist;
    private static String orders = "", error = "", code = "", codeFor = "";
    private static int queue = -1;
    private static long answeredAt;
    private static String reviewed = "";

    private SkinShop() {
    }

    public static void init() {
        Models.init();
        Messenger.HANDLERS.put("skins", SkinShop::read);
        Messenger.HANDLERS.put("skins_error", m -> error = m.get("code").getAsString());
        Messenger.HANDLERS.put("skin_code", m -> {
            codeFor = m.get("work").getAsString();
            code = m.get("code").getAsString();
        });
    }

    /** Another server: its hearts, reviews and rights are not this one's. */
    static void forget() {
        likes = new HashMap<>();
        mine = new HashSet<>();
        reviews = List.of();
        artist = false;
        orders = error = code = codeFor = reviewed = "";
        queue = -1;
        answeredAt = 0;
    }

    private static void read(JsonObject m) {
        Map<String, Integer> counts = new HashMap<>();
        for (var e : m.getAsJsonObject("likes").entrySet()) counts.put(e.getKey(), e.getValue().getAsInt());
        Set<String> own = new HashSet<>();
        for (JsonElement e : m.getAsJsonArray("mine")) own.add(e.getAsString());
        List<Review> got = new ArrayList<>();
        for (JsonElement e : m.getAsJsonArray("reviews")) {
            JsonObject r = e.getAsJsonObject();
            got.add(new Review(r.get("id").getAsInt(), r.get("work").getAsString(), r.get("nick").getAsString(),
                    r.get("text").getAsString(), r.get("ts").getAsLong()));
        }
        likes = counts;
        mine = own;
        reviews = got;
        artist = m.get("artist").getAsBoolean();
        orders = m.get("orders").getAsString();
        queue = m.get("queue").getAsInt();
        answeredAt = System.currentTimeMillis();
        if (m.has("reviewed")) reviewed = m.get("reviewed").getAsString();
    }

    /** True once the relay has answered: until then there are no counts to show. */
    public static boolean known() {
        return answeredAt > 0;
    }

    /** The work whose review the relay has just taken, once; empty when there was none. */
    public static String takeReviewed() {
        String r = reviewed;
        reviewed = "";
        return r;
    }

    public static int likes(String work) {
        return likes.getOrDefault(work, 0);
    }

    public static boolean liked(String work) {
        return mine.contains(work);
    }

    public static List<Review> reviews(String work) {
        return reviews.stream().filter(r -> r.work.equals(work)).toList();
    }

    public static boolean artist() {
        return artist;
    }

    /** "open", "paused", or empty where the artist has set nothing. */
    public static String orders() {
        return orders;
    }

    /** How many wait, or -1 where the artist has not said. */
    public static int queue() {
        return queue;
    }

    /** The last refusal, once; empty when there was none. */
    public static String takeError() {
        String e = error;
        error = "";
        return e;
    }

    /** The code just made for this work, or empty. */
    public static String code(String work) {
        return work.equals(codeFor) ? code : "";
    }

    private static boolean send(JsonObject o) {
        return Relay.status() == Relay.Status.ONLINE && Relay.send(o);
    }

    private static JsonObject frame(String type, String work) {
        JsonObject o = Relay.json(type);
        o.addProperty("work", work);
        return o;
    }

    public static boolean refresh() {
        return send(Relay.json("skins_get"));
    }

    public static boolean like(String work) {
        return send(frame("skin_like", work));
    }

    public static boolean makeCode(String work) {
        code = codeFor = ""; // else the last one would be taken for the new one
        return send(frame("skin_code", work));
    }

    public static boolean review(String work, String reviewCode, String text) {
        JsonObject o = frame("skin_review", work);
        o.addProperty("code", reviewCode);
        o.addProperty("text", text);
        return send(o);
    }

    public static boolean removeReview(int id) {
        JsonObject o = Relay.json("skin_review_delete");
        o.addProperty("id", id);
        return send(o);
    }

    public static boolean notice(String newOrders, int newQueue) {
        JsonObject o = Relay.json("skin_state");
        o.addProperty("orders", newOrders);
        o.addProperty("queue", newQueue);
        return send(o);
    }
}
