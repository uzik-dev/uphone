package dev.vlads.uphone.compat.fabric.api.client.networking.v1;

import dev.vlads.uphone.compat.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The mod's payload channels over NeoForge's networking. They are registered as optional, so that a server without them
 * is joined as before.
 */
public final class ClientPlayNetworking {
    public interface Context {
    }

    public interface PlayPayloadHandler<T extends CustomPacketPayload> {
        void receive(T payload, Context context);
    }

    private record Receiver<T extends CustomPacketPayload>(CustomPacketPayload.Type<T> type, PlayPayloadHandler<T> handler) {
        /** A client has nothing to do with what would come to a server. */
        void channel(RegisterPayloadHandlersEvent event) {
            event.registrar("1").optional().playBidirectional(type, PayloadTypeRegistry.clientboundPlay().codec(type),
                    (payload, context) -> {
                    });
        }

        void receive(RegisterClientPayloadHandlersEvent event) {
            event.register(type, (payload, context) -> handler.receive(payload, new Context() {
            }));
        }
    }

    private static final List<Receiver<?>> RECEIVERS = new ArrayList<>();

    private ClientPlayNetworking() {
    }

    public static <T extends CustomPacketPayload> void registerGlobalReceiver(CustomPacketPayload.Type<T> type,
                                                                              PlayPayloadHandler<T> handler) {
        RECEIVERS.add(new Receiver<>(type, handler));
    }

    public static boolean canSend(CustomPacketPayload.Type<?> type) {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(type);
    }

    public static void send(CustomPacketPayload payload) {
        ClientPacketDistributor.sendToServer(payload);
    }

    public static void channels(RegisterPayloadHandlersEvent event) {
        RECEIVERS.forEach(r -> r.channel(event));
    }

    public static void receivers(RegisterClientPayloadHandlersEvent event) {
        RECEIVERS.forEach(r -> r.receive(event));
    }
}
