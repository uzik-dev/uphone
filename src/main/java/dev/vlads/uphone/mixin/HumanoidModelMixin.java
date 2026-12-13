package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.EarPose;
import dev.vlads.uphone.ui.EarState;
import dev.vlads.uphone.ui.Selfie;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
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
 * In a voice call the arm with the phone comes up to the ear.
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
            // In one's own picture the camera is the phone: the arm reaches down past the edge of it, or the fist
            // would stand beside the face. Others see the phone held up.
            boolean own = player == mc.player;
            uphone$aim(self.rightArm, self.head, Selfie.DISTANCE * 16 / 0.9375f, own ? -12 : -6.5f, own ? -11 : 4);
            return;
        }
        boolean left = player.getMainArm() == HumanoidArm.RIGHT;
        ModelPart arm = left ? self.leftArm : self.rightArm;
        int ear = ((EarState) state).uphone$ear();
        if (ear != 0) {
            // The body's own arm is hidden: PhoneEarLayer draws it bent. Armour keeps to the upper arm.
            if (self instanceof PlayerModel) {
                arm.visible = false;
                return;
            }
            ModelPart head = self.head;
            EarPose p = EarPose.of(ear, new float[]{arm.x, arm.y, arm.z}, new float[]{head.x, head.y, head.z}, head.yRot, head.xRot);
            float[][] upper = EarPose.limb(p.shoulder(), p.elbow());
            float[] along = upper[1];
            arm.xRot = -(float) Math.acos(Mth.clamp(along[1], -1, 1));
            arm.yRot = (float) Math.atan2(-along[0], -along[2]);
            arm.zRot = 0;
            arm.yScale = upper[3][0] / 10;
            return;
        }
        arm.xRot = -0.95f + state.xRot * 0.0174533f * 0.3f;
        arm.yRot = left ? 0.42f : -0.42f;
        arm.zRot = 0;
        if (player.isPassenger()) { // riding or in a boat: in both hands, lower, over the knees
            ModelPart other = left ? self.rightArm : self.leftArm;
            arm.xRot = other.xRot = -0.7f;
            arm.yRot = left ? 0.3f : -0.3f;
            other.yRot = -arm.yRot * 1.6f;
            other.zRot = 0;
        }
    }

    /**
     * Points the arm at a spot placed by the head: {@code far} ahead of the eyes where the player looks, then
     * {@code aside} to the player's left and {@code above} up. So it follows the view wherever it turns: beside the
     * camera for a selfie. In the model's units y runs down, the face looks to -z and
     * the player's left is +x, which is the right of the camera's picture.
     */
    @Unique
    private static void uphone$aim(ModelPart arm, ModelPart head, float far, float aside, float above) {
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
