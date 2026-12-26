package dev.vlads.uphone.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The phone is in the off hand (drawn by {@link Phone} on that side of the screen), so whatever that hand held goes
 * down out of the way. The 26.2 form: the height is changed where it is read, the fourth lerp of the method (after
 * the two bobs and the main hand), so the game's own count of it is left alone.
 */
@Mixin(ItemInHandRenderer.class)
public class FirstPersonHandsMixin {
    @ModifyExpressionValue(method = "submitHandsWithItems",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(FFF)F", ordinal = 3))
    private float uphone$lowerOffHand(float height) {
        float keep = 1 - Math.min(1, Phone.INSTANCE.outAmount() * 2);
        return keep >= 1 ? height : height * keep;
    }
}
