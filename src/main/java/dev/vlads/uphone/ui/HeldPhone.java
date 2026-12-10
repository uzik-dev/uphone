package dev.vlads.uphone.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.Mth;

/**
 * The body of the phone in first person while it is only held, not used. It faces the player squarely, so the
 * real display drawn over it on the HUD lies exactly on its glass; being off to one side, its edge shows.
 */
final class HeldPhone {
    /** The charm swings like a pendulum, pushed by steps and by turning round. */
    private static float angle, spin, lastYaw;
    private static long swungAt;

    private HeldPhone() {
    }

    private static float swing() {
        var player = Minecraft.getInstance().player;
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - swungAt) / 1e9f);
        swungAt = now;
        float yaw = player.getYRot(), turned = Mth.wrapDegrees(yaw - lastYaw);
        lastYaw = yaw;
        float walk = (float) Math.min(1, player.getDeltaMovement().horizontalDistance() * 6);
        float push = (float) Math.sin(player.moveDist * Math.PI) * walk * 12;
        spin += (push - 40 * angle - 3 * spin) * dt + Mth.clamp(turned, -20, 20) * 0.03f;
        angle = Mth.clamp(angle + spin * dt, -0.9f, 0.9f);
        return angle;
    }

    /**
     * @param depth how far from the eye the glass is, in blocks
     * @param x     view position of the middle of the phone
     * @param unit  blocks for one phone unit at that depth
     */
    static void submit(PoseStack pose, SubmitNodeCollector collector, float depth, float x, float y, float unit,
                       boolean rightHand, int light) {
        PhoneModel model = Phone.INSTANCE.model();
        pose.pushPose();
        pose.translate(x, y, -depth - (PhoneMesh.THICK / 2 + 0.6f) * unit); // the glass itself at that depth
        pose.scale(unit, unit, unit);
        PhoneMesh.submit(pose, collector, model, PhoneModel.COLORS[Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length)],
                PhoneMesh.Picture.whole(Wallpapers.current(false)), PhoneStyle.own(), rightHand ? 1 : -1,
                (float) Math.atan2(-x, depth), swing(), light);
        pose.popPose();
    }
}
