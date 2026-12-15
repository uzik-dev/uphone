package dev.vlads.uphone.mixin;

import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Versions;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A little phone after the name of every player in the player list who has UPhone: in one colour for the same
 * version as ours, another for an older one and another for a newer one. It is a sprite in the name, like the
 * icons servers put there, so the list makes room for it by itself.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    private static final Identifier GUI_ATLAS = Identifier.withDefaultNamespace("gui");

    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void uphone$phone(PlayerInfo info, CallbackInfoReturnable<Component> back) {
        Versions.Kind kind = Versions.of(info.getProfile().name());
        if (kind == null) return;
        String sprite = switch (kind) {
            case SAME -> "tab/phone_same";
            case OLDER -> "tab/phone_old";
            case NEWER -> "tab/phone_new";
            case WAIT -> "tab/phone_wait";
        };
        back.setReturnValue(back.getReturnValue().copy().append(Component.literal(" "))
                .append(Component.object(new AtlasSprite(GUI_ATLAS, UPhone.id(sprite)))));
    }
}
