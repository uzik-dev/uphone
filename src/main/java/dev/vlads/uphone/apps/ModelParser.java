package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The artist's own files as a {@link ModelData}: a Blockbench project (.bbmodel, textures inside) or a block or item
 * model of the game (.json, textures as PNG files beside it). Nothing outside the file's folder is ever opened: of a
 * texture's path only a plain last name is taken.
 */
final class ModelParser {
    static final int MAX_SOURCE = 2 * 1024 * 1024;
    private static final String[] NAMES = {"north", "south", "east", "west", "up", "down"};

    private ModelParser() {
    }

    static boolean reads(String name) {
        String low = name.toLowerCase(Locale.ROOT);
        return low.endsWith(".bbmodel") || low.endsWith(".json");
    }

    static ModelData parse(Path folder, String fileName) throws ModelData.Bad {
        try {
            if (!plainName(fileName) || !reads(fileName)) throw new ModelData.Bad("kind");
            byte[] bytes = bytes(folder.resolve(fileName), MAX_SOURCE);
            if (bytes == null) throw new ModelData.Bad("file_big");
            String text = new String(bytes, StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            JsonElement root;
            try {
                root = JsonParser.parseString(text);
            } catch (RuntimeException e) {
                throw new ModelData.Bad("not_json");
            }
            if (!root.isJsonObject()) throw new ModelData.Bad("not_json");
            boolean project = fileName.toLowerCase(Locale.ROOT).endsWith(".bbmodel");
            ModelData model = project ? blockbench(root.getAsJsonObject())
                    : game(root.getAsJsonObject(), folder, fileName.substring(0, fileName.length() - 5));
            byte[] out = model.write();
            if (out.length > ModelData.MAX_BYTES) throw new ModelData.Bad("too_big");
            return ModelData.read(out); // what others will be given, held to their rules
        } catch (IOException e) {
            throw new ModelData.Bad("unreadable");
        } catch (RuntimeException | StackOverflowError e) {
            throw new ModelData.Bad("bad_file"); // a field of a kind no editor writes
        }
    }

    /** The file whole, or null where it is larger than that. */
    private static byte[] bytes(Path file, int max) throws IOException {
        if (Files.size(file) > max) return null;
        try (InputStream in = Files.newInputStream(file)) {
            byte[] all = in.readNBytes(max + 1);
            return all.length > max ? null : all;
        }
    }

    /** A name of one file in a folder: no folders, drives or steps up. */
    static boolean plainName(String name) {
        return name != null && !name.isEmpty() && name.length() <= 120 && !name.startsWith(".") && !name.contains("..")
                && name.chars().noneMatch(c -> c < 32 || "/\\:*?\"<>|".indexOf(c) >= 0);
    }

    // ---- what both share ----

    private static float[] point(JsonElement e, float[] otherwise) throws ModelData.Bad {
        if (e == null || e.isJsonNull()) {
            if (otherwise != null) return otherwise;
            throw new ModelData.Bad("bad_file");
        }
        JsonArray a = e.getAsJsonArray();
        float[] p = new float[a.size() == 3 ? 3 : 0];
        for (int i = 0; i < p.length; i++) {
            p[i] = a.get(i).getAsFloat();
            if (!(Math.abs(p[i]) <= ModelData.MAX_COORD)) throw new ModelData.Bad("coord");
        }
        if (p.length != 3) throw new ModelData.Bad("bad_file");
        return p;
    }

    private static void turn(List<float[]> rot, float[] origin, int axis, float angle) throws ModelData.Bad {
        if (!Float.isFinite(angle)) throw new ModelData.Bad("bad_file");
        if (angle % 360 == 0) return;
        if (rot.size() >= ModelData.MAX_ROTATIONS) throw new ModelData.Bad("too_deep");
        rot.add(new float[]{origin[0], origin[1], origin[2], axis, angle % 360});
    }

    private static int faceTurn(JsonObject face) throws ModelData.Bad {
        if (!face.has("rotation")) return 0;
        int r = Math.floorMod(Math.round(face.get("rotation").getAsFloat()), 360);
        if (r % 90 != 0) throw new ModelData.Bad("bad_file");
        return r;
    }

    private static float within(float v, float max) {
        return v > 0 ? Math.min(v, max) : 0;
    }

    private static ModelData.Texture texture(byte[] png, String name) throws ModelData.Bad {
        int[] size = ModelData.pngSize(png);
        if (size == null) throw new ModelData.Bad("texture_png", name);
        if (size[0] < 1 || size[1] < 1 || size[0] > ModelData.MAX_SIDE || size[1] > ModelData.MAX_SIDE) {
            throw new ModelData.Bad("texture_size", name, size[0], size[1]);
        }
        return new ModelData.Texture(size[0], size[1], png);
    }

    private static void add(List<ModelData.Cube> cubes, float[] from, float[] to, List<float[]> rot, ModelData.Face[] faces)
            throws ModelData.Bad {
        for (ModelData.Face f : faces) {
            if (f == null) continue;
            if (cubes.size() >= ModelData.MAX_CUBES) throw new ModelData.Bad("cubes", ModelData.MAX_CUBES);
            cubes.add(new ModelData.Cube(from, to, rot, faces));
            return;
        }
    }

    // ---- Blockbench ----

    /** A group of the outliner, from the inside out. */
    private record Group(float[] origin, float[] angles, Group up) {
    }

    private static ModelData blockbench(JsonObject m) throws ModelData.Bad {
        if (!m.has("elements") || m.getAsJsonArray("elements").isEmpty()) throw new ModelData.Bad("no_cubes");
        // Newer Blockbench keeps the groups' own settings apart from the outliner.
        Map<String, JsonObject> groups = new HashMap<>();
        if (m.has("groups")) {
            for (JsonElement e : m.getAsJsonArray("groups")) {
                JsonObject g = e.getAsJsonObject();
                if (g.has("uuid")) groups.put(g.get("uuid").getAsString(), g);
            }
        }
        Map<String, Group> parents = new HashMap<>();
        Set<String> hidden = new HashSet<>();
        if (m.has("outliner")) outline(m.getAsJsonArray("outliner"), null, false, 0, groups, parents, hidden);

        JsonArray pictures = m.has("textures") ? m.getAsJsonArray("textures") : new JsonArray();
        JsonObject resolution = m.has("resolution") ? m.getAsJsonObject("resolution") : new JsonObject();
        // Only the textures some face wears, numbered in the order they are met.
        Map<Integer, Integer> used = new LinkedHashMap<>();
        List<ModelData.Texture> textures = new ArrayList<>();
        List<float[]> scale = new ArrayList<>();

        List<ModelData.Cube> cubes = new ArrayList<>();
        for (JsonElement element : m.getAsJsonArray("elements")) {
            JsonObject c = element.getAsJsonObject();
            String type = c.has("type") ? c.get("type").getAsString() : "cube";
            if (type.equals("mesh") || type.equals("texture_mesh") || c.has("vertices")) throw new ModelData.Bad("mesh");
            if (!type.equals("cube")) continue; // locators, cameras and the like are not drawn
            String uuid = c.has("uuid") ? c.get("uuid").getAsString() : "";
            if (hidden.contains(uuid) || off(c)) continue;
            float[] from = point(c.get("from"), null).clone(), to = point(c.get("to"), null).clone();
            float inflate = c.has("inflate") ? c.get("inflate").getAsFloat() : 0;
            for (int i = 0; i < 3; i++) {
                from[i] -= inflate;
                to[i] += inflate;
            }
            List<float[]> rot = new ArrayList<>();
            float[] angles = point(c.get("rotation"), new float[3]), origin = point(c.get("origin"), new float[3]);
            for (int i = 0; i < 3; i++) turn(rot, origin, i, angles[i]); // Blockbench turns about x, then y, then z
            for (Group g = parents.get(uuid); g != null; g = g.up) {
                for (int i = 0; i < 3; i++) turn(rot, g.origin, i, g.angles[i]);
            }
            ModelData.Face[] faces = new ModelData.Face[6];
            JsonObject sides = c.has("faces") ? c.getAsJsonObject("faces") : new JsonObject();
            for (int i = 0; i < 6; i++) {
                if (!sides.has(NAMES[i])) continue;
                JsonObject f = sides.getAsJsonObject(NAMES[i]);
                JsonElement which = f.get("texture");
                if (which == null || !which.isJsonPrimitive() || !which.getAsJsonPrimitive().isNumber() || !f.has("uv")) continue;
                int index = which.getAsInt();
                Integer t = used.get(index);
                if (t == null) {
                    if (index < 0 || index >= pictures.size()) throw new ModelData.Bad("bad_file");
                    if (textures.size() >= ModelData.MAX_TEXTURES) throw new ModelData.Bad("textures", ModelData.MAX_TEXTURES);
                    JsonObject picture = pictures.get(index).getAsJsonObject();
                    ModelData.Texture texture = embedded(picture);
                    t = textures.size();
                    used.put(index, t);
                    textures.add(texture);
                    // The faces are measured in the project's units, which need not be the picture's pixels.
                    scale.add(new float[]{texture.w() / unit(picture, "uv_width", resolution, "width", texture.w()),
                            texture.h() / unit(picture, "uv_height", resolution, "height", texture.h())});
                }
                JsonArray uv = f.getAsJsonArray("uv");
                ModelData.Texture texture = textures.get(t);
                float[] k = scale.get(t);
                faces[i] = new ModelData.Face(t,
                        within(uv.get(0).getAsFloat() * k[0], texture.w()), within(uv.get(1).getAsFloat() * k[1], texture.h()),
                        within(uv.get(2).getAsFloat() * k[0], texture.w()), within(uv.get(3).getAsFloat() * k[1], texture.h()),
                        faceTurn(f));
            }
            add(cubes, from, to, rot, faces);
        }
        if (cubes.isEmpty()) throw new ModelData.Bad("no_faces");
        return new ModelData(textures, cubes);
    }

    private static float unit(JsonObject picture, String own, JsonObject resolution, String shared, int otherwise) {
        float v = picture.has(own) ? picture.get(own).getAsFloat() : resolution.has(shared) ? resolution.get(shared).getAsFloat() : 0;
        return v > 0 ? v : otherwise;
    }

    private static ModelData.Texture embedded(JsonObject picture) throws ModelData.Bad {
        String name = picture.has("name") ? picture.get("name").getAsString() : "?";
        if (name.length() > 40) name = name.substring(0, 40);
        String source = picture.has("source") ? picture.get("source").getAsString() : "";
        String head = "data:image/png;base64,";
        if (!source.startsWith(head)) throw new ModelData.Bad("embed", name);
        byte[] png;
        try {
            png = Base64.getDecoder().decode(source.substring(head.length()));
        } catch (IllegalArgumentException e) {
            throw new ModelData.Bad("texture_png", name);
        }
        return texture(png, name);
    }

    /** Switched off in the editor: not shown, or not to be exported. */
    private static boolean off(JsonObject o) {
        return o.has("visibility") && !o.get("visibility").getAsBoolean() || o.has("export") && !o.get("export").getAsBoolean();
    }

    private static void outline(JsonArray nodes, Group up, boolean off, int depth, Map<String, JsonObject> groups,
                                Map<String, Group> parents, Set<String> hidden) throws ModelData.Bad {
        if (depth > 32) throw new ModelData.Bad("too_deep");
        for (JsonElement e : nodes) {
            if (e.isJsonPrimitive()) {
                if (up != null) parents.put(e.getAsString(), up);
                if (off) hidden.add(e.getAsString());
                continue;
            }
            JsonObject node = e.getAsJsonObject();
            JsonObject own = node.has("uuid") ? groups.getOrDefault(node.get("uuid").getAsString(), node) : node;
            Group group = new Group(point(own.has("origin") ? own.get("origin") : node.get("origin"), new float[3]),
                    point(own.has("rotation") ? own.get("rotation") : node.get("rotation"), new float[3]), up);
            if (node.has("children")) {
                outline(node.getAsJsonArray("children"), group, off || off(node) || off(own), depth + 1, groups, parents, hidden);
            }
        }
    }

    // ---- the game's own block and item models ----

    private static ModelData game(JsonObject m, Path folder, String base) throws ModelData.Bad, IOException {
        if (!m.has("elements") || m.getAsJsonArray("elements").isEmpty()) throw new ModelData.Bad("no_elements");
        JsonObject names = m.has("textures") ? m.getAsJsonObject("textures") : new JsonObject();
        Set<String> wanted = new HashSet<>();
        for (JsonElement e : m.getAsJsonArray("elements")) {
            JsonObject faces = e.getAsJsonObject().getAsJsonObject("faces");
            if (faces == null) continue;
            for (var f : faces.entrySet()) {
                JsonElement t = f.getValue().getAsJsonObject().get("texture");
                if (t != null) wanted.add(path(names, t.getAsString()));
            }
        }
        Map<String, Integer> used = new LinkedHashMap<>();
        List<ModelData.Texture> textures = new ArrayList<>();
        List<ModelData.Cube> cubes = new ArrayList<>();
        for (JsonElement element : m.getAsJsonArray("elements")) {
            JsonObject c = element.getAsJsonObject();
            float[] from = point(c.get("from"), null).clone(), to = point(c.get("to"), null).clone();
            float[] wasFrom = from.clone(), wasTo = to.clone(); // the default uv goes by the cube before "rescale"
            List<float[]> rot = new ArrayList<>();
            if (c.has("rotation")) {
                JsonObject r = c.getAsJsonObject("rotation");
                float[] origin = point(r.get("origin"), new float[]{8, 8, 8});
                int single = -1;
                float angle = 0;
                if (r.has("axis")) {
                    single = "xyz".indexOf(r.get("axis").getAsString());
                    if (single < 0 || r.get("axis").getAsString().length() != 1 || !r.has("angle")) throw new ModelData.Bad("rotation");
                    angle = r.get("angle").getAsFloat();
                } else if (!r.has("x") && !r.has("y") && !r.has("z")) {
                    throw new ModelData.Bad("rotation");
                }
                if (single >= 0 && r.has("rescale") && r.get("rescale").getAsBoolean()) {
                    // The game stretches the two other axes so that the turned cube still spans the block.
                    float k = 1 / (float) Math.max(0.1, Math.abs(Math.cos(Math.toRadians(angle))));
                    for (int i = 0; i < 3; i++) {
                        if (i == single) continue;
                        from[i] = origin[i] + (from[i] - origin[i]) * k;
                        to[i] = origin[i] + (to[i] - origin[i]) * k;
                    }
                }
                if (single >= 0) turn(rot, origin, single, angle);
                else for (int i = 0; i < 3; i++) if (r.has("xyz".substring(i, i + 1))) turn(rot, origin, i, r.get("xyz".substring(i, i + 1)).getAsFloat());
            }
            ModelData.Face[] faces = new ModelData.Face[6];
            JsonObject sides = c.has("faces") ? c.getAsJsonObject("faces") : new JsonObject();
            for (int i = 0; i < 6; i++) {
                if (!sides.has(NAMES[i])) continue;
                JsonObject f = sides.getAsJsonObject(NAMES[i]);
                if (!f.has("texture")) continue;
                String path = path(names, f.get("texture").getAsString());
                Integer t = used.get(path);
                if (t == null) {
                    if (textures.size() >= ModelData.MAX_TEXTURES) throw new ModelData.Bad("textures", ModelData.MAX_TEXTURES);
                    ModelData.Texture texture = beside(folder, path, wanted.size() == 1 ? base : null);
                    t = textures.size();
                    used.put(path, t);
                    textures.add(texture);
                }
                float[] uv;
                if (f.has("uv")) {
                    JsonArray a = f.getAsJsonArray("uv");
                    uv = new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat(), a.get(3).getAsFloat()};
                } else {
                    uv = defaultUv(i, wasFrom, wasTo);
                }
                ModelData.Texture texture = textures.get(t);
                float kx = texture.w() / 16f, ky = texture.h() / 16f;
                faces[i] = new ModelData.Face(t, within(uv[0] * kx, texture.w()), within(uv[1] * ky, texture.h()),
                        within(uv[2] * kx, texture.w()), within(uv[3] * ky, texture.h()), faceTurn(f));
            }
            add(cubes, from, to, rot, faces);
        }
        if (cubes.isEmpty()) throw new ModelData.Bad("no_faces");
        return new ModelData(textures, cubes);
    }

    /** The piece the game takes where a face names none, in sixteenths of the texture. */
    private static float[] defaultUv(int side, float[] a, float[] b) {
        return switch (side) {
            case 0 -> new float[]{16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]};
            case 1 -> new float[]{a[0], 16 - b[1], b[0], 16 - a[1]};
            case 2 -> new float[]{16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]};
            case 3 -> new float[]{a[2], 16 - b[1], b[2], 16 - a[1]};
            case 4 -> new float[]{a[0], a[2], b[0], b[2]};
            default -> new float[]{a[0], 16 - b[2], b[0], 16 - a[2]};
        };
    }

    /** What a face's "#name" stands for, through names that stand for other names. */
    private static String path(JsonObject names, String value) throws ModelData.Bad {
        String at = value;
        for (int i = 0; i < 16; i++) {
            if (!at.startsWith("#")) return at;
            JsonElement next = names.get(at.substring(1));
            if (next == null) break;
            // Newer packs may write {"sprite": path, ...}.
            at = next.isJsonObject() ? next.getAsJsonObject().get("sprite").getAsString() : next.getAsString();
        }
        throw new ModelData.Bad("texture_name", value.length() > 40 ? value.substring(0, 40) : value);
    }

    /** The PNG beside the model: named as the texture, or, for a model of one texture, as the model. */
    private static ModelData.Texture beside(Path folder, String path, String model) throws ModelData.Bad, IOException {
        String last = path.substring(Math.max(path.lastIndexOf('/'), Math.max(path.lastIndexOf('\\'), path.lastIndexOf(':'))) + 1);
        if (last.toLowerCase(Locale.ROOT).endsWith(".png")) last = last.substring(0, last.length() - 4);
        String file = last + ".png";
        if (!plainName(file) || !Files.isRegularFile(folder.resolve(file))) {
            String other = model == null ? null : model + ".png";
            if (other == null || !plainName(other) || !Files.isRegularFile(folder.resolve(other))) {
                throw new ModelData.Bad("texture_missing", file.length() > 60 ? file.substring(0, 60) : file);
            }
            file = other;
        }
        byte[] png = bytes(folder.resolve(file), ModelData.MAX_BYTES);
        if (png == null) throw new ModelData.Bad("too_big");
        return texture(png, file);
    }
}
