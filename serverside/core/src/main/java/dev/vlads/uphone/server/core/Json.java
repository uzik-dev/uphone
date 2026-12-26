package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Reading what a phone sent without trusting any of it, and writing what goes back. */
final class Json {
    static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern WHOLE = Pattern.compile("-?\\d{1,15}");
    private static final int MAX_DEPTH = 16;

    private Json() {
    }

    static boolean isNick(String s) {
        return s != null && NICK.matcher(s).matches();
    }

    static String key(String nick) {
        return nick.toLowerCase(Locale.ROOT);
    }

    /** The object in the text, or null when it is not one or is nested deeper than any frame is. */
    static JsonObject parse(String text) {
        int depth = 0;
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '\\') i++;
                else if (c == '"') quoted = false;
            } else if (c == '"') {
                quoted = true;
            } else if (c == '{' || c == '[') {
                if (++depth > MAX_DEPTH) return null;
            } else if (c == '}' || c == ']') {
                depth--;
            } else if (c == '\'' || c == '/' || c == '#') {
                return null; // the lenient forms gson would take, which could hide brackets from this count
            }
        }
        try {
            JsonElement e = JsonParser.parseString(text);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException | StackOverflowError e) {
            return null;
        }
    }

    /** The string under that key, or null when there is none or it is something else. */
    static String str(JsonObject o, String key) {
        return o.get(key) instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    static String str(JsonObject o, String key, String or) {
        String s = str(o, key);
        return s == null ? or : s;
    }

    /** A whole number written as one (never 1e9 or 1.5), or null. */
    static Long whole(JsonElement e) {
        if (!(e instanceof JsonPrimitive p) || !p.isNumber()) return null;
        String s = p.getAsString();
        return WHOLE.matcher(s).matches() ? Long.parseLong(s) : null;
    }

    static Long whole(JsonObject o, String key) {
        return whole(o.get(key));
    }

    /** A whole number from {@code min} to {@code max}, or {@code or}. */
    static int within(JsonObject o, String key, int min, int max, int or) {
        Long v = whole(o, key);
        return v != null && v >= min && v <= max ? v.intValue() : or;
    }

    /** A finite number, or null. */
    static Double number(JsonElement e) {
        if (!(e instanceof JsonPrimitive p) || !p.isNumber() || p.getAsString().length() > 32) return null;
        double d = Double.parseDouble(p.getAsString());
        return Double.isFinite(d) ? d : null;
    }

    static boolean is(JsonObject o, String key) {
        return o.get(key) instanceof JsonPrimitive p && p.isBoolean() && p.getAsBoolean();
    }

    /** The nicks of an array; anything else in it is skipped. */
    static List<String> nicks(JsonObject o, String key) {
        List<String> out = new ArrayList<>();
        if (o.get(key) instanceof JsonArray a) {
            for (JsonElement e : a) {
                if (e instanceof JsonPrimitive p && p.isString() && isNick(p.getAsString())) out.add(p.getAsString());
            }
        }
        return out;
    }

    static byte[] base64(String text) {
        if (text == null) return null;
        try {
            return Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    static boolean jpeg(byte[] b) {
        return b.length >= 2 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8;
    }

    private static boolean turns(char c) {
        return c == '§' || c >= 0x2028 && c <= 0x202e || c >= 0x2066 && c <= 0x2069;
    }

    /** One line, without colour codes or marks that turn the writing around. */
    static String oneLine(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c < 0x20 || c == 0x7f || turns(c) ? ' ' : c);
        }
        return cut(b.toString().strip(), max);
    }

    /** What a stranger wrote; line breaks stay if asked. */
    static String written(String s, int max, boolean lines) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c != '\n' && (c < 0x20 || c == 0x7f || turns(c)) ? ' ' : c);
        }
        return cut(b.toString().replaceAll("\n\\s*", lines ? "\n" : " ").strip(), max);
    }

    /** A chat message: the same marks are taken out, tabs and line breaks stay. */
    static String message(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\t' || c == '\n' || c >= 0x20 && c != 0x7f && !turns(c)) b.append(c);
        }
        return cut(b.toString().strip(), max);
    }

    static String cut(String s, int max) {
        if (s.length() <= max) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max);
    }

    static JsonObject obj(String type) {
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        return o;
    }

    static JsonObject error(String code) {
        return of("error", code);
    }

    static JsonObject of(String type, String code) {
        JsonObject o = obj(type);
        o.addProperty("code", code);
        return o;
    }

    static JsonArray array(Iterable<String> strings) {
        JsonArray a = new JsonArray();
        strings.forEach(a::add);
        return a;
    }
}
