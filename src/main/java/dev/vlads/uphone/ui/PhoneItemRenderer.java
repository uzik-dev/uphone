package dev.vlads.uphone.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.function.Consumer;

/**
 * The phone as an item: in other players' hands, in your own in third person, and anvil-renamed items. The item
 * definitions (assets uphone/items) name it "uphone:phone"; the base model only gives the poses. The case and
 * charm of its owner ride on the stack as custom model data.
 */
public record PhoneItemRenderer(PhoneModel make, int color) implements SpecialModelRenderer<PhoneStyle> {
    private static final Identifier SCREEN = UPhone.id("textures/item/screen.png");
    /** Height of the phone in the item's one-block box. */
    private static final float HEIGHT = 11f / 16;

    @Override
    public void submit(PhoneStyle style, PoseStack pose, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.rotate(new Quaternionf().rotationY((float) Math.PI)); // item models face north
        float s = HEIGHT / make.bodyH();
        pose.scale(s, s, s);
        PhoneMesh.submit(pose, collector, make, PhoneModel.COLORS[color], PhoneMesh.Picture.whole(SCREEN),
                style == null ? PhoneStyle.PLAIN : style, -1, 0, 0, light);
        pose.popPose();
    }

    @Override
    public void getExtents(Consumer<Vector3fc> corners) {
        float hw = HEIGHT * make.bodyW() / make.bodyH() / 2, hh = HEIGHT / 2, hd = HEIGHT * PhoneMesh.THICK / make.bodyH() / 2;
        for (int i = 0; i < 8; i++) {
            corners.accept(new Vector3f(0.5f + ((i & 1) == 0 ? -hw : hw), 0.5f + ((i & 2) == 0 ? -hh : hh), 0.5f + ((i & 4) == 0 ? -hd : hd)));
        }
    }

    @Override
    public PhoneStyle extractArgument(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        Float style = data == null ? null : data.getFloat(0);
        if (style == null) return PhoneStyle.PLAIN;
        String owner = data.getString(0);
        return PhoneStyle.of(style.intValue(), owner == null ? "" : owner);
    }

    public record Unbaked(int make, int color) implements SpecialModelRenderer.Unbaked<PhoneStyle> {
        public static final MapCodec<Unbaked> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(0, 3).fieldOf("make").forGetter(Unbaked::make),
                Codec.intRange(0, 5).fieldOf("color").forGetter(Unbaked::color)).apply(i, Unbaked::new));

        @Override
        public SpecialModelRenderer<PhoneStyle> bake(SpecialModelRenderer.BakingContext context) {
            return new PhoneItemRenderer(PhoneModel.values()[make], color);
        }

        @Override
        public MapCodec<Unbaked> type() {
            return MAP_CODEC;
        }
    }
}
