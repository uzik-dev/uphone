package dev.vlads.uphone.compat.fabric.api.client.message.v1;

import dev.vlads.uphone.compat.Event;
import net.minecraft.network.chat.Component;

public final class ClientReceiveMessageEvents {
    public static final Event<Game> GAME = new Event<>();

    public interface Game {
        void onReceiveGameMessage(Component message, boolean overlay);
    }
}
