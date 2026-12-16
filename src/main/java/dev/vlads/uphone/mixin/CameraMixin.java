package dev.vlads.uphone.mixin;

import dev.vlads.uphone.apps.CameraApp;
import dev.vlads.uphone.apps.StoryCamera;
import dev.vlads.uphone.ui.PopFilm;
import dev.vlads.uphone.ui.Selfie;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A selfie is seen by the phone: the camera in front of the player is where the phone is, not four blocks away as
 * with F5. And the phone camera's 0.5x sees twice as wide as the game does.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    private boolean detached;

    /** A phone on a wall that films sees from where its lens is, and the player is one more figure in the world. */
    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void uphone$wallLens(float partialTick, CallbackInfo ci) {
        if (!PopFilm.filming()) return;
        setPosition(PopFilm.eye());
        setRotation(PopFilm.yaw(), 0);
        detached = true;
    }

    @ModifyArg(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), index = 0)
    private float uphone$selfieDistance(float distance) {
        // With masks the camera stands farther off, so that ears, crowns and a friend fit in.
        return Selfie.local() ? Math.min(distance, StoryCamera.showing() ? 1.35f : Selfie.CAMERA) : distance;
    }

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void uphone$ultraWide(float partialTick, CallbackInfoReturnable<Float> fov) {
        if (!CameraApp.wide()) return;
        double wide = 2 * Math.atan(2 * Math.tan(Math.toRadians(fov.getReturnValueF()) / 2));
        fov.setReturnValue((float) Math.min(150, Math.toDegrees(wide)));
    }
}
