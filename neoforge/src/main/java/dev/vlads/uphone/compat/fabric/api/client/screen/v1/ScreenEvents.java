package dev.vlads.uphone.compat.fabric.api.client.screen.v1;

import dev.vlads.uphone.compat.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import java.util.Map;
import java.util.WeakHashMap;

public final class ScreenEvents {
    public static final Event<AfterInit> AFTER_INIT = new Event<>();
    public static final Map<Screen, Event<AfterExtract>> EXTRACT = new WeakHashMap<>();

    public static Event<AfterExtract> afterExtract(Screen screen) {
        return EXTRACT.computeIfAbsent(screen, s -> new Event<>());
    }

    public interface AfterInit {
        void afterInit(Minecraft mc, Screen screen, int width, int height);
    }

    public interface AfterExtract {
        void afterExtract(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY, float delta);
    }
}
