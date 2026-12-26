package dev.vlads.uphone.server.core;

import java.util.List;
import java.util.UUID;

/** What the core needs of the game server it runs in. All methods are called from the core's own thread. */
public interface Platform {
    /**
     * Sends the packets of one frame to a player, in order and with nothing of another frame between them. A player who
     * is gone is skipped. The implementation hands them to whatever thread the server sends from.
     */
    void send(UUID player, List<byte[]> packets);

    void info(String message);

    void warn(String message);
}
