package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.PhoneItems;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** An item renamed to a phone's name is drawn as that phone, in the hand, in the inventory and on the ground. */
@Mixin(ItemModelResolver.class)
public class ItemModelResolverMixin {
    @ModifyVariable(method = {"updateForLiving", "updateForNonLiving", "updateForTopItem", "appendItemLayers"}, at = @At("HEAD"), argsOnly = true)
    private ItemStack uphone$disguise(ItemStack stack) {
        return PhoneItems.disguise(stack);
    }
}
