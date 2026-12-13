package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Shared to-do lists apart from the screen and the line: the items, how two copies are merged, and how a copy is cut
 * into frames. Every item carries the time of its last change; the later change wins on every phone alike, and a
 * deleted item stays as a mark ("gone") so that an old copy cannot bring it back.
 */
final class ListData {
    static final int MAX_LISTS = 8, MAX_INVITES = 5, MAX_TEXT = 80, MAX_NAME = 40;
    /** Items a player can add up to; two who added apart may merge to more, but never past the second number. */
    static final int MAX_LIVE = 400, MAX_MERGED = 480, MAX_ENTRIES = 640;
    /** A frame's data, and the same as it travels, quoted, inside the relay's JSON: both have a limit. */
    private static final int FRAME_DATA = 5500, FRAME_QUOTED = 6600;
    /**
     * A time past this is nonsense and is cut to it, the same on every phone whenever it arrives: a phone whose clock
     * runs ahead must be taken at its word, or its old copy would later beat a deletion made here.
     */
    static final long MAX_TIME = 1L << 53;

    /** Short field names: they go over the line as they are. */
    static final class Item {
        /** Id, text, who ticked it, who changed it last. */
        String i = "", x = "", b = "", e = "";
        /** Who is gathering it; the item to gather, by its id, when it came from a schematic. */
        String k = "", m = "";
        /** How many of that item. */
        int n;
        /** Done, deleted. */
        boolean d, g;
        /** Time of the last change, time it was made. */
        long s, c;
        /** Read from a phone that knows neither claims nor materials; never sent or kept. */
        transient boolean bare;
    }

    static final class Shared {
        String id = "", name = "";
        /** Everyone on the list, this player too; and those asked who have not answered yet. */
        List<String> members = new ArrayList<>(), pending = new ArrayList<>();
        Map<String, Item> items = new LinkedHashMap<>();
        /** The newest deletion mark thrown away: nothing unknown and older is taken in again. */
        long horizon;

        List<Item> live() {
            return items.values().stream().filter(it -> !it.g)
                    .sorted(Comparator.<Item>comparingLong(it -> it.c).thenComparing(it -> it.i)).toList();
        }
    }

    private ListData() {
    }

    /** Text from anywhere, made safe to keep and to draw: no control or formatting characters, cut to length. */
    static String clean(String s, int max) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '§' || Character.isISOControl(cp) || cp >= 0xD800 && cp <= 0xDFFF) continue;
            if (out.length() + Character.charCount(cp) > max) break;
            out.appendCodePoint(cp);
        }
        return out.toString().strip();
    }

    // ---- changes made on this phone ----

    private static void stamp(Shared list, Item it, String me, long now) {
        // Always after what is being changed, even when the other phone's clock runs ahead of this one.
        it.s = Math.max(now, Math.max(it.s, list.horizon) + 1);
        it.e = me;
    }

    /** The new item, or null when the text is empty or the list is full. */
    static Item add(Shared list, String text, String me, long now) {
        String x = clean(text, MAX_TEXT);
        if (x.isEmpty() || list.live().size() >= MAX_LIVE) return null;
        Item it = new Item();
        it.i = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        it.x = x;
        stamp(list, it, me, now);
        it.c = it.s;
        list.items.put(it.i, it);
        prune(list);
        return it;
    }

    static void tick(Shared list, Item it, String me, long now) {
        it.d = !it.d;
        it.b = it.d ? me : "";
        stamp(list, it, me, now);
    }

    /** "This one is mine", and taken back by the same hand. */
    static void claim(Shared list, Item it, String me, long now) {
        it.k = it.k.equalsIgnoreCase(me) ? "" : me;
        stamp(list, it, me, now);
    }

    /** The same material, more of it. */
    static void raise(Shared list, Item it, String text, int n, String me, long now) {
        it.x = clean(text, MAX_TEXT);
        it.n = n;
        stamp(list, it, me, now);
    }

    static void delete(Shared list, Item it, String me, long now) {
        it.g = true;
        it.d = false;
        it.x = it.b = it.k = it.m = "";
        it.n = 0;
        stamp(list, it, me, now);
        prune(list);
    }

    // ---- merging ----

    /** Whether change {@code a} wins over {@code b}: the same answer on every phone, whichever it saw first. */
    static boolean beats(Item a, Item b) {
        if (a.s != b.s) return a.s > b.s;
        if (a.g != b.g) return a.g;
        if (a.d != b.d) return a.d;
        int by = a.b.compareTo(b.b);
        if (by != 0) return by > 0;
        int x = a.x.compareTo(b.x);
        if (x != 0) return x > 0;
        int last = a.e.compareTo(b.e);
        if (last != 0) return last > 0;
        // A copy that passed through an older phone has lost these: the fuller one stays.
        int who = a.k.compareTo(b.k);
        return who != 0 ? who > 0 : a.m.compareTo(b.m) > 0;
    }

    /** Takes in an item from another phone. True when the list changed. */
    static boolean merge(Shared list, Item in) {
        Item mine = list.items.get(in.i);
        if (mine != null ? !beats(in, mine) : in.s <= list.horizon) return false;
        // One more live item, new or brought back from deletion: only while there is room.
        if (!in.g && (mine == null || mine.g) && list.items.values().stream().filter(it -> !it.g).count() >= MAX_MERGED) {
            return false;
        }
        // An older phone's tick comes without claim and material: they are not for it to wipe.
        if (mine != null && in.bare && !in.g && in.x.equals(mine.x)) {
            in.k = mine.k;
            in.m = mine.m;
            in.n = mine.n;
        }
        list.items.put(in.i, in);
        prune(list);
        return true;
    }

    /** Throws away the oldest deletion marks past the bound. */
    private static void prune(Shared list) {
        while (list.items.size() > MAX_ENTRIES) {
            Item oldest = null;
            for (Item it : list.items.values()) if (it.g && (oldest == null || it.s < oldest.s)) oldest = it;
            if (oldest == null) return;
            list.items.remove(oldest.i);
            // Never past this phone's own present: a mark from a clock ahead must not shut out what is new.
            list.horizon = Math.max(list.horizon, Math.min(oldest.s, System.currentTimeMillis()));
        }
    }

    /** An item out of a frame, or null when it is not a good one. Nothing in a frame is trusted. */
    static Item read(JsonElement e, List<String> members) {
        try {
            JsonObject o = e.getAsJsonObject();
            Item it = new Item();
            it.i = o.get("i").getAsString();
            if (!it.i.matches("[A-Za-z0-9]{1,32}")) return null;
            it.g = o.has("g") && o.get("g").getAsBoolean();
            it.s = Math.max(0, Math.min(MAX_TIME, o.get("s").getAsLong()));
            it.c = Math.max(0, Math.min(MAX_TIME, o.has("c") ? o.get("c").getAsLong() : it.s));
            it.e = member(o, "e", members);
            if (it.g) return it;
            it.x = clean(o.get("x").getAsString(), MAX_TEXT);
            it.d = o.has("d") && o.get("d").getAsBoolean();
            it.b = it.d ? member(o, "b", members) : "";
            it.bare = !o.has("k") && !o.has("m");
            it.k = member(o, "k", members);
            String m = o.has("m") ? o.get("m").getAsString() : "";
            if (m.matches("[a-z0-9_.-]{1,32}:[a-z0-9_./-]{1,64}")) {
                it.m = m;
                it.n = Math.max(0, Math.min(1_000_000_000, o.has("n") ? o.get("n").getAsInt() : 0));
            }
            return it.x.isEmpty() ? null : it;
        } catch (RuntimeException bad) {
            return null;
        }
    }

    private static String member(JsonObject o, String key, List<String> members) {
        String nick = o.has(key) ? o.get(key).getAsString() : "";
        for (String m : members) if (m.equalsIgnoreCase(nick)) return m;
        return "";
    }

    // ---- frames ----

    /** The items as "sync" frames, as many as needed; only the first {@code ask}s for the other copy in return. */
    static List<String> sync(Collection<Item> items, boolean ask) {
        Gson gson = new Gson();
        List<String> out = new ArrayList<>();
        JsonArray part = new JsonArray();
        int data = 0, quoted = 0;
        for (Item it : items) {
            String one = gson.toJson(it);
            int size = one.length() + 1, travels = new JsonPrimitive(one).toString().length() + 1;
            if (!part.isEmpty() && (data + size > FRAME_DATA || quoted + travels > FRAME_QUOTED)) {
                out.add(frame(part, ask && out.isEmpty()));
                part = new JsonArray();
                data = quoted = 0;
            }
            part.add(gson.toJsonTree(it));
            data += size;
            quoted += travels;
        }
        if (!part.isEmpty() || out.isEmpty()) out.add(frame(part, ask && out.isEmpty()));
        return out;
    }

    private static String frame(JsonArray items, boolean ask) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "sync");
        o.addProperty("ask", ask);
        o.add("items", items);
        return o.toString();
    }
}
