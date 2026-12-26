package dev.vlads.uphone.neo;

import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.compat.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import dev.vlads.uphone.compat.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import dev.vlads.uphone.compat.fabric.api.client.keymapping.v1.KeyMappingHelper;
import dev.vlads.uphone.compat.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import dev.vlads.uphone.compat.fabric.api.client.networking.v1.ClientPlayNetworking;
import dev.vlads.uphone.compat.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import dev.vlads.uphone.compat.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import dev.vlads.uphone.compat.fabric.api.client.rendering.v1.level.LevelRenderContext;
import dev.vlads.uphone.compat.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import dev.vlads.uphone.compat.fabric.api.client.screen.v1.ScreenEvents;
import dev.vlads.uphone.compat.fabric.api.event.client.player.ClientPreAttackCallback;
import dev.vlads.uphone.compat.fabric.api.event.player.UseBlockCallback;
import dev.vlads.uphone.compat.fabric.api.event.player.UseEntityCallback;
import dev.vlads.uphone.ui.PhoneItemRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.core.registries.ClientRegistries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * The NeoForge start of the mod: runs the shared {@link UPhone} set-up, which only collects what it wants to hear, and
 * then passes NeoForge's events to those listeners.
 */
@Mod(value = UPhone.MOD_ID, dist = Dist.CLIENT)
public final class UPhoneNeo {
    public UPhoneNeo(IEventBus mod) {
        new UPhone().onInitializeClient();

        mod.addListener(RegisterKeyMappingsEvent.class, e -> KeyMappingHelper.ALL.forEach(e::register));
        mod.addListener(RegisterHudLayersEvent.class, e -> HudElementRegistry.LAYERS.each(layer -> layer.accept(e)));
        mod.addListener(RegisterEvent.class, e -> e.register(ClientRegistries.SPECIAL_MODEL_RENDERER_TYPE, UPhone.id("phone"),
                () -> PhoneItemRenderer.Unbaked.MAP_CODEC));
        mod.addListener(EntityRenderersEvent.AddLayers.class, e -> {
            for (var skin : e.getSkins()) {
                layers(e.getPlayerRenderer(skin), e.getContext());
                layers(e.getMannequinRenderer(skin), e.getContext());
            }
        });

        mod.addListener(RegisterPayloadHandlersEvent.class, ClientPlayNetworking::channels);
        mod.addListener(RegisterClientPayloadHandlersEvent.class, ClientPlayNetworking::receivers);

        var game = NeoForge.EVENT_BUS;
        game.addListener(ClientTickEvent.Post.class, e -> ClientTickEvents.END_CLIENT_TICK.each(l -> l.accept(Minecraft.getInstance())));
        game.addListener(GameShuttingDownEvent.class, e -> ClientLifecycleEvents.CLIENT_STOPPING.each(l -> l.accept(Minecraft.getInstance())));
        game.addListener(SubmitCustomGeometryEvent.class, e -> {
            var context = new LevelRenderContext(e.getSubmitNodeCollector(), e.getPoseStack());
            LevelRenderEvents.COLLECT_SUBMITS.each(l -> l.accept(context));
        });
        game.addListener(ClientChatReceivedEvent.System.class,
                e -> ClientReceiveMessageEvents.GAME.each(l -> l.onReceiveGameMessage(e.getMessage(), e.isOverlay())));
        game.addListener(InputEvent.InteractionKeyMappingTriggered.class, e -> {
            Minecraft mc = Minecraft.getInstance();
            if (!e.isAttack() || mc.player == null) return;
            for (var l : ClientPreAttackCallback.EVENT.listeners) {
                if (l.onClientPlayerPreAttack(mc, mc.player, 1)) {
                    e.setCanceled(true);
                    e.setSwingHand(false);
                    return;
                }
            }
        });
        game.addListener(PlayerInteractEvent.RightClickBlock.class,
                e -> UseBlockCallback.EVENT.each(l -> l.interact(e.getEntity(), e.getLevel(), e.getHand(), e.getHitVec())));
        game.addListener(PlayerInteractEvent.EntityInteract.class,
                e -> UseEntityCallback.EVENT.each(l -> l.interact(e.getEntity(), e.getLevel(), e.getHand(), e.getTarget(), null)));
        game.addListener(ScreenEvent.Init.Post.class, e -> {
            var screen = e.getScreen();
            ScreenEvents.EXTRACT.remove(screen); // set up anew on every resize, as on Fabric
            ScreenEvents.AFTER_INIT.each(l -> l.afterInit(Minecraft.getInstance(), screen, screen.width, screen.height));
        });
        game.addListener(ScreenEvent.Render.Post.class, e -> {
            var later = ScreenEvents.EXTRACT.get(e.getScreen());
            var g = e.getGuiGraphics();
            if (later != null) later.each(l -> l.afterExtract(e.getScreen(), g, g.mouseX(), g.mouseY(), 0));
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void layers(LivingEntityRenderer<?, ?, ?> renderer, Object context) {
        if (renderer == null) return;
        LivingEntityRenderLayerRegistrationCallback.EVENT.each(l ->
                l.registerRenderers(null, renderer, layer -> ((LivingEntityRenderer) renderer).addLayer((RenderLayer) layer), context));
    }
}
