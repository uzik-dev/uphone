package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** A card on the home screen that shows what an app has; a tap opens that app. It takes two places or a whole row. */
public final class HomeWidget extends App {
    final PhoneConfig.Slot slot;

    HomeWidget(PhoneConfig.Slot slot) {
        super("widget");
        this.slot = slot;
    }

    public App app() {
        return Apps.byId(slot.widget);
    }

    /** Columns of the home screen it takes. */
    public int span() {
        return slot.wide ? 4 : 2;
    }

    @Override
    public String title() {
        return app().title();
    }

    /** Never opened itself: the phone draws it among the icons. */
    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
    }
}
