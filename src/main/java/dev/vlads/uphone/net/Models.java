package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.UPhone;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The 3D models of the skins app on the server: the list, and each model's bytes once asked for, kept in memory only.
 * The bytes are not checked here; whoever shows them does (apps/ModelData). Game thread.
 */
public final class Models {
    public record Item(String id, String name, String by, long ts) {
    }

    private static final int MAX_ITEMS = 64, MAX_DATA = 280_000; // characters of 200000 bytes in base64, and a little over
    private static List<Item> items = List.of();
    private static final Map<String, byte[]> CACHE = new HashMap<>();
    private static boolean can;
    private static long answeredAt;
    private static String added = "", error = "", errorOp = "";

    private Models() {
    }

    static void init() {
        Messenger.HANDLERS.put("models", guarded(Models::read));
        Messenger.HANDLERS.put("model", guarded(Models::one));
        Messenger.HANDLERS.put("model_error", guarded(m -> {
            errorOp = m.has("op") ? m.get("op").getAsString() : "";
            error = m.get("code").getAsString();
        }));
    }

    /** A server's answer of the wrong shape is noted and dropped, never thrown into the game. */
    private static java.util.function.Consumer<JsonObject> guarded(java.util.function.Consumer<JsonObject> read) {
        return m -> {
            try {
                read.accept(m);
            } catch (RuntimeException e) {
                UPhone.LOG.warn("A bad answer about 3D models", e);
            }
        };
    }

    /** Another server: nothing of the last one's models is kept. */
    static void forget() {
        items = List.of();
        CACHE.clear();
        can = false;
        answeredAt = 0;
        added = error = errorOp = "";
    }

    private static String clean(String s) {
        String t = s.replaceAll("[\\x00-\\x1f\\x7f§\\u2028-\\u202e\\u2066-\\u2069]", " ").strip();
        return t.length() > 40 ? t.substring(0, 40) : t;
    }

    private static void read(JsonObject m) {
        List<Item> got = new ArrayList<>();
        for (JsonElement e : m.getAsJsonArray("items")) {
            if (got.size() >= MAX_ITEMS) break;
            JsonObject o = e.getAsJsonObject();
            String id = o.get("id").getAsString();
            if (id.isEmpty() || id.length() > 64) continue;
            got.add(new Item(id, clean(o.get("name").getAsString()), clean(o.get("by").getAsString()), o.get("ts").getAsLong()));
        }
        can = m.has("can") && m.get("can").getAsBoolean();
        items = got;
        CACHE.keySet().retainAll(got.stream().map(Item::id).toList());
        answeredAt = System.currentTimeMillis();
        if (m.has("added")) added = m.get("added").getAsString();
    }

    private static void one(JsonObject m) {
        String id = m.get("id").getAsString(), data = m.get("data").getAsString();
        if (id.length() > 64 || data.length() > MAX_DATA || items.stream().noneMatch(i -> i.id.equals(id))) return;
        CACHE.put(id, Base64.getDecoder().decode(data));
    }

    public static List<Item> items() {
        return items;
    }

    /** May upload and delete: the server's word. */
    public static boolean can() {
        return can;
    }

    /** When the list last came; 0 while it never has. */
    public static long answeredAt() {
        return answeredAt;
    }

    /** The model's bytes if they have come. */
    public static byte[] data(String id) {
        return CACHE.get(id);
    }

    /** The id of the model the server has just taken, once; empty when there was none. */
    public static String takeAdded() {
        String a = added;
        added = "";
        return a;
    }

    /** The last refusal as {code, what was asked}, once; null when there was none. */
    public static String[] takeError() {
        if (error.isEmpty()) return null;
        String[] e = {error, errorOp};
        error = errorOp = "";
        return e;
    }

    private static boolean send(JsonObject o) {
        return Relay.status() == Relay.Status.ONLINE && Relay.send(o);
    }

    private static JsonObject frame(String type, String id) {
        JsonObject o = Relay.json(type);
        o.addProperty("id", id);
        return o;
    }

    public static boolean list() {
        return send(Relay.json("models_list"));
    }

    public static boolean get(String id) {
        return send(frame("model_get", id));
    }

    public static boolean delete(String id) {
        return send(frame("model_delete", id));
    }

    public static boolean put(String name, byte[] model) {
        JsonObject o = Relay.json("model_put");
        o.addProperty("name", name);
        o.addProperty("data", Base64.getEncoder().encodeToString(model));
        return send(o);
    }
}
