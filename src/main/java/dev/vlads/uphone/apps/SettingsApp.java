package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Ringtones;
import dev.vlads.uphone.net.Avatars;
import dev.vlads.uphone.net.Cashier;
import dev.vlads.uphone.net.Personal;
import dev.vlads.uphone.net.Shop;
import net.minecraft.client.input.CharacterEvent;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.ui.Censor;
import dev.vlads.uphone.ui.CensorPage;
import dev.vlads.uphone.ui.Buds;
import dev.vlads.uphone.ui.Dangle;
import dev.vlads.uphone.ui.Cracks;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.PhoneStyle;
import dev.vlads.uphone.ui.Stickers;
import dev.vlads.uphone.ui.Wallpapers;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.Blaze3D;
import java.net.URI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

import java.nio.file.Path;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.Locale;

/**
 * The phone itself (make and colour), case and charm, wallpaper, switches, sound, the keys and about. Scrolls. On the
 * open Duo the main list stands on the left and the chosen page on the right.
 */
public class SettingsApp extends App {
    private static final float TOP = 72, PROFILE_H = 50;
    private static final float PHONE_Y = 146, MODEL_ROW = 174, COLOR_ROW = 34, MODEL_H = 68, MODEL_STEP = 78;
    private static final int MODEL_COLUMNS = 4;
    /** The case and charm pickers: a title and a grid each, in one group. */
    private static final int CASE_COLUMNS = 6, CHARM_COLUMNS = 5;
    private static final float STYLE_Y = 400, STYLE_TITLE = 20, CASE_CELL = 38, CHARM_CELL = 31;
    private static final float CASES_H = STYLE_TITLE + rows(PhoneStyle.Case.values().length - 2, CASE_COLUMNS) * CASE_CELL + 4;
    /** Under the charms: where the ring is, and whom a half of the heart is paired with. */
    private static final float SPOT_ROW = 24, PAIR_ROW = 24;
    private static final float CHARMS_H = STYLE_TITLE + rows(PhoneStyle.Charm.values().length, CHARM_COLUMNS) * CHARM_CELL + 4
            + SPOT_ROW + PAIR_ROW;
    /** Under them the headphones, one row, and the row that opens the stickers. */
    private static final float BUDS_H = STYLE_TITLE + CHARM_CELL + 4, STICKER_ROW = 32;
    private static final float STYLE_H = CASES_H + CHARMS_H + BUDS_H + STICKER_ROW;
    /** The sticker page: the back of the phone, then the stickers to choose from, four to a row. */
    private static final float BACK_Y = 60, BACK_H = 258, SHEET_Y = 326, SHEET_CELL = 31, TRASH_Y = BACK_Y + BACK_H - 17;
    private static final int SHEET_COLUMNS = 6;
    private static final float WALL_Y = STYLE_Y + STYLE_H + 30, THUMB_Y = WALL_Y + 36, OWN_Y = WALL_Y + 134, WALL_H = 242;
    /** The profile photo picker: three columns of the camera's pictures. */
    private static final float PICK_Y = 62, PICK_H = 80, REMOVE_Y = Phone.H - 46;
    private static final float ROW = 30;
    /** The rows of the main list: three pages of looks, five groups of settings, the keys, and the repair. */
    private static final int PHONE = 0, STYLE = 1, WALL = 2, SCREEN = 3, SOUND = 4, NOTIFY = 5, POWER = 6, HAND = 7, STREAM = 8, ABOUT = 9, REPAIR = 10;
    private static final String[] MENU = {"uphone.settings.phone", "uphone.settings.style", "uphone.settings.wallpaper",
            "uphone.settings.sec.screen", "uphone.settings.sec.sound", "uphone.settings.sec.notify", "uphone.settings.sec.power",
            "uphone.settings.sec.hand", "uphone.censor.title",
            "uphone.settings.sec.about", "uphone.settings.repair"};
    private static final int[] COLORS = {0xFF5856D6, 0xFFFF9500, 0xFF32ADE6, 0xFF007AFF, 0xFFFF2D55, 0xFFFF3B30, 0xFF34C759,
            0xFFAF52DE, 0xFF9146FF, 0xFF8E8E93, 0xFFFF9500};
    private static final float MENU_Y = TOP + PROFILE_H + 14, BLOCK_GAP = 14;
    /** Where the rows of a group start, and where a page of looks starts under its back label. */
    private static final float GROUP_Y = 76, SECTION_Y = 66;
    private static final int[] TEXT_SIZES = {100, 115, 130, 150};
    /** The choices for locking by itself, in seconds. */
    private static final int[] AUTO_LOCK = {0, 30, 60, 300};
    private static final float ABOUT_ROW = 25;
    /** The author's Telegram channel and own account, as names without the @. An empty one has no row. */
    private static final String TG_CHANNEL = "uphoneMod";
    private static final String TG_AUTHOR = "uzik_lp";
    /** The buttons with these under the "about" block: the string key, the name and the icon. */
    private static final String[][] LINKS = java.util.stream.Stream.of(
                    new String[] {"uphone.settings.tg_channel", TG_CHANNEL, "link_channel"},
                    new String[] {"uphone.settings.tg_author", TG_AUTHOR, "link_author"})
            .filter(link -> !link[1].isEmpty()).toArray(String[][]::new);
    private static final int ABOUT_ROWS = 6;
    /** The link buttons: the gap above them and between them, their height, and what they add to the page. */
    private static final float LINK_GAP = 7, LINK_H = 28, LINKS_H = LINKS.length == 0 ? 0 : LINK_GAP + LINK_H;
    /** Own pictures shown beside the "add" tile. */
    private static final int OWN_SHOWN = 3;
    private static final float THUMB_W = 34, THUMB_H = 74, SWATCH = 18;
    /** The pages of looks are stretches of one long layout: where each begins and how tall it is. */
    private static final float[] PAGE_Y = {PHONE_Y, STYLE_Y, WALL_Y}, PAGE_H = {MODEL_ROW + COLOR_ROW + 18, STYLE_H, WALL_H};
    /** The row of {@link #MENU} that is open, or -1 for the main list (the open Duo then shows the phone). */
    private int section = -1;
    /** The row under the finger, or -1; where and when. */
    private int pressedRow = -1;
    private double heldX, heldY;
    private long releasedAt;
    private float pageScroll;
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
    /** The photo being framed for the avatar, or null. */
    private Crop crop;
    /** The case or charm shown large on its own page, "c7" or "h3", or empty. */
    private String viewing = "";
    private final TextField pair = new TextField(16);
    /** Taps on the version line so far, and when the last one was. */
    private int taps;
    private long tappedAt;
    /** That page as last drawn had the price and "pay", not "choose": a click means the button that was seen. */
    private boolean priced;
    /** A picture is being chosen to send to the seller, for a case or a charm of one's own; else null. */
    private Personal proposing;
    /** The sticker page is on screen. */
    private boolean sticking;
    /** The page where the charm's ring is put, and the ring is held by the hand. */
    private boolean placing, ringHeld;
    /** The sticker being held, or 0; the others stay in the config meanwhile, so nothing is sent until it lands. */
    private int moving;
    /** It is held by its round handle: it turns instead of moving. */
    private boolean turning, sizing; // what the held sticker is held by: a handle, or itself
    /** The sticker last held, the one with the handle and the one the wheel turns; 0 for none. */
    private int picked;
    private float movingX, movingY, atX, atY, grabbedX, grabbedY;
    /** The held sticker was really dragged: only then does the cross come out and count. */
    private boolean carried;
    /** When the item's page opened, and when "send again" was first tapped. */
    private long buyAt, againAt;
    /** The sound settings page is on screen. */
    private boolean sounding;
    /** The ringtones page is on screen. */
    private boolean toning;
    /** The page for a cracked screen is on screen. */
    private boolean repairing;
    /** The page for chargers, the stand, the router and the power bank is on screen. */
    private boolean powering;
    private static final float PAY_Y = 354;
    /** The page of the streamer's own banned words is on screen. */
    private boolean wording;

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
        if (Ui.broad()) {
            int half = Phone.W / 2;
            Ui.column(g, 0, half, () -> drawList(g));
            Ui.column(g, half, half, () -> {
                if (!drawSubPage(g, mx - half, my)) drawSection(g, shown(), false);
            });
            Draw.rect(g, half - 0.5f, Phone.STATUS, 0.5f, Phone.H - Phone.STATUS, Ui.SEPARATOR);
            return;
        }
        if (drawSubPage(g, mx, my)) return;
        if (section >= 0) drawSection(g, section, true);
        else drawList(g);
    }

    private int shown() {
        return section < 0 ? PHONE : section;
    }

    /** A page that covers the settings is open. */
    private boolean onSubPage() {
        return sounding || toning || repairing || powering || wording || sticking || placing || picking != null || proposing != null || !viewing.isEmpty();
    }

    /** The page that stands in place of the settings, if one is open. */
    private boolean drawSubPage(GuiGraphicsExtractor g, double mx, double my) {
        if (sounding) SoundPage.render(g, mx, my);
        else if (toning) TonePage.render(g);
        else if (repairing) RepairPage.render(g);
        else if (powering) PowerPage.render(g);
        else if (wording) CensorPage.render(g);
        else if (picking != null || proposing != null) renderPick(g);
        else if (!viewing.isEmpty()) renderItem(g);
        else if (placing) renderPlacing(g);
        else if (sticking) renderStickers(g);
        else return false;
        return true;
    }

    /** The main list: the player, the looks, the groups of settings and the keys. */
    private void drawList(GuiGraphicsExtractor g) {
        scroll = Math.max(0, Math.min(listEnd() - Phone.H, scroll));
        Matrix3x2fStack pose = g.pose();
        Draw.clip(g, 0, Phone.STATUS, Phone.W, Phone.H); // scrolled content stays under the status bar
        pose.pushMatrix();
        pose.translate(0, -scroll);
        Ui.largeTitle(g, title(), Ui.LABEL);
        drawProfile(g);
        drawMenu(g);
        pose.popMatrix();
        g.disableScissor();
    }

    /** One row's page, with a way back unless it sits beside the list. */
    private void drawSection(GuiGraphicsExtractor g, int at, boolean back) {
        if (back) Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        if (at >= SCREEN) {
            String name = tr(MENU[at]);
            Draw.centered(g, name, Phone.W / 2f, Phone.STATUS + 24, Draw.shrink(name, 1, Phone.W - 12), Ui.LABEL);
            if (at == ABOUT) drawAbout(g, GROUP_Y);
            else drawGroup(g, at);
            return;
        }
        pageScroll = Math.max(0, Math.min(maxPageScroll(), pageScroll));
        Matrix3x2fStack pose = g.pose();
        Draw.clip(g, 0, Phone.STATUS + 20, Phone.W, Phone.H);
        pose.pushMatrix();
        pose.translate(0, SECTION_Y - PAGE_Y[at] - pageScroll);
        if (at == PHONE) drawPhones(g);
        else if (at == STYLE) drawStyle(g);
        else drawWallpapers(g);
        pose.popMatrix();
        g.disableScissor();
    }

    private float maxPageScroll() {
        int at = shown();
        return at >= SCREEN ? 0 : Math.max(0, SECTION_Y + PAGE_H[at] + 16 - Phone.H);
    }

    private void drawProfile(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        int w = Phone.W;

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
    }

    private void drawPhones(GuiGraphicsExtractor g) {
        PhoneConfig cfg = PhoneConfig.get();
        int w = Phone.W;

        // The phone: make and colour.
        Draw.text(g, tr("uphone.settings.phone").toUpperCase(Phone.locale()), 24, PHONE_Y - 13, Ui.SECONDARY);
        Draw.roundRect(g, 12, PHONE_Y, w - 24, MODEL_ROW + COLOR_ROW, Ui.RADIUS, Ui.CELL);
        Draw.rect(g, 24, PHONE_Y + MODEL_ROW, w - 36, 0.5f, Ui.SEPARATOR);
        PhoneModel model = PhoneModel.values()[Math.floorMod(cfg.model, PhoneModel.values().length)];
        PhoneModel[] makes = PhoneModel.values();
        for (int i = 0; i < makes.length; i++) drawMake(g, makes[i], i, makes[i] == model, cfg);
        Draw.centered(g, model.title, w / 2f, PHONE_Y + MODEL_STEP + MODEL_H + 13, Ui.LABEL);
        for (int i = 0; i < PhoneModel.COLORS.length; i++) {
            float cx = swatchX(i), cy = PHONE_Y + MODEL_ROW + COLOR_ROW / 2;
            if (i == Math.floorMod(cfg.color, PhoneModel.COLORS.length)) Draw.circle(g, cx, cy, SWATCH / 2 + 2.5f, Ui.BLUE);
            Draw.circle(g, cx, cy, SWATCH / 2 + 1, 0xFFFFFFFF);
            Draw.circle(g, cx, cy, SWATCH / 2, Draw.mix(PhoneModel.COLORS[i], 0xFF000000, 0.08f));
            Draw.circle(g, cx, cy, SWATCH / 2 - 1.5f, PhoneModel.COLORS[i]);
        }
        Draw.centered(g, tr("uphone.color." + PhoneModel.COLOR_KEYS[Math.floorMod(cfg.color, PhoneModel.COLORS.length)]),
                w / 2f, PHONE_Y + MODEL_ROW + COLOR_ROW + 5, Ui.SECONDARY);
    }

    private void drawStyle(GuiGraphicsExtractor g) {
        int w = Phone.W;

        // The case and the charm.
        String heading = tr("uphone.settings.style").toUpperCase(Phone.locale());
        float room = w - 48;
        if (Shop.seller() || Cashier.here()) { // the shop's link takes the right end: the heading gets smaller beside it
            int waiting = Shop.orders().size() + Personal.CASE.asks().size() + Personal.CHARM.asks().size();
            String link = Shop.seller() ? tr("uphone.admin.open", waiting) : tr("uphone.cashier.open", Cashier.orders().size());
            Draw.right(g, link, w - 16, STYLE_Y - 13, Ui.BLUE);
            room = w - 40 - Draw.font().width(link);
        }
        Draw.text(g, heading, 16, STYLE_Y - 13, Draw.shrink(heading, 1, room), Ui.SECONDARY);
        Draw.roundRect(g, 12, STYLE_Y, w - 24, STYLE_H, Ui.RADIUS, Ui.CELL);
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
            if (c == PhoneStyle.Case.PERSONAL && !Personal.CASE.approved()) Draw.centered(g, "+", x + 15, y + 18, 0xFFFFFFFF);
            else if (Shop.locked("c" + c.ordinal())) padlock(g, x + 20, y + 29);
        }
        styleTitle(g, "uphone.settings.charm", "uphone.charm." + style.charm().name().toLowerCase(Locale.ROOT), STYLE_Y + CASES_H);
        List<PhoneStyle.Charm> hung = charms();
        for (int n = 0; n < hung.size(); n++) {
            PhoneStyle.Charm h = hung.get(n);
            float[] cell = charmCell(n);
            float cx = cell[0] + cell[2] / 2, cy = cell[1] + cell[3] / 2;
            Draw.roundRect(g, cx - 14, cy - 14, 28, 28, 8, h == style.charm() ? 0xFFB9DBFF : Ui.GROUP_BG);
            if (h == PhoneStyle.Charm.NONE) Draw.centered(g, "×", cx + 0.5f, cy - 4, Ui.SECONDARY);
            else if (h == PhoneStyle.Charm.CUSTOM && !Personal.CHARM.approved()) Draw.centered(g, "+", cx + 0.5f, cy - 4, Ui.BLUE);
            else charmPicture(g, h, cx, cy, 34);
            if (h != PhoneStyle.Charm.CUSTOM && Shop.locked("h" + h.ordinal())) padlock(g, cx + 11, cy + 10);
        }

        float row = STYLE_Y + CASES_H + CHARMS_H - PAIR_ROW - SPOT_ROW;
        Draw.rect(g, 24, row, w - 36, 0.5f, Ui.SEPARATOR);
        String choose = tr("uphone.settings.spot.choose");
        Draw.text(g, Draw.fit(choose, w - 48 - Draw.font().width(tr("uphone.spot." + style.spot().name().toLowerCase(Locale.ROOT)) + " >") - 6), 24, row + 8, Ui.LABEL);
        Draw.right(g, tr("uphone.spot." + style.spot().name().toLowerCase(Locale.ROOT)) + " >", w - 24, row + 8, Ui.BLUE);
        row += SPOT_ROW;
        Draw.rect(g, 24, row, w - 36, 0.5f, Ui.SEPARATOR);
        String label = tr("uphone.settings.pair");
        Draw.text(g, label, 24, row + 8, Ui.LABEL);
        float from = 30 + Draw.font().width(label);
        if (!pair.focused()) pair.set(PhoneConfig.get().pairNick);
        pair.placeholder = tr("uphone.settings.pair.hint");
        pair.render(g, from, row + 8, w - 24 - from, Ui.BLUE, Ui.SECONDARY);

        Draw.rect(g, 24, STYLE_Y + CASES_H + CHARMS_H, w - 36, 0.5f, Ui.SEPARATOR);
        Buds chosen = Buds.worn(); // the cross while they are off
        styleTitle(g, "uphone.settings.buds", "uphone.buds." + chosen.file(), STYLE_Y + CASES_H + CHARMS_H);
        for (Buds b : Buds.values()) {
            float[] cell = budsCell(b.ordinal());
            float cx = cell[0] + cell[2] / 2, cy = cell[1] + cell[3] / 2;
            Draw.roundRect(g, cx - 13, cy - 13, 26, 26, 8, b == chosen ? 0xFFB9DBFF : Ui.GROUP_BG);
            if (b == Buds.NONE) Draw.centered(g, "×", cx + 0.5f, cy - 4, Ui.SECONDARY);
            else budsPicture(g, b, cx - 12, cy - 12, 24);
            if (b != Buds.NONE && Shop.locked(b.item())) padlock(g, cx + 10, cy + 9);
        }

        float y = STYLE_Y + STYLE_H - STICKER_ROW;
        Draw.rect(g, 24, y, w - 36, 0.5f, Ui.SEPARATOR);
        Draw.text(g, tr("uphone.settings.stickers"), 24, y + 12, Ui.LABEL);
        List<Integer> on = style.stickers();
        for (int i = 0; i < on.size(); i++) {
            Draw.image(g, PhoneModel.smooth(Stickers.texture(Stickers.picture(on.get(i)))),
                    w - 36 - (on.size() - i) * 22, y + 6, 20, 20, 96, 96);
        }
        Ui.chevron(g, w - 28, y + 12);
    }

    private static void budsPicture(GuiGraphicsExtractor g, Buds b, float x, float y, float size) {
        boolean small = size * Draw.k <= 96;
        int pixels = small ? 64 : 192;
        Draw.image(g, PhoneModel.smooth(b.picture(small)), x, y, size, size, pixels, pixels);
    }

    private void drawWallpapers(GuiGraphicsExtractor g) {
        PhoneConfig cfg = PhoneConfig.get();
        int w = Phone.W;

        // Wallpapers: the built-in ones, then the player's own pictures.
        Draw.text(g, tr("uphone.settings.wallpaper").toUpperCase(Phone.locale()), 24, WALL_Y - 13, Ui.SECONDARY);
        Ui.group(g, WALL_Y, 1, WALL_H);
        boolean lock = PhoneConfig.editingLock;
        // Which screen the wallpaper is for.
        Draw.roundRect(g, 22, WALL_Y + 8, w - 44, 20, 8, Ui.TINT);
        Draw.roundRect(g, lock ? 24 : w / 2f, WALL_Y + 10, w / 2f - 24, 16, 6, Ui.CELL);
        float half = w / 2f - 30;
        String onLock = tr("uphone.settings.wallpaper_lock"), onHome = tr("uphone.settings.wallpaper_home");
        Draw.centered(g, onLock, 24 + (w / 2f - 24) / 2, WALL_Y + 14, Draw.shrink(onLock, 1, half), Ui.LABEL);
        Draw.centered(g, onHome, w / 2f + (w / 2f - 24) / 2, WALL_Y + 14, Draw.shrink(onHome, 1, half), Ui.LABEL);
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
            else Draw.roundRect(g, x, y, THUMB_W, THUMB_H, 6, Ui.TINT);
            // The mark that removes the picture; red after the first tap.
            boolean armed = armed(name);
            Draw.circle(g, x + THUMB_W - 2, y + 2, 7, armed ? 0xFFFF3B30 : 0xCC3A3A3C);
            Draw.centered(g, "×", x + THUMB_W - 1.5f, y - 2, 0xFFFFFFFF);
        }
        float ax = thumbX(files.size()), ay = OWN_Y + 14;
        Draw.roundRect(g, ax, ay, THUMB_W, THUMB_H, 6, Ui.GROUP_BG);
        Draw.centered(g, "+", ax + THUMB_W / 2 + 0.5f, ay + THUMB_H / 2 - 8, 2, Ui.BLUE);
        boolean sure = armed(removing);
        Draw.centered(g, Draw.fit(tr(sure ? "uphone.settings.remove_again" : "uphone.settings.drop_hint"), w - 32), w / 2f, OWN_Y + 96,
                sure ? 0xFFFF3B30 : Ui.SECONDARY);

    }

    /** The repair row is there only while the screen is cracked. */
    private static int menuRows() {
        return Cracks.level() > 0 ? MENU.length : MENU.length - 1;
    }

    private static float rowY(int row) {
        int gaps = row < SCREEN ? 0 : row < ABOUT ? 1 : 2;
        return MENU_Y + row * ROW + gaps * BLOCK_GAP;
    }

    private static float listEnd() {
        return rowY(menuRows() - 1) + ROW + 16;
    }

    private void drawMenu(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Ui.group(g, rowY(PHONE), SCREEN, ROW);
        Ui.group(g, rowY(SCREEN), ABOUT - SCREEN, ROW);
        Ui.group(g, rowY(ABOUT), menuRows() - ABOUT, ROW);
        for (int i = 0; i < menuRows(); i++) {
            float y = rowY(i);
            if (Ui.broad() && i == shown()) Draw.roundRect(g, 12, y, w - 24, ROW, 11, 0xFFD7E9FF);
            if (pressedRow == i) Draw.roundRect(g, 12, y, w - 24, ROW, 11, Ui.TINT);
            Draw.roundRect(g, 20, y + 7, 16, 16, 4.5f, COLORS[i]);
            Draw.circle(g, 28, y + 15, 3.5f, 0xFFFFFFFF);
            label(g, tr(MENU[i]), 42, y + 11, w - 76, i == REPAIR ? 0xFFFF3B30 : Ui.LABEL);
            Ui.chevron(g, w - 28, y + 11);
        }
    }

    /** A row's name: on two lines when one is too short for it, never cut off. */
    private static void label(GuiGraphicsExtractor g, String text, float x, float y, float room, int color) {
        if (Draw.font().width(text) <= room) Draw.text(g, text, x, y, color);
        else Pocket.wrap(g, text, x, y - 5, room, color, false);
    }

    /** A row of a group: a switch, a value that changes on a tap, a number with - and +, or a way further. */
    private record Item(String key, Boolean on, String value, Runnable tap, IntConsumer step) {
        static Item flag(String key, boolean on, Runnable tap) {
            return new Item(key, on, null, tap, null);
        }

        static Item link(String key, Runnable tap) {
            return new Item(key, null, null, tap, null);
        }
    }

    private List<Item> items(int at) {
        PhoneConfig c = PhoneConfig.get();
        return switch (at) {
            case SCREEN -> List.of(
                    Item.flag("uphone.view.effects", c.screenEffects, () -> c.screenEffects = !c.screenEffects),
                    Item.flag("uphone.view.hazards", c.hazards, () -> c.hazards = !c.hazards),
                    Cracks.level() > 0 ? Item.link("uphone.settings.repair", () -> repairing = true)
                            : Item.flag("uphone.settings.cracks", c.cracks, () -> c.cracks = !c.cracks),
                    new Item("uphone.view.theme", null, tr(c.darkTheme ? "uphone.view.dark" : "uphone.view.light"),
                            () -> c.darkTheme = !c.darkTheme, null),
                    new Item("uphone.view.size", null, c.uiScale + "%", null,
                            step -> c.uiScale = Math.max(80, Math.min(150, c.uiScale + step * 10))),
                    new Item("uphone.view.text", null, c.textScale + "%", () -> c.textScale = nextText(c.textScale), null),
                    new Item("uphone.settings.autolock", null, autoLockName(c.autoLock),
                            () -> c.autoLock = nextAutoLock(c.autoLock), null),
                    Item.flag("uphone.settings.clock24", c.clock24h, () -> c.clock24h = !c.clock24h));
            case SOUND -> List.of(
                    Item.flag("uphone.settings.silent", c.silent, () -> c.silent = !c.silent),
                    Item.flag("uphone.settings.sounds", c.sounds, () -> c.sounds = !c.sounds),
                    Item.flag("uphone.settings.key_sounds", c.keySounds, () -> c.keySounds = !c.keySounds),
                    Item.flag("uphone.view.vibration", c.vibration, () -> c.vibration = !c.vibration),
                    Item.link("uphone.settings.tones", this::openTones),
                    Item.link("uphone.settings.sound", () -> sounding = true));
            case NOTIFY -> List.of(
                    Item.flag("uphone.settings.notifications", c.notifications, () -> c.notifications = !c.notifications),
                    Item.flag("uphone.settings.combat_quiet", c.combatQuiet, () -> c.combatQuiet = !c.combatQuiet),
                    Item.flag("uphone.settings.break_warning", c.breakWarning, () -> c.breakWarning = !c.breakWarning),
                    Item.flag("uphone.view.reply", c.autoReply, () -> c.autoReply = !c.autoReply),
                    Item.flag("uphone.settings.hide_online", c.hideOnline, () -> {
                        c.hideOnline = !c.hideOnline;
                        dev.vlads.uphone.net.Messenger.sendPresence();
                    }),
                    Item.flag("uphone.settings.ptt", c.pushToTalk, () -> c.pushToTalk = !c.pushToTalk));
            case POWER -> List.of(
                    Item.flag("uphone.settings.battery", c.battery, () -> c.battery = !c.battery),
                    Item.link("uphone.settings.power", () -> powering = true),
                    Item.flag("uphone.view.slow", c.lowFpsSaver, () -> c.lowFpsSaver = !c.lowFpsSaver),
                    Item.link("app.uphone.update", () -> phone.openApp(Apps.UPDATE, null)));
            case HAND -> List.of(
                    Item.flag("uphone.settings.watch", c.watch, () -> c.watch = !c.watch),
                    Item.flag("uphone.settings.share_screen", c.shareScreen, () -> c.shareScreen = !c.shareScreen),
                    Item.flag("uphone.view.shaders", c.shaderPhone, () -> c.shaderPhone = !c.shaderPhone),
                    new Item("uphone.view.torch", null, String.valueOf(c.torchLevel), null,
                            step -> c.torchLevel = Math.max(1, Math.min(15, c.torchLevel + step))));
            case STREAM -> List.of(
                    Item.flag("uphone.censor.on", c.streamer, () -> {
                        c.streamer = !c.streamer;
                        Censor.changed();
                    }),
                    Item.flag("uphone.censor.builtin", c.censorBuiltin, () -> {
                        c.censorBuiltin = !c.censorBuiltin;
                        Censor.changed();
                    }),
                    Item.link("uphone.censor.list", () -> {
                        wording = true;
                        CensorPage.open(true);
                    }),
                    Item.link("uphone.censor.words", () -> {
                        wording = true;
                        CensorPage.open(false);
                    }));
            default -> List.of();
        };
    }

    private void drawGroup(GuiGraphicsExtractor g, int at) {
        int w = Phone.W;
        List<Item> items = items(at);
        Ui.group(g, GROUP_Y, items.size(), ROW);
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            float y = GROUP_Y + i * ROW + 11;
            int right = item.step() != null ? 108 : item.value() != null ? Draw.font().width(item.value()) + 34
                    : item.on() != null ? 62 : 30;
            label(g, tr(item.key()), 22, y, w - 22 - right,
                    item.key().equals("uphone.settings.repair") ? 0xFFFF3B30 : Ui.LABEL);
            if (item.step() != null) stepper(g, item.value(), y);
            else if (item.value() != null) Draw.right(g, item.value(), w - 22, y, Ui.BLUE);
            else if (item.on() != null) Ui.toggle(g, w - 58, y - 6, item.on());
            else Ui.chevron(g, w - 28, y);
        }
        if (at != POWER && at != STREAM) return;
        float y = GROUP_Y + items.size() * ROW + 10;
        for (String key : at == POWER ? new String[]{"uphone.view.hint1", "uphone.view.hint2"}
                : new String[]{"uphone.censor.hint1", "uphone.censor.hint2", "uphone.censor.hint3"}) {
            // All in one size: a long line goes on to the next one and is not made smaller.
            for (var line : Draw.font().split(net.minecraft.network.chat.FormattedText.of(tr(key)), w - 24)) {
                g.text(Draw.font(), line, (w - Draw.font().width(line)) / 2, (int) y, Draw.ink(Ui.SECONDARY), false);
                y += 11;
            }
            y += 3;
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

    private static int nextText(int size) {
        for (int s : TEXT_SIZES) if (s > size) return s;
        return TEXT_SIZES[0];
    }

    private void drawAbout(GuiGraphicsExtractor g, float top) {
        int w = Phone.W;
        Ui.group(g, top, ABOUT_ROWS, ABOUT_ROW);
        String version = FabricLoader.getInstance().getModContainer(UPhone.MOD_ID)
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
        Draw.text(g, tr("uphone.settings.version"), 24, top + 9, Ui.LABEL);
        Draw.right(g, "UPhone " + version, w - 24, top + 9, Ui.SECONDARY);
        drawKey(g, "uphone.settings.key", UPhone.openKey, top, 1);
        drawKey(g, "uphone.settings.touch_key", UPhone.touchKey, top, 2);
        drawKey(g, "uphone.settings.buds_key", UPhone.budsKey, top, 3);
        drawKey(g, "uphone.settings.watch_key", UPhone.watchKey, top, 4);
        float room = w - 54 - Draw.font().width(tr("uphone.settings.report_copy"));
        Draw.text(g, Draw.fit(tr("uphone.settings.report"), room), 24, top + 5 * ABOUT_ROW + 9, Ui.LABEL);
        Draw.right(g, tr("uphone.settings.report_copy"), w - 24, top + 5 * ABOUT_ROW + 9, Ui.BLUE);
        for (int i = 0; i < LINKS.length; i++) drawLink(g, i, top);
    }

    /** A button as under a channel's post: the icon and the word in the middle, an arrow out in the corner. */
    private void drawLink(GuiGraphicsExtractor g, int i, float top) {
        float x = linkX(i), y = linkY(top), bw = linkWidth();
        Draw.roundRect(g, x, y, bw, LINK_H, 7, Ui.CELL);
        String label = Draw.fit(tr(LINKS[i][0]), bw - 28);
        float start = Math.round(x + (bw - 16 - Draw.font().width(label)) / 2f);
        Draw.image(g, Identifier.fromNamespaceAndPath(UPhone.MOD_ID, "textures/gui/" + LINKS[i][2] + ".png"),
                start, y + 8, 12, 12, 64, 64);
        Draw.text(g, label, start + 16, y + 10, Ui.LABEL);
        float right = x + bw - 4;
        Draw.rect(g, right - 5, y + 4, 5, 1, Ui.SECONDARY);
        Draw.rect(g, right - 1, y + 4, 1, 5, Ui.SECONDARY);
        for (int step = 1; step <= 4; step++) Draw.rect(g, right - 1 - step, y + 4 + step, 1, 1, Ui.SECONDARY);
    }

    private static float linkWidth() {
        return (Phone.W - 24 - LINK_GAP * (LINKS.length - 1)) / Math.max(1, LINKS.length);
    }

    private static float linkX(int i) {
        return 12 + i * (linkWidth() + LINK_GAP);
    }

    private static float linkY(float top) {
        return top + ABOUT_ROWS * ABOUT_ROW + LINK_GAP;
    }

    private void drawKey(GuiGraphicsExtractor g, String label, KeyMapping key, float top, int row) {
        float y = top + row * ABOUT_ROW + 9;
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
        if (item.startsWith("p")) {
            int p = Integer.parseInt(item.substring(1));
            return p < PhoneModel.values().length ? PhoneModel.values()[p].title : item;
        }
        if (item.startsWith("e")) return tr("uphone.settings.buds") + ": " + tr("uphone.buds." + Buds.of(Integer.parseInt(item.substring(1))).file());
        if (item.startsWith("s")) return tr("uphone.sticker") + ": " + tr("uphone.sticker." + item.substring(1));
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
        Personal mine = request();
        if (ownPicture() || mine != null) { // the picture is the player's to choose, before or after paying
            Draw.roundRect(g, 24, 61, w - 48, 17, 8, Ui.BLUE);
            String label = ownPicture() ? "uphone.settings.case_pick" : words() + (mine.waiting() ? "waiting"
                    : mine.declined() ? "declined" : "offer");
            Draw.centered(g, Draw.fit(tr(label), w - 52), w / 2f, 66, 0xFFFFFFFF);
        } else {
            Draw.centered(g, Draw.fit(itemName(viewing), w - 16), w / 2f, 66, Ui.LABEL);
        }

        // The own phone with the item on.
        char kind = viewing.charAt(0);
        boolean cover = kind == 'c', charm = kind == 'h', handset = kind == 'p';
        int i = Integer.parseInt(viewing.substring(1));
        PhoneStyle now = PhoneStyle.own();
        PhoneStyle with = cover ? new PhoneStyle(PhoneStyle.Case.values()[i], now.charm()).with(now.stickers()).at(now.spot())
                : charm ? new PhoneStyle(now.cover(), PhoneStyle.Charm.values()[i]).with(now.stickers()).at(now.spot())
                : kind == 's' ? now.with(List.of(Stickers.of(i, 50, 62))) : now;
        PhoneConfig cfg = PhoneConfig.get();
        Draw.roundRect(g, 4, 80, w - 8, 218, 14, 0xFFD8D9E0);
        if (kind == 'e') { // headphones are looked at on their own
            if (i == 0) Draw.centered(g, "×", w / 2f + 0.5f, 180, 3, Ui.SECONDARY);
            else budsPicture(g, Buds.of(i), w / 2f - 80, 108, 160);
            Draw.centered(g, Draw.fit(tr("uphone.buds.hint"), w - 24), w / 2f, 282, Ui.SECONDARY);
        } else {
            drawTryOn(g, with, handset ? i : cfg.model, handset, cover);
        }
        String note = charm && i >= 15 && i <= 17 ? "uphone.shop.new_year" : charm && PhoneStyle.partner(PhoneStyle.Charm.values()[i]) != null ? "uphone.shop.pair" : "";
        if (!note.isEmpty()) Draw.centered(g, Draw.fit(tr(note), w - 82), w / 2f + 34, 86, 0xFF6D28D9);

        priced = !viewing.equals("e0") && Shop.locked(viewing);
        if (mine != null && !mine.approved()) {
            Draw.centered(g, Draw.fit(tr(words() + "how"), w - 12), w / 2f, 316, Ui.LABEL);
            Draw.centered(g, Draw.fit(tr(words() + "how2"), w - 12), w / 2f, 332, Ui.SECONDARY);
            Draw.centered(g, Draw.fit(tr(words() + "how3"), w - 12), w / 2f, 348, Ui.SECONDARY);
            return;
        }
        if (!priced) {
            if (request() == Personal.STICKER) {
                Draw.centered(g, Draw.fit(tr("uphone.sticker.change"), w - 12), w / 2f, 312, Ui.SECONDARY);
            }
            if (Shop.price(viewing) > 0) Draw.centered(g, tr("uphone.shop.yours"), w / 2f, 330, 0xFF34C759);
            boolean buds = kind == 'e';
            // Headphones that are on can be taken off right here.
            boolean off = buds && i > 0 && cfg.headphones && i == Buds.own().ordinal();
            boolean worn = !off && kind != 's' && (buds ? i == 0 && !cfg.headphones
                    : i == (handset ? cfg.model : cover ? now.cover().ordinal() : now.charm().ordinal()));
            Draw.roundRect(g, 20, PAY_Y, w - 40, 30, 12, worn ? 0xFFC7C7CC : Ui.BLUE);
            Draw.centered(g, Draw.fit(tr(off || buds && i == 0 && !worn ? "uphone.buds.off" : buds && i == 0 ? "uphone.buds.none_on"
                    : worn ? "uphone.settings.worn"
                    : handset ? "uphone.settings.choose_phone" : kind == 's' ? "uphone.sticker.put" : "uphone.settings.wear"),
                    w - 44), w / 2f, PAY_Y + 11, 0xFFFFFFFF);
            return;
        }
        boolean online = dev.vlads.uphone.net.Relay.status() == dev.vlads.uphone.net.Relay.Status.ONLINE;
        if (online && Cashier.byOre() && Shop.sold(viewing)) { // no /pay here: ore goes into the cashier's hands
            boolean asked = Shop.ordered(viewing);
            Draw.centered(g, tr("uphone.shop.ores", Cashier.oresOf(viewing)), w / 2f, 301, 2, Ui.LABEL);
            Draw.centered(g, Draw.fit(tr("uphone.shop.ore_how"), w - 12), w / 2f, 322, Ui.SECONDARY);
            Draw.centered(g, Draw.fit(tr("uphone.shop.ore_to", Cashier.to()), w - 12), w / 2f, 334, Ui.LABEL);
            Draw.roundRect(g, 20, PAY_Y, w - 40, 30, 12, asked ? 0xFF8E8E93 : Ui.BLUE);
            Draw.centered(g, Draw.fit(tr(asked ? "uphone.shop.ordered" : "uphone.shop.order"), w - 44), w / 2f,
                    PAY_Y + 11, 0xFFFFFFFF);
            if (asked) {
                Draw.centered(g, Draw.fit(tr("uphone.shop.ore_wait"), w - 12), w / 2f, PAY_Y + 40, Ui.SECONDARY);
                Draw.centered(g, Draw.fit(tr("uphone.shop.ore_wait2"), w - 12), w / 2f, PAY_Y + 52, Ui.SECONDARY);
            }
            return;
        }
        if (online && Shop.requests() && Shop.sold(viewing)) { // another server: no price, the seller decides
            boolean asked = Shop.ordered(viewing);
            Draw.centered(g, Draw.fit(tr("uphone.shop.request"), w - 12), w / 2f, 308, Ui.LABEL);
            Draw.centered(g, Draw.fit(tr("uphone.shop.request2"), w - 12), w / 2f, 326, Ui.SECONDARY);
            Draw.roundRect(g, 20, PAY_Y, w - 40, 30, 12, asked ? 0xFF8E8E93 : Ui.BLUE);
            Draw.centered(g, Draw.fit(tr(asked ? "uphone.shop.ordered" : "uphone.shop.order"), w - 44), w / 2f,
                    PAY_Y + 11, 0xFFFFFFFF);
            if (asked) Draw.centered(g, Draw.fit(tr("uphone.shop.request_wait"), w - 12), w / 2f, PAY_Y + 40, Ui.SECONDARY);
            return;
        }
        Draw.centered(g, tr("uphone.shop.price", Shop.price(viewing)), w / 2f, 302, 2, Ui.LABEL);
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

    /** The phone of that make with the case, charm and stickers: large from behind, small from the front. */
    private void drawTryOn(GuiGraphicsExtractor g, PhoneStyle with, int makeNumber, boolean handset, boolean cover) {
        int w = Phone.W;
        PhoneConfig cfg = PhoneConfig.get();
        PhoneModel make = PhoneModel.values()[Math.floorMod(makeNumber, PhoneModel.values().length)];
        int color = PhoneModel.COLORS[Math.floorMod(cfg.color, PhoneModel.COLORS.length)];

        g.pose().pushMatrix();
        g.pose().translate((w - Phone.COL) / 2f, 0); // laid out for one column, in the middle of a wider screen
        // The back, where a case is seen, large on the right with the charm; the front small on the left.
        float wide = make.bodyW() + 2 * PhoneModel.RIM;
        float back = Math.min(194f / make.bodyH(), 88 / wide); // room for the charm inside the plate
        inUnits(g, 72 + PhoneModel.RIM * back, 84 + (196 - make.bodyH() * back) / 2, back, () -> {
            make.drawBack(g, color, with);
            make.drawCharm(g, with, true, 0, false);
        });
        Draw.centered(g, tr("uphone.settings.view_back"), 72 + wide * back / 2, 285, Ui.SECONDARY);
        float front = Math.min(122f / make.bodyH(), 60 / wide);
        float left = 38 - make.bodyW() * front / 2;
        inUnits(g, left, 280 - make.bodyH() * front, front, () -> {
            make.drawBody(g, color, with);
            g.pose().translate(make.side, make.top);
            Draw.image(g, Wallpapers.current(false), 0, 0, make.screenW(), Phone.H, 300, 650);
            make.drawCutout(g);
        });
        Draw.centered(g, tr("uphone.settings.view_front"), 38, 285, Ui.SECONDARY);

        // A close look: the material of the case, the charm itself or the sticker.
        if (!handset) Draw.roundRect(g, 8, 87, 60, 60, Ui.RADIUS, Ui.CELL);
        if (handset) {
            // The phone itself is what is looked at: no close-up.
        } else if (cover && with.cover() != PhoneStyle.Case.NONE) {
            Draw.roundRect(g, 11, 90, 54, 54, 10, 0xFFA9AAB4); // shows through a see-through case
            PhoneModel.picture(g, with.texture(), 11, 90, 54, 54, 10, 0.15f, 0.40f, 0.85f, 0.74f);
        } else if (viewing.startsWith("s")) {
            var picture = Stickers.texture(Integer.parseInt(viewing.substring(1)), "");
            if (picture == null) Draw.centered(g, "+", 38.5f, 113, Ui.BLUE);
            else Draw.image(g, PhoneModel.smooth(picture), 11, 90, 54, 54, Stickers.PIXELS, Stickers.PIXELS);
        } else if (!cover && with.charm() != PhoneStyle.Charm.NONE) {
            charmPicture(g, with.charm(), 38, 117, 64);
        } else {
            Draw.centered(g, "×", 38.5f, 113, Ui.SECONDARY);
        }
        g.pose().popMatrix();
    }

    // ---- where the charm's ring is ----

    private static final float PLACE_H = 292;

    /** Where the back is drawn on the page of the ring: its left, top and scale; room is left for the charm beside and under it. */
    private float[] ringBack(PhoneModel make) {
        float s = Math.min((Phone.W - 24f) / (make.bodyW() + 80), (PLACE_H - 16f) / (make.bodyH() + 135));
        return new float[]{(Phone.W - s * (make.bodyW() + 80)) / 2, BACK_Y + 8, s};
    }

    private float[] ringScreen(PhoneModel make, float[] at, float inset, float y) {
        return new float[]{at[0] + at[2] * (make.bodyW() - inset), at[1] + at[2] * y};
    }

    private void renderPlacing(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.settings.spot"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        PhoneModel make = ownMake();
        float[] at = ringBack(make);
        PhoneStyle own = PhoneStyle.own();
        Draw.roundRect(g, 4, BACK_Y, w - 8, PLACE_H, 14, 0xFFD8D9E0);
        inUnits(g, at[0], at[1], at[2], () -> {
            make.drawBack(g, PhoneModel.COLORS[Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length)], own);
            make.drawCharm(g, own, true, 0, false);
        });
        for (int i = 0; i <= 70; i++) { // the way the ring may go: down the side and along the bottom, never the top
            float[] p = Dangle.ringAt(make, i / 70f), dot = ringScreen(make, at, p[0], p[1]);
            Draw.circle(g, dot[0], dot[1], 1.4f, 0x99FFFFFF);
        }
        float[] ring = Dangle.ringOf(make, own), h = ringScreen(make, at, ring[0], ring[1]);
        Draw.circle(g, h[0], h[1], ringHeld ? 9.5f : 8, 0xFFFFFFFF);
        Draw.circle(g, h[0], h[1], ringHeld ? 8.5f : 7, Ui.BLUE);
        Draw.circle(g, h[0], h[1], 2.2f, 0xFFFFFFFF);
        Draw.centered(g, Draw.fit(tr("uphone.spot.hint"), w - 8), w / 2f, BACK_Y + PLACE_H + 10, Ui.SECONDARY);
        float by = BACK_Y + PLACE_H + 24;
        Draw.roundRect(g, w / 2f - 50, by, 100, 24, 12, Ui.CELL);
        Draw.centered(g, Draw.fit(tr("uphone.spot.reset"), 92), w / 2f, by + 8, Ui.BLUE);
    }

    private boolean clickPlacing(double mx, double my) {
        if (my < BACK_Y) {
            if (mx >= 70) return false;
            placing = false;
            phone.click();
            return true;
        }
        float by = BACK_Y + PLACE_H + 24;
        if (Draw.inside(mx, my, Phone.W / 2f - 50, by, 100, 24)) { // the first place again
            PhoneConfig cfg = PhoneConfig.get();
            cfg.charmSpot = 0;
            cfg.save();
            phone.click();
            return true;
        }
        if (my >= BACK_Y + PLACE_H) return false;
        ringHeld = true;
        moveRing(mx, my);
        return true;
    }

    /** The ring goes to the point of the way nearest to the hand. */
    private void moveRing(double mx, double my) {
        PhoneModel make = ownMake();
        float[] at = ringBack(make);
        float t = Dangle.nearest(make, (float) (mx - at[0]) / at[2], (float) (my - at[1]) / at[2]);
        PhoneConfig.get().charmSpot = Dangle.Spot.at(t).code();
    }

    // ---- stickers ----

    /** Where the back is drawn on the sticker page: its left, top and scale; room is left under it for the cross. */
    private float[] back(PhoneModel make) {
        float room = BACK_H - 36;
        float s = Math.min((room - 2 * PhoneModel.RIM - 6) / make.bodyH(), (Phone.W - 32f) / make.bodyW());
        return new float[]{(Phone.W - make.bodyW() * s) / 2, BACK_Y + 2 + (room - make.bodyH() * s) / 2, s};
    }

    private static PhoneModel ownMake() {
        return PhoneModel.values()[Math.floorMod(PhoneConfig.get().model, PhoneModel.values().length)];
    }

    /** The stickers offered, by picture: the drawn ones, then the player's own where the relay takes such requests. */
    private static List<Integer> sheet() {
        List<Integer> all = new java.util.ArrayList<>();
        for (int n = 1; n <= Stickers.COUNT; n++) all.add(n);
        if (Personal.STICKER.kept()) all.add(Stickers.CUSTOM);
        return all;
    }

    private static float[] sheetCell(int i) {
        float left = Phone.W / 2f - SHEET_COLUMNS / 2f * SHEET_CELL;
        return new float[]{left + i % SHEET_COLUMNS * SHEET_CELL, SHEET_Y + i / SHEET_COLUMNS * SHEET_CELL, SHEET_CELL, SHEET_CELL};
    }

    /** The sticker where the hand has it now. */
    private int held() {
        return Stickers.moved(moving, Math.round(movingX * 100), Math.round(movingY * 100), Stickers.turn(moving));
    }

    /**
     * Where a round handle of a sticker is on the screen, turning with it: the one that turns at its top right corner,
     * the one that sizes at its bottom right.
     */
    private float[] handle(int sticker, boolean size) {
        PhoneModel make = ownMake();
        float[] at = back(make);
        float half = Stickers.width(sticker) / 2 * make.bodyW(), angle = Stickers.angle(sticker), down = size ? 1 : -1;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float x = Stickers.x(sticker) * make.bodyW() + (cos - down * sin) * half;
        float y = Stickers.y(sticker) * make.bodyH() + (sin + down * cos) * half;
        return new float[]{at[0] + x * at[2], at[1] + y * at[2]};
    }

    /** Two arrow heads apart along the diagonal. */
    private static void sizeMark(GuiGraphicsExtractor g, float x, float y) {
        for (int i = -3; i <= 3; i++) Draw.rect(g, x + i - 0.6f, y + i - 0.6f, 1.2f, 1.2f, 0xFFFFFFFF);
        for (int s : new int[]{-1, 1}) {
            Draw.rect(g, x + s * 3.6f - (s > 0 ? 3.2f : 0), y + s * 3.6f - 0.6f, 3.2f, 1.2f, 0xFFFFFFFF);
            Draw.rect(g, x + s * 3.6f - 0.6f, y + s * 3.6f - (s > 0 ? 3.2f : 0), 1.2f, 3.2f, 0xFFFFFFFF);
        }
    }

    /** Three quarters of a ring with an arrow head: the game's font has no such sign at this size. */
    private static void turnMark(GuiGraphicsExtractor g, float x, float y) {
        for (int a = 0; a <= 270; a += 15) {
            double r = Math.toRadians(a);
            Draw.circle(g, x + (float) Math.cos(r) * 3.4f, y + (float) Math.sin(r) * 3.4f, 0.7f, 0xFFFFFFFF);
        }
        // at the top, where the ring ends, pointing on round
        for (int i = 0; i < 3; i++) Draw.rect(g, x + i * 0.9f, y - 3.4f - 1.8f + i * 0.6f, 0.9f, 3.6f - i * 1.2f, 0xFFFFFFFF);
    }

    private boolean overCross(float x, float y) {
        return Math.hypot(x - Phone.W / 2f, y - TRASH_Y) < 20;
    }

    private void renderStickers(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.settings.stickers"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        if (!Shop.locked(Shop.CUSTOM_STICKER)) {
            String mine = Draw.fit(tr("uphone.sticker.mine"), w / 2f - 12);
            Draw.text(g, mine, w - 12 - Draw.font().width(mine), Phone.STATUS + 8, Ui.BLUE);
        }
        PhoneModel make = ownMake();
        float[] at = back(make);
        PhoneStyle own = PhoneStyle.own();
        List<Integer> on = own.stickers();
        Draw.roundRect(g, 4, BACK_Y, w - 8, BACK_H, 14, 0xFFD8D9E0);
        inUnits(g, at[0], at[1], at[2], () -> {
            make.drawBack(g, PhoneModel.COLORS[Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length)],
                    own.with(on.stream().filter(sticker -> sticker != moving).toList()));
            if (moving != 0) make.sticker(g, held(), "", own.cover() != PhoneStyle.Case.NONE);
        });
        int shown = moving != 0 ? held() : on.contains(picked) ? picked : 0;
        if (shown != 0) {
            for (boolean size : new boolean[]{false, true}) {
                float[] h = handle(shown, size);
                Draw.circle(g, h[0], h[1], 7.5f, 0xFFFFFFFF);
                Draw.circle(g, h[0], h[1], 6.5f, Ui.BLUE);
                if (size) sizeMark(g, h[0], h[1]);
                else turnMark(g, h[0], h[1]);
            }
        }
        if (moving != 0 && !turning && !sizing && carried) { // the cross to drag it onto, to take it off
            boolean over = overCross(atX, atY);
            Draw.circle(g, w / 2f, TRASH_Y, over ? 16 : 13, over ? 0xFFFF3B30 : 0xFF8E8E93);
            Draw.centered(g, "×", w / 2f + 0.5f, TRASH_Y - 8, 2, 0xFFFFFFFF);
        }
        List<Integer> sheet = sheet();
        for (int i = 0; i < sheet.size(); i++) {
            int n = sheet.get(i);
            float[] cell = sheetCell(i);
            Draw.roundRect(g, cell[0] + 1.5f, cell[1] + 1.5f, cell[2] - 3, cell[3] - 3, 7, Ui.CELL);
            var picture = Stickers.texture(n, "");
            if (picture == null) Draw.centered(g, "+", cell[0] + cell[2] / 2 + 0.5f, cell[1] + cell[3] / 2 - 4, Ui.BLUE);
            else Draw.image(g, PhoneModel.smooth(picture), cell[0] + 4, cell[1] + 4, cell[2] - 8, cell[3] - 8, Stickers.PIXELS, Stickers.PIXELS);
            if (picture != null && Shop.locked(Stickers.item(n))) padlock(g, cell[0] + cell[2] - 7, cell[1] + cell[3] - 7);
        }
        float under = SHEET_Y + (sheet.size() + SHEET_COLUMNS - 1) / SHEET_COLUMNS * SHEET_CELL + 6;
        Draw.centered(g, Draw.fit(tr(on.size() >= Stickers.MAX ? "uphone.sticker.full" : "uphone.sticker.hint"), w - 8),
                w / 2f, under, Ui.SECONDARY);
        Draw.centered(g, Draw.fit(tr("uphone.sticker.hint2"), w - 8), w / 2f, under + 13, Ui.SECONDARY);
    }

    /** Puts one more on, a little away from the ones there; false when there is no room. */
    private boolean stick(int picture) {
        List<Integer> on = new java.util.ArrayList<>(Stickers.own());
        if (on.size() >= Stickers.MAX) return false;
        int[][] places = {{50, 62}, {32, 80}, {68, 46}, {50, 30}};
        for (int[] p : places) {
            int sticker = Stickers.of(picture, p[0], p[1]);
            if (on.stream().anyMatch(o -> o % 10000 == sticker % 10000)) continue;
            on.add(sticker);
            picked = sticker;
            break;
        }
        Stickers.save(on);
        return true;
    }

    /** The sticker under that point of the screen, the top one first, or 0. */
    private int stickerAt(double mx, double my) {
        PhoneModel make = ownMake();
        float[] at = back(make);
        float x = (float) (mx - at[0]) / at[2], y = (float) (my - at[1]) / at[2];
        List<Integer> on = Stickers.own();
        for (int i = on.size() - 1; i >= 0; i--) {
            int sticker = on.get(i);
            float half = Stickers.width(sticker) / 2 * make.bodyW();
            float dx = x - Stickers.x(sticker) * make.bodyW(), dy = y - Stickers.y(sticker) * make.bodyH();
            float cos = (float) Math.cos(Stickers.angle(sticker)), sin = (float) Math.sin(Stickers.angle(sticker));
            if (Math.abs(dx * cos + dy * sin) <= half && Math.abs(dy * cos - dx * sin) <= half) return sticker;
        }
        return 0;
    }

    private void hold(int sticker, double mx, double my) {
        moving = picked = sticker;
        turning = sizing = false;
        movingX = Stickers.x(sticker);
        movingY = Stickers.y(sticker);
        atX = grabbedX = (float) mx;
        atY = grabbedY = (float) my;
        carried = false;
    }

    private boolean clickStickers(double mx, double my) {
        if (my < BACK_Y) {
            if (mx >= 100 && !Shop.locked(Shop.CUSTOM_STICKER)) { // "my picture": another one can be sent
                open(Shop.CUSTOM_STICKER);
                phone.click();
                return true;
            }
            if (mx >= 70) return false;
            sticking = false;
            phone.click();
            return true;
        }
        List<Integer> sheet = sheet();
        for (int i = 0; i < sheet.size(); i++) {
            float[] cell = sheetCell(i);
            if (!Draw.inside(mx, my, cell[0], cell[1], cell[2], cell[3])) continue;
            int n = sheet.get(i);
            if (Shop.locked(Stickers.item(n))) open(Stickers.item(n));
            else if (!stick(n)) return false;
            phone.click();
            return true;
        }
        if (Stickers.own().contains(picked)) {
            for (boolean size : new boolean[]{false, true}) {
                float[] h = handle(picked, size);
                if (Math.hypot(mx - h[0], my - h[1]) >= 10) continue;
                hold(picked, mx, my);
                sizing = size;
                turning = !size;
                return true;
            }
        }
        int sticker = stickerAt(mx, my);
        if (sticker == 0) {
            picked = 0;
            return false;
        }
        hold(sticker, mx, my);
        return true;
    }

    private void moveSticker(double mx, double my) {
        PhoneModel make = ownMake();
        float[] at = back(make);
        atX = (float) mx;
        atY = (float) my;
        if (Math.hypot(atX - grabbedX, atY - grabbedY) > 4) carried = true;
        if (turning) { // the handle follows the hand round the middle; it starts an eighth of a turn before the top
            double angle = Math.atan2(my - (at[1] + Stickers.y(moving) * make.bodyH() * at[2]),
                    mx - (at[0] + Stickers.x(moving) * make.bodyW() * at[2])) + Math.PI / 4;
            setHeld(Stickers.moved(moving, Math.round(movingX * 100), Math.round(movingY * 100),
                    (int) Math.round(Math.toDegrees(angle) / Stickers.STEP)));
            return;
        }
        if (sizing) { // the corner follows the hand: its distance from the middle is half the diagonal
            double away = Math.hypot(mx - (at[0] + Stickers.x(moving) * make.bodyW() * at[2]),
                    my - (at[1] + Stickers.y(moving) * make.bodyH() * at[2]));
            double width = away / at[2] * Math.sqrt(2) / make.bodyW();
            setHeld(Stickers.sized(moving, (int) Math.round(width / Stickers.SIZE * 10) - 5));
            return;
        }
        movingX = (float) (mx - at[0]) / at[2] / make.bodyW();
        movingY = (float) (my - at[1]) / at[2] / make.bodyH();
    }

    /** The held sticker is a new number now: the saved one is changed with it, so that it can still be found. */
    private void setHeld(int sticker) {
        PhoneConfig cfg = PhoneConfig.get();
        List<Integer> on = new java.util.ArrayList<>(cfg.stickers);
        int i = on.indexOf(moving);
        if (i < 0 || sticker == moving) return;
        on.set(i, sticker);
        cfg.stickers = on;
        moving = picked = sticker;
    }

    /** Lets go of the sticker: where it is now, or off the phone if that is over the cross. */
    private void drop() {
        if (ringHeld) { // the ring stays where the hand let go
            ringHeld = false;
            PhoneConfig.get().save();
            phone.click();
            return;
        }
        if (moving == 0) return;
        List<Integer> on = new java.util.ArrayList<>(Stickers.own());
        int i = on.indexOf(moving);
        if (i >= 0) {
            on.remove(i);
            if (turning || sizing || !carried || !overCross(atX, atY)) {
                int placed = held(); // on the back, however far the hand went
                on.add(placed);
                picked = placed;
            } else {
                picked = 0;
            }
            Stickers.save(on);
        }
        moving = 0;
        turning = sizing = false;
        phone.click();
    }

    /** The wheel turns the picked sticker. */
    private void turnPicked(int steps) {
        List<Integer> on = new java.util.ArrayList<>(Stickers.own());
        int i = on.indexOf(picked);
        if (i < 0 || moving != 0) return;
        picked = Stickers.moved(picked, Math.round(Stickers.x(picked) * 100), Math.round(Stickers.y(picked) * 100),
                Stickers.turn(picked) + steps);
        on.set(i, picked);
        Stickers.save(on);
    }

    private void open(String item) {
        viewing = item;
        priced = !item.equals("e0") && Shop.locked(item);
        buyAt = System.currentTimeMillis();
        againAt = 0;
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
        } else if ((ownPicture() || request() != null) && my < 298) {
            proposing = request();
            picking = proposing != null ? null : Avatars.CASE;
            pickScroll = 0;
            Gallery.refresh();
        } else if (Draw.inside(mx, my, 20, PAY_Y, Phone.W - 40, 30)) {
            long now = System.currentTimeMillis();
            if (now - buyAt < 600) return false; // the second click of the one that opened this page
            if (request() != null && !request().approved()) return false;
            if (priced != (!viewing.equals("e0") && Shop.locked(viewing))) return false; // the button is not yet the one on screen
            if (!priced) return wear();
            if (Shop.requests()) {
                if (!Shop.request(viewing)) return false;
                phone.click();
                return true;
            }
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

    /** The one a picture of one's own is sent to from the page that is open, or null on other pages. */
    private Personal request() {
        return viewing.equals(Shop.PERSONAL) ? Personal.CASE : viewing.equals(Shop.CUSTOM_CHARM) ? Personal.CHARM
                : viewing.equals(Shop.CUSTOM_STICKER) ? Personal.STICKER : null;
    }

    /** How the texts of that request begin. */
    private String words() {
        Personal of = proposing != null ? proposing : request();
        return of != null ? of.words() : Personal.CASE.words();
    }

    /** The cases with a place in the picker: those taken out of the shop only for who bought them. */
    private static List<PhoneStyle.Case> cases() {
        return java.util.Arrays.stream(PhoneStyle.Case.values())
                .filter(c -> c == PhoneStyle.Case.NONE || !c.ownerOnly() && Shop.shown("c" + c.ordinal())).toList();
    }

    /** The charms with a place in the picker. */
    private static List<PhoneStyle.Charm> charms() {
        return java.util.Arrays.stream(PhoneStyle.Charm.values())
                .filter(c -> c == PhoneStyle.Charm.NONE || Shop.shown("h" + c.ordinal()))
                .filter(c -> c != PhoneStyle.Charm.CUSTOM || Personal.CHARM.kept()).toList();
    }

    /** Puts the viewed thing on and goes back to the list. */
    private boolean wear() {
        PhoneConfig cfg = PhoneConfig.get();
        int i = Integer.parseInt(viewing.substring(1));
        PhoneStyle now = PhoneStyle.own();
        if (viewing.startsWith("s")) {
            viewing = "";
            sticking = true;
            stick(i);
            phone.click();
            return true;
        }
        if (viewing.startsWith("e")) {
            boolean on = cfg.headphones && i == Buds.own().ordinal();
            if (i == 0 && !cfg.headphones) return false;
            if (i > 0) cfg.buds = i;
            Buds.wear(i > 0 && !on);
        } else if (viewing.startsWith("p")) {
            if (i == cfg.model) return false;
            cfg.model = i;
        } else if (viewing.startsWith("c")) {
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

    private static float[] budsCell(int i) {
        return cell(i, Buds.values().length, STYLE_Y + CASES_H + CHARMS_H + STYLE_TITLE, CHARM_CELL);
    }

    /** A charm's picture centred on (cx, cy). */
    private static void charmPicture(GuiGraphicsExtractor g, PhoneStyle.Charm charm, float cx, float cy, float width) {
        // Charms hang mostly between their hook and 90 units under it, in a frame of 112.
        PhoneModel.drawPendant(g, charm, cx, cy - width * 45 / 112, width);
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
        float x = makeX(i) - w / 2, y = makeY(i);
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
        Draw.image(g, Wallpapers.current(false), 0, 0, make.screenW(), Phone.H, 300, 650);
        make.drawCutout(g);
        Draw.k = k;
        pose.popMatrix();
        if (Shop.locked(make.item())) padlock(g, x + w - 5, y + MODEL_H - 9);
    }

    private void thumb(GuiGraphicsExtractor g, Identifier tex, float x, float y, boolean chosen) {
        if (chosen) Draw.roundRect(g, x - 3, y - 3, THUMB_W + 6, THUMB_H + 6, 9, Ui.BLUE);
        Draw.roundRect(g, x - 1, y - 1, THUMB_W + 2, THUMB_H + 2, 7, 0xFFFFFFFF);
        Draw.image(g, tex, x, y, THUMB_W, THUMB_H, Wallpapers.W, Wallpapers.H);
        Draw.cornerMask(g, x, y, THUMB_W, THUMB_H, 6, Draw.paper(0xFFFFFFFF));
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
        float cell = (Phone.W - 24) / (float) MODEL_COLUMNS;
        int inRow = Math.min(MODEL_COLUMNS, PhoneModel.values().length - i / MODEL_COLUMNS * MODEL_COLUMNS);
        // A row that is not full stands in the middle.
        return 12 + cell * (i % MODEL_COLUMNS) + cell / 2 + cell * (MODEL_COLUMNS - inRow) / 2;
    }

    private static float makeY(int i) {
        return PHONE_Y + 8 + i / MODEL_COLUMNS * MODEL_STEP;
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

    private List<java.nio.file.Path> folder = List.of();
    private long folderAt;

    private List<Gallery.Photo> pickable() {
        List<Gallery.Photo> photos = Gallery.photos().stream().filter(p -> !p.video && !p.gif).toList();
        if (proposing != Personal.STICKER) return photos;
        if (System.currentTimeMillis() - folderAt > 1000) { // a file added meanwhile still shows
            folder = dev.vlads.uphone.Library.stickerFiles();
            folderAt = System.currentTimeMillis();
        }
        List<Gallery.Photo> all = new java.util.ArrayList<>(Gallery.of(folder));
        all.addAll(photos);
        return all;
    }

    /** Under the pictures: a sticker's page has a second button there, for its folder. */
    private float pickEnd() {
        return proposing == Personal.STICKER ? REMOVE_Y - 30 : REMOVE_Y;
    }

    /** Three pictures across, whatever the width. */
    private static float pickW() {
        return (Phone.W - 16) / 3f;
    }

    private void renderPick(GuiGraphicsExtractor g) {
        if (crop != null) {
            crop.render(g);
            return;
        }
        int w = Phone.W;
        float pw = pickW();
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.msg.pick"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        List<Gallery.Photo> list = pickable();
        if (list.isEmpty()) Draw.centered(g, tr("uphone.msg.no_photos"), w / 2f, 180, Ui.SECONDARY);
        Draw.clip(g, 0, (int) PICK_Y, w, (int) pickEnd() - 6);
        for (int i = 0; i < list.size(); i++) {
            float x = 4 + i % 3 * (pw + 4), y = PICK_Y + i / 3 * (PICK_H + 4) - pickScroll;
            if (y < PICK_Y - PICK_H || y > Phone.H) continue;
            Gallery.Photo p = list.get(i);
            Gallery.want(p);
            Draw.rect(g, x, y, pw, PICK_H, Ui.TINT);
            if (p.tex == null) continue;
            float k = Math.max(pw / p.w, PICK_H / p.h);
            Draw.clip(g, Math.round(x), Math.round(y), Math.round(x + pw), Math.round(y + PICK_H));
            Draw.image(g, p.tex, x + (pw - p.w * k) / 2, y + (PICK_H - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
            g.disableScissor();
        }
        g.disableScissor();
        if (proposing == Personal.STICKER) {
            Draw.roundRect(g, 12, pickEnd(), w - 24, 26, Ui.RADIUS, Ui.CELL);
            Draw.centered(g, Draw.fit(tr("uphone.sticker_custom.folder"), w - 30), w / 2f, pickEnd() + 9, Ui.BLUE);
        }
        Draw.roundRect(g, 12, REMOVE_Y, w - 24, 26, Ui.RADIUS, Ui.CELL);
        String remove = proposing != null ? words() + "withdraw" : picking == Avatars.CASE ? "uphone.settings.case_remove"
                : "uphone.settings.avatar_remove";
        Draw.centered(g, tr(remove), w / 2f, REMOVE_Y + 9, 0xFFFF3B30);
    }

    private boolean clickPick(double mx, double my) {
        if (crop != null) {
            Crop.Tap tap = crop.press(mx, my);
            if (tap == Crop.Tap.NONE) return false;
            if (tap == Crop.Tap.USED) return true;
            if (tap == Crop.Tap.DONE) {
                picking.set(crop.photo.file, crop.zoom(), crop.cx(), crop.cy());
                picking = null;
            }
            crop = null;
            phone.click();
            return true;
        }
        if (my < PICK_Y) {
            if (mx < 70) {
                picking = null;
                proposing = null;
            }
        } else if (proposing == Personal.STICKER && my >= pickEnd() && my < pickEnd() + 26) {
            dev.vlads.uphone.Library.openFolder(dev.vlads.uphone.Library.stickers());
            phone.click();
            return true;
        } else if (my >= REMOVE_Y && my < REMOVE_Y + 26) {
            if (proposing != null) proposing.withdraw();
            else picking.remove();
            picking = null;
            proposing = null;
        } else {
            List<Gallery.Photo> list = pickable();
            int col = (int) ((mx - 4) / (pickW() + 4)), row = (int) ((my - PICK_Y + pickScroll) / (PICK_H + 4));
            int i = row * 3 + col;
            if (my >= pickEnd() - 6 || col < 0 || col > 2 || i < 0 || i >= list.size()) return false;
            if (proposing == null && picking == Avatars.CHAT) { // first the player chooses what the circle shows
                crop = new Crop(list.get(i));
                phone.click();
                return true;
            }
            if (proposing != null) proposing.offer(list.get(i).file);
            else picking.set(list.get(i).file);
            picking = null;
            proposing = null;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean back() {
        if (crop != null) { // back to the photos
            crop = null;
            return true;
        }
        if (picking != null || proposing != null) { // back to the page that asked for it
            picking = null;
            proposing = null;
            return true;
        }
        if (!onSubPage()) {
            if (section < 0 || Ui.broad()) return false;
            section = -1;
            return true;
        }
        if (!viewing.isEmpty() && sticking) { // back to the sticker page
            viewing = "";
            return true;
        }
        sticking = placing = powering = false;
        if (wording) CensorPage.close();
        wording = false;
        if (sounding) SoundPage.release();
        if (toning) Ringtones.stopPreview();
        sounding = toning = repairing = false;
        viewing = "";
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (crop != null) {
            if (Ui.broad()) crop.drag(mx - Phone.W / 2.0, my);
            else crop.drag(mx, my);
            return;
        }
        if (ringHeld) {
            if (Ui.broad()) {
                int half = Phone.W / 2;
                Ui.column(half, () -> moveRing(mx - half, my));
            } else {
                moveRing(mx, my);
            }
            return;
        }
        if (moving != 0) {
            if (Ui.broad()) {
                int half = Phone.W / 2;
                Ui.column(half, () -> moveSticker(mx - half, my));
            } else {
                moveSticker(mx, my);
            }
            return;
        }
        if (!sounding) return;
        if (Ui.broad()) {
            int half = Phone.W / 2;
            Ui.column(half, () -> SoundPage.drag(mx - half, my));
        } else {
            SoundPage.drag(mx, my);
        }
    }

    @Override
    public void release(double mx, double my) {
        if (crop != null) crop.release();
        if (pressedRow >= 0) {
            if (Math.hypot(mx - heldX, my - heldY) < 10) releasedAt = System.currentTimeMillis();
            else pressedRow = -1; // slid off: nothing opens
        }
        drop();
        if (sounding) SoundPage.release();
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        boolean broad = Ui.broad(), right = broad && mx >= Phone.W / 2f;
        if ((!broad || right) && scrollSubPage(amount)) return true;
        if (right || !broad && section >= 0) pageScroll = Math.max(0, Math.min(maxPageScroll(), pageScroll - (float) amount * 24));
        else scroll = Math.max(0, Math.min(listEnd() - Phone.H, scroll - (float) amount * 24));
        return true;
    }

    private boolean scrollSubPage(double amount) {
        if (sounding) {
            SoundPage.scroll(amount);
        } else if (toning) {
            TonePage.scroll(amount);
        } else if (repairing || powering) {
            return true;
        } else if (wording) {
            CensorPage.scroll(amount);
        } else if (crop != null) {
            crop.wheel(amount);
        } else if (picking != null || proposing != null) {
            float max = Math.max(0, (pickable().size() + 2) / 3 * (PICK_H + 4) - (pickEnd() - 6 - PICK_Y));
            pickScroll = Math.max(0, Math.min(max, pickScroll - (float) amount * 24));
        } else {
            if (sticking && viewing.isEmpty() && proposing == null && amount != 0) turnPicked(amount > 0 ? -3 : 3);
            return !viewing.isEmpty() || sticking || placing;
        }
        return true;
    }

    @Override
    public void hidden() {
        endPair();
        scroll = 0;
        binding = null;
        pressedRow = -1;
        releasedAt = 0;
        if (sounding) SoundPage.release();
        picking = null;
        crop = null;
        Ringtones.stopPreview();
        proposing = null;
        CensorPage.close();
        sounding = toning = repairing = powering = wording = sticking = placing = ringHeld = false;
        section = -1;
        moving = picked = 0;
        turning = sizing = false;
        viewing = removing = "";
        pageScroll = 0;
        PhoneConfig.editingLock = false;
    }

    @Override
    public void unfocus() {
        endPair();
        CensorPage.close();
        binding = null;
    }

    /** While waiting for a new key the movement keys must not move the player. */
    @Override
    public boolean typing() {
        return binding != null || pair.focused() || CensorPage.typing();
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return wording ? CensorPage.chr(event) : pair.chr(event);
    }

    @Override
    public boolean key(KeyEvent event) {
        if (CensorPage.typing()) return CensorPage.key(event);
        if (pair.focused()) {
            if (event.key() == InputConstants.KEY_RETURN) endPair();
            else pair.key(event);
            return event.key() != InputConstants.KEY_ESCAPE;
        }
        if (binding == null) return false;
        binding.setKey(InputConstants.getKey(event));
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
        binding = null;
        phone.click();
        return true;
    }

    @Override
    public boolean click(double mx, double my) {
        pressedRow = -1;
        releasedAt = 0;
        heldX = mx;
        heldY = my;
        if (Ui.broad()) {
            int half = Phone.W / 2;
            binding = null;
            boolean[] hit = new boolean[1];
            Ui.column(half, () -> hit[0] = mx < half ? clickList(mx, my)
                    : onSubPage() ? clickSubPage(mx - half, my) : clickSection(mx - half, my));
            return hit[0];
        }
        return onSubPage() ? clickSubPage(mx, my) : section >= 0 ? clickSection(mx, my) : clickList(mx, my);
    }

    private boolean clickSubPage(double mx, double my) {
        if (sounding) {
            if (!SoundPage.click(phone, mx, my)) sounding = false; // the page clicks by itself
            return true;
        }
        if (toning) {
            if (!TonePage.click(phone, mx, my)) toning = false;
            return true;
        }
        if (repairing) {
            if (!RepairPage.click(phone, mx, my)) repairing = false;
            return true;
        }
        if (powering) {
            if (!PowerPage.click(phone, mx, my)) powering = false;
            return true;
        }
        if (wording) {
            if (!CensorPage.click(phone, mx, my)) wording = false;
            return true;
        }
        if (picking != null || proposing != null) return clickPick(mx, my);
        if (!viewing.isEmpty()) return clickItem(mx, my);
        if (placing) return clickPlacing(mx, my);
        return clickStickers(mx, my);
    }

    private boolean clickList(double mx, double my0) {
        if (my0 < Phone.STATUS) return false;
        double my = my0 + scroll;
        if (Draw.inside(mx, my, 12, TOP, Phone.W - 24, PROFILE_H)) {
            closeSubPage();
            return pickProfile();
        }
        for (int i = 0; i < menuRows(); i++) {
            if (Draw.inside(mx, my, 12, rowY(i), Phone.W - 24, ROW)) return hold(i);
        }
        return false;
    }

    private boolean clickSection(double mx, double my) {
        if (!Ui.broad() && my < 48) {
            if (mx >= 100) return false;
            section = -1;
            phone.click();
            return true;
        }
        int at = shown();
        if (at == ABOUT) return clickKeys(mx, my, GROUP_Y);
        if (at < SCREEN) {
            double page = my - SECTION_Y + pageScroll + PAGE_Y[at];
            if (my < Phone.STATUS + 20 || page < PAGE_Y[at] - 18 || page >= PAGE_Y[at] + PAGE_H[at]) return false;
            return clickPage(mx, page);
        }
        List<Item> items = items(at);
        int i = (int) Math.floor((my - GROUP_Y) / ROW);
        if (i < 0 || i >= items.size() || mx < 12 || mx >= Phone.W - 12) return false;
        Item item = items.get(i);
        if (item.step() == null) {
            item.tap().run();
        } else {
            int step = mx >= Phone.W - 48 ? 1 : mx >= Phone.W - 102 && mx < Phone.W - 72 ? -1 : 0;
            if (step == 0) return true;
            item.step().accept(step);
        }
        return changed(PhoneConfig.get());
    }

    /** Takes the typed partner's nick and leaves the field. */
    private void endPair() {
        if (!pair.focused()) return;
        pair.focus(false);
        PhoneConfig cfg = PhoneConfig.get();
        cfg.pairNick = pair.value().trim();
        cfg.save();
    }

    private void closeSubPage() {
        endPair();
        if (sounding) SoundPage.release();
        Ringtones.stopPreview();
        CensorPage.close();
        sounding = toning = repairing = powering = wording = sticking = placing = ringHeld = false;
        section = -1;
        proposing = null;
        moving = 0;
        picking = null;
        crop = null;
        viewing = "";
    }

    private boolean pickProfile() {
        picking = Avatars.CHAT;
        crop = null;
        pickScroll = 0;
        Gallery.refresh();
        phone.click();
        return true;
    }

    /** A tap on a page of looks, {@code my} on the long layout they are stretches of. */
    private boolean clickPage(double mx, double my) {
        PhoneConfig cfg = PhoneConfig.get();
        binding = null;
        float pairRow = STYLE_Y + CASES_H + CHARMS_H - PAIR_ROW;
        boolean onPair = Draw.inside(mx, my, 12, pairRow, Phone.W - 24, PAIR_ROW);
        if (!onPair) endPair();
        if (onPair) {
            pair.set(cfg.pairNick);
            pair.focus(true);
            phone.click();
            return true;
        }
        if (Draw.inside(mx, my, 12, pairRow - SPOT_ROW, Phone.W - 24, SPOT_ROW)) {
            placing = true;
            phone.click();
            return true;
        }
        if (my >= WALL_Y + 8 && my < WALL_Y + 28) {
            PhoneConfig.editingLock = mx < Phone.W / 2f;
            phone.click();
            return true;
        }
        if ((Shop.seller() || Cashier.here()) && mx > Phone.W / 2f && my >= STYLE_Y - 18 && my < STYLE_Y - 2) {
            phone.openApp(Apps.SHOP, null);
            return true;
        }
        boolean lock = PhoneConfig.editingLock;
        for (int i = 0; i < PhoneModel.values().length; i++) {
            float half = (Phone.W - 24) / (float) MODEL_COLUMNS / 2;
            if (Draw.inside(mx, my, makeX(i) - half, makeY(i) - 6, 2 * half, MODEL_STEP)) {
                if (Shop.locked(PhoneModel.values()[i].item())) { // its page, with the price
                    open(PhoneModel.values()[i].item());
                    phone.click();
                    return true;
                }
                cfg.model = i;
                return changed(cfg);
            }
        }
        for (int i = 0; i < PhoneModel.COLORS.length; i++) {
            if (Math.hypot(mx - swatchX(i), my - (PHONE_Y + MODEL_ROW + COLOR_ROW / 2)) < SWATCH / 2 + 3) {
                cfg.color = i;
                return changed(cfg);
            }
        }
        List<PhoneStyle.Case> offered = cases();
        List<PhoneStyle.Charm> hung = charms();
        int cases = offered.size(), charms = hung.size();
        for (int i = 0; i < cases + charms + Buds.values().length; i++) {
            float[] cell = i < cases ? caseCell(i) : i < cases + charms ? charmCell(i - cases) : budsCell(i - cases - charms);
            if (!Draw.inside(mx, my, cell[0], cell[1], cell[2], cell[3])) continue;
            open(i < cases ? "c" + offered.get(i).ordinal() : i < cases + charms ? "h" + hung.get(i - cases).ordinal()
                    : "e" + (i - cases - charms));
            phone.click();
            return true;
        }
        if (Draw.inside(mx, my, 12, STYLE_Y + STYLE_H - STICKER_ROW, Phone.W - 24, STICKER_ROW)) {
            sticking = true;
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
        return false;
    }

    /** Five taps on the version line within a few seconds: the darknet, on or off. Nothing on screen says so. */
    private void tapVersion() {
        long now = System.currentTimeMillis();
        taps = now - tappedAt < 1500 ? taps + 1 : 1;
        tappedAt = now;
        if (taps < 5) return;
        taps = 0;
        PhoneConfig cfg = PhoneConfig.get();
        cfg.darknet = !cfg.darknet;
        cfg.save();
        Home.changed();
        phone.click();
        dev.vlads.uphone.ui.Banner.notify(this, "UPhone", tr(cfg.darknet ? "uphone.darknet.on" : "uphone.darknet.off"));
    }

    private boolean clickKeys(double mx, double my, float top) {
        if (Draw.inside(mx, my, 12, top, Phone.W - 24, ABOUT_ROW)) {
            tapVersion();
            return true;
        }
        if (Draw.inside(mx, my, 12, top + 5 * ABOUT_ROW, Phone.W - 24, ABOUT_ROW)) {
            Minecraft.getInstance().keyboardHandler.setClipboard(Report.text());
            phone.click();
            dev.vlads.uphone.ui.Banner.notify(this, "UPhone", tr("uphone.settings.report_done"));
            return true;
        }
        for (int i = 0; i < LINKS.length; i++) {
            if (!Draw.inside(mx, my, linkX(i), linkY(top), linkWidth(), LINK_H)) continue;
            Blaze3D.openUri(URI.create("https://t.me/" + LINKS[i][1]));
            phone.click();
            dev.vlads.uphone.ui.Banner.notify(this, "UPhone", tr("uphone.settings.link_done"));
            return true;
        }
        KeyMapping[] keys = {UPhone.openKey, UPhone.touchKey, UPhone.budsKey, UPhone.watchKey};
        for (int row = 1; row <= keys.length; row++) {
            if (!Draw.inside(mx, my, 12, top + row * ABOUT_ROW, Phone.W - 24, ABOUT_ROW)) continue;
            binding = keys[row - 1];
            phone.click();
            return true;
        }
        return false;
    }

    /** A row that leads somewhere lights up while it is held and opens when it is let go. */
    private boolean hold(int row) {
        pressedRow = row;
        releasedAt = 0;
        phone.click();
        return true;
    }

    private void follow(int row) {
        closeSubPage();
        pageScroll = 0;
        if (row == REPAIR) repairing = true;
        else section = row;
    }

    @Override
    public void tick() {
        // The light stays on a moment, so that a quick tap is seen too.
        if (releasedAt != 0 && System.currentTimeMillis() - releasedAt >= 80) {
            int row = pressedRow;
            pressedRow = -1;
            releasedAt = 0;
            follow(row);
        }
    }

    private void openTones() {
        toning = true;
        TonePage.open();
    }

    private boolean changed(PhoneConfig cfg) {
        cfg.save();
        phone.click();
        return true;
    }
}
