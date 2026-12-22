package dev.vlads.uphone.compat.fabric.api.client.rendering.v1.hud;

import dev.vlads.uphone.compat.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.gui.HudLayer;

import java.util.function.Consumer;
import java.util.function.UnaryOperator;

public final class HudElementRegistry {
    public static final Event<Consumer<RegisterHudLayersEvent>> LAYERS = new Event<>();

    public static void attachElementBefore(Identifier before, Identifier id, HudElement element) {
        LAYERS.register(e -> e.registerBelow(before, id, layer(element)));
    }

    public static void addLast(Identifier id, HudElement element) {
        LAYERS.register(e -> e.registerAboveAll(id, layer(element)));
    }

    public static void replaceElement(Identifier id, UnaryOperator<HudElement> change) {
        LAYERS.register(e -> e.wrapLayer(id, was -> layer(change.apply((g, delta) -> was.render(g)))));
    }

    private static HudLayer layer(HudElement element) {
        return g -> element.extractRenderState(g, Minecraft.getInstance().getDeltaTracker());
    }
}
