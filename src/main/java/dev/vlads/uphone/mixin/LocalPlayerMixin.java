package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneInputScreen;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A server that closes its menus (plugins do it often) closes whatever screen is open, the phone's touch screen too,
 * and the cursor vanishes in the middle of a tap. The phone takes the cursor back.
 */
@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {
    @Unique
    private boolean uphone$touching;

    @Inject(method = "clientSideCloseContainer", at = @At("HEAD"))
    private void uphone$before(CallbackInfo ci) {
        uphone$touching = PhoneInputScreen.active();
    }

    @Inject(method = "clientSideCloseContainer", at = @At("TAIL"))
    private void uphone$after(CallbackInfo ci) {
        if (uphone$touching) Phone.INSTANCE.touch(true);
    }
}
