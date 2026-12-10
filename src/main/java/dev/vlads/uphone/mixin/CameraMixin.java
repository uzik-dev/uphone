package dev.vlads.uphone.mixin;

import dev.vlads.uphone.apps.CameraApp;
import dev.vlads.uphone.ui.Selfie;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A selfie is taken at arm's length: the camera in front of the player is close, not four blocks away, yet far
 * enough to have the hand with the phone in the picture. And the phone camera's 0.5x sees twice as wide as the game
 * does.
 */
@Mixin(Camera.class)
public class CameraMixin {
    @ModifyArg(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), index = 0)
    private float uphone$selfieDistance(float distance) {
        return Selfie.local() ? Math.min(distance, Selfie.DISTANCE) : distance;
    }

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void uphone$ultraWide(float partialTick, CallbackInfoReturnable<Float> fov) {
        if (!CameraApp.wide()) return;
        double wide = 2 * Math.atan(2 * Math.tan(Math.toRadians(fov.getReturnValueF()) / 2));
        fov.setReturnValue((float) Math.min(150, Math.toDegrees(wide)));
    }
}
