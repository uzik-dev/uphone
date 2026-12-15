package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.PhoneConfig.Placed;
import dev.vlads.uphone.net.Link;
import dev.vlads.uphone.ui.Battery;
import dev.vlads.uphone.ui.Boot;
import dev.vlads.uphone.ui.Devices;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

/**
 * Settings → power and network: the charger, the wireless stand and the Wi-Fi router are put down here (one block ahead)
 * and picked up again to move them; the power bank is taken out of the drawer; the phone is laid on the stand.
 */
final class PowerPage {
    private static final float TOP = 76, ROW = 46, ICON = 34;
    private static final String[] KINDS = {Devices.CHARGER, Devices.STAND, Devices.ROUTER, "bank"};

    private PowerPage() {
    }

    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    private static Placed placed(int row) {
        Minecraft mc = Minecraft.getInstance();
        return row < 3 && mc.player != null && mc.level != null ? Devices.own(mc, KINDS[row]) : null;
    }

    private static boolean has(int row) {
        return row == 3 ? Devices.hasBank() : placed(row) != null;
    }

    static void render(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Minecraft mc = Minecraft.getInstance();
        Draw.text(g, "< " + Apps.SETTINGS.title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(tr("uphone.settings.power"), w - 16), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        Ui.group(g, TOP, KINDS.length, ROW);
        for (int i = 0; i < KINDS.length; i++) {
            float y = TOP + i * ROW;
            boolean there = has(i);
            Draw.image(g, Devices.picture(i == 3 ? "bank" : KINDS[i], i == 3 ? (there ? PhoneConfig.get().bank : PhoneConfig.get().pick[3])
                    : there ? placed(i).model : Devices.look(KINDS[i])), 20, y + (ROW - ICON) / 2, ICON, ICON, 64, 64);
            Draw.text(g, Draw.fit(tr("uphone.devices." + KINDS[i]), w - 150), 62, y + 10, Ui.LABEL);
            String state;
            if (i == 3) {
                state = there ? tr("uphone.devices.bank_has", Devices.bankPercent()) : tr("uphone.devices.bank_none");
            } else if (there && mc.player != null) {
                state = tr("uphone.devices.here", (int) Math.round(mc.player.position().distanceTo(
                        new net.minecraft.world.phys.Vec3(placed(i).x, placed(i).y, placed(i).z))));
            } else {
                state = tr("uphone.devices.not_placed");
            }
            Draw.text(g, Draw.fit(state, w - 150), 62, y + 24, Ui.SECONDARY);
            String label = tr(i == 3 ? (there ? "uphone.devices.put_back" : "uphone.devices.take")
                    : there ? "uphone.devices.pick_up" : "uphone.devices.place");
            float bw = Math.min(78, Draw.font().width(label) + 18);
            Draw.roundRect(g, w - 24 - bw, y + (ROW - 22) / 2, bw, 22, 11, there ? 0xFFFF9500 : Ui.BLUE);
            Draw.centered(g, label, w - 24 - bw / 2, y + (ROW - 22) / 2 + 7, Draw.shrink(label, 1, bw - 6), 0xFFFFFFFF);
        }
        float y = TOP + KINDS.length * ROW + 10;
        if (Devices.docked() || Devices.standNear()) {
            String label = tr(Devices.docked() ? "uphone.devices.take_phone" : "uphone.devices.dock");
            Draw.roundRect(g, 12, y, w - 24, 32, 12, Ui.BLUE);
            Draw.centered(g, Draw.fit(label, w - 40), w / 2f, y + 12, 0xFFFFFFFF);
            y += 42;
        }
        Draw.roundRect(g, 12, y, w - 24, 32, 12, 0xFFFF3B30);
        Draw.centered(g, Draw.fit(tr("uphone.devices.power_off"), w - 40), w / 2f, y + 12, 0xFFFFFFFF);
        y += 42;
        PhoneConfig cfg = PhoneConfig.get();
        String link = switch (Link.source()) {
            case WIFI -> tr("uphone.link.wifi", (int) Math.round(Devices.routerDistance(mc)));
            case MOBILE -> tr("uphone.link.mobile");
            case NONE -> tr(cfg.airplane ? "uphone.link.airplane" : mc.player != null && mc.player.getY() < 0
                    && cfg.mobile ? "uphone.link.underground" : "uphone.link.none");
        };
        for (String line : new String[]{tr("uphone.link.title") + ": " + link,
                tr("uphone.devices.charge", Battery.percent()), tr("uphone.devices.hint1"), tr("uphone.devices.hint2"),
                tr("uphone.devices.hint3")}) {
            Draw.centered(g, Draw.fit(line, w - 20), w / 2f, y, Ui.SECONDARY);
            y += 12;
        }
    }

    /** False when the back label was tapped: the page closes. */
    static boolean click(Phone phone, double mx, double my) {
        if (my < 62) {
            if (mx >= 100) return true;
            phone.click();
            return false;
        }
        int w = Phone.W;
        int row = (int) Math.floor((my - TOP) / ROW);
        if (my >= TOP && row >= 0 && row < KINDS.length && mx >= 12 && mx < w - 12) {
            boolean there = has(row);
            if (mx >= w - 108) { // the button: put down or pick up
                if (row == 3) Devices.toggleBank();
                else if (there) Devices.pickUp(KINDS[row]);
                else Devices.place(KINDS[row]);
            } else if (!there) { // the picture: the next look
                if (row == 3) Devices.nextBank();
                else Devices.nextLook(KINDS[row]);
            }
            phone.click();
            return true;
        }
        float y = TOP + KINDS.length * ROW + 10;
        if ((Devices.docked() || Devices.standNear()) && my >= y && my < y + 32 && mx >= 12 && mx < w - 12) {
            if (Devices.docked()) Devices.undock();
            else Devices.dock();
            phone.click();
            return true;
        }
        if (Devices.docked() || Devices.standNear()) y += 42;
        if (my >= y && my < y + 32 && mx >= 12 && mx < w - 12) Boot.powerOff();
        return true;
    }
}
