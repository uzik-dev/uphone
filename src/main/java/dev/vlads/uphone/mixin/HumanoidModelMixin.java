package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.Selfie;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The arm with the phone: raised in front of the chest as if looking at the screen. For a selfie or a video call it
 * is the arm on the left of the picture, whichever hand is the player's main one, reaching to where the camera is.
 */
@Mixin(HumanoidModel.class)
public class HumanoidModelMixin<S extends HumanoidRenderState> {
    @Inject(method = "setupAnim", at = @At("TAIL"))
    private void uphone$phoneArm(S state, CallbackInfo ci) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !(state instanceof AvatarRenderState av)) return;
        if (!(mc.level.getEntity(av.id) instanceof Player player) || !Selfie.holds(player)) return;
        // Swimming, gliding and sleeping have arm poses of their own.
        if (player.isVisuallySwimming() || player.isFallFlying() || player.isSleeping()) return;
        HumanoidModel<?> self = (HumanoidModel<?>) (Object) this;
        if (Selfie.of(player)) {
            uphone$reach(self.rightArm, self.head);
            return;
        }
        boolean left = player.getMainArm() == HumanoidArm.RIGHT;
        ModelPart arm = left ? self.leftArm : self.rightArm;
        arm.xRot = -0.95f + state.xRot * 0.0174533f * 0.3f;
        arm.yRot = left ? 0.42f : -0.42f;
        arm.zRot = 0;
    }

    /**
     * Points the arm at a spot beside the camera: where the player looks, {@link Selfie#DISTANCE} from the eyes, then
     * a little to the left and up in the camera's picture. So it follows the view wherever it turns. In the model's
     * units y runs down, the face looks to -z and the player's left is +x, which is the right of the picture.
     */
    @Unique
    private static void uphone$reach(ModelPart arm, ModelPart head) {
        float far = Selfie.DISTANCE * 16 / 0.9375f, aside = -6.5f, above = 4;
        float cy = Mth.cos(head.yRot), sy = Mth.sin(head.yRot), cp = Mth.cos(head.xRot), sp = Mth.sin(head.xRot);
        float x = head.x - far * sy * cp + aside * cy - above * sy * sp - arm.x;
        float y = head.y - 3.6f + far * sp - above * cp - arm.y;
        float z = head.z - far * cy * cp - aside * sy - above * cy * sp - arm.z;
        float length = Mth.sqrt(x * x + y * y + z * z);
        arm.xRot = -(float) Math.acos(Mth.clamp(y / length, -1, 1));
        arm.yRot = (float) Math.atan2(-x, -z);
        arm.zRot = 0;
    }
}
