package dev.vlads.uphone.compat.fabric.api.event.client.player;

import dev.vlads.uphone.compat.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

public interface ClientPreAttackCallback {
    Event<ClientPreAttackCallback> EVENT = new Event<>();

    boolean onClientPlayerPreAttack(Minecraft mc, LocalPlayer player, int clicks);
}
