package dev.vlads.uphone.neo.mixin;

import dev.vlads.uphone.compat.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A command the player sent: the shop watches for the payment command. */
@Mixin(ClientPacketListener.class)
public class CommandMixin {
    @Inject(method = "sendCommand", at = @At("HEAD"))
    private void uphone$sent(String command, CallbackInfo ci) {
        ClientSendMessageEvents.COMMAND.each(l -> l.accept(command));
    }
}
