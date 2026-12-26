package dev.vlads.uphone.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Censor;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Watch;
import dev.vlads.uphone.ui.Waypoint;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;

/** Streamer mode: the mod's HUD elements that write other players' words, so that only their text is looked through. */
@Mixin(value = {Phone.class, Banner.class, Watch.class, Waypoint.class}, remap = false)
public abstract class PhoneCensorMixin {
    @WrapMethod(method = {"hud", "hudTouch"})
    private static void uphone$censor(GuiGraphicsExtractor g, DeltaTracker delta, Operation<Void> original) {
        Censor.phone(true);
        try {
            original.call(g, delta);
        } finally {
            Censor.phone(false);
        }
    }
}
