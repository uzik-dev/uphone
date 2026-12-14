package dev.vlads.uphone.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

/**
 * The body of the phone in first person while it is only held, not used. It faces the player squarely, so the
 * real display drawn over it on the HUD lies exactly on its glass; being off to one side, its edge shows.
 */
final class HeldPhone {
    private static final float[] NONE = new float[3];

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
        float[] lean = Fx.leaning();
        if (lean[0] != 0 || lean[1] != 0) pose.rotate(new Quaternionf().rotationYXZ(lean[0] * 0.07f, lean[1] * 0.05f, 0));
        float ear = Phone.INSTANCE.earAmount() * 1.25f * (rightHand ? -1 : 1);
        if (ear != 0) pose.rotate(new Quaternionf().rotationY(ear)); // the glass turns in towards the head
        float roll = Phone.INSTANCE.turnAmount() * Mth.HALF_PI; // on its side, with the display on the HUD
        if (roll != 0) pose.rotate(new Quaternionf().rotationZ(roll));
        int color = PhoneModel.COLORS[Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length)];
        int widen = Phone.INSTANCE.wide() ? model.screenW() : 0; // the unfolded Duo reaches out to the left
        // At the ear, or coming away from it, the screen is off.
        float aspect = (float) (model.screenW() + widen) / Phone.H;
        PhoneMesh.Picture picture = Phone.INSTANCE.earAmount() > 0.05f ? null : Wallpapers.picture(aspect);
        if (widen != 0) pose.translate(-widen / 2f, 0, 0);
        PhoneStyle style = PhoneStyle.own();
        float side = rightHand ? 1 : -1;
        Dangle.Hang hang = Dangle.hang(model, style, true);
        // Where the middle of the charm is seen from the eye, then turned back by as much as the phone is rolled.
        float out = (model.bodyW() + widen) / 2f + PhoneMesh.grow(style) + 3 - hang.inset(); // to the ring
        float[] chain = Dangle.swing(hang, model.bodyH(), side, roll), middle = Dangle.middle(chain);
        float cx = x + (side * out + middle[0] - widen / 2f) * unit;
        float cy = y + (model.bodyH() / 2f - hang.y() - middle[1]) * unit;
        float cos = Mth.cos(roll), sin = Mth.sin(roll);
        PhoneMesh.pressing = Fx.depths(); // one's own buttons only, not those of phones seen in others' hands
        PhoneMesh.submit(pose, collector, model, color, picture, style, side, -(cx * cos + cy * sin) / depth,
                (cx * sin - cy * cos) / depth, chain, light, widen);
        PhoneMesh.pressing = NONE;
        pose.popPose();
    }
}
