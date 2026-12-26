package dev.vlads.uphone.net;

import dev.vlads.uphone.UPhone;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * The {@code uphone:link} channel of the game connection, for servers that run UPhone's plugin or mod. A payload is
 * raw bytes with no length before them, as a Bukkit plugin message is; {@link GameFrames} says what is in them.
 * Which transport is in use is {@link Relay}'s business.
 */
public final class GameLink {
    record Payload(byte[] data) implements CustomPacketPayload {
        static final CustomPacketPayload.Type<Payload> TYPE = new CustomPacketPayload.Type<>(UPhone.id("link"));
        static final StreamCodec<FriendlyByteBuf, Payload> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeBytes(payload.data),
                buf -> {
                    int n = buf.readableBytes();
                    if (n > GameFrames.CHUNK + 1) { // over the cap: read away, so that the connection goes on
                        buf.skipBytes(n);
                        return new Payload(new byte[0]);
                    }
                    byte[] data = new byte[n];
                    buf.readBytes(data);
                    return new Payload(data);
                });

        @Override
        public CustomPacketPayload.Type<Payload> type() {
            return TYPE;
        }
    }

    private GameLink() {
    }

    public static void init() {
        PayloadTypeRegistry.serverboundPlay().register(Payload.TYPE, Payload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> Relay.fromGame(payload.data));
    }

    /** The server of the current connection listens on the channel. Game thread. */
    static boolean available() {
        return ClientPlayNetworking.canSend(Payload.TYPE);
    }

    /** One payload of a frame. */
    static void send(byte[] data) {
        ClientPlayNetworking.send(new Payload(data));
    }
}
