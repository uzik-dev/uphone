package dev.vlads.uphone.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.apps.HomeShare;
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
 * charm of its owner ride on the stack as custom model data, and so does whose home screen it shows.
 */
public record PhoneItemRenderer(PhoneModel make, int color, boolean open) implements SpecialModelRenderer<PhoneItemRenderer.Look> {
    private static final Identifier SCREEN = UPhone.id("textures/item/screen.png");
    /** Height of the phone in the item's one-block box. */
    private static final float HEIGHT = 11f / 16;

    /**
     * What rides on the stack: the case and charm, whether a folding phone is shut, and the nick of the player whose
     * home screen is on it, empty for none.
     */
    public record Look(PhoneStyle style, boolean shut, int cracked, String screen) {
    }

    @Override
    public void submit(Look look, PoseStack pose, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.rotate(new Quaternionf().rotationY((float) Math.PI)); // item models face north
        float s = height() / make.bodyH();
        pose.scale(s, s, s);
        PhoneStyle style = look == null ? PhoneStyle.PLAIN : look.style();
        boolean shut = look != null && look.shut(), spread = open && !shut;
        if (shut && make == PhoneModel.FLIP) {
            PhoneMesh.folded(pose, collector, make, PhoneModel.COLORS[color], style, -1, light);
        } else {
            String owner = look == null ? "" : look.screen();
            PhoneMesh.Picture one = picture(owner, make.screenW());
            PhoneMesh.submit(pose, collector, make, PhoneModel.COLORS[color],
                    spread ? picture(owner, 2 * make.screenW()) : one,
                    style, -1, 0, 0, null, light, spread ? widen() : 0, spread ? one : null);
            if (look != null && look.cracked() > 0) {
                PhoneMesh.cracks(pose, collector, make, style, look.cracked(), spread ? widen() : 0, light);
            }
        }
        pose.popPose();
    }

    /** The owner's home screen on a display that wide, or the same picture for everyone while there is none. */
    private static PhoneMesh.Picture picture(String owner, int width) {
        Identifier home = owner.isEmpty() ? null : HomeShare.screen(owner, width);
        return home != null ? PhoneMesh.Picture.whole(home)
                : PhoneMesh.Picture.cover(SCREEN, 100, 217, (float) width / Phone.H);
    }

    /** The Duo is a short one, shut or open. */
    private float height() {
        return make == PhoneModel.DUO ? HEIGHT * Phone.DUO_SHUT : HEIGHT;
    }

    private int widen() {
        return open ? make.screenW() : 0;
    }

    @Override
    public void getExtents(Consumer<Vector3fc> corners) {
        float h = height();
        float hw = h * (make.bodyW() + widen()) / make.bodyH() / 2, hh = h / 2, hd = h * PhoneMesh.THICK / make.bodyH() / 2;
        for (int i = 0; i < 8; i++) {
            corners.accept(new Vector3f(0.5f + ((i & 1) == 0 ? -hw : hw), 0.5f + ((i & 2) == 0 ? -hh : hh), 0.5f + ((i & 4) == 0 ? -hd : hd)));
        }
    }

    @Override
    public Look extractArgument(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        Float style = data == null ? null : data.getFloat(0);
        if (style == null) return new Look(PhoneStyle.PLAIN, false, 0, "");
        String owner = data.getString(0), screen = data.getString(1);
        Float spot = data.getFloat(1); // where the charm's ring is
        Float cracked = data.getFloat(2);
        return new Look(PhoneStyle.of(style.intValue(), owner == null ? "" : owner).with(data.colors())
                .at(Dangle.Spot.of(spot == null ? 0 : spot.intValue())), Boolean.TRUE.equals(data.getBoolean(0)),
                cracked == null ? 0 : cracked.intValue(), screen == null ? "" : screen);
    }

    public record Unbaked(int make, int color, boolean open) implements SpecialModelRenderer.Unbaked<Look> {
        public static final MapCodec<Unbaked> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(0, PhoneModel.values().length - 1).fieldOf("make").forGetter(Unbaked::make),
                Codec.intRange(0, 5).fieldOf("color").forGetter(Unbaked::color),
                Codec.BOOL.optionalFieldOf("open", false).forGetter(Unbaked::open)).apply(i, Unbaked::new));

        @Override
        public SpecialModelRenderer<Look> bake(SpecialModelRenderer.BakingContext context) {
            return new PhoneItemRenderer(PhoneModel.values()[make], color, open);
        }

        @Override
        public MapCodec<Unbaked> type() {
            return MAP_CODEC;
        }
    }
}
