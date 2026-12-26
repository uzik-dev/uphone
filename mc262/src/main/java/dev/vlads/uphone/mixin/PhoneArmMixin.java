package dev.vlads.uphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.vlads.uphone.compat.mc.FirstPersonHandsAndItemsRenderState;
import dev.vlads.uphone.compat.mc.PlayerRenderState;
import dev.vlads.uphone.ui.PhoneArm;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The 26.2 form: the hands are drawn from the player itself, so what the arm needs is taken from it here. */
@Mixin(ItemInHandRenderer.class)
public class PhoneArmMixin {
    @Unique
    private final PlayerRenderState uphone$player = new PlayerRenderState();
    @Unique
    private final FirstPersonHandsAndItemsRenderState uphone$hands = new FirstPersonHandsAndItemsRenderState();

    @Inject(method = "submitHandsWithItems", at = @At("HEAD"))
    private void uphone$phoneArm(float partialTick, PoseStack pose, SubmitNodeCollector collector, LocalPlayer player,
                                 int light, CallbackInfo ci) {
        if (uphone$player.avatarRenderState == null) uphone$player.avatarRenderState = new AvatarRenderState();
        AvatarRenderState state = uphone$player.avatarRenderState;
        state.skin = player.getSkin();
        state.lightCoords = light;
        state.showLeftSleeve = player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE);
        state.showRightSleeve = player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE);
        uphone$hands.isScoping = player.isScoping();
        PhoneArm.submit(collector, uphone$player, uphone$hands);
    }
}
