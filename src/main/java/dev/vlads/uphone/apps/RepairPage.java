package dev.vlads.uphone.apps;

import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Cracks;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.language.I18n;

/** Settings → a cracked screen: mend it oneself and wait, or pay and have it done. */
final class RepairPage {
    private static final float CARD_Y = 70, SELF_Y = 170, PAY_Y = 212, BUTTON_H = 30;

    private RepairPage() {
    }

    static void render(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, I18n.get("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, I18n.get("uphone.repair.title"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        Draw.roundRect(g, 12, CARD_Y, w - 24, 80, Ui.RADIUS, Ui.CELL);
        int level = Cracks.level();
        String state = I18n.get("uphone.repair.level." + level);
        Draw.centered(g, Draw.fit(state, w - 40), w / 2f, CARD_Y + 20, level == 0 ? 0xFF34C759 : 0xFFFF3B30);
        String hint = I18n.get(level == 0 ? "uphone.repair.whole" : "uphone.repair.hint");
        Draw.centered(g, hint, w / 2f, CARD_Y + 46, Draw.shrink(hint, 1, w - 32), Ui.SECONDARY);
        if (level == 0) return;
        long left = Cracks.repairing();
        button(g, SELF_Y, left == 0 ? I18n.get("uphone.repair.self")
                : I18n.get("uphone.repair.wait", left / 60, String.format("%02d", left % 60)), left == 0 ? Ui.BLUE : Ui.TINT);
        if (Shop.seller()) return; // the seller mends for free, at once
        button(g, PAY_Y, I18n.get("uphone.repair.pay", Cracks.PRICE), Ui.BLUE);
        String note = I18n.get("uphone.repair.pay_note", Shop.SELLER);
        Draw.centered(g, note, w / 2f, PAY_Y + BUTTON_H + 8, Draw.shrink(note, 1, w - 16), Ui.SECONDARY);
    }

    private static void button(GuiGraphicsExtractor g, float y, String text, int color) {
        int w = Phone.W;
        Draw.roundRect(g, 20, y, w - 40, BUTTON_H, BUTTON_H / 2, color);
        Draw.centered(g, Draw.fit(text, w - 52), w / 2f, y + 11, color == Ui.TINT ? Ui.LABEL : 0xFFFFFFFF);
    }

    /** False when the back label was tapped: the page closes. */
    static boolean click(Phone phone, double mx, double my) {
        if (my < CARD_Y && mx < 70) {
            phone.click();
            return false;
        }
        if (Cracks.level() == 0) return true;
        if (Draw.inside(mx, my, 20, SELF_Y, Phone.W - 40, BUTTON_H) && Cracks.repairing() == 0) {
            Cracks.startFree();
            phone.click();
        } else if (!Shop.seller() && Draw.inside(mx, my, 20, PAY_Y, Phone.W - 40, BUTTON_H)) {
            phone.click();
            // Only typed in: sending it is the player's own Enter.
            Minecraft.getInstance().gui.setScreen(new ChatScreen("/" + Cracks.payCommand(), false));
        }
        return true;
    }
}
