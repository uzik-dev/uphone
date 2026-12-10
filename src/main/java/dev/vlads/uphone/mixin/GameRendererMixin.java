package dev.vlads.uphone.mixin;

import dev.vlads.uphone.apps.CameraApp;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The camera takes its pictures right after the world is drawn: no hand, no HUD, no phone in them. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render3dHud(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/OptionsRenderState;Z)V"))
    private void uphone$worldDrawn(CallbackInfo ci) {
        CameraApp.worldDrawn();
        dev.vlads.uphone.net.CallMedia.worldDrawn();
    }
}
