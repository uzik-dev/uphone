package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * A 3D model in the one form that is uploaded and shown (UModel 1): PNG textures and cubes in model pixels. What comes
 * from the server is checked here, to the same rules as the relay's (server/src/models.js), before any picture in it is
 * decoded. Nothing of the game is used, so that it can be checked on its own.
 */
final class ModelData {
    static final int MAX_BYTES = 200_000, MAX_TEXTURES = 4, MAX_SIDE = 256, MAX_CUBES = 256, MAX_ROTATIONS = 8;
    static final float MAX_COORD = 512;
    /** The faces in the order they are kept: north, south, east, west, up, down. */
    static final String[] SIDES = {"n", "s", "e", "w", "u", "d"};

    record Texture(int w, int h, byte[] png) {
    }

    /** A face: its texture, its piece of it in texture pixels, and the turn of the picture on it. */
    record Face(int t, float u1, float v1, float u2, float v2, int r) {
    }

    /** {@code rot}: {ox, oy, oz, axis, degrees}, applied in order. {@code faces} by {@link #SIDES}, null where bare. */
    record Cube(float[] from, float[] to, List<float[]> rot, Face[] faces) {
    }

    /** A face in space: the corner its picture starts at, the edge along the picture's width and the edge down it. */
    record Quad(float[] o, float[] a, float[] b, Face face) {
    }

    /** All the faces, moved so that the middle of the model is at 0; {@code radius} reaches the farthest corner. */
    record Mesh(List<Quad> quads, float radius) {
    }

    /** What is wrong, as a key of the language file (after "uphone.skins.m3d.err.") and what fills it in. */
    static final class Bad extends Exception {
        final String key;
        final Object[] args;

        Bad(String key, Object... args) {
            super(key + (args.length == 0 ? "" : " " + List.of(args)));
            this.key = key;
            this.args = args;
        }
    }

    final List<Texture> textures;
    final List<Cube> cubes;

    ModelData(List<Texture> textures, List<Cube> cubes) {
        this.textures = textures;
        this.cubes = cubes;
    }

    /** The width and height a PNG says it has in its first chunk, or null where this is no PNG. Nothing is decoded. */
    static int[] pngSize(byte[] d) {
        byte[] head = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
        if (d == null || d.length < 24) return null;
        for (int i = 0; i < head.length; i++) if (d[i] != head[i]) return null;
        int w = 0, h = 0;
        for (int i = 16; i < 20; i++) w = w << 8 | d[i] & 255;
        for (int i = 20; i < 24; i++) h = h << 8 | d[i] & 255;
        return new int[]{w, h};
    }

    // ---- reading ----

    static ModelData read(byte[] json) throws Bad {
        if (json == null || json.length > MAX_BYTES) throw new Bad("too_big");
        try {
            return read(JsonParser.parseString(new String(json, StandardCharsets.UTF_8)));
        } catch (RuntimeException | StackOverflowError e) {
            throw new Bad("bad_model");
        }
    }

    private static ModelData read(JsonElement root) throws Bad {
        JsonObject m = object(root, Set.of("v", "textures", "cubes"));
        need(number(m.get("v")) == 1);
        JsonArray pictures = array(m.get("textures"), 1, MAX_TEXTURES);
        List<Texture> textures = new ArrayList<>();
        for (JsonElement e : pictures) {
            JsonObject t = object(e, Set.of("w", "h", "png"));
            int w = whole(t.get("w"), 1, MAX_SIDE), h = whole(t.get("h"), 1, MAX_SIDE);
            byte[] png = Base64.getDecoder().decode(t.get("png").getAsString());
            int[] size = pngSize(png);
            need(size != null && size[0] == w && size[1] == h);
            textures.add(new Texture(w, h, png));
        }
        List<Cube> cubes = new ArrayList<>();
        for (JsonElement e : array(m.get("cubes"), 1, MAX_CUBES)) {
            JsonObject c = object(e, Set.of("from", "to", "rot", "faces"));
            float[] from = point(c.get("from")), to = point(c.get("to"));
            List<float[]> rot = new ArrayList<>();
            if (c.has("rot")) {
                for (JsonElement r : array(c.get("rot"), 0, MAX_ROTATIONS)) {
                    JsonArray a = array(r, 5, 5);
                    float[] turn = new float[5];
                    for (int i = 0; i < 3; i++) turn[i] = coord(a.get(i));
                    turn[3] = whole(a.get(3), 0, 2);
                    double angle = number(a.get(4));
                    turn[4] = (float) (angle % 360);
                    rot.add(turn);
                }
            }
            JsonObject f = object(c.get("faces"), Set.of(SIDES));
            need(f.size() > 0);
            Face[] faces = new Face[SIDES.length];
            for (int i = 0; i < SIDES.length; i++) {
                if (!f.has(SIDES[i])) continue;
                JsonArray a = array(f.get(SIDES[i]), 6, 6);
                int t = whole(a.get(0), 0, textures.size() - 1);
                Texture tex = textures.get(t);
                float[] uv = new float[4];
                for (int k = 0; k < 4; k++) {
                    double v = number(a.get(k + 1));
                    need(v >= 0 && v <= (k % 2 == 0 ? tex.w : tex.h));
                    uv[k] = (float) v;
                }
                int r = whole(a.get(5), 0, 270);
                need(r % 90 == 0);
                faces[i] = new Face(t, uv[0], uv[1], uv[2], uv[3], r);
            }
            cubes.add(new Cube(from, to, rot, faces));
        }
        return new ModelData(textures, cubes);
    }

    private static void need(boolean right) throws Bad {
        if (!right) throw new Bad("bad_model");
    }

    private static JsonObject object(JsonElement e, Set<String> keys) throws Bad {
        need(e != null && e.isJsonObject() && keys.containsAll(e.getAsJsonObject().keySet()));
        return e.getAsJsonObject();
    }

    private static JsonArray array(JsonElement e, int min, int max) throws Bad {
        need(e != null && e.isJsonArray() && e.getAsJsonArray().size() >= min && e.getAsJsonArray().size() <= max);
        return e.getAsJsonArray();
    }

    private static double number(JsonElement e) throws Bad {
        need(e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber());
        double v = e.getAsDouble();
        need(Double.isFinite(v));
        return v;
    }

    private static int whole(JsonElement e, int min, int max) throws Bad {
        double v = number(e);
        need(v == Math.rint(v) && v >= min && v <= max);
        return (int) v;
    }

    private static float coord(JsonElement e) throws Bad {
        double v = number(e);
        need(Math.abs(v) <= MAX_COORD);
        return (float) v;
    }

    private static float[] point(JsonElement e) throws Bad {
        JsonArray a = array(e, 3, 3);
        return new float[]{coord(a.get(0)), coord(a.get(1)), coord(a.get(2))};
    }

    // ---- writing ----

    private static Number plain(float v) {
        double r = Math.rint(v * 10000.0) / 10000.0;
        if (r == Math.rint(r)) return (long) r;
        return r;
    }

    private static JsonArray numbers(float... values) {
        JsonArray a = new JsonArray();
        for (float v : values) a.add(plain(v));
        return a;
    }

    byte[] write() {
        JsonObject m = new JsonObject();
        m.addProperty("v", 1);
        JsonArray pictures = new JsonArray();
        for (Texture t : textures) {
            JsonObject o = new JsonObject();
            o.addProperty("w", t.w);
            o.addProperty("h", t.h);
            o.addProperty("png", Base64.getEncoder().encodeToString(t.png));
            pictures.add(o);
        }
        m.add("textures", pictures);
        JsonArray all = new JsonArray();
        for (Cube c : cubes) {
            JsonObject o = new JsonObject();
            o.add("from", numbers(c.from));
            o.add("to", numbers(c.to));
            JsonArray rot = new JsonArray();
            for (float[] r : c.rot) rot.add(numbers(r));
            o.add("rot", rot);
            JsonObject faces = new JsonObject();
            for (int i = 0; i < SIDES.length; i++) {
                Face f = c.faces[i];
                if (f != null) faces.add(SIDES[i], numbers(f.t, f.u1, f.v1, f.u2, f.v2, f.r));
            }
            o.add("faces", faces);
            all.add(o);
        }
        m.add("cubes", all);
        return m.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ---- shape ----

    Mesh mesh() {
        List<Quad> quads = new ArrayList<>();
        float[] low = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, high = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        List<float[]> corners = new ArrayList<>();
        for (Cube c : cubes) {
            float x0 = Math.min(c.from[0], c.to[0]), y0 = Math.min(c.from[1], c.to[1]), z0 = Math.min(c.from[2], c.to[2]);
            float x1 = Math.max(c.from[0], c.to[0]), y1 = Math.max(c.from[1], c.to[1]), z1 = Math.max(c.from[2], c.to[2]);
            // For each side, seen from outside, as the game lays its pictures: top left, top right, bottom left.
            float[][][] sides = {
                    {{x1, y1, z0}, {x0, y1, z0}, {x1, y0, z0}},
                    {{x0, y1, z1}, {x1, y1, z1}, {x0, y0, z1}},
                    {{x1, y1, z1}, {x1, y1, z0}, {x1, y0, z1}},
                    {{x0, y1, z0}, {x0, y1, z1}, {x0, y0, z0}},
                    {{x0, y1, z0}, {x1, y1, z0}, {x0, y1, z1}},
                    {{x0, y0, z1}, {x1, y0, z1}, {x0, y0, z0}}};
            for (int i = 0; i < SIDES.length; i++) {
                Face f = c.faces[i];
                if (f == null) continue;
                float[] tl = turned(sides[i][0], c.rot), tr = turned(sides[i][1], c.rot), bl = turned(sides[i][2], c.rot);
                float[] a = minus(tr, tl), b = minus(bl, tl);
                float[] br = {tr[0] + b[0], tr[1] + b[1], tr[2] + b[2]};
                for (float[] p : new float[][]{tl, tr, bl, br}) {
                    corners.add(p);
                    for (int k = 0; k < 3; k++) {
                        low[k] = Math.min(low[k], p[k]);
                        high[k] = Math.max(high[k], p[k]);
                    }
                }
                // A picture turned clockwise starts at the next corner, and its edges turn with it.
                quads.add(switch (f.r) {
                    case 90 -> new Quad(tr, b, minus(tl, tr), f);
                    case 180 -> new Quad(br, minus(tl, tr), minus(tl, bl), f);
                    case 270 -> new Quad(bl, minus(tl, bl), a, f);
                    default -> new Quad(tl, a, b, f);
                });
            }
        }
        float[] mid = {(low[0] + high[0]) / 2, (low[1] + high[1]) / 2, (low[2] + high[2]) / 2};
        float radius = 0.5f;
        for (float[] p : corners) {
            float dx = p[0] - mid[0], dy = p[1] - mid[1], dz = p[2] - mid[2];
            radius = Math.max(radius, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        List<Quad> centred = new ArrayList<>(quads.size());
        for (Quad q : quads) centred.add(new Quad(minus(q.o, mid), q.a, q.b, q.face));
        return new Mesh(centred, radius);
    }

    private static float[] minus(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    /** The point after the cube's rotations, each about its own origin, right handed as in the game. */
    static float[] turned(float[] point, List<float[]> rotations) {
        float[] p = point.clone();
        for (float[] r : rotations) {
            int axis = (int) r[3];
            int i = (axis + 1) % 3, j = (axis + 2) % 3;
            double angle = Math.toRadians(r[4]);
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            float a = p[i] - r[i], b = p[j] - r[j];
            p[i] = r[i] + a * cos - b * sin;
            p[j] = r[j] + a * sin + b * cos;
        }
        return p;
    }
}
