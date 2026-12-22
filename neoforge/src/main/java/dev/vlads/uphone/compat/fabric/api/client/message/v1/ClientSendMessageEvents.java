package dev.vlads.uphone.compat.fabric.api.client.message.v1;

import dev.vlads.uphone.compat.Event;

import java.util.function.Consumer;

public final class ClientSendMessageEvents {
    public static final Event<Consumer<String>> COMMAND = new Event<>();
}
