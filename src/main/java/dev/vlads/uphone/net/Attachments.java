package dev.vlads.uphone.net;

import com.google.gson.JsonObject;

import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Photos and voice messages of the chats, fetched from the relay when first shown and kept for the session. */
public final class Attachments {
    private static final int KEEP = 60;
    private static final Map<String, byte[]> DATA = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) {
            return size() > KEEP;
        }
    };
    /** When each id was asked for; asked again if nothing came back, as the relay drops frames when it is busy. */
    private static final Map<String, Long> ASKED = new HashMap<>();

    private static final java.util.Set<String> GONE = new java.util.HashSet<>();

    private Attachments() {
    }

    public static void init() {
        Messenger.HANDLERS.put("media", Attachments::handle);
    }

    /** The bytes, or null while they are on their way (the first call asks for them). Game thread. */
    public static byte[] get(String id) {
        byte[] data = DATA.get(id);
        if (data == null && !GONE.contains(id) && System.currentTimeMillis() - ASKED.getOrDefault(id, 0L) > 10_000) {
            JsonObject o = Relay.json("media");
            o.addProperty("id", id);
            if (Relay.send(o)) ASKED.put(id, System.currentTimeMillis());
        }
        return data;
    }

    /** Lets go of what was kept: a part that has been put together is not needed here any more. */
    public static void forget(String id) {
        DATA.remove(id);
        ASKED.remove(id);
    }

    /** Another line: an id there may name something else. */
    static void forget() {
        DATA.clear();
        ASKED.clear();
        GONE.clear();
    }

    static void put(String id, byte[] data) {
        DATA.put(id, data);
    }

    static void rename(String from, String to) {
        byte[] data = DATA.remove(from);
        if (data != null) DATA.put(to, data);
    }

    /** The line dropped: what was asked for and never came can be asked again. */
    static void forgetRequests() {
        ASKED.clear();
    }

    /** The relay answers without data when the picture or recording is gone. */
    public static boolean gone(String id) {
        return GONE.contains(id);
    }

    private static void handle(JsonObject m) {
        String id = m.get("id").getAsString();
        if (m.has("data")) put(id, Base64.getDecoder().decode(m.get("data").getAsString()));
        else GONE.add(id);
    }
}
