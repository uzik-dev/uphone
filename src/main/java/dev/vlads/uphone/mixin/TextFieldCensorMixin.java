package dev.vlads.uphone.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.vlads.uphone.ui.Censor;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;

/** Streamer mode leaves the one-line boxes alone, see {@link Censor#typing}. */
@Mixin(value = TextField.class, remap = false)
public abstract class TextFieldCensorMixin {
    @WrapMethod(method = "render")
    private void uphone$typing(GuiGraphicsExtractor g, float x, float y, float w, int textColor, int placeholderColor,
                               Operation<Void> original) {
        Censor.typing(true);
        try {
            original.call(g, x, y, w, textColor, placeholderColor);
        } finally {
            Censor.typing(false);
        }
    }
}
