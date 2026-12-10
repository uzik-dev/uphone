package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The phone is in the off hand (drawn by {@link Phone} on that side of the screen), so whatever that hand held goes
 * down out of view. The main hand keeps its sword or pickaxe and works as usual.
 */
@Mixin(FirstPersonHandsAndItems.class)
public class FirstPersonHandsMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void uphone$lowerOffHand(LocalPlayer player, float partialTick, FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        float keep = 1 - Math.min(1, Phone.INSTANCE.outAmount() * 2);
        if (keep >= 1) return;
        state.offHandHeight *= keep;
        state.oldOffHandHeight *= keep;
    }
}
