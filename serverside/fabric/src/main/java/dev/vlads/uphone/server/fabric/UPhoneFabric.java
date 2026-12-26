package dev.vlads.uphone.server.fabric;

import dev.vlads.uphone.server.core.Frames;
import dev.vlads.uphone.server.core.Platform;
import dev.vlads.uphone.server.core.UPhoneServer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

/**
 * The mod: registers the phone's channel and hands its packets to the core, which handles them on a thread of its own.
 */
public final class UPhoneFabric implements DedicatedServerModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("UPhone Server");

    /** The bytes of the channel as they are, with no length before them, as a plugin message is. */
    record Payload(byte[] data) implements CustomPacketPayload {
        static final CustomPacketPayload.Type<Payload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("uphone", "link"));
        static final StreamCodec<FriendlyByteBuf, Payload> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeBytes(payload.data),
                buf -> {
                    int n = buf.readableBytes();
                    if (n > Frames.CHUNK + 1) { // over the cap: read away, so that the connection goes on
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

    private volatile UPhoneServer phones;

    @Override
    public void onInitializeServer() {
        PayloadTypeRegistry.serverboundPlay().register(Payload.TYPE, Payload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UPhoneServer running = phones;
            if (running != null) running.quit(handler.player.getUUID());
        });
        ServerLifecycleEvents.SERVER_STARTED.register(this::start);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            UPhoneServer running = phones;
            phones = null;
            if (running != null) running.close();
        });
    }

    private void start(MinecraftServer server) {
        Platform platform = new Platform() {
            @Override
            public void send(UUID player, List<byte[]> packets) {
                server.execute(() -> {
                    ServerPlayer to = server.getPlayerList().getPlayer(player);
                    if (to == null || !ServerPlayNetworking.canSend(to, Payload.TYPE)) return;
                    for (byte[] packet : packets) ServerPlayNetworking.send(to, new Payload(packet));
                });
            }

            @Override
            public void info(String message) {
                LOG.info(message);
            }

            @Override
            public void warn(String message) {
                LOG.warn(message);
            }
        };
        phones = UPhoneServer.open(FabricLoader.getInstance().getConfigDir().resolve("uphone-server"), platform,
                !server.usesAuthentication());
        if (phones == null) return; // why is in the log
        // Only now: a receiver is what tells the phones that the channel is here, and without it they keep to the relay.
        ServerPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> {
            UPhoneServer running = phones;
            ServerPlayer player = context.player();
            // The player is the one the server let in; nothing in the packet says who sent it.
            if (running != null) running.receive(player.getUUID(), player.getGameProfile().name(), payload.data());
        });
        LOG.info("UPhone server is ready: phones talk through this server");
    }
}
