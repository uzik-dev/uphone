package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/**
 * Says when what is in a hand or worn is about to break: one beep and a banner, once per item until it is repaired
 * or gone. It does not wait for a fight to end: that is when it matters.
 */
public final class BreakWarning {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD,
            EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** A worn item: what it is, how worn, and its place in the inventory. */
    record Worn<T>(T item, int wear, int at) {
    }

    /** The items already warned about, as last seen. */
    private static List<Worn<ItemStack>> told = new ArrayList<>();

    private BreakWarning() {
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        PhoneConfig cfg = PhoneConfig.get();
        LocalPlayer player = mc.player;
        if (player == null || !cfg.breakWarning || !cfg.notifications || Battery.dead() || player.getAbilities().instabuild) return;
        // An item on the cursor or in a chest's or anvil's slot is neither repaired nor gone yet.
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) return;
        // Forgotten once it is gone or no longer that worn; the margin keeps Mending from asking over and over.
        Inventory inventory = player.getInventory(); // what is worn on the body too
        if (told.isEmpty() && !anyLow(inventory)) return; // nearly every tick: nothing to make lists for
        List<Worn<ItemStack>> worn = new ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack item = inventory.getItem(i);
            if (low(item, 1.5f)) worn.add(new Worn<>(item.copy(), item.getDamageValue(), i));
        }
        told = follow(told, worn, BreakWarning::same);
        List<String> names = new ArrayList<>();
        for (EquipmentSlot slot : SLOTS) {
            ItemStack item = player.getItemBySlot(slot);
            if (!low(item, 1)) continue;
            for (Worn<ItemStack> w : worn) {
                if (inventory.getItem(w.at) != item || told.contains(w)) continue;
                told.add(w);
                names.add(item.getHoverName().getString());
            }
        }
        if (names.isEmpty()) return;
        Banner.urgent(Apps.SETTINGS, I18n.get("uphone.break.title"), String.join(", ", names));
        Phone.sound(SoundEvents.NOTE_BLOCK_BIT.value(), 1.19f, 0.8f * cfg.ringVolume / 100f);
    }

    private static boolean anyLow(Inventory inventory) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (low(inventory.getItem(i), 1.5f)) return true;
        }
        return false;
    }

    /** A tenth of its durability or five uses left, whichever is more. */
    private static boolean low(ItemStack item, float margin) {
        return item.isDamageableItem() && item.getDamageValue() > 0
                && item.getMaxDamage() - item.getDamageValue() <= Math.max(5, item.getMaxDamage() / 10) * margin;
    }

    /**
     * Finds each item warned about among the worn ones carried now, one for one, so that its twin is not taken for it:
     * first in the same place and at most a blow or two more worn, then moved but not used, last in the same place
     * and mended. Returns them as they are now; those not found are forgotten.
     */
    static <T> List<Worn<T>> follow(List<Worn<T>> told, List<Worn<T>> worn, BiPredicate<T, T> alike) {
        List<Worn<T>> sought = new ArrayList<>(told), free = new ArrayList<>(worn), found = new ArrayList<>();
        List<BiPredicate<Worn<T>, Worn<T>>> ways = List.of(
                (old, now) -> old.at == now.at && now.wear >= old.wear && now.wear - old.wear <= 2,
                (old, now) -> old.wear == now.wear,
                (old, now) -> old.at == now.at);
        for (var way : ways) {
            for (var it = sought.iterator(); it.hasNext(); ) {
                Worn<T> old = it.next();
                for (Worn<T> now : free) {
                    if (!way.test(old, now) || !alike.test(old.item, now.item)) continue;
                    found.add(now);
                    free.remove(now);
                    it.remove();
                    break;
                }
            }
        }
        return found;
    }

    /** The same item but for the wear. */
    private static boolean same(ItemStack one, ItemStack other) {
        if (one.getItem() != other.getItem()) return false;
        ItemStack a = one.copy(), b = other.copy();
        a.setDamageValue(0);
        b.setDamageValue(0);
        return ItemStack.isSameItemSameComponents(a, b);
    }
}
