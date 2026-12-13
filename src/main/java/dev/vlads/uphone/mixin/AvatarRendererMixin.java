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
        dev.vlads.uphone.ui.EarState ear = (dev.vlads.uphone.ui.EarState) state;
        ear.uphone$setEar(0); // render states are used again
        ear.uphone$setBuds(0);
        if (!(entity instanceof Player player)) return;
        Minecraft mc = Minecraft.getInstance();
        if (!state.isInvisible && !state.isSpectator) { // headphones are worn with the phone put away too
            ear.uphone$setBuds(player == mc.player ? dev.vlads.uphone.ui.Buds.worn().ordinal()
                    : Messenger.kit(player.getGameProfile().name()).buds());
        }
        int look = player == mc.player
                ? (dev.vlads.uphone.ui.Selfie.holds(player) ? Phone.INSTANCE.looks() : -1)
                : Messenger.phoneLook(player.getGameProfile().name());
        if (look < 0 || mc.level == null) return;
        String owner = player == mc.player ? "" : player.getGameProfile().name();
        PhoneStyle style = player == mc.player ? PhoneStyle.own()
                : PhoneStyle.of(Messenger.phoneStyle(owner), owner).with(Messenger.kit(owner).stickers())
                .at(dev.vlads.uphone.ui.Dangle.Spot.of(Messenger.kit(owner).spot()));
        String screen = player.getGameProfile().name(); // whose home screen it shows, one's own too
        boolean selfie = dev.vlads.uphone.ui.Selfie.of(player);
        boolean shut = player == mc.player ? Phone.INSTANCE.folded() : look >= 400;
        int cracked = player == mc.player ? dev.vlads.uphone.ui.Cracks.level() : Messenger.kit(owner).cracked();
        // The off hand; for a selfie the right one, which is on the left of the picture.
        boolean left = !selfie && player.getMainArm() == HumanoidArm.RIGHT;
        var item = left ? state.leftHandItemState : state.rightHandItemState;
        item.clear();
        // Swimming, gliding and sleeping have arm poses of their own; a spectator has no arms.
        if (!selfie && dev.vlads.uphone.ui.Selfie.ear(player) && !player.isVisuallySwimming() && !player.isFallFlying()
                && !player.isSleeping() && !state.isSpectator && !state.isInvisible) {
            ear.uphone$setEar(left ? 1 : -1);
            mc.getItemModelResolver().updateForLiving(ear.uphone$phone(),
                    PhoneItems.stack(look % 100, style, "", owner, shut, cracked, screen),
                    ItemDisplayContext.NONE, player);
            return;
        }
        ItemStack stack = PhoneItems.stack(look % 100, style, selfie ? "side_" : "up_", owner, shut, cracked, screen);
        // One's own selfie is seen by the phone itself, so it is not in the picture; others see it in the hand.
        if (!(selfie && player == mc.player)) {
            mc.getItemModelResolver().updateForLiving(item, stack,
                    left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, player);
        }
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
