package dev.vlads.uphone.craft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.item.Item;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * Every vanilla recipe, read from the game's own data inside its jar: a server sends its clients only a few. Read
 * once, off the game thread, when first asked for.
 */
public final class Recipes {
    /** In the order a recipe page shows them, which is also how much the calculator prefers them. */
    public enum Kind {
        CRAFTING, SMITHING, SMELTING, BLASTING, SMOKING, CAMPFIRE, STONECUTTING
    }

    /**
     * One recipe. {@code slots} are the cells row by row ({@code width} by {@code height}); each lists the items that
     * fit there and is empty for an empty cell.
     */
    public record Recipe(String name, Kind kind, int width, int height, boolean shapeless, List<List<Item>> slots,
                         Item result, int count) {
    }

    /** Where several recipes give the same thing, the one most players would use. */
    private static final Set<String> USUAL = Set.of("red_dye_from_poppy", "sugar_from_sugar_cane");

    private static CompletableFuture<Recipes> loading;

    private final Map<Item, List<Recipe>> byResult;

    private Recipes(Map<Item, List<Recipe>> byResult) {
        this.byResult = byResult;
    }

    /** Starts the reading on first use. Call from the game thread. */
    public static CompletableFuture<Recipes> load() {
        if (loading == null) {
            loading = CompletableFuture.supplyAsync(Recipes::read, Util.ioPool());
            loading.whenComplete((r, e) -> {
                if (e != null) UPhone.LOG.error("Could not read the game's recipes", e);
            });
        }
        return loading;
    }

    /** The recipes that give this item, the usual one first. */
    public List<Recipe> of(Item item) {
        return byResult.getOrDefault(item, List.of());
    }

    /** Every item some recipe gives. */
    public Set<Item> results() {
        return Collections.unmodifiableSet(byResult.keySet());
    }

    private static Recipes read() {
        ModContainer game = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow();
        Path recipes = game.findPath("data/minecraft/recipe").orElseThrow(() -> new IllegalStateException("No recipes in the game"));
        Map<String, List<String>> tags = new HashMap<>();
        game.findPath("data/minecraft/tags/item").ifPresent(dir -> readTags(dir, tags));

        Map<Item, List<Recipe>> byResult = new HashMap<>();
        for (Path file : jsonFiles(recipes)) {
            try {
                JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                Recipe r = parse(name(recipes, file), o, tags);
                if (r != null) byResult.computeIfAbsent(r.result(), k -> new ArrayList<>()).add(r);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Skipped the recipe {}", file, e);
            }
        }
        Comparator<Recipe> order = Comparator.comparing(Recipe::kind)
                .thenComparing(r -> r.name().startsWith("dye_")) // recolouring comes after making from scratch
                .thenComparingInt(Recipes::rank)
                .thenComparing(Recipe::name);
        byResult.values().forEach(list -> list.sort(order));
        return new Recipes(byResult);
    }

    private static int rank(Recipe r) {
        if (USUAL.contains(r.name())) return 0;
        return r.name().equals(BuiltInRegistries.ITEM.getKey(r.result()).getPath()) ? 1 : 2;
    }

    private static List<Path> jsonFiles(Path dir) {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(".json")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The path under dir, with forward slashes and without ".json". */
    private static String name(Path dir, Path file) {
        String s = dir.relativize(file).toString().replace('\\', '/');
        return s.substring(0, s.length() - ".json".length());
    }

    private static void readTags(Path dir, Map<String, List<String>> tags) {
        for (Path file : jsonFiles(dir)) {
            try {
                List<String> values = new ArrayList<>();
                for (JsonElement e : JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("values")) {
                    values.add(e.isJsonObject() ? e.getAsJsonObject().get("id").getAsString() : e.getAsString());
                }
                tags.put("minecraft:" + name(dir, file), values);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Skipped the tag {}", file, e);
            }
        }
    }

    private static Item item(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key) ? BuiltInRegistries.ITEM.getValue(key) : null;
    }

    /** Adds the items of "id" or "#tag"; tags may hold tags. */
    private static void expand(String id, Map<String, List<String>> tags, Set<String> seen, Set<Item> into) {
        if (id.startsWith("#")) {
            String tag = id.substring(1);
            if (!seen.add(tag)) return;
            for (String v : tags.getOrDefault(tag, List.of())) expand(v, tags, seen, into);
        } else {
            Item i = item(id);
            if (i != null) into.add(i);
        }
    }

    /** One ingredient: an id, a tag or a list of them. Null when nothing is known to fit. */
    private static List<Item> ingredient(JsonElement e, Map<String, List<String>> tags) {
        if (e == null) return null;
        Set<Item> items = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>();
        if (e.isJsonArray()) {
            for (JsonElement one : e.getAsJsonArray()) expand(one.getAsString(), tags, seen, items);
        } else {
            expand(e.getAsString(), tags, seen, items);
        }
        return items.isEmpty() ? null : List.copyOf(items);
    }

    /** Null for what is not a recipe for a new item: repairing, dyeing armour, copying maps, trims and the like. */
    private static Recipe parse(String name, JsonObject o, Map<String, List<String>> tags) {
        String type = o.get("type").getAsString().replace("minecraft:", "");
        JsonObject res = o.has("result") && o.get("result").isJsonObject() ? o.getAsJsonObject("result") : null;
        if (res == null || !res.has("id")) return null;
        Item result = item(res.get("id").getAsString());
        if (result == null) return null;
        int count = res.has("count") ? Math.max(1, res.get("count").getAsInt()) : 1;

        Kind kind = Kind.CRAFTING;
        int width, height;
        boolean shapeless = false;
        List<List<Item>> slots = new ArrayList<>();
        switch (type) {
            case "crafting_shaped" -> {
                JsonArray pattern = o.getAsJsonArray("pattern");
                JsonObject key = o.getAsJsonObject("key");
                height = pattern.size();
                width = 0;
                for (JsonElement row : pattern) width = Math.max(width, row.getAsString().length());
                for (JsonElement row : pattern) {
                    String s = row.getAsString();
                    for (int x = 0; x < width; x++) {
                        char c = x < s.length() ? s.charAt(x) : ' ';
                        slots.add(c == ' ' ? List.of() : ingredient(key.get(String.valueOf(c)), tags));
                    }
                }
            }
            case "crafting_shapeless" -> {
                for (JsonElement e : o.getAsJsonArray("ingredients")) slots.add(ingredient(e, tags));
                shapeless = true;
                width = Math.min(3, slots.size());
                height = (slots.size() + 2) / 3;
            }
            case "crafting_transmute" -> {
                List<Item> input = ingredient(o.get("input"), tags);
                if (input != null) input = input.stream().filter(i -> i != result).toList(); // not "dye it its own colour"
                slots.add(input == null || input.isEmpty() ? null : input);
                int n = o.has("material_count") ? o.getAsJsonObject("material_count").get("min").getAsInt() : 1;
                for (int i = 0; i < n; i++) slots.add(ingredient(o.get("material"), tags));
                shapeless = true;
                width = Math.min(3, slots.size());
                height = (slots.size() + 2) / 3;
            }
            case "crafting_imbue" -> { // tipped arrows: eight around the potion
                List<Item> around = ingredient(o.get("material"), tags), middle = ingredient(o.get("source"), tags);
                for (int i = 0; i < 9; i++) slots.add(i == 4 ? middle : around);
                width = height = 3;
            }
            case "smelting", "blasting", "smoking", "campfire_cooking", "stonecutting" -> {
                kind = switch (type) {
                    case "smelting" -> Kind.SMELTING;
                    case "blasting" -> Kind.BLASTING;
                    case "smoking" -> Kind.SMOKING;
                    case "campfire_cooking" -> Kind.CAMPFIRE;
                    default -> Kind.STONECUTTING;
                };
                slots.add(ingredient(o.get("ingredient"), tags));
                width = height = 1;
            }
            case "smithing_transform" -> {
                kind = Kind.SMITHING;
                slots.add(ingredient(o.get("template"), tags));
                slots.add(ingredient(o.get("base"), tags));
                slots.add(ingredient(o.get("addition"), tags));
                width = 3;
                height = 1;
            }
            default -> {
                return null; // the "special" ones have no fixed ingredients; the plain forms of the useful ones are separate files
            }
        }
        for (List<Item> s : slots) if (s == null) return null; // an ingredient this game does not have
        if (width > 3 || height > 3 || slots.isEmpty()) return null;
        return new Recipe(name, kind, width, height, shapeless, List.copyOf(slots), result, count);
    }
}
