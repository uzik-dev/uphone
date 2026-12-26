package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.Censor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Streamer mode: every other way of writing text on the screen ends in this one. */
@Mixin(GuiGraphicsExtractor.class)
public abstract class TextCensorMixin {
    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
            at = @At("HEAD"), argsOnly = true)
    private FormattedCharSequence uphone$censor(FormattedCharSequence line) {
        return Censor.drawn(line);
    }
}
