package dev.vlads.uphone.mixin;

import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneItems;
import dev.vlads.uphone.ui.PhoneStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player whose phone is out holds it in their off hand (in the right one for a selfie), for everyone who runs the mod
 * to see.
 */
@Mixin(AvatarRenderer.class)
public class AvatarRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
    private void uphone$holdPhone(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        if (!(entity instanceof Player player)) return;
        Minecraft mc = Minecraft.getInstance();
        int look = player == mc.player
                ? (Phone.INSTANCE.outAmount() > 0.5f ? Phone.INSTANCE.looks() : -1)
                : Messenger.phoneLook(player.getGameProfile().name());
        if (look < 0 || mc.level == null) return;
        int style = player == mc.player ? PhoneStyle.own().code() : Messenger.phoneStyle(player.getGameProfile().name());
        boolean selfie = dev.vlads.uphone.ui.Selfie.of(player);
        // The off hand; for a selfie the right one, which is on the left of the picture.
        boolean left = !selfie && player.getMainArm() == HumanoidArm.RIGHT;
        var item = left ? state.leftHandItemState : state.rightHandItemState;
        item.clear();
        ItemStack stack = PhoneItems.stack(look % 100, style, selfie ? "side_" : "up_",
                player == mc.player ? "" : player.getGameProfile().name());
        mc.getItemModelResolver().updateForLiving(item, stack,
                left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, player);
        // HumanoidModelMixin raises the arm; the pose here only tells the game the hand is busy.
        if (left) {
            state.leftHandItemStack = stack;
            state.leftArmPose = HumanoidModel.ArmPose.ITEM;
        } else {
            state.rightHandItemStack = stack;
            state.rightArmPose = HumanoidModel.ArmPose.ITEM;
        }
    }
}
