package dev.vlads.uphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.vlads.uphone.ui.PhoneArm;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The arm holding the phone is drawn together with the player's other hand. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public class PhoneArmMixin {
    @Inject(method = "submitHandsWithItems", at = @At("HEAD"))
    private void uphone$phoneArm(float partialTick, PoseStack pose, SubmitNodeCollector collector, PlayerRenderState player,
                                 FirstPersonHandsAndItemsRenderState hands, CallbackInfo ci) {
        PhoneArm.submit(collector, player, hands);
    }
}
