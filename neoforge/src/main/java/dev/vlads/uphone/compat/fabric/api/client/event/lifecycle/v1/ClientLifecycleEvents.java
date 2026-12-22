package dev.vlads.uphone.compat.fabric.api.client.event.lifecycle.v1;

import dev.vlads.uphone.compat.Event;
import net.minecraft.client.Minecraft;

import java.util.function.Consumer;

public final class ClientLifecycleEvents {
    public static final Event<Consumer<Minecraft>> CLIENT_STOPPING = new Event<>();
}
