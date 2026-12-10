package dev.vlads.uphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's walking and hurt sway of the hands, so that the phone's arm can be kept free of it. */
@Mixin(GameRenderer.class)
public interface GameRendererBobInvoker {
    @Invoker("bobHurt")
    void uphone$bobHurt(CameraRenderState camera, PoseStack pose);

    @Invoker("bobView")
    void uphone$bobView(CameraRenderState camera, PoseStack pose);
}
