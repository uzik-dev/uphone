package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.Censor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Streamer mode in the game's chat: only the lines on screen are starred, the message itself is kept, so switching the
 * mode lays the old ones out again either way.
 */
@Mixin(ChatComponent.class)
public abstract class ChatCensorMixin {
    @ModifyVariable(method = "addMessageToDisplayQueue", at = @At("HEAD"), argsOnly = true)
    private GuiMessage uphone$censor(GuiMessage message) {
        Component shown = Censor.chat(message.content());
        return shown == message.content() ? message
                : new GuiMessage(message.addedTime(), shown, message.signature(), message.source(), message.tag());
    }
}
