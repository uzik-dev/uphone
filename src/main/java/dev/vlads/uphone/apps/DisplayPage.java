package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

/** Settings → look and comfort: the theme, the sizes, the shaking, a slow game and the torch. */
final class DisplayPage {
    private static final float TOP = 76, ROW = 30;
    private static final int THEME = 0, SIZE = 1, TEXT = 2, VIBRATION = 3, SLOW = 4, TORCH = 5, REPLY = 6, SHADERS = 7, EFFECTS = 8, HAZARDS = 9;
    private static final String[] NAMES = {"theme", "size", "text", "vibration", "slow", "torch", "reply", "shaders", "effects", "hazards"};
    private static final int[] TEXT_SIZES = {100, 115, 130, 150};

    private DisplayPage() {
    }

    static void render(GuiGraphicsExtractor g) {
        PhoneConfig cfg = PhoneConfig.get();
        int w = Phone.W;
        Draw.text(g, "< " + Apps.SETTINGS.title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(I18n.get("uphone.settings.view"), w - 16), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        Ui.group(g, TOP, NAMES.length, ROW);
        for (int i = 0; i < NAMES.length; i++) {
            float y = TOP + i * ROW + 11;
            boolean stepped = i == SIZE || i == TORCH;
            Draw.text(g, Draw.fit(I18n.get("uphone.view." + NAMES[i]), w - (stepped ? 126 : 90)), 24, y, Ui.LABEL);
            switch (i) {
                case THEME -> Draw.right(g, I18n.get(cfg.darkTheme ? "uphone.view.dark" : "uphone.view.light"), w - 24, y, Ui.BLUE);
                case TEXT -> Draw.right(g, cfg.textScale + "%", w - 24, y, Ui.BLUE);
                case VIBRATION -> Ui.toggle(g, w - 58, y - 6, cfg.vibration);
                case SLOW -> Ui.toggle(g, w - 58, y - 6, cfg.lowFpsSaver);
                case SIZE -> stepper(g, cfg.uiScale + "%", y);
                case REPLY -> Ui.toggle(g, w - 58, y - 6, cfg.autoReply);
                case SHADERS -> Ui.toggle(g, w - 58, y - 6, cfg.shaderPhone);
                case EFFECTS -> Ui.toggle(g, w - 58, y - 6, cfg.screenEffects);
                case HAZARDS -> Ui.toggle(g, w - 58, y - 6, cfg.hazards);
                default -> stepper(g, String.valueOf(cfg.torchLevel), y);
            }
        }
        float y = TOP + NAMES.length * ROW + 10;
        for (String line : new String[]{"uphone.view.hint1", "uphone.view.hint2"}) {
            String s = I18n.get(line);
            Draw.centered(g, s, w / 2f, y, Draw.shrink(s, 1, w - 16), Ui.SECONDARY);
            y += 12;
        }
    }

    private static void stepper(GuiGraphicsExtractor g, String value, float y) {
        int w = Phone.W;
        for (int side = 0; side < 2; side++) {
            float x = side == 0 ? w - 96 : w - 42;
            Draw.roundRect(g, x, y - 6, 20, 20, 6, Ui.TINT);
            Draw.centered(g, side == 0 ? "-" : "+", x + 10, y, Ui.BLUE);
        }
        Draw.centered(g, value, w - 59, y, Ui.SECONDARY);
    }

    /** False when the back label was tapped: the page closes. */
    static boolean click(Phone phone, double mx, double my) {
        if (my < 62) {
            if (mx >= 100) return true;
            phone.click();
            return false;
        }
        int row = (int) Math.floor((my - TOP) / ROW);
        if (row < 0 || row >= NAMES.length || mx < 12 || mx >= Phone.W - 12) return true;
        PhoneConfig cfg = PhoneConfig.get();
        int step = mx >= Phone.W - 48 ? 1 : mx >= Phone.W - 102 && mx < Phone.W - 72 ? -1 : 0;
        switch (row) {
            case THEME -> cfg.darkTheme = !cfg.darkTheme;
            case SIZE -> cfg.uiScale = Math.max(80, Math.min(150, cfg.uiScale + step * 10));
            case TEXT -> cfg.textScale = next(cfg.textScale);
            case VIBRATION -> cfg.vibration = !cfg.vibration;
            case SLOW -> cfg.lowFpsSaver = !cfg.lowFpsSaver;
            case REPLY -> cfg.autoReply = !cfg.autoReply;
            case SHADERS -> cfg.shaderPhone = !cfg.shaderPhone;
            case EFFECTS -> cfg.screenEffects = !cfg.screenEffects;
            case HAZARDS -> cfg.hazards = !cfg.hazards;
            default -> cfg.torchLevel = Math.max(1, Math.min(15, cfg.torchLevel + step));
        }
        cfg.save();
        phone.click();
        return true;
    }

    private static int next(int size) {
        for (int s : TEXT_SIZES) if (s > size) return s;
        return TEXT_SIZES[0];
    }
}
