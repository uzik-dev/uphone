package dev.vlads.uphone.compat.fabric.api.networking.v1;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.HashMap;
import java.util.Map;

/** The codecs of the mod's payloads, kept until NeoForge asks for them. */
public final class PayloadTypeRegistry {
    private static final PayloadTypeRegistry SERVERBOUND = new PayloadTypeRegistry(), CLIENTBOUND = new PayloadTypeRegistry();
    private final Map<CustomPacketPayload.Type<?>, StreamCodec<? super RegistryFriendlyByteBuf, ?>> codecs = new HashMap<>();

    private PayloadTypeRegistry() {
    }

    public static PayloadTypeRegistry serverboundPlay() {
        return SERVERBOUND;
    }

    public static PayloadTypeRegistry clientboundPlay() {
        return CLIENTBOUND;
    }

    public <T extends CustomPacketPayload> void register(CustomPacketPayload.Type<T> type,
                                                         StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        codecs.put(type, codec);
    }

    @SuppressWarnings("unchecked")
    public <T extends CustomPacketPayload> StreamCodec<? super RegistryFriendlyByteBuf, T> codec(CustomPacketPayload.Type<T> type) {
        return (StreamCodec<? super RegistryFriendlyByteBuf, T>) codecs.get(type);
    }
}
