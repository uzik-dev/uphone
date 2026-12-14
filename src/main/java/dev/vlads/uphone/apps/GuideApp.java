package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A pocket guide: mobs (health, what they drop, where to look), enchantments and good sets of them. Health, names and
 * the enchantments' limits are asked of the game; the short notes are our own.
 */
public final class GuideApp extends App {
    private static final float TAB_Y = 48, TOP = 74, ROW = 24;
    private static final String[] TABS = {"mobs", "enchants", "sets"};

    /** The mob, where to look for it, what it drops (item ids). */
    private record Mob(String id, String where, String... drops) {
    }

    private static final List<Mob> MOBS = List.of(
            new Mob("zombie", "night", "rotten_flesh", "iron_ingot", "carrot", "potato"),
            new Mob("skeleton", "night", "bone", "arrow"),
            new Mob("creeper", "night", "gunpowder"),
            new Mob("spider", "night", "string", "spider_eye"),
            new Mob("cave_spider", "mineshaft", "string", "spider_eye"),
            new Mob("enderman", "end_night", "ender_pearl"),
            new Mob("witch", "swamp_hut", "redstone", "glowstone_dust", "sugar", "glass_bottle"),
            new Mob("slime", "swamp_slime", "slime_ball"),
            new Mob("phantom", "no_sleep", "phantom_membrane"),
            new Mob("drowned", "water", "rotten_flesh", "copper_ingot", "trident"),
            new Mob("husk", "desert", "rotten_flesh"),
            new Mob("stray", "snow", "bone", "arrow"),
            new Mob("guardian", "monument", "prismarine_shard", "prismarine_crystals", "cod"),
            new Mob("elder_guardian", "monument", "prismarine_shard", "wet_sponge"),
            new Mob("pillager", "outpost", "arrow", "crossbow", "emerald"),
            new Mob("evoker", "mansion", "totem_of_undying", "emerald"),
            new Mob("vindicator", "mansion", "emerald"),
            new Mob("ravager", "raid", "saddle"),
            new Mob("blaze", "fortress", "blaze_rod"),
            new Mob("wither_skeleton", "fortress", "coal", "bone", "wither_skeleton_skull"),
            new Mob("ghast", "nether", "ghast_tear", "gunpowder"),
            new Mob("magma_cube", "nether", "magma_cream"),
            new Mob("piglin", "crimson", "golden_sword"),
            new Mob("hoglin", "crimson", "porkchop", "leather"),
            new Mob("zombified_piglin", "nether", "gold_nugget", "rotten_flesh"),
            new Mob("strider", "lava", "string"),
            new Mob("shulker", "end_city", "shulker_shell"),
            new Mob("ender_dragon", "end", "dragon_egg"),
            new Mob("wither", "summon", "nether_star"),
            new Mob("warden", "deep_dark", "sculk_catalyst"),
            new Mob("cow", "plains", "beef", "leather"),
            new Mob("pig", "plains", "porkchop"),
            new Mob("sheep", "plains", "mutton", "white_wool"),
            new Mob("chicken", "plains", "chicken", "feather", "egg"),
            new Mob("rabbit", "desert", "rabbit", "rabbit_hide", "rabbit_foot"),
            new Mob("horse", "plains", "leather"),
            new Mob("wolf", "forest"),
            new Mob("fox", "taiga"),
            new Mob("bee", "flowers"),
            new Mob("squid", "water", "ink_sac"),
            new Mob("glow_squid", "deep_water", "glow_ink_sac"),
            new Mob("turtle", "beach", "turtle_scute", "seagrass"),
            new Mob("iron_golem", "village", "iron_ingot", "poppy"),
            new Mob("villager", "village"));

    /** A good set for a thing: the item shown and the enchantments to put on it. */
    private record Set(String item, String... enchants) {
    }

    private static final List<Set> SETS = List.of(
            new Set("diamond_sword", "sharpness", "looting", "sweeping_edge", "unbreaking", "mending"),
            new Set("diamond_pickaxe", "efficiency", "fortune", "unbreaking", "mending"),
            new Set("iron_pickaxe", "efficiency", "silk_touch", "unbreaking", "mending"),
            new Set("diamond_axe", "efficiency", "sharpness", "unbreaking", "mending"),
            new Set("bow", "power", "flame", "punch", "infinity", "unbreaking"),
            new Set("crossbow", "quick_charge", "multishot", "unbreaking", "mending"),
            new Set("trident", "loyalty", "channeling", "impaling", "unbreaking", "mending"),
            new Set("diamond_helmet", "protection", "respiration", "aqua_affinity", "unbreaking", "mending"),
            new Set("diamond_chestplate", "protection", "unbreaking", "mending"),
            new Set("diamond_leggings", "protection", "swift_sneak", "unbreaking", "mending"),
            new Set("diamond_boots", "protection", "feather_falling", "depth_strider", "soul_speed", "mending"),
            new Set("elytra", "unbreaking", "mending"),
            new Set("fishing_rod", "luck_of_the_sea", "lure", "unbreaking", "mending"),
            new Set("mace", "density", "wind_burst", "unbreaking", "mending"));

    private int tab;
    private float scroll;
    /** The opened mob or enchantment, -1 on a list. */
    private int open = -1;

    GuideApp() {
        super("guide");
    }

    @Override
    public void hidden() {
        open = -1;
        scroll = 0;
    }

    @Override
    public boolean back() {
        if (open < 0) return false;
        open = -1;
        return true;
    }

    private static List<Holder.Reference<Enchantment>> enchants() {
        var level = Minecraft.getInstance().level;
        if (level == null) return List.of();
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements()
                .sorted(Comparator.comparing((Holder.Reference<Enchantment> e) -> e.value().description().getString()))
                .collect(Collectors.toList());
    }

    private static EntityType<?> type(Mob m) {
        return BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(m.id()));
    }

    private static String itemName(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id))).getHoverName().getString();
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id)));
    }

    @SuppressWarnings("unchecked")
    private static String health(Mob m) {
        EntityType<?> type = type(m);
        if (!DefaultAttributes.hasSupplier(type)) return "?";
        double hp = DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) type).getValue(Attributes.MAX_HEALTH);
        return String.valueOf((int) Math.round(hp));
    }

    private int size() {
        return tab == 0 ? MOBS.size() : tab == 1 ? enchants().size() : SETS.size();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        if (open >= 0) {
            page(g);
            return;
        }
        List<Holder.Reference<Enchantment>> enchants = tab == 1 ? enchants() : List.of();
        Draw.clip(g, 0, (int) TOP, w, Phone.H - 24);
        for (int i = 0; i < size(); i++) {
            float y = TOP + i * ROW - scroll;
            if (y < TOP - ROW || y > Phone.H) continue;
            Draw.roundRect(g, 8, y + 1, w - 16, ROW - 3, 7, Ui.CELL);
            String left, right = "";
            if (tab == 0) {
                Mob m = MOBS.get(i);
                left = type(m).getDescription().getString();
                right = "❤ " + health(m);
            } else if (tab == 1) {
                Enchantment e = enchants.get(i).value();
                left = e.description().getString();
                right = tr("uphone.guide.max", e.getMaxLevel());
            } else {
                left = itemName(SETS.get(i).item());
            }
            Draw.text(g, Draw.fit(left, w - 80), 16, y + 8, Ui.LABEL);
            if (right.isEmpty()) Ui.chevron(g, w - 22, y + 8);
            else Draw.right(g, right, w - 16, y + 8, Ui.SECONDARY);
        }
        g.disableScissor();
        Draw.centered(g, title(), w / 2f, Phone.STATUS + 6, Ui.LABEL);
        float each = (w - 16) / 3f;
        Draw.roundRect(g, 8, TAB_Y, w - 16, 20, 8, Ui.TINT);
        Draw.roundRect(g, 10 + tab * each, TAB_Y + 2, each - 4, 16, 7, Ui.CELL);
        for (int i = 0; i < 3; i++) {
            Draw.centered(g, Draw.fit(tr("uphone.guide." + TABS[i]), each - 4), 8 + i * each + each / 2, TAB_Y + 6, Ui.LABEL);
        }
    }

    private void page(GuiGraphicsExtractor g) {
        int w = Phone.W;
        float width = w - 24;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        float y = TAB_Y + 6;
        if (tab == 0) {
            Mob m = MOBS.get(open);
            y = Pocket.wrap(g, type(m).getDescription().getString(), w / 2f, y, width, Ui.LABEL, true) + 6;
            y = Pocket.wrap(g, tr("uphone.guide.health", health(m)), 12, y, width, 0xFFFF3B30, false) + 6;
            y = Pocket.wrap(g, tr("uphone.guide.where"), 12, y, width, Ui.SECONDARY, false);
            y = Pocket.wrap(g, tr("uphone.guide.place." + m.where()), 12, y, width, Ui.LABEL, false) + 8;
            y = Pocket.wrap(g, tr("uphone.guide.drops"), 12, y, width, Ui.SECONDARY, false) + 2;
            if (m.drops().length == 0) Pocket.wrap(g, tr("uphone.guide.nothing"), 12, y, width, Ui.LABEL, false);
            for (String drop : m.drops()) {
                g.item(item(drop), 12, Math.round(y));
                Draw.text(g, Draw.fit(itemName(drop), width - 22), 32, y + 4, Ui.LABEL);
                y += 19;
            }
        } else if (tab == 1) {
            List<Holder.Reference<Enchantment>> all = enchants();
            if (open >= all.size()) return;
            Holder.Reference<Enchantment> ref = all.get(open);
            Enchantment e = ref.value();
            y = Pocket.wrap(g, e.description().getString(), w / 2f, y, width, Ui.LABEL, true) + 6;
            y = Pocket.wrap(g, tr("uphone.guide.max_level", e.getMaxLevel()), 12, y, width, Ui.BLUE, false) + 6;
            String note = "uphone.guide.ench." + ref.key().identifier().getPath();
            if (net.minecraft.locale.Language.getInstance().has(note)) {
                y = Pocket.wrap(g, I18n.get(note), 12, y, width, Ui.LABEL, false) + 8;
            }
            String against = all.stream()
                    .filter(o -> !o.equals(ref) && !Enchantment.areCompatible(ref, o))
                    .map(o -> o.value().description().getString()).collect(Collectors.joining(", "));
            if (!against.isEmpty()) {
                y = Pocket.wrap(g, tr("uphone.guide.against"), 12, y, width, Ui.SECONDARY, false);
                Pocket.wrap(g, against, 12, y, width, Ui.LABEL, false);
            }
        } else {
            Set set = SETS.get(open);
            g.item(item(set.item()), w / 2 - 8, Math.round(y));
            y = Pocket.wrap(g, itemName(set.item()), w / 2f, y + 22, width, Ui.LABEL, true) + 8;
            List<Holder.Reference<Enchantment>> all = enchants();
            List<String> names = new ArrayList<>();
            for (String id : set.enchants()) {
                all.stream().filter(e -> e.key().identifier().getPath().equals(id)).findFirst()
                        .ifPresent(e -> names.add(e.value().description().getString()));
            }
            for (String name : names) y = Pocket.wrap(g, "• " + name, 16, y, width - 4, Ui.LABEL, false) + 4;
        }
    }

    @Override
    public boolean click(double mx, double my) {
        if (open >= 0) {
            if (my >= 62 || mx >= 100) return false;
            open = -1;
            phone.click();
            return true;
        }
        if (my >= TAB_Y && my < TAB_Y + 20) {
            tab = Math.max(0, Math.min(2, (int) ((mx - 8) / ((Phone.W - 16) / 3f))));
            scroll = 0;
            phone.click();
            return true;
        }
        int i = (int) Math.floor((my - TOP + scroll) / ROW);
        if (my < TOP || i < 0 || i >= size()) return false;
        open = i;
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        float max = Math.max(0, size() * ROW - (Phone.H - 26 - TOP));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 24));
        return true;
    }
}
