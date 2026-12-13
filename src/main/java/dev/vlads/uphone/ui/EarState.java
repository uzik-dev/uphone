package dev.vlads.uphone.ui;

import net.minecraft.client.renderer.item.ItemStackRenderState;

/** What a player's render state carries for the phone at the ear (added by AvatarRenderStateMixin). */
public interface EarState {
    /** +1 the left arm is bent up to the ear, -1 the right one, 0 neither. */
    int uphone$ear();

    void uphone$setEar(int side);

    /** The headphones on the head, a place in {@link Buds}; 0 none. */
    int uphone$buds();

    void uphone$setBuds(int buds);

    /** The phone to draw there; the game's own hand item is left empty then. */
    ItemStackRenderState uphone$phone();
}
