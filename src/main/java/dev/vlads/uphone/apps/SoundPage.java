package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.audio.Devices;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Util;

import java.util.List;

/** Settings → sound: which microphone and speaker, and how loud everything is. */
public final class SoundPage {
    private static final float DEVICE_Y = 76, DEVICE_ROW = 34, SLIDER_Y = DEVICE_Y + 2 * DEVICE_ROW + 20, SLIDER_ROW = 35;
    private static final float LEFT = 24;
    private static final String[] SLIDERS = {"phone", "calls", "mic", "ring", "music", "others", "web"};
    /** The devices as last listed; {@code listing} while that is being done. */
    private static volatile List<String> inputs = List.of(), outputs = List.of();
    private static volatile boolean listing;
    private static long listedAt;
    /** The slider being dragged, or -1. */
    private static int dragging = -1;

    private SoundPage() {
    }

    private static int max(int i) {
        return i == 1 || i == 2 ? 200 : 100; // voices and the microphone can be made louder than they are
    }

    private static int value(PhoneConfig cfg, int i) {
        return switch (i) {
            case 0 -> cfg.phoneVolume;
            case 1 -> cfg.callVolume;
            case 2 -> cfg.micGain;
            case 3 -> cfg.ringVolume;
            case 4 -> cfg.musicVolume;
            case 5 -> cfg.othersVolume;
            default -> cfg.webVolume;
        };
    }

    private static void set(PhoneConfig cfg, int i, int v) {
        switch (i) {
            case 0 -> cfg.phoneVolume = v;
            case 1 -> cfg.callVolume = v;
            case 2 -> cfg.micGain = v;
            case 3 -> cfg.ringVolume = v;
            case 4 -> cfg.musicVolume = v;
            case 5 -> cfg.othersVolume = v;
            default -> cfg.webVolume = v;
        }
    }

    /** Listing devices takes a moment, so not every frame and not on the game thread. */
    private static void list() {
        long now = System.currentTimeMillis();
        if (listing || now - listedAt < 3000) return;
        listedAt = now;
        listing = true;
        Util.ioPool().execute(() -> {
            try {
                inputs = Devices.inputs();
                outputs = Devices.outputs();
            } finally {
                listing = false;
            }
        });
    }

    /** The sliders' length: follows the screen's width. */
    private static float width() {
        return Phone.W - 48;
    }

    static void render(GuiGraphicsExtractor g, double mx, double my) {
        PhoneConfig cfg = PhoneConfig.get();
        list();
        int w = Phone.W;
        Draw.text(g, I18n.get("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, I18n.get("uphone.settings.sound"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        Ui.group(g, DEVICE_Y, 2, DEVICE_ROW);
        device(g, DEVICE_Y, "uphone.sound.mic_device", cfg.micDevice);
        device(g, DEVICE_Y + DEVICE_ROW, "uphone.sound.speaker_device", cfg.speakerDevice);
        Draw.centered(g, Draw.fit(I18n.get("uphone.sound.tap_device"), w - 16), w / 2f, DEVICE_Y + 2 * DEVICE_ROW + 5, Ui.SECONDARY);

        Ui.group(g, SLIDER_Y, SLIDERS.length, SLIDER_ROW);
        for (int i = 0; i < SLIDERS.length; i++) {
            float y = SLIDER_Y + i * SLIDER_ROW;
            int v = value(cfg, i);
            Draw.text(g, I18n.get("uphone.sound." + SLIDERS[i]), LEFT, y + 6, Ui.LABEL);
            Draw.right(g, v + "%", w - LEFT, y + 6, Ui.SECONDARY);
            float knob = LEFT + width() * v / max(i);
            Draw.roundRect(g, LEFT, y + 23, width(), 4, 2, 0xFFD1D1D6);
            Draw.roundRect(g, LEFT, y + 23, knob - LEFT, 4, 2, Ui.BLUE);
            Draw.circle(g, knob, y + 25, 7.5f, 0x33000000);
            Draw.circle(g, knob, y + 25, 6.5f, 0xFFFFFFFF);
        }
    }

    private static void device(GuiGraphicsExtractor g, float y, String label, String chosen) {
        Draw.text(g, I18n.get(label), LEFT, y + 6, Ui.LABEL);
        String name = chosen.isEmpty() ? I18n.get("uphone.sound.system") : chosen;
        Draw.text(g, Draw.fit(name, width()), LEFT, y + 20, Ui.BLUE);
    }

    /** The next device in the list; after the last, the system's own again. */
    private static String next(List<String> list, String now) {
        int i = list.indexOf(now) + 1;
        return i < list.size() ? list.get(i) : "";
    }

    /** False when the back label was tapped: the page closes. */
    static boolean click(Phone phone, double mx, double my) {
        PhoneConfig cfg = PhoneConfig.get();
        if (my < 62) {
            if (mx >= 70) return true;
            release();
            phone.click();
            return false;
        }
        if (my >= DEVICE_Y && my < DEVICE_Y + 2 * DEVICE_ROW) {
            boolean mic = my < DEVICE_Y + DEVICE_ROW;
            List<String> found = mic ? inputs : outputs;
            if (found.isEmpty()) return true; // not listed yet: the choice stays as it is
            if (mic) cfg.micDevice = next(found, cfg.micDevice);
            else cfg.speakerDevice = next(found, cfg.speakerDevice);
            cfg.save();
            phone.click();
        } else if (my >= SLIDER_Y && my < SLIDER_Y + SLIDERS.length * SLIDER_ROW) {
            dragging = (int) ((my - SLIDER_Y) / SLIDER_ROW);
            drag(mx, my);
        }
        return true;
    }

    static void drag(double mx, double my) {
        if (dragging < 0) return;
        float at = (float) Math.max(0, Math.min(1, (mx - LEFT) / width()));
        set(PhoneConfig.get(), dragging, Math.round(at * max(dragging) / 5) * 5);
    }

    static void release() {
        if (dragging < 0) return;
        dragging = -1;
        PhoneConfig.get().save();
    }

    static void scroll(double amount) {
        // Everything fits on one screen.
    }
}
