package dev.vlads.uphone.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.vlads.uphone.ui.Censor;
import dev.vlads.uphone.ui.TextArea;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;

/** The same for the boxes of several lines. */
@Mixin(value = TextArea.class, remap = false)
public abstract class TextAreaCensorMixin {
    @WrapMethod(method = "render")
    private void uphone$typing(GuiGraphicsExtractor g, float x, float y, float w, float h, int ink, int placeholderInk,
                               Operation<Void> original) {
        Censor.typing(true);
        try {
            original.call(g, x, y, w, h, ink, placeholderInk);
        } finally {
            Censor.typing(false);
        }
    }
}
