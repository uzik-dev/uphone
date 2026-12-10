package dev.vlads.uphone.craft;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What has to be gathered to make something: every ingredient is followed down through its own recipes until only
 * things found in the world are left. Crafts are rounded up to the recipe's output and leftovers are shared.
 */
public final class Materials {
    /** Gathered in the world although some recipe gives them too. */
    private static final Set<String> NATURAL = Set.of(
            "coal", "diamond", "emerald", "lapis_lazuli", "redstone", "quartz", "raw_iron", "raw_gold", "raw_copper",
            "wheat", "slime_ball", "honey_bottle", "resin_clump", "leather", "andesite", "diorite", "granite",
            "magma_block");

    /** Guards the search against a data set that branches without end. */
    private static final int BUDGET = 50_000;

    public record Amount(Item item, long count) {
    }

    /** {@code crafts} runs of the recipe, giving {@code made} of the item. */
    public record Step(Item item, long crafts, long made, Recipes.Kind kind) {
    }

    /** {@code raw} is what to gather, most first; {@code steps} is the order to make things in. */
    public record Breakdown(List<Amount> raw, List<Step> steps) {
    }

    private record Choice(Recipes.Recipe recipe, List<Item> picks) {
    }

    private final Recipes recipes;
    private final Map<Item, Choice> chosen = new HashMap<>();
    private final Set<Item> done = new HashSet<>();
    private final Set<Item> path = new HashSet<>();
    /** Items in the order they were settled: every ingredient comes before what is made of it. */
    private final List<Item> order = new ArrayList<>();
    private int visits;

    private Materials(Recipes recipes) {
        this.recipes = recipes;
    }

    public static Breakdown of(Recipes recipes, Item target, long quantity) {
        Materials m = new Materials(recipes);
        m.settle(target, true);
        Map<Item, Long> need = new HashMap<>();
        need.put(target, quantity);
        List<Amount> raw = new ArrayList<>();
        List<Step> steps = new ArrayList<>();
        for (int i = m.order.size() - 1; i >= 0; i--) { // from the target down, so each total is complete
            Item item = m.order.get(i);
            long n = need.getOrDefault(item, 0L);
            if (n == 0) continue;
            Choice c = m.chosen.get(item);
            if (c == null) {
                raw.add(new Amount(item, n));
                continue;
            }
            int out = c.recipe().count();
            long crafts = (n + out - 1) / out;
            for (Item pick : c.picks()) need.merge(pick, crafts, Long::sum);
            steps.add(new Step(item, crafts, crafts * out, c.recipe().kind()));
        }
        raw.sort((a, b) -> Long.compare(b.count(), a.count()));
        Collections.reverse(steps);
        return new Breakdown(raw, steps);
    }

    /**
     * Chooses how this item is got without ever needing itself. False when every recipe for it leads back to an item
     * on the way here, so the caller has to try something else.
     */
    private boolean settle(Item item, boolean target) {
        if (done.contains(item)) return true;
        if (!path.add(item)) return false;
        boolean any = false;
        if (++visits < BUDGET) {
            for (Recipes.Recipe r : recipes.of(item)) {
                if (!usable(r)) continue;
                any = true;
                List<Item> picks = picks(r);
                if (picks == null) continue;
                chosen.put(item, new Choice(r, picks));
                finish(item);
                return true;
            }
        }
        if (!any || target) { // found in the world
            finish(item);
            return true;
        }
        path.remove(item);
        return false;
    }

    private void finish(Item item) {
        path.remove(item);
        done.add(item);
        order.add(item);
    }

    /** One item for each filled cell, or null when some cell has none that works. */
    private List<Item> picks(Recipes.Recipe r) {
        Map<List<Item>, Item> found = new HashMap<>();
        List<Item> picks = new ArrayList<>();
        for (List<Item> slot : r.slots()) {
            if (slot.isEmpty()) continue;
            Item pick = found.get(slot);
            if (pick == null) {
                for (Item option : slot) {
                    if (settle(option, false)) {
                        pick = option;
                        break;
                    }
                }
                if (pick == null) return null;
                found.put(slot, pick);
            }
            picks.add(pick);
        }
        return picks;
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getPath();
    }

    private static boolean usable(Recipes.Recipe r) {
        String result = id(r.result());
        if (NATURAL.contains(result)) return false;
        // A recipe that needs its own result (copying a smithing template) never helps to get the first one.
        for (List<Item> slot : r.slots()) if (slot.size() == 1 && slot.getFirst() == r.result()) return false;
        return switch (r.kind()) {
            case CRAFTING, SMITHING -> true;
            // Nobody smelts tools for nuggets or mines ore only to count it.
            case SMELTING -> !result.endsWith("_nugget") && !r.slots().getFirst().stream().allMatch(i -> id(i).endsWith("_ore"));
            // The other furnaces repeat smelting. The stonecutter makes nothing the rest cannot, except turning
            // stone back into cobblestone, which would send cobblestone round in a circle.
            case BLASTING, SMOKING, CAMPFIRE, STONECUTTING -> false;
        };
    }
}
