package dev.vlads.uphone.compat.fabric.api.client.event.lifecycle.v1;

import dev.vlads.uphone.compat.Event;
import net.minecraft.client.Minecraft;

import java.util.function.Consumer;

public final class ClientTickEvents {
    public static final Event<Consumer<Minecraft>> END_CLIENT_TICK = new Event<>();
}
