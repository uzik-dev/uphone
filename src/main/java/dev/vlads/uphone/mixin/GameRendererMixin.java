package dev.vlads.uphone.mixin;

import dev.vlads.uphone.apps.CameraApp;
import dev.vlads.uphone.apps.StoryCamera;
import dev.vlads.uphone.video.Masks;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The camera takes its pictures right after the world is drawn: no hand, no HUD, no phone in them. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    /** The story camera's masks are drawn with the very projection of the world, bobbing and all. */
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private Matrix4f uphone$projection(Matrix4f projection) {
        Masks.projection(projection);
        return projection;
    }

    /** Screen sharing in a call is the one thing that wants the phone in the picture. */
    @Inject(method = "render()V", at = @At("TAIL"))
    private void uphone$frameDrawn(CallbackInfo ci) {
        dev.vlads.uphone.net.CallMedia.frameDrawn();
        dev.vlads.uphone.apps.PhoneShot.frameDrawn();
        dev.vlads.uphone.apps.PopShare.frameDrawn();
        dev.vlads.uphone.apps.BugRecorder.frameDrawn();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render3dHud(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/OptionsRenderState;Z)V"))
    private void uphone$worldDrawn(CallbackInfo ci) {
        CameraApp.worldDrawn(((GameRenderer) (Object) this).gameRenderState().levelRenderState.cameraRenderState);
        dev.vlads.uphone.net.CallMedia.worldDrawn();
        StoryCamera.worldDrawn(((GameRenderer) (Object) this).gameRenderState().levelRenderState.cameraRenderState);
    }
}
