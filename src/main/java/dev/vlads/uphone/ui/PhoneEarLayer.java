package dev.vlads.uphone.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The player talking with the phone at the ear: their arm bent at the elbow, in their own skin, and the phone. */
public class PhoneEarLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    public PhoneEarLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState state, float yRot, float xRot) {
        EarState ear = (EarState) state;
        int side = ear.uphone$ear();
        if (side == 0) return;
        PlayerModel model = getParentModel();
        ModelPart arm = side > 0 ? model.leftArm : model.rightArm, head = model.head;
        EarPose p = EarPose.of(side, new float[]{arm.x, arm.y, arm.z}, new float[]{head.x, head.y, head.z}, head.yRot, head.xRot);

        boolean slim = state.skin.model() == PlayerModelType.SLIM;
        Identifier skin = state.skin.body().texturePath();
        // Where the arm and its sleeve lie in a skin picture.
        int u = side > 0 ? 32 : 40, v = side > 0 ? 48 : 16, su = side > 0 ? 48 : 40, sv = side > 0 ? 48 : 32;
        boolean sleeve = side > 0 ? state.showLeftSleeve : state.showRightSleeve;
        int overlay = LivingEntityRenderer.getOverlayCoords(state, 0);
        out.submitCustomGeometry(pose, RenderTypes.entityTranslucent(skin), (at, vc) -> {
            Box box = new Box(at, vc, light, overlay, slim ? 3 : 4);
            for (int layer = 0; layer < (sleeve ? 2 : 1); layer++) {
                int tu = layer == 0 ? u : su, tv = layer == 0 ? v : sv;
                float grow = layer * 0.25f;
                box.limb(p.shoulder(), p.elbow(), -1.5f, 0.5f, grow, tu, tv, 0);
                box.limb(p.elbow(), p.hand(), -0.5f, 0, grow, tu, tv, 6); // the lower half of the picture: the hand
            }
        });

        if (ear.uphone$phone().isEmpty()) return;
        Vector3f up = new Vector3f(p.up()), back = new Vector3f(p.out()), across = new Vector3f(up).cross(back);
        pose.pushPose();
        pose.translate(p.phone()[0] / 16, p.phone()[1] / 16, p.phone()[2] / 16);
        pose.rotate(new Matrix3f(across, up, back).getNormalizedRotation(new Quaternionf()));
        float s = EarPose.PHONE / 11; // the item's phone is 11 of these units tall, see PhoneItemRenderer
        pose.scale(s, s, s);
        ear.uphone$phone().submit(pose, out, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, state.outlineColor);
        pose.popPose();
    }

    /** One half of the arm, textured as the game textures an arm. */
    private record Box(PoseStack.Pose at, VertexConsumer vc, int light, int overlay, int wide) {
        /**
         * From {@code a} to {@code b}, {@code before} and {@code after} lengthening it past them; {@code down} is how
         * far down the arm's picture its sides start.
         */
        void limb(float[] a, float[] b, float before, float after, float grow, int u, int v, int down) {
            float[][] axes = EarPose.limb(a, b);
            float x = wide / 2f + grow, z = 2 + grow, y0 = before - grow, y1 = axes[3][0] + after + grow;
            int d = 4, w = wide, side = v + d + down, end = side + 6;
            // front, back, the two sides, and the two ends
            face(a, axes, new float[][]{{-x, y0, -z}, {x, y0, -z}, {x, y1, -z}, {-x, y1, -z}}, 2, -1, u + d, side, u + d + w, end);
            face(a, axes, new float[][]{{x, y0, z}, {-x, y0, z}, {-x, y1, z}, {x, y1, z}}, 2, 1, u + 2 * d + w, side, u + 2 * d + 2 * w, end);
            face(a, axes, new float[][]{{-x, y0, z}, {-x, y0, -z}, {-x, y1, -z}, {-x, y1, z}}, 0, -1, u, side, u + d, end);
            face(a, axes, new float[][]{{x, y0, -z}, {x, y0, z}, {x, y1, z}, {x, y1, -z}}, 0, 1, u + d + w, side, u + 2 * d + w, end);
            face(a, axes, new float[][]{{-x, y0, z}, {x, y0, z}, {x, y0, -z}, {-x, y0, -z}}, 1, -1, u + d, v, u + d + w, v + d);
            int cap = down == 0 ? u + d : u + d + w; // the far end of the forearm is the palm
            face(a, axes, new float[][]{{-x, y1, -z}, {x, y1, -z}, {x, y1, z}, {-x, y1, z}}, 1, 1, cap, v, cap + w, v + d);
        }

        private void face(float[] origin, float[][] axes, float[][] corners, int normal, int sign, float u0, float v0, float u1, float v1) {
            float[] n = axes[normal];
            float[][] uv = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
            for (int i = 0; i < 4; i++) {
                float[] c = corners[i];
                float px = origin[0] + axes[0][0] * c[0] + axes[1][0] * c[1] + axes[2][0] * c[2];
                float py = origin[1] + axes[0][1] * c[0] + axes[1][1] * c[1] + axes[2][1] * c[2];
                float pz = origin[2] + axes[0][2] * c[0] + axes[1][2] * c[1] + axes[2][2] * c[2];
                vc.addVertex(at, px / 16, py / 16, pz / 16).setColor(-1).setUv(uv[i][0] / 64, uv[i][1] / 64)
                        .setOverlay(overlay).setLight(light).setNormal(at, sign * n[0], sign * n[1], sign * n[2]);
            }
        }
    }
}
