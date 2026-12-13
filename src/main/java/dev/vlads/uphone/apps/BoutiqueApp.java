package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.PhoneStyle;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The owner's own shop: cases nobody else is offered or can wear. Only on the owner's phone. */
public class BoutiqueApp extends App {
    private static final float TOP = 70, TILE_H = 176, GAP = 12;
    private static final int GOLD = 0xFFFFD66E;

    public BoutiqueApp() {
        super("boutique");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF0F0D0A;
    }

    private static List<PhoneStyle.Case> offered() {
        return Arrays.stream(PhoneStyle.Case.values()).filter(PhoneStyle.Case::ownerOnly).toList();
    }

    /** The i-th tile: x, y, width, height. */
    private static float[] tile(int i) {
        float w = (Phone.W - 3 * GAP) / 2;
        return new float[]{GAP + i % 2 * (w + GAP), TOP + i / 2 * (TILE_H + GAP), w, TILE_H};
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Ui.largeTitle(g, title(), GOLD);
        List<PhoneStyle.Case> list = offered();
        int worn = PhoneConfig.get().phoneCase;
        for (int i = 0; i < list.size(); i++) {
            PhoneStyle.Case c = list.get(i);
            float[] t = tile(i);
            boolean on = worn == c.ordinal();
            if (on) Draw.roundRect(g, t[0] - 2, t[1] - 2, t[2] + 4, t[3] + 4, 16, GOLD);
            Draw.roundRect(g, t[0], t[1], t[2], t[3], 14, 0xFF1D1912);
            PhoneModel.picture(g, new PhoneStyle(c, PhoneStyle.Charm.NONE).texture(), t[0] + t[2] / 2 - 30, t[1] + 12, 60, 124,
                    14, 0, 0, 1, 1);
            Draw.centered(g, Draw.fit(tr("uphone.case." + c.name().toLowerCase(Locale.ROOT)), t[2] - 8), t[0] + t[2] / 2,
                    t[1] + 144, 0xFFFFFFFF);
            Draw.centered(g, tr(on ? "uphone.boutique.worn" : "uphone.boutique.wear"), t[0] + t[2] / 2, t[1] + 158,
                    on ? GOLD : 0xFF9A917E);
        }
        Draw.centered(g, Draw.fit(tr("uphone.boutique.only"), Phone.W - 16), Phone.W / 2f, Phone.H - 34, 0xFF9A917E);
    }

    @Override
    public boolean click(double mx, double my) {
        List<PhoneStyle.Case> list = offered();
        for (int i = 0; i < list.size(); i++) {
            float[] t = tile(i);
            if (!Draw.inside(mx, my, t[0], t[1], t[2], t[3])) continue;
            PhoneConfig cfg = PhoneConfig.get(); // a second tap takes it off
            cfg.phoneCase = cfg.phoneCase == list.get(i).ordinal() ? 0 : list.get(i).ordinal();
            cfg.save();
            phone.click();
            return true;
        }
        return false;
    }
}
