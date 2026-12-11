package dev.vlads.uphone.ui;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The 3D phone is a client-side item: a stick whose item model points at one of our phone models (assets
 * uphone/items). Nothing is registered, so servers never see it.
 */
public final class PhoneItems {
    private static final Map<String, ItemStack> CACHE = new HashMap<>();

    private PhoneItems() {
    }

    /**
     * @param look  make * 10 + colour
     * @param style the case and charm, {@link PhoneStyle#code}
     * @param pose  "" as an item; "up_" turned for the arm raised in front of the chest; "side_" lying sideways
     *              in the hand held out for a selfie
     * @param owner another player's nick, for the picture on their case; empty for this player
     */
    public static ItemStack stack(int look, int style, String pose, String owner) {
        int make = Math.floorMod(look / 10, PhoneModel.values().length), color = Math.floorMod(look % 10, 6);
        String name = "phone_" + pose + make + "_" + color;
        int known = PhoneStyle.of(style).code(); // whatever number the relay passes on, one stack per real style
        String art = known / 100 == PhoneStyle.Case.CUSTOM.ordinal() ? owner : "";
        return CACHE.computeIfAbsent(name + "/" + known + "/" + art, key -> {
            ItemStack s = new ItemStack(Items.STICK);
            s.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("uphone", name));
            if (known != 0) s.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of((float) known), List.of(), List.of(art), List.of()));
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
                if (n.equals(key) || (n.startsWith(key + " ") && n.substring(key.length()).matches("( (\\d{1,4}|pro|max|plus|mini|ultra))+"))) return stack(make * 10 + Phone.INSTANCE.looks() % 10, 0, "", "");
        return stack;
    }

    public static boolean isNamedPhone(ItemStack stack) {
        return stack != null && !stack.isEmpty() && disguise(stack) != stack;
    }
}
