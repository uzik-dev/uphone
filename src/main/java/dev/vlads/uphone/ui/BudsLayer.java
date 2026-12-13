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
import org.joml.Vector3f;

/** The headphones on a player's head, turning with it. */
public class BudsLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    public BudsLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState state, float yRot, float xRot) {
        Buds buds = Buds.of(((EarState) state).uphone$buds());
        if (buds == Buds.NONE) return;
        int overlay = LivingEntityRenderer.getOverlayCoords(state, 0);
        pose.pushPose();
        getParentModel().head.translateAndRotate(pose);
        // The model is in head space, ten units to a pixel of the player's model, chin at the middle of the head's
        // bottom; the player's model has y down and the face towards -z.
        // 1/160 of a block to a unit of the model, whose places are in hundredths.
        float unit = 1f / 16000;
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(PhoneMesh.WHITE), (at, vc) ->
                PhoneMesh.mesh(vc, at, light, overlay, PhoneMesh.load("buds/" + buds.file()), 0, 0, unit, -unit, -unit));
        pose.popPose();
        if (buds == Buds.WIRED) wire(pose, out, light, overlay);
    }

    /**
     * The wire is not a model: its top turns with the head while the rest lies on the chest. Down from each stem to the
     * jaw, to where the two meet on the chest, and from there into the right pocket.
     */
    private void wire(PoseStack pose, SubmitNodeCollector out, int light, int overlay) {
        ModelPart head = getParentModel().head, body = getParentModel().body;
        Vector3f join = place(body, 0, -24, -42), pocket = place(body, -24, -24, -112);
        Vector3f[][] lines = new Vector3f[2][];
        for (int i = 0; i < 2; i++) {
            float s = i * 2 - 1;
            lines[i] = new Vector3f[]{place(head, s * 44, -9, 14), place(head, s * 46, -20, -1), join};
        }
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(PhoneMesh.WHITE), (at, vc) -> {
            for (Vector3f[] line : lines) {
                for (int i = 1; i < line.length; i++) tube(vc, at, light, overlay, line[i - 1], line[i]);
            }
            tube(vc, at, light, overlay, join, pocket);
        });
    }

    /** A place given as in the models (x to the left, -y the face, z up, 160 to a block) on a part of the player. */
    private static Vector3f place(ModelPart part, float x, float y, float z) {
        PoseStack pose = new PoseStack();
        part.translateAndRotate(pose);
        return pose.last().pose().transformPosition(new Vector3f(x / 160, -z / 160, y / 160));
    }

    /** A thin square rod from a to b. */
    private static void tube(VertexConsumer vc, PoseStack.Pose at, int light, int overlay, Vector3f a, Vector3f b) {
        Vector3f along = new Vector3f(b).sub(a);
        if (along.lengthSquared() < 1e-8f) return;
        along.normalize();
        Vector3f side = new Vector3f(along).cross(Math.abs(along.z) < 0.9f ? new Vector3f(0, 0, 1) : new Vector3f(1, 0, 0))
                .normalize();
        Vector3f other = new Vector3f(along).cross(side);
        Vector3f[] around = {side, other, new Vector3f(side).negate(), new Vector3f(other).negate()};
        for (int i = 0; i < 4; i++) {
            Vector3f u = around[i], v = around[(i + 1) % 4], n = new Vector3f(u).add(v).normalize();
            corner(vc, at, light, overlay, a, u, n);
            corner(vc, at, light, overlay, b, u, n);
            corner(vc, at, light, overlay, b, v, n);
            corner(vc, at, light, overlay, a, v, n);
        }
    }

    private static void corner(VertexConsumer vc, PoseStack.Pose at, int light, int overlay, Vector3f p, Vector3f out,
                               Vector3f normal) {
        float r = 0.0085f; // about a seventh of a pixel of the skin
        vc.addVertex(at, p.x + out.x * r, p.y + out.y * r, p.z + out.z * r).setColor(0xFFF2F3F5).setUv(0.5f, 0.5f)
                .setOverlay(overlay).setLight(light).setNormal(at, normal.x, normal.y, normal.z);
    }
}
