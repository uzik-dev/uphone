package dev.vlads.uphone.ui;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The 3D phone is a client-side item: a stick whose item model points at one of our phone models (assets
 * uphone/items). Nothing is registered, so servers never see it.
 */
public final class PhoneItems {
    /** The last few hundred looks: others' stickers can be anywhere, so there is no end to the kinds of stack. */
    private static final Map<String, ItemStack> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ItemStack> eldest) {
            return size() > 256;
        }
    };

    private PhoneItems() {
    }

    /**
     * @param look  make * 10 + colour
     * @param style the case, the charm and the stickers
     * @param pose  "" as an item; "up_" turned for the arm raised in front of the chest; "side_" lying sideways
     *              in the hand held out for a selfie
     * @param owner another player's nick, for the picture on their case; empty for this player
     * @param shut  a folding one is folded shut
     * @param cracked how cracked its glass is, 0 to {@link Cracks#MAX}
     * @param screen the nick of the player whose home screen it shows, this player's too; empty for none
     */
    public static ItemStack stack(int look, PhoneStyle style, String pose, String owner, boolean shut, int cracked,
                                  String screen) {
        int make = Math.floorMod(look / 10, PhoneModel.values().length), color = Math.floorMod(look % 10, 6);
        String name = "phone_" + pose + make + "_" + color;
        int known = style.code(); // PhoneStyle.of made it one of the real ones, whatever the relay passed on
        // Whose phone it is matters for their picture and for a half heart, which looks for the other half near them.
        boolean theirs = style.cover() == PhoneStyle.Case.CUSTOM || style.charm() == PhoneStyle.Charm.CUSTOM
                || style.charm() == PhoneStyle.Charm.HEART_LEFT || style.charm() == PhoneStyle.Charm.HEART_RIGHT;
        String art = theirs || style.stickers().stream().anyMatch(s -> Stickers.picture(s) == Stickers.CUSTOM) ? owner : "";
        int broken = Math.max(0, Math.min(Cracks.MAX, cracked));
        List<Float> numbers = List.of((float) known, (float) style.spot().ordinal(), (float) broken);
        List<Integer> stickers = style.stickers(); // whole numbers: a float is not exact past sixteen million
        boolean folded = shut && (make == PhoneModel.DUO.ordinal() || make == PhoneModel.FLIP.ordinal());
        return CACHE.computeIfAbsent(name + "/" + known + "/" + style.spot() + "/" + stickers + "/" + art + "/" + folded + "/" + broken + "/" + screen, key -> {
            ItemStack s = new ItemStack(Items.STICK);
            s.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("uphone", name));
            if (known != 0 || !stickers.isEmpty() || folded || broken != 0 || !screen.isEmpty()) {
                s.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(numbers, List.of(folded), List.of(art, screen), stickers));
            }
            return s;
        });
    }

    private static final String[][] NAMES = {
            {"uphone", "iphone", "айфон", "телефон", "phone"},
            {"samsung", "samsuzh", "nova", "самсунг", "galaxy"},
            {"retro", "nokia", "нокиа", "кнопочный"},
            {"slate", "слейт", "goozle", "pixel"}};

    /**
     * Rename any item in an anvil to a phone's name ("iPhone", "Samsung", "Nokia") and it looks like that phone, for
     * you and for everyone else who runs the mod. Returns the stack to draw instead, or the same stack.
     */
    public static ItemStack disguise(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return stack;
        var name = stack.get(DataComponents.CUSTOM_NAME);
        if (name == null) return stack;
        String n = name.getString().trim().toLowerCase(java.util.Locale.ROOT);
        for (int make = 0; make < NAMES.length; make++)
            for (String key : NAMES[make])
                if (n.equals(key) || (n.startsWith(key + " ") && n.substring(key.length()).matches("( (\\d{1,4}|pro|max|plus|mini|ultra))+"))) return stack(make * 10 + Phone.INSTANCE.looks() % 10, PhoneStyle.PLAIN, "", "", false, 0, "");
        return stack;
    }

    public static boolean isNamedPhone(ItemStack stack) {
        return stack != null && !stack.isEmpty() && disguise(stack) != stack;
    }
}
