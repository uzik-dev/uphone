package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.SkinTryOn;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The skin being tried on from the skins app, on one's own player only. */
@Mixin(AbstractClientPlayer.class)
public class SkinTryOnMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void uphone$tryOn(CallbackInfoReturnable<PlayerSkin> cir) {
        if (SkinTryOn.on() && (Object) this == Minecraft.getInstance().player) cir.setReturnValue(SkinTryOn.dress(cir.getReturnValue()));
    }
}
