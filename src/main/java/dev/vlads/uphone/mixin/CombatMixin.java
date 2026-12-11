package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.Quiet;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server tells the game who hurt whom: that is how the phone knows the player is in a fight. */
@Mixin(LivingEntity.class)
public class CombatMixin {
    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void uphone$fight(DamageSource source, CallbackInfo ci) {
        Quiet.damaged((LivingEntity) (Object) this, source);
    }
}
