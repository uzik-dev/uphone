package dev.vlads.uphone.compat.fabric.api.client.rendering.v1;

import dev.vlads.uphone.compat.Event;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.EntityType;

import java.util.function.Consumer;

public interface LivingEntityRenderLayerRegistrationCallback {
    Event<LivingEntityRenderLayerRegistrationCallback> EVENT = new Event<>();

    void registerRenderers(EntityType<?> type, LivingEntityRenderer<?, ?, ?> renderer, Helper helper, Object context);

    interface Helper {
        void register(RenderLayer<?, ?> layer);
    }
}
