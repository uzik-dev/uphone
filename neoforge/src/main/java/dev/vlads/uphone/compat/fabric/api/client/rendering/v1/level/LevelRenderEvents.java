package dev.vlads.uphone.compat.fabric.api.client.rendering.v1.level;

import dev.vlads.uphone.compat.Event;

import java.util.function.Consumer;

public final class LevelRenderEvents {
    public static final Event<Consumer<LevelRenderContext>> COLLECT_SUBMITS = new Event<>();
}
