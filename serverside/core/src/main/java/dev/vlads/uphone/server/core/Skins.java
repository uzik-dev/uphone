package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.security.SecureRandom;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The skins app: hearts, reviews by those the artist gave a code to, and whether orders are taken. */
final class Skins {
    /** The same ids as server/src/skins.js and the mod's skins.json. */
    static final Set<String> WORKS = Set.of("demo_sakura", "demo_cosmo", "demo_elf", "demo_mage", "demo_bow", "demo_santa");
    private static final int MAX_REVIEW = 200, REVIEWS_PER_WORK = 8, MAX_REVIEWS = 120, MAX_OPEN_CODES = 100;
    private static final int CODE_TRIES_PER_HOUR = 10, HEARTS_PER_HOUR = 60, REVIEWS_KEPT = 500;
    private static final long HOUR = 3_600_000;
    /** No 0/O, 1/I/L: the code is read from a chat and typed. */
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private final Hub hub;
    private final SecureRandom random = new SecureRandom();

    Skins(Hub hub) {
        this.hub = hub;
    }

    private JsonObject state(Session s) {
        JsonObject likes = new JsonObject();
        JsonArray mine = new JsonArray();
        hub.state.skinLikes.forEach((work, who) -> {
            if (who.isEmpty()) return;
            likes.addProperty(work, who.size());
            if (who.contains(s.key)) mine.add(work);
        });
        JsonArray reviews = new JsonArray();
        java.util.Map<String, Integer> perWork = new java.util.HashMap<>();
        List<State.Review> all = hub.state.reviews;
        for (int i = all.size() - 1; i >= 0 && reviews.size() < MAX_REVIEWS; i--) {
            State.Review r = all.get(i);
            if (perWork.merge(r.work, 1, Integer::sum) > REVIEWS_PER_WORK) continue;
            JsonObject o = new JsonObject();
            o.addProperty("id", r.id);
            o.addProperty("work", r.work);
            o.addProperty("nick", r.nick);
            o.addProperty("text", r.text);
            o.addProperty("ts", r.ts);
            reviews.add(o);
        }
        JsonObject o = Json.obj("skins");
        o.add("likes", likes);
        o.add("mine", mine);
        o.add("reviews", reviews);
        o.addProperty("artist", hub.isArtist(s));
        o.addProperty("orders", hub.state.skinOrders);
        o.addProperty("queue", hub.state.skinQueue);
        return o;
    }

    private void fail(Session s, String code) {
        hub.send(s, Json.of("skins_error", code));
    }

    void handle(Session s, String type, JsonObject m) {
        if (type.equals("skins_get")) {
            hub.send(s, state(s));
            return;
        }
        if (type.equals("skin_state") || type.equals("skin_review_delete")) {
            if (!hub.isArtist(s)) {
                fail(s, "not_artist");
                return;
            }
            if (type.equals("skin_state")) {
                String orders = Json.str(m, "orders", "");
                if (orders.equals("open") || orders.equals("paused")) hub.state.skinOrders = orders;
                hub.state.skinQueue = Json.within(m, "queue", 0, 99, hub.state.skinQueue);
            } else {
                Long id = Json.whole(m, "id");
                if (id != null) hub.state.reviews.removeIf(r -> r.id == id);
            }
            hub.dirty = true;
            hub.send(s, state(s));
            return;
        }
        String work = Json.str(m, "work");
        if (work == null || !WORKS.contains(work)) {
            fail(s, "bad_work");
            return;
        }
        switch (type) {
            case "skin_like" -> {
                if (hub.over("skinlike", s.key, HEARTS_PER_HOUR, HOUR)) {
                    fail(s, "slow_down");
                    return;
                }
                Set<String> who = hub.state.skinLikes.computeIfAbsent(work, k -> new LinkedHashSet<>());
                if (!who.remove(s.key)) who.add(s.key);
                hub.dirty = true;
                hub.send(s, state(s));
            }
            case "skin_code" -> {
                if (!hub.isArtist(s)) {
                    fail(s, "not_artist");
                    return;
                }
                var codes = hub.state.skinCodes;
                while (codes.size() >= MAX_OPEN_CODES) codes.remove(codes.keySet().iterator().next());
                StringBuilder code = new StringBuilder();
                for (int i = 0; i < 8; i++) code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
                State.SkinCode c = new State.SkinCode();
                c.work = work;
                c.ts = hub.now();
                codes.put(code.toString(), c);
                hub.dirty = true;
                JsonObject o = Json.obj("skin_code");
                o.addProperty("work", work);
                o.addProperty("code", code.toString());
                hub.send(s, o);
            }
            case "skin_review" -> {
                String text = Json.written(Json.str(m, "text"), MAX_REVIEW + 1, true);
                if (text.length() < 3 || text.length() > MAX_REVIEW) {
                    fail(s, "text");
                    return;
                }
                if (hub.over("skincode", s.key, CODE_TRIES_PER_HOUR, HOUR)) {
                    fail(s, "slow_down");
                    return;
                }
                String code = Json.str(m, "code", "").toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "");
                State.SkinCode c = hub.state.skinCodes.get(code);
                if (c == null || !c.work.equals(work)) {
                    fail(s, "bad_code");
                    return;
                }
                hub.state.skinCodes.remove(code);
                State.Review r = new State.Review();
                r.id = hub.nextId();
                r.ts = hub.now();
                r.work = work;
                r.nick = s.nick;
                r.text = text;
                hub.state.reviews.add(r);
                while (hub.state.reviews.size() > REVIEWS_KEPT) hub.state.reviews.removeFirst();
                JsonObject o = state(s);
                o.addProperty("reviewed", work);
                hub.send(s, o);
            }
            default -> fail(s, "bad_work");
        }
    }
}
