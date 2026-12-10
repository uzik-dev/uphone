package dev.vlads.uphone.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vlads.uphone.mixin.GameRendererBobInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What is drawn with the world in first person: the game's own 3D arm with the player's skin and sleeve, coming
 * from the lower corner of the screen with its fist behind the phone, and the solid phone itself while it is only
 * held. Raised for touching, the flat phone on the HUD takes over.
 */
public final class PhoneArm {
    /** How far the fist is from the eye, in blocks: the nearer, the bigger the arm. */
    private static final float DEPTH = 0.66f;
    /** The solid phone is nearer than the fist, so the hand stays behind it. */
    private static final float PHONE_DEPTH = 0.5f;

    private PhoneArm() {
    }

    public static void submit(SubmitNodeCollector collector, PlayerRenderState state, FirstPersonHandsAndItemsRenderState hands) {
        float[] grip = Phone.INSTANCE.grip();
        var player = state.avatarRenderState;
        if (grip == null || player == null || hands.isScoping) return;
        Minecraft mc = Minecraft.getInstance();
        // The HUD's own units: not the rounded up getGuiScaledWidth, which would shift the body off its display.
        float guiScale = mc.getWindow().getGuiScale();
        float halfW = mc.getWindow().getWidth() / (2 * guiScale), halfH = mc.getWindow().getHeight() / (2 * guiScale);
        // The hand has its own field of view (about 70 degrees, whatever the player's is).
        CameraRenderState camera = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        float tan = (float) Math.tan(Math.toRadians(camera.hudFov / 2));
        // In view space, free of the walking and hurt sway of the hands, so that all of it stays under the HUD.
        PoseStack pose = new PoseStack();
        pose.mulPose(new Matrix4f(RenderSystem.getModelViewStack()).invert());
        // With a shaderpack Iris draws the hands with that sway in the projection, so it is undone here.
        if (Shaders.inUse()) pose.mulPose(sway(mc, camera).invert());
        float[] rect = Phone.INSTANCE.rect();
        if (rect != null && Phone.INSTANCE.body3d()) {
            float perGui = tan * PHONE_DEPTH / halfH; // blocks for one GUI unit at that depth
            HeldPhone.submit(pose, collector, PHONE_DEPTH, (rect[0] + rect[2] / 2 - halfW) * perGui,
                    (halfH - rect[1] - rect[3] / 2) * perGui, rect[3] / Phone.INSTANCE.model().bodyH() * perGui,
                    Phone.phoneInRightHand(), player.lightCoords);
        }
        float x = (grip[0] - halfW) / halfH * tan * DEPTH;
        float y = (halfH - grip[1]) / halfH * tan * DEPTH;
        boolean right = Phone.phoneInRightHand();

        // Which way the arm points (shoulder to fist) and which side of it faces the eye.
        Vector3f along = new Vector3f(right ? -0.36f : 0.36f, 0.8f, -0.48f).normalize();
        Vector3f toEye = new Vector3f(-x, -y, DEPTH).normalize();
        Vector3f front = toEye.sub(new Vector3f(along).mul(toEye.dot(along))).normalize();
        Matrix3f turn = new Matrix3f(new Vector3f(along).cross(front), along, front);

        boolean slim = player.skin.model() == PlayerModelType.SLIM;
        // The middle of the fist in the arm model's own pixels: the shoulder pivot plus the offset to the far end.
        float fistX = (right ? -5 : 5) + (slim ? 0.5f : 1) * (right ? -1 : 1);
        float fistY = (slim ? 2.5f : 2) + 10;

        pose.pushPose();
        pose.translate(x, y, -DEPTH);
        pose.rotate(turn.getNormalizedRotation(new Quaternionf()));
        pose.rotate(new Quaternionf().rotationY(right ? -0.75f : 0.75f)); // two sides in view, so it looks solid
        pose.translate(-fistX / 16f, -fistY / 16f, 0);
        var renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        Identifier skin = player.skin.body().texturePath();
        if (right) renderer.renderRightHand(pose, collector, player.lightCoords, skin, player.showRightSleeve);
        else renderer.renderLeftHand(pose, collector, player.lightCoords, skin, player.showLeftSleeve);
        pose.popPose();
    }

    /** The walking and hurt sway the game gives the hands this frame. */
    private static Matrix4f sway(Minecraft mc, CameraRenderState camera) {
        PoseStack sway = new PoseStack();
        GameRendererBobInvoker renderer = (GameRendererBobInvoker) mc.gameRenderer;
        renderer.uphone$bobHurt(camera, sway);
        if (mc.options.bobView().get()) renderer.uphone$bobView(camera, sway);
        return new Matrix4f(sway.last().pose());
    }
}
