package dev.vlads.uphone.mixin;

import dev.vlads.uphone.ui.EarState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
public class AvatarRenderStateMixin implements EarState {
    @Unique
    private int uphone$ear;
    @Unique
    private int uphone$buds;
    @Unique
    private final ItemStackRenderState uphone$phone = new ItemStackRenderState();

    @Override
    public int uphone$ear() {
        return uphone$ear;
    }

    @Override
    public void uphone$setEar(int side) {
        uphone$ear = side;
    }

    @Override
    public int uphone$buds() {
        return uphone$buds;
    }

    @Override
    public void uphone$setBuds(int buds) {
        uphone$buds = buds;
    }

    @Override
    public ItemStackRenderState uphone$phone() {
        return uphone$phone;
    }
}
