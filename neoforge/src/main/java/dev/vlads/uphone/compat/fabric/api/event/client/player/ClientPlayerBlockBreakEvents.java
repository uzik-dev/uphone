package dev.vlads.uphone.compat.fabric.api.event.client.player;

import dev.vlads.uphone.compat.Event;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public final class ClientPlayerBlockBreakEvents {
    public static final Event<After> AFTER = new Event<>();

    public interface After {
        void afterBlockBreak(ClientLevel level, LocalPlayer player, BlockPos pos, BlockState state);
    }
}
