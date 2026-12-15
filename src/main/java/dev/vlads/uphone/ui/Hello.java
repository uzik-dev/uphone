package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Shop;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/**
 * The first launch: "Hello", then the language, the wallpaper and the make of the phone, one after another, as on a new
 * phone. Only a phone with no config yet says it; one that was in use before this screen existed does not.
 */
public final class Hello {
    private static final int STEPS = 3;
    private static final float CX = Phone.COL / 2f;
    private static final String[][] LANGUAGES = {{"ru_ru", "Русский"}, {"en_us", "English"}};
    private static int step;

    private Hello() {
    }

    public static boolean active() {
        return Boolean.FALSE.equals(PhoneConfig.get().hello);
    }

    /** The makes that can be chosen here: the ones that are not folding and not paid for. */
    private static List<PhoneModel> makes() {
        List<PhoneModel> list = new ArrayList<>();
        for (PhoneModel m : PhoneModel.values()) {
            if (m != PhoneModel.DUO && m != PhoneModel.FLIP && !Shop.locked(m.item())) list.add(m);
        }
        return list;
    }

    private static final float BUTTON_Y = Phone.H - 82, THUMB_W = 40, THUMB_H = 88, THUMB_Y = 128;

    private static float thumbX(int i) {
        return CX - (4 * THUMB_W + 3 * 8) / 2f + i * (THUMB_W + 8);
    }

    static void draw(GuiGraphicsExtractor g, float x, float w, float h) {
        Draw.rect(g, x, 0, w, h, 0xFF000000);
        PhoneConfig cfg = PhoneConfig.get();
        int accent = Style.accent();
        String[] titles = {"uphone.hello.language", "uphone.hello.wallpaper", "uphone.hello.model"};
        if (step == 0) {
            Draw.centered(g, "Привет", CX, 44, 3, 0xFFFFFFFF);
            Draw.centered(g, "Hello", CX, 76, 1.6f, 0xFF8E8E93);
        } else {
            Draw.centered(g, I18n.get(titles[step]), CX, 52, 1.6f, 0xFFFFFFFF);
        }
        if (step == 0) {
            Draw.centered(g, I18n.get(titles[0]), CX, 108, 0xFF8E8E93);
            String current = Minecraft.getInstance().getLanguageManager().getSelected();
            for (int i = 0; i < LANGUAGES.length; i++) {
                float y = 136 + i * 42;
                boolean chosen = LANGUAGES[i][0].equals(current);
                Draw.roundRect(g, CX - 70, y, 140, 32, 16, chosen ? accent : 0xFF2C2C2E);
                Draw.centered(g, LANGUAGES[i][1], CX, y + 12, 0xFFFFFFFF);
            }
        } else if (step == 1) {
            for (int i = 0; i < PhoneConfig.WALLPAPERS.length; i++) {
                float tx = thumbX(i);
                boolean chosen = cfg.ownWallpaper(false).isEmpty() && i == cfg.wallpaper(false);
                if (chosen) Draw.roundRect(g, tx - 3, THUMB_Y - 3, THUMB_W + 6, THUMB_H + 6, 9, accent);
                Draw.image(g, Wallpapers.builtin(i), tx, THUMB_Y, THUMB_W, THUMB_H, Wallpapers.W, Wallpapers.H);
                Draw.cornerMask(g, tx, THUMB_Y, THUMB_W, THUMB_H, 6, 0xFF000000);
            }
            String name = I18n.get("uphone.wallpaper." + PhoneConfig.WALLPAPERS[cfg.wallpaper(false)]);
            Draw.centered(g, name, CX, THUMB_Y + THUMB_H + 14, 0xFF8E8E93);
        } else {
            List<PhoneModel> list = makes();
            PhoneModel now = PhoneModel.values()[Math.floorMod(cfg.model, PhoneModel.values().length)];
            Draw.centered(g, Draw.fit(now.title, Phone.COL - 100), CX, 150, 1.4f, 0xFFFFFFFF);
            for (int side = 0; side < 2; side++) {
                float ax = side == 0 ? 26 : Phone.COL - 26;
                Draw.circle(g, ax, 156, 14, 0xFF2C2C2E);
                Draw.centered(g, side == 0 ? "<" : ">", ax, 152, 0xFFFFFFFF);
            }
            Draw.centered(g, Draw.fit(I18n.get("uphone.hello.model_hint"), Phone.COL - 40), CX, 190, 0xFF8E8E93);
            Draw.centered(g, (Math.max(0, list.indexOf(now)) + 1) + " / " + list.size(), CX, 206, 0xFF8E8E93);
        }
        // Where we are, and the way on.
        for (int i = 0; i < STEPS; i++) Draw.circle(g, CX + (i - 1) * 12, BUTTON_Y - 16, 3, i == step ? 0xFFFFFFFF : 0xFF48484A);
        boolean last = step == STEPS - 1;
        if (step > 0) {
            Draw.roundRect(g, 16, BUTTON_Y, 56, 36, 18, 0xFF2C2C2E);
            Draw.centered(g, I18n.get("uphone.hello.back"), 44, BUTTON_Y + 14, 0xFFFFFFFF);
        }
        Draw.roundRect(g, step > 0 ? 80 : 16, BUTTON_Y, Phone.COL - (step > 0 ? 96 : 32), 36, 18, accent);
        Draw.centered(g, I18n.get(last ? "uphone.hello.start" : "uphone.hello.next"), step > 0 ? 80 + (Phone.COL - 96) / 2f : CX,
                BUTTON_Y + 14, 0xFFFFFFFF);
    }

    /** A tap on the screen of the first launch. */
    static void click(double mx, double my) {
        PhoneConfig cfg = PhoneConfig.get();
        if (my >= BUTTON_Y && my < BUTTON_Y + 36) {
            if (step > 0 && mx < 76) {
                step--;
            } else if (step == STEPS - 1) {
                cfg.hello = true;
                cfg.save();
                step = 0;
                Boot.start(); // switched on for the first time
            } else if (mx >= (step > 0 ? 80 : 16)) {
                step++;
            }
            Phone.INSTANCE.click();
            return;
        }
        if (step == 0) {
            for (int i = 0; i < LANGUAGES.length; i++) {
                float y = 136 + i * 42;
                if (Draw.inside(mx, my, CX - 70, y, 140, 32)) {
                    setLanguage(LANGUAGES[i][0]);
                    Phone.INSTANCE.click();
                }
            }
        } else if (step == 1) {
            for (int i = 0; i < PhoneConfig.WALLPAPERS.length; i++) {
                if (Draw.inside(mx, my, thumbX(i) - 2, THUMB_Y - 2, THUMB_W + 4, THUMB_H + 4)) {
                    cfg.setWallpaper(false, i);
                    cfg.setWallpaper(true, i);
                    cfg.save();
                    Phone.INSTANCE.click();
                }
            }
        } else if (my >= 130 && my < 182) {
            List<PhoneModel> list = makes();
            PhoneModel now = PhoneModel.values()[Math.floorMod(cfg.model, PhoneModel.values().length)];
            int at = Math.max(0, list.indexOf(now));
            if (mx < CX) at = Math.floorMod(at - 1, list.size());
            else at = (at + 1) % list.size();
            cfg.model = list.get(at).ordinal();
            cfg.save();
            Phone.INSTANCE.click();
        }
    }

    /** The game's own language, as its language screen sets it: the phone reads its texts from there. */
    private static void setLanguage(String code) {
        Minecraft mc = Minecraft.getInstance();
        if (code.equals(mc.getLanguageManager().getSelected())) return;
        mc.getLanguageManager().setSelected(code);
        mc.options.languageCode = code;
        mc.options.save();
        mc.reloadResourcePacks();
    }
}
