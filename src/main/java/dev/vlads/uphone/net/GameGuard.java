package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Set;

/**
 * What may pass between this phone and a game server. Any server can speak the protocol, a hostile one too, so both
 * ways it is a list of what is allowed: a new kind of frame stays with the relay until it is added here. Money, the
 * shop, the cashier, the casino, the market, debts, the darknet, the author's word and everything else that changes
 * what is kept for the relay is not on the lists, and the phone's key and the account id never leave.
 */
final class GameGuard {
    /** Frames taken from a game server. */
    private static final Set<String> IN = Set.of(
            "welcome", "phones", "chats", "chat", "left", "online", "banned", "msg", "history", "error", "media",
            "music", "call", "group_call", "loc", "table", "game", "scores", "health_top",
            "avatars", "avatar_data", "cases", "case_data", "group_avatars", "group_avatar_data",
            "numbers", "number_of", "dial", "radio_me", "radios", "radio",
            "feed", "feed_posted", "feed_like", "feed_gone", "feed_error", "feed_comments",
            "loops", "loop_posted", "loop_like", "loop_gone", "loop_error", "stories", "story_error",
            "models", "model", "model_error",
            "ideas", "idea_new", "ideas_waiting", "idea_ok", "idea_update", "skins", "skins_error", "skin_code");

    /** Frames a game server is sent. */
    private static final Set<String> OUT = Set.of(
            "hello", "view", "blocks", "phone", "chats", "open_dm", "create_group", "rename", "add_member", "leave",
            "send", "upload", "history", "read", "presence", "seen_get", "media", "music_to", "call", "group_call", "loc", "table", "game",
            "scores", "health", "avatar", "avatar_get", "case", "case_get", "group_avatar", "group_avatar_get",
            "numbers", "number_of", "dial", "radio_on", "radio_off", "radio_join", "radio_leave", "radio_list",
            "feed", "feed_post", "feed_part", "feed_like", "feed_delete", "feed_comment", "feed_comments",
            "feed_comment_delete", "story_list", "story_post", "story_see", "story_del",
            "loop_list", "loop_post", "loop_like", "loop_delete",
            "models_list", "model_put", "model_get", "model_delete",
            "my_ideas", "idea", "idea_reply", "idea_delete", "skins_get", "skin_like", "skin_code", "skin_review",
            "skin_review_delete", "skin_state");

    /** What a "welcome" may not carry from a game server: the shop and everything paid for. */
    private static final String[] NOT_IN_WELCOME = {"shop", "owned", "orders", "requests", "ore", "cashier", "gone",
            "extra", "personal", "personalCharm", "personalSticker", "asks", "charmAsks", "stickerAsks", "dark",
            "market", "services", "gifts"};

    /** Words between phones that write what is kept for good under nicks, or tell the dating profile: the relay's only. */
    private static final Set<String> RELAY_WORDS = Set.of("x-cal", "x-match", "x-matchcard", "x-wheel", "x-bracket");

    private GameGuard() {
    }

    /** The frame as it may be handled, changed in place; null to drop it. */
    static JsonObject incoming(JsonObject frame) {
        String type = type(frame);
        if (!IN.contains(type) || type.equals("table") && !table(frame, "id")) return null;
        if (type.equals("numbers")) numbers(frame);
        if (type.equals("welcome")) {
            for (String key : NOT_IN_WELCOME) frame.remove(key);
            if (frame.has("numbers")) {
                if (frame.get("numbers").isJsonObject()) numbers(frame.getAsJsonObject("numbers"));
                else frame.remove("numbers");
            }
        }
        return frame;
    }

    /** The frame as it may be sent, changed in place; null to keep it here. */
    static JsonObject outgoing(JsonObject frame) {
        String type = type(frame);
        if (!OUT.contains(type) || type.equals("table") && !table(frame, "id")) return null;
        frame.remove("token");
        frame.remove("uuid");
        return frame;
    }

    private static String type(JsonObject frame) {
        var t = frame.get("t");
        return t != null && t.isJsonPrimitive() ? t.getAsString() : "";
    }

    /** A table of a game, or a word between phones: not a shared list, which is kept and sent again by itself. */
    private static boolean table(JsonObject frame, String idKey) {
        var app = frame.get("app");
        var id = frame.get(idKey);
        if (app == null || !app.isJsonPrimitive() || id == null || !id.isJsonPrimitive()) return false;
        if (!app.getAsString().equals("list")) return true;
        return id.getAsString().startsWith("x-") && !RELAY_WORDS.contains(id.getAsString());
    }

    /** Phone numbers as far as dialling goes: nothing about money (spins, the market, what is owed back). */
    private static void numbers(JsonObject numbers) {
        numbers.remove("spin");
        numbers.remove("market");
        numbers.remove("selling");
        numbers.add("refunds", new JsonArray());
        if (!numbers.has("cool") || !numbers.get("cool").isJsonArray()) numbers.add("cool", new JsonArray());
    }
}
