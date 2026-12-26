package dev.vlads.uphone.compat.mc;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/** The part of 26.3's player render state that the phone's arm reads; {@code PhoneArmMixin} fills it. */
public final class PlayerRenderState {
    public AvatarRenderState avatarRenderState;
}
