package dev.vlads.uphone.compat.fabric.api.event.player;

import dev.vlads.uphone.compat.Event;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/** The mod only watches these clicks, so what a listener answers is not used here. */
public interface UseEntityCallback {
    Event<UseEntityCallback> EVENT = new Event<>();

    InteractionResult interact(Player player, Level level, InteractionHand hand, Entity entity, EntityHitResult hit);
}
