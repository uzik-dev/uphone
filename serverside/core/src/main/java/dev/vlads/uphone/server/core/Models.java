package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The 3D models of the skins app (UModel 1), checked by the same rules as server/src/models.js. */
final class Models {
    static final int MAX_MODEL = 200_000, MAX_MODELS = 24, MODELS_PER_HOUR = 10;
    private static final int MAX_NAME = 40, MAX_TEXTURES = 4, MAX_SIDE = 256, MAX_CUBES = 256, MAX_ROTATIONS = 8, MAX_COORD = 512;
    private static final Set<String> SIDES = Set.of("n", "s", "e", "w", "u", "d");
    private static final byte[] PNG_HEAD = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    private final Hub hub;

    Models(Hub hub) {
        this.hub = hub;
    }

    // ---- the check ----

    private static JsonObject object(JsonElement e, Set<String> keys) {
        return e instanceof JsonObject o && keys.containsAll(o.keySet()) ? o : null;
    }

    private static JsonArray list(JsonElement e, int min, int max) {
        return e instanceof JsonArray a && a.size() >= min && a.size() <= max ? a : null;
    }

    private static boolean whole(JsonElement e, int min, int max) {
        Double d = Json.number(e);
        return d != null && d == Math.rint(d) && d >= min && d <= max;
    }

    private static boolean coord(JsonElement e) {
        Double d = Json.number(e);
        return d != null && Math.abs(d) <= MAX_COORD;
    }

    private static boolean point(JsonElement e) {
        JsonArray a = list(e, 3, 3);
        return a != null && coord(a.get(0)) && coord(a.get(1)) && coord(a.get(2));
    }

    /** {w, h} of a texture whose PNG says the same in its first chunk, or null. Nothing is decoded. */
    private static int[] texture(JsonElement e) {
        JsonObject t = object(e, Set.of("w", "h", "png"));
        if (t == null || !whole(t.get("w"), 1, MAX_SIDE) || !whole(t.get("h"), 1, MAX_SIDE)) return null;
        String png = Json.str(t, "png");
        byte[] d = png == null || png.length() % 4 != 0 ? null : Json.base64(png);
        if (d == null || d.length < 24) return null;
        for (int i = 0; i < PNG_HEAD.length; i++) if (d[i] != PNG_HEAD[i]) return null;
        ByteBuffer size = ByteBuffer.wrap(d, 16, 8);
        int w = Json.number(t.get("w")).intValue(), h = Json.number(t.get("h")).intValue();
        return size.getInt() == w && size.getInt() == h ? new int[]{w, h} : null;
    }

    private static boolean face(JsonElement e, List<int[]> textures) {
        JsonArray a = list(e, 6, 6);
        if (a == null || !whole(a.get(0), 0, textures.size() - 1)) return false;
        int[] size = textures.get(Json.number(a.get(0)).intValue());
        for (int i = 0; i < 4; i++) {
            Double v = Json.number(a.get(i + 1));
            if (v == null || v < 0 || v > size[i % 2]) return false;
        }
        return whole(a.get(5), 0, 270) && Json.number(a.get(5)) % 90 == 0;
    }

    private static boolean cube(JsonElement e, List<int[]> textures) {
        JsonObject c = object(e, Set.of("from", "to", "rot", "faces"));
        if (c == null || !point(c.get("from")) || !point(c.get("to"))) return false;
        if (c.has("rot")) {
            JsonArray rot = list(c.get("rot"), 0, MAX_ROTATIONS);
            if (rot == null) return false;
            for (JsonElement r : rot) {
                JsonArray a = list(r, 5, 5);
                if (a == null || !coord(a.get(0)) || !coord(a.get(1)) || !coord(a.get(2)) || !whole(a.get(3), 0, 2)
                        || Json.number(a.get(4)) == null) return false;
            }
        }
        JsonObject faces = object(c.get("faces"), SIDES);
        if (faces == null || faces.size() == 0) return false;
        for (var f : faces.entrySet()) if (!face(f.getValue(), textures)) return false;
        return true;
    }

    /** The model as it is kept (written anew, nothing but the known keys), or null when anything in it is wrong. */
    static String clean(byte[] bytes) {
        if (bytes == null || bytes.length > MAX_MODEL) return null;
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
        JsonObject m = object(Json.parse(text), Set.of("v", "textures", "cubes"));
        if (m == null || !whole(m.get("v"), 1, 1)) return null;
        JsonArray pictures = list(m.get("textures"), 1, MAX_TEXTURES), cubes = list(m.get("cubes"), 1, MAX_CUBES);
        if (pictures == null || cubes == null) return null;
        List<int[]> textures = new ArrayList<>();
        for (JsonElement e : pictures) {
            int[] size = texture(e);
            if (size == null) return null;
            textures.add(size);
        }
        for (JsonElement e : cubes) if (!cube(e, textures)) return null;
        String out = m.toString();
        return out.getBytes(StandardCharsets.UTF_8).length <= MAX_MODEL ? out : null;
    }

    // ---- the frames ----

    private JsonObject state(Session s) {
        JsonArray items = new JsonArray();
        List<State.Model> all = new ArrayList<>(hub.state.models.values());
        for (int i = all.size() - 1; i >= 0; i--) {
            State.Model x = all.get(i);
            JsonObject o = new JsonObject();
            o.addProperty("id", x.id);
            o.addProperty("name", x.name);
            o.addProperty("by", x.by);
            o.addProperty("ts", x.ts);
            o.addProperty("size", x.size);
            items.add(o);
        }
        JsonObject o = Json.obj("models");
        o.add("items", items);
        o.addProperty("can", hub.isArtist(s));
        return o;
    }

    private void fail(Session s, String code, String op) {
        JsonObject o = Json.of("model_error", code);
        o.addProperty("op", op);
        hub.send(s, o);
    }

    void list(Session s) {
        hub.send(s, state(s));
    }

    void get(Session s, JsonObject m) {
        String id = Json.str(m, "id", "");
        // A model's id is the name of its file; only one that is listed is ever read.
        byte[] data = hub.state.models.containsKey(id) ? hub.store.get(id) : null;
        if (data == null) {
            fail(s, "gone", "get");
            return;
        }
        JsonObject o = Json.obj("model");
        o.addProperty("id", id);
        o.addProperty("data", Json.base64(data));
        hub.send(s, o);
    }

    void delete(Session s, JsonObject m) {
        if (!hub.isArtist(s)) {
            fail(s, "not_artist", "delete");
            return;
        }
        String id = Json.str(m, "id", "");
        if (hub.state.models.remove(id) == null) {
            fail(s, "gone", "delete");
            return;
        }
        hub.store.delete(id);
        hub.dirty = true;
        hub.send(s, state(s));
    }

    void put(Session s, JsonObject m) {
        if (!hub.isArtist(s)) {
            fail(s, "not_artist", "put");
            return;
        }
        String data = Json.str(m, "data");
        if (data == null) {
            fail(s, "bad_model", "put");
            return;
        }
        if (data.length() > (MAX_MODEL + 2) / 3 * 4) {
            fail(s, "too_big", "put");
            return;
        }
        byte[] bytes = data.length() % 4 == 0 ? Json.base64(data) : null;
        if (bytes != null && bytes.length > MAX_MODEL) {
            fail(s, "too_big", "put");
            return;
        }
        String name = Json.written(Json.str(m, "name"), MAX_NAME, false).strip();
        String model = clean(bytes);
        if (name.isEmpty() || model == null) {
            fail(s, "bad_model", "put");
            return;
        }
        if (hub.state.models.size() >= MAX_MODELS) {
            fail(s, "full", "put");
            return;
        }
        if (hub.over("model", s.key, MODELS_PER_HOUR, 3_600_000)) {
            fail(s, "slow_down", "put");
            return;
        }
        byte[] kept = model.getBytes(StandardCharsets.UTF_8);
        String id = hub.store.put(kept);
        if (id == null) {
            fail(s, "bad_model", "put");
            return;
        }
        State.Model x = new State.Model();
        x.id = id;
        x.name = name;
        x.by = s.nick;
        x.ts = hub.now();
        x.size = kept.length;
        hub.state.models.put(id, x);
        hub.dirty = true;
        JsonObject o = state(s);
        o.addProperty("added", id);
        hub.send(s, o);
    }
}
