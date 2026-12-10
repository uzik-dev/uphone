package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Avatars;
import dev.vlads.uphone.net.Personal;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.PhoneStyle;
import dev.vlads.uphone.ui.Wallpapers;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** The phone itself (make and colour), case and charm, wallpaper, switches, sound, the keys and about. Scrolls. */
public class SettingsApp extends App {
    private static final float TOP = 72, PROFILE_H = 50;
    private static final float PHONE_Y = 146, MODEL_ROW = 96, COLOR_ROW = 34, MODEL_H = 68;
    /** The case and charm pickers: a title and a grid each, in one group. */
    private static final int CASE_COLUMNS = 6, CHARM_COLUMNS = 5;
    private static final float STYLE_Y = 322, STYLE_TITLE = 20, CASE_CELL = 38, CHARM_CELL = 31;
    private static final float CASES_H = STYLE_TITLE + rows(PhoneStyle.Case.values().length, CASE_COLUMNS) * CASE_CELL + 4;
    private static final float STYLE_H = CASES_H + STYLE_TITLE
            + rows(PhoneStyle.Charm.values().length, CHARM_COLUMNS) * CHARM_CELL + 4;
    private static final float WALL_Y = STYLE_Y + STYLE_H + 30, THUMB_Y = WALL_Y + 36, OWN_Y = WALL_Y + 134, WALL_H = 242;
    /** The profile photo picker: three columns of the camera's pictures. */
    private static final float PICK_Y = 62, PICK_W = 61.33f, PICK_H = 80, REMOVE_Y = Phone.H - 46;
    private static final float TOGGLES_Y = WALL_Y + WALL_H + 18, ROW = 30;
    private static final int TOGGLE_ROWS = 6;
    /** The choices for locking by itself, in seconds. */
    private static final int[] AUTO_LOCK = {0, 30, 60, 300};
    private static final float ABOUT_Y = TOGGLES_Y + TOGGLE_ROWS * ROW + 14, ABOUT_ROW = 25, END = ABOUT_Y + 3 * ABOUT_ROW + 16;
    /** Own pictures shown beside the "add" tile. */
    private static final int OWN_SHOWN = 3;
    private static final float THUMB_W = 34, THUMB_H = 74, SWATCH = 18;
    private float scroll;
    /** The key waiting for a new button to be pressed, or null. */
    private KeyMapping binding;
    private List<Path> own = List.of();
    private long listedAt;
    /** The own picture whose "remove" mark was tapped once: a second tap within three seconds removes it. */
    private String removing = "";
    private long removingAt;
    /** The shared picture being chosen from Photos, or null. */
    private Avatars picking;
    private float pickScroll;
    /** The case or charm shown large on its own page, "c7" or "h3", or empty. */
    private String viewing = "";
    /** That page as last drawn had the price and "pay", not "choose": a click means the button that was seen. */
    private boolean priced;
    /** A picture for a case of one's own is being chosen, to send to the seller. */
    private boolean proposing;
    /** When the item's page opened, and when "send again" was first tapped. */
    private long buyAt, againAt;
    /** The sound settings page is on screen. */
    private boolean sounding;
    private static final float PAY_Y = 354;

    public SettingsApp() {
        super("settings");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    private static int rows(int count, int columns) {
        return (count + columns - 1) / columns;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (sounding) {
            SoundPage.render(g, mx, my);
            return;
        }
        if (picking != null || proposing) {
            renderPick(g);
            return;
        }
        if (!viewing.isEmpty()) {
            renderItem(g);
            return;
        }
        Matrix3x2fStack pose = g.pose();
        g.enableScissor(0, Phone.STATUS, Phone.W, Phone.H); // scrolled content stays under the status bar
        pose.pushMatrix();
        pose.translate(0, -scroll);
        draw(g, mx, my < 0 ? my : my + scroll);
        pose.popMatrix();
        g.disableScissor();
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        PhoneConfig cfg = PhoneConfig.get();
        Minecraft mc = Minecraft.getInstance();
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);

        // Profile: the player's face and name.
        Ui.group(g, TOP, 1, PROFILE_H);
        if (mc.player != null) {
            Avatar.player(g, mc.player.getGameProfile().name(), 24, TOP + 9, 32, Ui.CELL);
            Draw.text(g, mc.player.getGameProfile().name(), 66, TOP + 13, Ui.LABEL);
            Ui.chevron(g, w - 28, TOP + 20);
        }
        boolean online = dev.vlads.uphone.net.Relay.status() == dev.vlads.uphone.net.Relay.Status.ONLINE;
        Draw.text(g, tr("uphone.settings.messages") + ": ", 66, TOP + 27, Ui.SECONDARY);
        Draw.text(g, tr(online ? "uphone.settings.connected" : "uphone.settings.offline"),
                66 + Draw.font().width(tr("uphone.settings.messages") + ": "), TOP + 27, online ? 0xFF34C759 : 0xFFFF9500);

        // The phone: make and colour.
        Draw.text(g, tr("uphone.settings.phone").toUpperCase(Phone.locale()), 24, PHONE_Y - 13, Ui.SECONDARY);
        Draw.roundRect(g, 12, PHONE_Y, w - 24, MODEL_ROW + COLOR_ROW, 11, Ui.CELL);
        Draw.rect(g, 24, PHONE_Y + MODEL_ROW, w - 36, 0.5f, Ui.SEPARATOR);
        PhoneModel model = PhoneModel.values()[Math.floorMod(cfg.model, PhoneModel.values().length)];
        PhoneModel[] makes = PhoneModel.values();
        for (int i = 0; i < makes.length; i++) drawMake(g, makes[i], i, makes[i] == model, cfg);
        Draw.centered(g, model.title, w / 2f, PHONE_Y + MODEL_H + 13, Ui.LABEL);
        for (int i = 0; i < PhoneModel.COLORS.length; i++) {
            float cx = swatchX(i), cy = PHONE_Y + MODEL_ROW + COLOR_ROW / 2;
            if (i == Math.floorMod(cfg.color, PhoneModel.COLORS.length)) Draw.circle(g, cx, cy, SWATCH / 2 + 2.5f, Ui.BLUE);
            Draw.circle(g, cx, cy, SWATCH / 2 + 1, 0xFFFFFFFF);
            Draw.circle(g, cx, cy, SWATCH / 2, Draw.mix(PhoneModel.COLORS[i], 0xFF000000, 0.08f));
            Draw.circle(g, cx, cy, SWATCH / 2 - 1.5f, PhoneModel.COLORS[i]);
        }
        Draw.centered(g, tr("uphone.color." + PhoneModel.COLOR_KEYS[Math.floorMod(cfg.color, PhoneModel.COLORS.length)]),
                w / 2f, PHONE_Y + MODEL_ROW + COLOR_ROW + 5, Ui.SECONDARY);

        // The case and the charm.
        Draw.text(g, tr("uphone.settings.style").toUpperCase(Phone.locale()), 24, STYLE_Y - 13, Ui.SECONDARY);
        if (Shop.seller()) {
            int waiting = Shop.orders().size() + Personal.asks().size();
            Draw.right(g, tr("uphone.admin.open", waiting), w - 24, STYLE_Y - 13, Ui.BLUE);
        }
        Draw.roundRect(g, 12, STYLE_Y, w - 24, STYLE_H, 11, Ui.CELL);
        Draw.rect(g, 24, STYLE_Y + CASES_H, w - 36, 0.5f, Ui.SEPARATOR);
        PhoneStyle style = PhoneStyle.own();
        styleTitle(g, "uphone.settings.case", "uphone.case." + style.cover().name().toLowerCase(Locale.ROOT), STYLE_Y);
        List<PhoneStyle.Case> offered = cases();
        for (int n = 0; n < offered.size(); n++) {
            PhoneStyle.Case c = offered.get(n);
            float[] cell = caseCell(n);
            float x = cell[0] + cell[2] / 2 - 11, y = cell[1] + cell[3] / 2 - 16;
            if (c == style.cover()) {
                Draw.roundRect(g, x - 3, y - 3, 28, 38, 9, Ui.BLUE);
                Draw.roundRect(g, x - 1.5f, y - 1.5f, 25, 35, 7.5f, Ui.CELL);
            }
            caseSwatch(g, c, x, y);
            if (c == PhoneStyle.Case.PERSONAL && !Personal.approved()) Draw.centered(g, "+", x + 15, y + 18, 0xFFFFFFFF);
            else if (Shop.locked("c" + c.ordinal())) padlock(g, x + 20, y + 29);
        }
        styleTitle(g, "uphone.settings.charm", "uphone.charm." + style.charm().name().toLowerCase(Locale.ROOT), STYLE_Y + CASES_H);
        for (PhoneStyle.Charm h : PhoneStyle.Charm.values()) {
            float[] cell = charmCell(h.ordinal());
            float cx = cell[0] + cell[2] / 2, cy = cell[1] + cell[3] / 2;
            Draw.roundRect(g, cx - 14, cy - 14, 28, 28, 8, h == style.charm() ? 0xFFB9DBFF : 0xFFF2F2F7);
            if (h == PhoneStyle.Charm.NONE) Draw.centered(g, "×", cx + 0.5f, cy - 4, Ui.SECONDARY);
            else charmPicture(g, h, cx, cy, 1.6f);
            if (Shop.locked("h" + h.ordinal())) padlock(g, cx + 11, cy + 10);
        }

        // Wallpapers: the built-in ones, then the player's own pictures.
        Draw.text(g, tr("uphone.settings.wallpaper").toUpperCase(Phone.locale()), 24, WALL_Y - 13, Ui.SECONDARY);
        Ui.group(g, WALL_Y, 1, WALL_H);
        boolean lock = PhoneConfig.editingLock;
        // Which screen the wallpaper is for.
        Draw.roundRect(g, 22, WALL_Y + 8, w - 44, 20, 8, 0xFFE5E5EA);
        Draw.roundRect(g, lock ? 24 : w / 2f, WALL_Y + 10, w / 2f - 24, 16, 6, Ui.CELL);
        Draw.centered(g, tr("uphone.settings.wallpaper_lock"), 22 + (w - 44) / 4f, WALL_Y + 14, Ui.LABEL);
        Draw.centered(g, tr("uphone.settings.wallpaper_home"), w - 22 - (w - 44) / 4f, WALL_Y + 14, Ui.LABEL);
        for (int i = 0; i < PhoneConfig.WALLPAPERS.length; i++) {
            thumb(g, Wallpapers.builtin(i), thumbX(i), THUMB_Y, cfg.ownWallpaper(lock).isEmpty() && i == cfg.wallpaper(lock));
        }
        if (cfg.ownWallpaper(lock).isEmpty()) {
            Draw.centered(g, tr("uphone.wallpaper." + PhoneConfig.WALLPAPERS[cfg.wallpaper(lock)]), w / 2f, THUMB_Y + THUMB_H + 6, Ui.SECONDARY);
        }
        Draw.rect(g, 24, OWN_Y - 6, w - 36, 0.5f, Ui.SEPARATOR);
        Draw.text(g, tr("uphone.settings.own_wallpaper"), 24, OWN_Y, Ui.LABEL);
        List<Path> files = own();
        for (int i = 0; i < files.size(); i++) {
            float x = thumbX(i), y = OWN_Y + 14;
            Identifier tex = Wallpapers.own(files.get(i));
            String name = files.get(i).getFileName().toString();
            if (tex != null) thumb(g, tex, x, y, name.equals(cfg.ownWallpaper(lock)));
            else Draw.roundRect(g, x, y, THUMB_W, THUMB_H, 6, 0xFFE5E5EA);
            // The mark that removes the picture; red after the first tap.
            boolean armed = armed(name);
            Draw.circle(g, x + THUMB_W - 2, y + 2, 7, armed ? 0xFFFF3B30 : 0xCC3A3A3C);
            Draw.centered(g, "×", x + THUMB_W - 1.5f, y - 2, 0xFFFFFFFF);
        }
        float ax = thumbX(files.size()), ay = OWN_Y + 14;
        Draw.roundRect(g, ax, ay, THUMB_W, THUMB_H, 6, 0xFFF2F2F7);
        Draw.centered(g, "+", ax + THUMB_W / 2 + 0.5f, ay + THUMB_H / 2 - 8, 2, Ui.BLUE);
        boolean sure = armed(removing);
        Draw.centered(g, Draw.fit(tr(sure ? "uphone.settings.remove_again" : "uphone.settings.drop_hint"), w - 32), w / 2f, OWN_Y + 96,
                sure ? 0xFFFF3B30 : Ui.SECONDARY);

        // Toggles.
        Ui.group(g, TOGGLES_Y, TOGGLE_ROWS, ROW);
        String[] labels = {"uphone.settings.silent", "uphone.settings.sounds", "uphone.settings.notifications", "uphone.settings.clock24"};
        boolean[] values = {cfg.silent, cfg.sounds, cfg.notifications, cfg.clock24h};
        for (int i = 0; i < 4; i++) {
            Draw.text(g, tr(labels[i]), 24, TOGGLES_Y + i * ROW + 11, Ui.LABEL);
            Ui.toggle(g, w - 58, TOGGLES_Y + i * ROW + 5, values[i]);
        }
        Draw.text(g, tr("uphone.settings.autolock"), 24, TOGGLES_Y + 4 * ROW + 11, Ui.LABEL);
        Draw.right(g, autoLockName(cfg.autoLock), w - 24, TOGGLES_Y + 4 * ROW + 11, Ui.BLUE);
        Draw.text(g, tr("uphone.settings.sound"), 24, TOGGLES_Y + 5 * ROW + 11, Ui.LABEL);
        Ui.chevron(g, w - 28, TOGGLES_Y + 5 * ROW + 11);

        // About.
        Ui.group(g, ABOUT_Y, 3, ABOUT_ROW);
        String version = FabricLoader.getInstance().getModContainer(UPhone.MOD_ID)
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
        Draw.text(g, tr("uphone.settings.version"), 24, ABOUT_Y + 9, Ui.LABEL);
        Draw.right(g, "UPhone " + version, w - 24, ABOUT_Y + 9, Ui.SECONDARY);
        drawKey(g, "uphone.settings.key", UPhone.openKey, 1);
        drawKey(g, "uphone.settings.touch_key", UPhone.touchKey, 2);
    }

    private void drawKey(GuiGraphicsExtractor g, String label, KeyMapping key, int row) {
        float y = ABOUT_Y + row * ABOUT_ROW + 9;
        Draw.text(g, tr(label), 24, y, Ui.LABEL);
        String shown = binding == key ? tr("uphone.settings.press_key") : key.getTranslatedKeyMessage().getString();
        Draw.right(g, shown, Phone.W - 24, y, binding == key ? 0xFFFF9500 : Ui.BLUE);
    }

    private static void padlock(GuiGraphicsExtractor g, float x, float y) {
        Draw.circle(g, x, y, 4.5f, 0xE63A3A3C);
        Draw.rect(g, x - 2, y - 0.5f, 4, 3, 0xFFFFC928);
        Draw.rect(g, x - 1.5f, y - 2.5f, 3, 1, 0xFFFFC928);
        Draw.rect(g, x - 1.5f, y - 2, 1, 2, 0xFFFFC928);
        Draw.rect(g, x + 0.5f, y - 2, 1, 2, 0xFFFFC928);
    }

    /** The translated name of a shop item, "c7", "h3" or a phone number, "n7777777". */
    static String itemName(String item) {
        if (item.startsWith("n")) return tr("uphone.number.cool") + ": " + dev.vlads.uphone.net.Numbers.format(item.substring(1));
        boolean cover = item.startsWith("c");
        int i = Integer.parseInt(item.substring(1));
        Enum<?>[] all = cover ? PhoneStyle.Case.values() : PhoneStyle.Charm.values();
        if (i >= all.length) return item;
        return tr(cover ? "uphone.settings.case" : "uphone.settings.charm") + ": "
                + tr((cover ? "uphone.case." : "uphone.charm.") + all[i].name().toLowerCase(Locale.ROOT));
    }

    /** One case or charm shown large: the back of the phone with it, the front, and its price or "choose". */
    private void renderItem(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.shop.title"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        if (ownPicture() || personal()) { // the picture on this case is the player's to choose, before or after paying
            Draw.roundRect(g, 24, 61, w - 48, 17, 8, Ui.BLUE);
            String label = ownPicture() ? "uphone.settings.case_pick" : Personal.waiting() ? "uphone.personal.waiting"
                    : Personal.declined() ? "uphone.personal.declined" : "uphone.personal.offer";
            Draw.centered(g, Draw.fit(tr(label), w - 52), w / 2f, 66, 0xFFFFFFFF);
        } else {
            Draw.centered(g, Draw.fit(itemName(viewing), w - 16), w / 2f, 66, Ui.LABEL);
        }

        // The own phone with the item on.
        boolean cover = viewing.startsWith("c");
        int i = Integer.parseInt(viewing.substring(1));
        PhoneStyle now = PhoneStyle.own();
        PhoneStyle with = cover ? new PhoneStyle(PhoneStyle.Case.values()[i], now.charm())
                : new PhoneStyle(now.cover(), PhoneStyle.Charm.values()[i]);
        PhoneConfig cfg = PhoneConfig.get();
        PhoneModel make = PhoneModel.values()[Math.floorMod(cfg.model, PhoneModel.values().length)];
        int color = PhoneModel.COLORS[Math.floorMod(cfg.color, PhoneModel.COLORS.length)];
        Draw.roundRect(g, 4, 80, w - 8, 218, 14, 0xFFD8D9E0);

        // The back, where a case is seen, large on the right with the charm; the front small on the left.
        float wide = make.bodyW() + 2 * PhoneModel.RIM;
        float back = Math.min(194f / make.bodyH(), 94 / wide);
        inUnits(g, 72 + PhoneModel.RIM * back, 84 + (196 - make.bodyH() * back) / 2, back, () -> {
            make.drawBack(g, color, with);
            make.drawCharm(g, with, true);
        });
        Draw.centered(g, tr("uphone.settings.view_back"), 72 + wide * back / 2, 285, Ui.SECONDARY);
        float front = Math.min(122f / make.bodyH(), 60 / wide);
        float left = 38 - make.bodyW() * front / 2;
        inUnits(g, left, 280 - make.bodyH() * front, front, () -> {
            make.drawBody(g, color, with);
            g.pose().translate(make.side, make.top);
            Draw.image(g, Wallpapers.current(false), 0, 0, Phone.W, Phone.H, 300, 650);
            make.drawCutout(g);
        });
        Draw.centered(g, tr("uphone.settings.view_front"), 38, 285, Ui.SECONDARY);

        // A close look: the material of the case, or the charm itself.
        Draw.roundRect(g, 8, 87, 60, 60, 12, Ui.CELL);
        if (cover && with.cover() != PhoneStyle.Case.NONE) {
            Draw.roundRect(g, 11, 90, 54, 54, 10, 0xFFA9AAB4); // shows through a see-through case
            PhoneModel.picture(g, with.texture(), 11, 90, 54, 54, 10, 0.15f, 0.40f, 0.85f, 0.74f);
        } else if (!cover && with.charm() != PhoneStyle.Charm.NONE) {
            charmPicture(g, with.charm(), 38, 117, 4);
        } else {
            Draw.centered(g, "×", 38.5f, 113, Ui.SECONDARY);
        }

        priced = Shop.locked(viewing);
        if (personal() && !Personal.approved()) {
            Draw.centered(g, Draw.fit(tr("uphone.personal.how"), w - 12), w / 2f, 316, Ui.LABEL);
            Draw.centered(g, Draw.fit(tr("uphone.personal.how2"), w - 12), w / 2f, 332, Ui.SECONDARY);
            Draw.centered(g, Draw.fit(tr("uphone.personal.how3"), w - 12), w / 2f, 348, Ui.SECONDARY);
            return;
        }
        if (!priced) {
            if (Shop.price(viewing) > 0) Draw.centered(g, tr("uphone.shop.yours"), w / 2f, 330, 0xFF34C759);
            boolean worn = i == (cover ? now.cover().ordinal() : now.charm().ordinal());
            Draw.roundRect(g, 20, PAY_Y, w - 40, 30, 12, worn ? 0xFFC7C7CC : Ui.BLUE);
            Draw.centered(g, Draw.fit(tr(worn ? "uphone.settings.worn" : "uphone.settings.wear"), w - 44), w / 2f, PAY_Y + 11, 0xFFFFFFFF);
            return;
        }
        Draw.centered(g, tr("uphone.shop.price", Shop.price(viewing)), w / 2f, 302, 2, Ui.LABEL);
        boolean online = dev.vlads.uphone.net.Relay.status() == dev.vlads.uphone.net.Relay.Status.ONLINE;
        if (!Shop.onShopServer() || !online) {
            Draw.centered(g, Draw.fit(tr(online ? "uphone.shop.only_neft" : "uphone.settings.offline"), w - 16), w / 2f, PAY_Y + 10, 0xFFFF9500);
            return;
        }
        if (!Shop.sold(viewing)) {
            Draw.centered(g, Draw.fit(tr("uphone.shop.not_yet"), w - 16), w / 2f, PAY_Y + 10, 0xFFFF9500);
            return;
        }
        Draw.centered(g, tr("uphone.shop.will_send"), w / 2f, 326, Ui.SECONDARY);
        Draw.centered(g, Draw.fit("/" + Shop.command(viewing), w - 12), w / 2f, 339, Ui.LABEL);
        boolean sent = Shop.ordered(viewing), sure = System.currentTimeMillis() - againAt < 3000;
        Draw.roundRect(g, 20, PAY_Y, w - 40, 30, 12, sent ? sure ? 0xFFFF3B30 : 0xFF8E8E93 : Ui.BLUE);
        String button = sent ? sure ? "uphone.shop.again_sure" : "uphone.shop.again" : "uphone.shop.pay";
        Draw.centered(g, Draw.fit(tr(button), w - 44), w / 2f, PAY_Y + 11, 0xFFFFFFFF);
        if (sent) {
            Draw.centered(g, Draw.fit(tr("uphone.shop.wait"), w - 12), w / 2f, PAY_Y + 40, Ui.SECONDARY);
            Draw.centered(g, Draw.fit(tr("uphone.shop.wait2"), w - 12), w / 2f, PAY_Y + 52, Ui.SECONDARY);
        }
    }

    /** Draws in a phone's own units, put at (x, y) and shrunk to s. */
    private static void inUnits(GuiGraphicsExtractor g, float x, float y, float s, Runnable drawing) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(s, s);
        float k = Draw.k;
        Draw.k = k * s;
        drawing.run();
        Draw.k = k;
        pose.popMatrix();
    }

    private boolean clickItem(double mx, double my) {
        if (my < 62) {
            if (mx >= 70) return false;
            viewing = "";
        } else if ((ownPicture() || personal()) && my < 298) {
            proposing = personal();
            picking = proposing ? null : Avatars.CASE;
            pickScroll = 0;
            Gallery.refresh();
        } else if (Draw.inside(mx, my, 20, PAY_Y, Phone.W - 40, 30)) {
            long now = System.currentTimeMillis();
            if (now - buyAt < 600) return false; // the second click of the one that opened this page
            if (personal() && !Personal.approved()) return false;
            if (priced != Shop.locked(viewing)) return false; // the button is not yet the one on screen
            if (!priced) return wear();
            if (now - againAt < 600) return false; // a double click does not confirm what it has just asked
            if (Shop.ordered(viewing) && now - againAt >= 3000) {
                againAt = now; // money has gone out once already: ask before sending it again
            } else if (Shop.pay(viewing)) {
                againAt = 0;
            } else {
                return false;
            }
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean ownPicture() {
        return viewing.equals("c" + PhoneStyle.Case.CUSTOM.ordinal());
    }

    private boolean personal() {
        return viewing.equals(Shop.PERSONAL);
    }

    /** The cases with a place in the picker: those taken out of the shop only for who bought them. */
    private static List<PhoneStyle.Case> cases() {
        return java.util.Arrays.stream(PhoneStyle.Case.values())
                .filter(c -> c == PhoneStyle.Case.NONE || Shop.shown("c" + c.ordinal())).toList();
    }

    /** Puts the viewed case or charm on and goes back to the list. */
    private boolean wear() {
        PhoneConfig cfg = PhoneConfig.get();
        int i = Integer.parseInt(viewing.substring(1));
        PhoneStyle now = PhoneStyle.own();
        if (viewing.startsWith("c")) {
            if (i == now.cover().ordinal()) return false;
            cfg.phoneCase = i;
        } else {
            if (i == now.charm().ordinal()) return false;
            cfg.charm = i;
        }
        viewing = "";
        return changed(cfg);
    }

    private void styleTitle(GuiGraphicsExtractor g, String label, String chosen, float top) {
        Draw.text(g, tr(label), 24, top + 6, Ui.LABEL);
        Draw.right(g, tr(chosen), Phone.W - 24, top + 6, Ui.SECONDARY);
    }

    /** The box of the i-th case in its grid: x, y, width, height. Drawn and clicked by the same. */
    private static float[] caseCell(int i) {
        return cell(i, CASE_COLUMNS, STYLE_Y + STYLE_TITLE, CASE_CELL);
    }

    private static float[] charmCell(int i) {
        return cell(i, CHARM_COLUMNS, STYLE_Y + CASES_H + STYLE_TITLE, CHARM_CELL);
    }

    private static float[] cell(int i, int columns, float top, float height) {
        float width = (Phone.W - 28) / (float) columns;
        return new float[]{14 + i % columns * width, top + i / columns * height, width, height};
    }

    /** A case as a little phone seen from behind, 22 by 32. */
    static void caseSwatch(GuiGraphicsExtractor g, PhoneStyle.Case c, float x, float y) {
        Draw.roundRect(g, x - 0.5f, y - 0.5f, 23, 33, 6.5f, 0xFFB4B5BD);
        if (c == PhoneStyle.Case.NONE) {
            Draw.roundRect(g, x + 0.5f, y + 0.5f, 21, 31, 5.5f, Ui.CELL);
            Draw.centered(g, "×", x + 11.5f, y + 12, Ui.SECONDARY);
            return;
        }
        PhoneModel.picture(g, new PhoneStyle(c, PhoneStyle.Charm.NONE).texture(), x, y, 22, 32, 6, 0, 0.17f, 1, 0.875f);
        Draw.roundRect(g, x + 2.5f, y + 2.5f, 9, 9, 3, 0xD0202026);
        Draw.rect(g, x + 4, y + 4, 2.5f, 2.5f, 0xFF5A6B94);
        Draw.rect(g, x + 7.5f, y + 7.5f, 2.5f, 2.5f, 0xFF5A6B94);
    }

    /** A charm's picture centred on (cx, cy). */
    private static void charmPicture(GuiGraphicsExtractor g, PhoneStyle.Charm charm, float cx, float cy, float size) {
        PhoneModel.drawPendant(g, charm, cx, cy - charm.rows.length * PhoneModel.pixel(size) / 2, size);
    }

    private static String autoLockName(int seconds) {
        if (seconds <= 0) return tr("uphone.settings.lock_now");
        return seconds < 60 ? tr("uphone.settings.lock_seconds", seconds) : tr("uphone.settings.lock_minutes", seconds / 60);
    }

    /** The next longer choice; after the longest, at once again. */
    private static int nextAutoLock(int now) {
        for (int seconds : AUTO_LOCK) if (seconds > now) return seconds;
        return AUTO_LOCK[0];
    }

    /** A small picture of one make, in the chosen colour and wallpaper. */
    private void drawMake(GuiGraphicsExtractor g, PhoneModel make, int i, boolean chosen, PhoneConfig cfg) {
        float s = MODEL_H / make.bodyH(), w = make.bodyW() * s;
        float x = makeX(i) - w / 2, y = PHONE_Y + 8;
        if (chosen) Draw.roundRect(g, x - 4, y - 4, w + 8, MODEL_H + 8, 8, Ui.BLUE);
        if (chosen) Draw.roundRect(g, x - 2.5f, y - 2.5f, w + 5, MODEL_H + 5, 7, Ui.CELL);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(s, s);
        float k = Draw.k;
        Draw.k = k * s;
        make.drawBody(g, PhoneModel.COLORS[Math.floorMod(cfg.color, PhoneModel.COLORS.length)], PhoneStyle.own());
        pose.translate(make.side, make.top);
        Draw.image(g, Wallpapers.current(false), 0, 0, Phone.W, Phone.H, 300, 650);
        make.drawCutout(g);
        Draw.k = k;
        pose.popMatrix();
    }

    private void thumb(GuiGraphicsExtractor g, Identifier tex, float x, float y, boolean chosen) {
        if (chosen) Draw.roundRect(g, x - 3, y - 3, THUMB_W + 6, THUMB_H + 6, 9, Ui.BLUE);
        Draw.roundRect(g, x - 1, y - 1, THUMB_W + 2, THUMB_H + 2, 7, 0xFFFFFFFF);
        Draw.image(g, tex, x, y, THUMB_W, THUMB_H, Wallpapers.W, Wallpapers.H);
        Draw.cornerMask(g, x, y, THUMB_W, THUMB_H, 6, 0xFFFFFFFF);
    }

    /** The newest own pictures; the folder is read again once a second. */
    private List<Path> own() {
        long now = System.currentTimeMillis();
        if (now - listedAt > 1000) {
            listedAt = now;
            own = Library.wallpaperFiles().stream()
                    .sorted(java.util.Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
                    .limit(OWN_SHOWN).toList();
            // The ones in use stay in the row even when newer ones arrive.
            PhoneConfig cfg = PhoneConfig.get();
            java.util.Set<String> used = new java.util.HashSet<>(List.of(cfg.customWallpaper, cfg.lockCustomWallpaper));
            java.util.ArrayList<Path> list = new java.util.ArrayList<>(own);
            for (String name : used) {
                Path file = Library.wallpapers().resolve(name);
                if (name.isEmpty() || list.contains(file) || !java.nio.file.Files.isRegularFile(file)) continue;
                for (int i = list.size() - 1; list.size() >= OWN_SHOWN && i >= 0; i--) {
                    if (!used.contains(list.get(i).getFileName().toString())) list.remove(i);
                }
                list.addFirst(file);
            }
            own = list;
        }
        return own;
    }

    private static float makeX(int i) {
        float cell = (Phone.W - 24) / (float) PhoneModel.values().length;
        return 12 + cell * i + cell / 2;
    }

    private static float thumbX(int i) {
        float inner = Phone.W - 24;
        float gap = (inner - PhoneConfig.WALLPAPERS.length * THUMB_W) / (PhoneConfig.WALLPAPERS.length + 1);
        return 12 + gap + i * (THUMB_W + gap);
    }

    private static float swatchX(int i) {
        float inner = Phone.W - 24, n = PhoneModel.COLORS.length;
        float gap = (inner - n * SWATCH) / (n + 1);
        return 12 + gap + i * (SWATCH + gap) + SWATCH / 2;
    }

    private boolean armed(String name) {
        return !name.isEmpty() && name.equals(removing) && System.currentTimeMillis() - removingAt < 3000;
    }

    /** Removes an own picture; a screen that showed it goes back to the built-in one. */
    private void remove(Path file) {
        String name = file.getFileName().toString();
        try {
            Library.delete(file);
        } catch (java.io.IOException e) {
            UPhone.LOG.warn("Could not remove the wallpaper {}", file, e);
            return;
        }
        PhoneConfig cfg = PhoneConfig.get();
        for (boolean lock : new boolean[]{false, true}) {
            if (name.equals(cfg.ownWallpaper(lock))) cfg.setOwnWallpaper(lock, "");
        }
        cfg.save();
        Wallpapers.forget(name);
        removing = "";
        listedAt = 0;
    }

    private static List<Gallery.Photo> pickable() {
        return Gallery.photos().stream().filter(p -> !p.video && !p.gif).toList();
    }

    private void renderPick(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.msg.pick"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        List<Gallery.Photo> list = pickable();
        if (list.isEmpty()) Draw.centered(g, tr("uphone.msg.no_photos"), w / 2f, 180, Ui.SECONDARY);
        g.enableScissor(0, (int) PICK_Y, w, (int) REMOVE_Y - 6);
        for (int i = 0; i < list.size(); i++) {
            float x = 4 + i % 3 * (PICK_W + 4), y = PICK_Y + i / 3 * (PICK_H + 4) - pickScroll;
            if (y < PICK_Y - PICK_H || y > Phone.H) continue;
            Gallery.Photo p = list.get(i);
            Gallery.want(p);
            Draw.rect(g, x, y, PICK_W, PICK_H, 0xFFE5E5EA);
            if (p.tex == null) continue;
            float k = Math.max(PICK_W / p.w, PICK_H / p.h);
            g.enableScissor(Math.round(x), Math.round(y), Math.round(x + PICK_W), Math.round(y + PICK_H));
            Draw.image(g, p.tex, x + (PICK_W - p.w * k) / 2, y + (PICK_H - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
            g.disableScissor();
        }
        g.disableScissor();
        Draw.roundRect(g, 12, REMOVE_Y, w - 24, 26, 10, Ui.CELL);
        String remove = proposing ? "uphone.personal.withdraw" : picking == Avatars.CASE ? "uphone.settings.case_remove"
                : "uphone.settings.avatar_remove";
        Draw.centered(g, tr(remove), w / 2f, REMOVE_Y + 9, 0xFFFF3B30);
    }

    private boolean clickPick(double mx, double my) {
        if (my < PICK_Y) {
            if (mx < 70) {
                picking = null;
                proposing = false;
            }
        } else if (my >= REMOVE_Y && my < REMOVE_Y + 26) {
            if (proposing) Personal.withdraw();
            else picking.remove();
            picking = null;
            proposing = false;
        } else {
            List<Gallery.Photo> list = pickable();
            int col = (int) ((mx - 4) / (PICK_W + 4)), row = (int) ((my - PICK_Y + pickScroll) / (PICK_H + 4));
            int i = row * 3 + col;
            if (my >= REMOVE_Y - 6 || col < 0 || col > 2 || i < 0 || i >= list.size()) return false;
            if (proposing) Personal.offer(list.get(i).file);
            else picking.set(list.get(i).file);
            picking = null;
            proposing = false;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean back() {
        if (picking != null || proposing) { // back to the page that asked for it
            picking = null;
            proposing = false;
            return true;
        }
        if (viewing.isEmpty() && !sounding) return false;
        if (sounding) SoundPage.release();
        sounding = false;
        viewing = "";
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (sounding) SoundPage.drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        if (sounding) SoundPage.release();
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (sounding) {
            SoundPage.scroll(amount);
            return true;
        }
        if (picking != null || proposing) {
            float max = Math.max(0, (pickable().size() + 2) / 3 * (PICK_H + 4) - (REMOVE_Y - 6 - PICK_Y));
            pickScroll = Math.max(0, Math.min(max, pickScroll - (float) amount * 24));
            return true;
        }
        if (!viewing.isEmpty()) return true;
        scroll = Math.max(0, Math.min(END - Phone.H, scroll - (float) amount * 24));
        return true;
    }

    @Override
    public void hidden() {
        scroll = 0;
        binding = null;
        if (sounding) SoundPage.release();
        picking = null;
        proposing = sounding = false;
        viewing = removing = "";
        PhoneConfig.editingLock = false;
    }

    @Override
    public void unfocus() {
        binding = null;
    }

    /** While waiting for a new key the movement keys must not move the player. */
    @Override
    public boolean typing() {
        return binding != null;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (binding == null) return false;
        binding.setKey(InputConstants.getKey(event));
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
        binding = null;
        phone.click();
        return true;
    }

    @Override
    public boolean click(double mx, double my0) {
        if (sounding) {
            if (!SoundPage.click(phone, mx, my0)) sounding = false; // the page clicks by itself
            return true;
        }
        if (picking != null || proposing) return clickPick(mx, my0);
        if (!viewing.isEmpty()) return clickItem(mx, my0);
        double my = my0 + scroll;
        PhoneConfig cfg = PhoneConfig.get();
        binding = null;
        if (Draw.inside(mx, my, 12, TOP, Phone.W - 24, PROFILE_H) && my0 >= Phone.STATUS) {
            picking = Avatars.CHAT;
            pickScroll = 0;
            Gallery.refresh();
            phone.click();
            return true;
        }
        if (my >= WALL_Y + 8 && my < WALL_Y + 28) {
            PhoneConfig.editingLock = mx < Phone.W / 2f;
            phone.click();
            return true;
        }
        if (Shop.seller() && mx > Phone.W / 2f && my >= STYLE_Y - 18 && my < STYLE_Y - 2) {
            phone.openApp(Apps.SHOP, null);
            return true;
        }
        boolean lock = PhoneConfig.editingLock;
        for (int i = 0; i < PhoneModel.values().length; i++) {
            float half = (Phone.W - 24) / (float) PhoneModel.values().length / 2;
            if (Draw.inside(mx, my, makeX(i) - half, PHONE_Y, 2 * half, MODEL_ROW)) {
                cfg.model = i;
                return changed(cfg);
            }
        }
        for (int row = 1; row <= 2; row++) {
            if (!Draw.inside(mx, my, 12, ABOUT_Y + row * ABOUT_ROW, Phone.W - 24, ABOUT_ROW)) continue;
            binding = row == 1 ? UPhone.openKey : UPhone.touchKey;
            phone.click();
            return true;
        }
        for (int i = 0; i < PhoneModel.COLORS.length; i++) {
            if (Math.hypot(mx - swatchX(i), my - (PHONE_Y + MODEL_ROW + COLOR_ROW / 2)) < SWATCH / 2 + 3) {
                cfg.color = i;
                return changed(cfg);
            }
        }
        List<PhoneStyle.Case> offered = cases();
        int cases = offered.size();
        for (int i = 0; i < cases + PhoneStyle.Charm.values().length; i++) {
            float[] cell = i < cases ? caseCell(i) : charmCell(i - cases);
            if (!Draw.inside(mx, my, cell[0], cell[1], cell[2], cell[3])) continue;
            viewing = i < cases ? "c" + offered.get(i).ordinal() : "h" + (i - cases);
            priced = Shop.locked(viewing);
            buyAt = System.currentTimeMillis();
            againAt = 0;
            phone.click();
            return true;
        }
        for (int i = 0; i < PhoneConfig.WALLPAPERS.length; i++) {
            if (Draw.inside(mx, my, thumbX(i) - 3, THUMB_Y - 3, THUMB_W + 6, THUMB_H + 6)) {
                cfg.setWallpaper(lock, i);
                return changed(cfg);
            }
        }
        List<Path> files = own();
        for (int i = 0; i < files.size(); i++) {
            if (Math.hypot(mx - (thumbX(i) + THUMB_W - 2), my - (OWN_Y + 16)) > 9) continue;
            String name = files.get(i).getFileName().toString();
            if (armed(name)) {
                remove(files.get(i));
            } else {
                removing = name;
                removingAt = System.currentTimeMillis();
            }
            phone.click();
            return true;
        }
        for (int i = 0; i <= files.size(); i++) {
            if (!Draw.inside(mx, my, thumbX(i) - 3, OWN_Y + 11, THUMB_W + 6, THUMB_H + 6)) continue;
            if (i == files.size()) {
                Library.openFolder(Library.wallpapers());
                phone.click();
                return true;
            }
            cfg.setOwnWallpaper(lock, files.get(i).getFileName().toString());
            return changed(cfg);
        }
        for (int i = 0; i < TOGGLE_ROWS; i++) {
            if (!Draw.inside(mx, my, 12, TOGGLES_Y + i * ROW, Phone.W - 24, ROW)) continue;
            if (i == 5) {
                sounding = true;
                phone.click();
                return true;
            }
            if (i == 4) cfg.autoLock = nextAutoLock(cfg.autoLock);
            else if (i == 0) cfg.silent = !cfg.silent;
            else if (i == 1) cfg.sounds = !cfg.sounds;
            else if (i == 2) cfg.notifications = !cfg.notifications;
            else cfg.clock24h = !cfg.clock24h;
            return changed(cfg);
        }
        return false;
    }

    private boolean changed(PhoneConfig cfg) {
        cfg.save();
        phone.click();
        return true;
    }
}
