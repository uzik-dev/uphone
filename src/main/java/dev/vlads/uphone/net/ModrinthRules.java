package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What a phone may take from Modrinth, as plain rules with nothing of the game in them, so they can be tested alone:
 * which address a file may come from, what it may be called, which version of a project fits this game, which
 * projects a version asks for. The files themselves are fetched and checked in {@link Modrinth}.
 */
public final class ModrinthRules {
    /** The only host a file is taken from. */
    public static final String CDN = "cdn.modrinth.com";
    /** The loader a mod must be made for, and the one Modrinth gives to resource packs. */
    public static final String MOD_LOADER = "fabric", PACK_LOADER = "minecraft";

    /** The categories offered as filters, as Modrinth names them; the first, empty, is "all". Nothing else is put into a search. */
    public static final List<String> MOD_CATEGORIES = List.of("", "optimization", "utility", "adventure", "decoration", "equipment",
            "library", "magic", "storage", "technology", "mobs", "worldgen", "food", "game-mechanics", "transportation", "social",
            "economy", "management", "minigame", "cursed");
    public static final List<String> PACK_CATEGORIES = List.of("", "vanilla-like", "simplistic", "realistic", "themed", "decoration",
            "tweaks", "utility", "combat", "gui", "fonts", "audio", "cursed", "modded");
    /** The resolutions of resource packs; the first, empty, is "any". */
    public static final List<String> RESOLUTIONS = List.of("", "8x-", "16x", "32x", "64x", "128x", "256x", "512x+");
    /** The orders a list can come in; the first is the best match for a text, or the most downloaded when there is none. */
    public static final List<String> SORTS = List.of("relevance", "downloads", "follows", "updated", "newest");
    /** The sides of a mod: any, works on the client, works on a server. */
    public static final List<String> SIDES = List.of("any", "client", "server");

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 ._()+\\-]{0,100}");
    private static final Pattern SHA512 = Pattern.compile("[0-9a-f]{128}");
    private static final Pattern PROJECT = Pattern.compile("[A-Za-z0-9]{8}");

    private ModrinthRules() {
    }

    /** An https address on the Modrinth file host: no other host, no login in front, no odd port. */
    public static boolean trustedUrl(String url) {
        if (url == null || url.length() > 500) return false;
        try {
            URI u = new URI(url);
            return "https".equals(u.getScheme()) && CDN.equals(u.getHost()) && u.getUserInfo() == null
                    && (u.getPort() == -1 || u.getPort() == 443) && u.getPath() != null && u.getPath().startsWith("/data/");
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    /**
     * The facets of a search, as the JSON Modrinth wants: every group must hold (a mod for this game made for Fabric,
     * in the category, on the side) and inside a group any one will do. Only the fixed words above are let through, in
     * the place of a word that is not one the filter is left out.
     *
     * @param category one of the categories of its kind, or empty
     * @param side     one of {@link #SIDES}; only mods have sides
     * @param resolution one of {@link #RESOLUTIONS}; only resource packs have them
     */
    public static String facets(String game, boolean mod, String category, String side, String resolution) {
        StringBuilder out = new StringBuilder("[[\"project_type:").append(mod ? "mod" : "resourcepack").append("\"]");
        out.append(",[\"versions:").append(game.replace("\"", "")).append("\"]");
        if (mod) out.append(",[\"categories:").append(MOD_LOADER).append("\"]");
        if (category != null && !category.isEmpty() && (mod ? MOD_CATEGORIES : PACK_CATEGORIES).contains(category)) {
            out.append(",[\"categories:").append(category).append("\"]");
        }
        if (!mod && resolution != null && !resolution.isEmpty() && RESOLUTIONS.contains(resolution)) {
            out.append(",[\"categories:").append(resolution).append("\"]");
        }
        if (mod && "client".equals(side)) out.append(",[\"client_side:required\",\"client_side:optional\"]");
        if (mod && "server".equals(side)) out.append(",[\"server_side:required\",\"server_side:optional\"]");
        return out.append(']').toString();
    }

    /** Modrinth's name for an order: the first of {@link #SORTS} means a match for the text, or downloads without one. */
    public static String index(int sort, boolean hasText) {
        int i = Math.max(0, Math.min(SORTS.size() - 1, sort));
        return i == 0 && !hasText ? "downloads" : SORTS.get(i);
    }

    /** A project id as Modrinth writes it. Anything else is not put into an address. */
    public static boolean projectId(String id) {
        return id != null && PROJECT.matcher(id).matches();
    }

    /**
     * The file name to save under, or null when it cannot be trusted: no folders, no dots at the front, only the
     * extension that belongs to the kind (jar for a mod, zip for a pack).
     */
    public static String safeName(String name, boolean mod) {
        if (name == null || !NAME.matcher(name).matches() || name.contains("..")) return null;
        String ext = mod ? ".jar" : ".zip";
        return name.toLowerCase(Locale.ROOT).endsWith(ext) ? name : null;
    }

    public static boolean validHash(String hex) {
        return hex != null && SHA512.matcher(hex.toLowerCase(Locale.ROOT)).matches();
    }

    /** How much a version type is liked: a release beats a beta, a beta beats an alpha. */
    private static int rank(String type) {
        return switch (type == null ? "" : type) {
            case "release" -> 2;
            case "beta" -> 1;
            default -> 0;
        };
    }

    private static boolean has(JsonObject o, String key, String value) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return false;
        for (JsonElement e : o.getAsJsonArray(key)) if (e.isJsonPrimitive() && value.equals(e.getAsString())) return true;
        return false;
    }

    /** One file of a version, ready to be fetched and checked. */
    public record File(String url, String name, String sha512, long size, String versionName, String versionId) {
    }

    /**
     * The newest best version for this game and loader, or null when none fits. Versions arrive newest first from
     * Modrinth; a release is preferred to a beta and a beta to an alpha, and among equals the first stands.
     */
    public static File pick(JsonArray versions, String game, boolean mod, long maxBytes) {
        File best = null;
        int bestRank = -1;
        for (JsonElement e : versions) {
            if (!e.isJsonObject()) continue;
            JsonObject v = e.getAsJsonObject();
            if (!has(v, "game_versions", game) || !has(v, "loaders", mod ? MOD_LOADER : PACK_LOADER)) continue;
            int rank = rank(str(v, "version_type"));
            if (rank <= bestRank) continue;
            File file = file(v, mod, maxBytes);
            if (file == null) continue;
            best = file;
            bestRank = rank;
        }
        return best;
    }

    private static File file(JsonObject version, boolean mod, long maxBytes) {
        if (!version.has("files") || !version.get("files").isJsonArray()) return null;
        JsonObject chosen = null;
        for (JsonElement e : version.getAsJsonArray("files")) {
            if (!e.isJsonObject()) continue;
            JsonObject f = e.getAsJsonObject();
            if (safeName(str(f, "filename"), mod) == null) continue;
            if (f.has("primary") && f.get("primary").getAsBoolean()) {
                chosen = f;
                break;
            }
            if (chosen == null) chosen = f;
        }
        if (chosen == null || !chosen.has("hashes") || !chosen.get("hashes").isJsonObject()) return null;
        String hash = str(chosen.getAsJsonObject("hashes"), "sha512");
        String url = str(chosen, "url");
        long size = chosen.has("size") && chosen.get("size").isJsonPrimitive() ? chosen.get("size").getAsLong() : -1;
        if (!validHash(hash) || !trustedUrl(url) || size <= 0 || size > maxBytes) return null;
        return new File(url, str(chosen, "filename"), hash.toLowerCase(Locale.ROOT), size, str(version, "version_number"),
                str(version, "id"));
    }

    /** The projects a version cannot do without. */
    public static List<String> required(JsonObject version) {
        List<String> ids = new ArrayList<>();
        if (!version.has("dependencies") || !version.get("dependencies").isJsonArray()) return ids;
        for (JsonElement e : version.getAsJsonArray("dependencies")) {
            if (!e.isJsonObject()) continue;
            JsonObject d = e.getAsJsonObject();
            String id = str(d, "project_id");
            if ("required".equals(str(d, "dependency_type")) && projectId(id) && !ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    /** The version object the pick came from, so that its dependencies can be read. */
    public static JsonObject versionOf(JsonArray versions, String versionId) {
        for (JsonElement e : versions) {
            if (e.isJsonObject() && versionId.equals(str(e.getAsJsonObject(), "id"))) return e.getAsJsonObject();
        }
        return null;
    }

    static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }
}
