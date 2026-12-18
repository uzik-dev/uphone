package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Drop;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import dev.vlads.uphone.video.VideoPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The photos and videos from the Camera and the game's own screenshots, newest first. The same class with
 * A row of two tabs in place of the title shows the photos or only the videos (once the Video app of its own).
 */
public class PhotosApp extends App {
    private static long listedAt;

    /**
     * The chosen picture, or else the newest, cut to a rounded box (a widget, and the open Duo's home screen); false
     * while there is none to show.
     */
    public boolean widget(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius) {
        if (System.currentTimeMillis() - listedAt > 5000) {
            listedAt = System.currentTimeMillis();
            Gallery.refresh();
        }
        if (Gallery.photos().isEmpty()) return false;
        String chosen = PhoneConfig.get().widgetPhoto;
        // A long card with no picture picked for it shows the last few side by side.
        if (chosen.isEmpty() && w > h * 1.8f && Gallery.photos().size() > 1) {
            int n = Math.min(3, Gallery.photos().size());
            float each = (w - (n - 1) * 2) / n;
            boolean drawn = false;
            for (int i = 0; i < n; i++) {
                Gallery.Photo last = Gallery.photos().get(i);
                Gallery.want(last);
                if (last.tex == null) continue;
                cropped(g, last, x + i * (each + 2), y, each, h, radius);
                drawn = true;
            }
            return drawn;
        }
        Gallery.Photo p = Gallery.photos().stream().filter(o -> name(o).equals(chosen)).findFirst()
                .orElse(Gallery.photos().getFirst());
        Gallery.want(p);
        if (p.tex == null) return false;
        cropped(g, p, x, y, w, h, radius);
        return true;
    }

    /** The middle of a picture, cut to the box's shape. */
    private static void cropped(GuiGraphicsExtractor g, Gallery.Photo p, float x, float y, float w, float h, float radius) {
        float want = w / h, have = (float) p.w / p.h;
        float du = have > want ? want / have : 1, dv = have > want ? 1 : have / want;
        PhoneModel.picture(g, p.tex, x, y, w, h, radius, (1 - du) / 2, (1 - dv) / 2, (1 + du) / 2, (1 + dv) / 2);
    }

    private static String name(Gallery.Photo p) {
        return p.file.getFileName().toString();
    }

    private static final float GRID_Y = 80, GAP = 2;
    private static final float BUTTON_Y = Phone.H - 52, BUTTON_H = 24;
    private float scroll;
    /** Picking several in the grid to delete them together; kept by file, the list is read anew now and then. */
    private boolean selecting;
    private final Set<Path> marked = new HashSet<>();
    private volatile Gallery.Photo open;
    private VideoPlayer player;
    private boolean wallpaperSet;
    /** "Set as wallpaper" was tapped: the three buttons ask for which screen. */
    private boolean choosingScreen;
    /** The videos are shown, not the photos. */
    private boolean onlyVideos;
    /** Where the tabs were drawn last frame, or null. */
    private float[] tabs;
    private final Zoom zoom = new Zoom();
    /** The opened photo at its real size; the small copy of the grid is blurry when brought closer. */
    private final LiveTexture full;
    /** When "delete" was tapped once: a second tap within three seconds does it. */
    private long askedAt;

    private static final float DROP_Y = BUTTON_Y - 32, DROP_ROW = 30;
    private static final int DROP_ROWS = 6;
    /** The list of players nearby is over the photo. */
    private boolean dropping;
    /** The players as last drawn: a tap means the row that was seen. */
    private List<String> nearby = List.of();
    private float dropScroll;
    /** What became of the last UDrop, shown on its button for a moment. */
    private String dropNote = "";
    private long dropNoteAt;

    /** The marker over the open photo, the marking of players on it, and the list of who can be marked. */
    private PhotoEditor editor;
    /** The open video is being trimmed. */
    private VideoTrimmer trimmer;
    private boolean tagging;
    private Sheet sheet;
    private static final float TOOL_Y = Phone.STATUS + 22;

    public PhotosApp() {
        super("photos");
        full = new LiveTexture(UPhone.id("open_photos"));
    }

    private List<Gallery.Photo> shown() {
        return onlyVideos ? Gallery.videos() : Gallery.photos();
    }

    void show(Gallery.Photo p) {
        close();
        open = p;
        wallpaperSet = false;
        choosingScreen = false;
        if (p.video || p.gif) {
            try {
                player = new VideoPlayer(p.video ? Gallery.aviOf(p.file) : Gallery.gifOf(p.file));
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not open the video of {}", p.file, e);
            }
        } else {
            Frames.WORKER.execute(() -> {
                if (open != p) return;
                try {
                    NativeImage img = Frames.decode(Files.readAllBytes(p.file), 2560);
                    // Together, so that closing the photo cannot slip in between.
                    synchronized (full) {
                        if (open == p) full.offer(img);
                        else img.close();
                    }
                } catch (IOException | RuntimeException e) {
                    UPhone.LOG.debug("Could not read photo {}", p.file, e);
                }
            });
        }
    }

    /** Opens a photo straight in the marker, as a screenshot of the phone is. */
    void edit(Gallery.Photo p) {
        show(p);
        zoom.reset();
        editor = new PhotoEditor(p);
    }

    /** The chats to send the open photo to, as a sheet: the first few, the newest first. */
    private void share() {
        Gallery.Photo photo = open;
        Sheet s = new Sheet(tr("uphone.photos.send_to"));
        List<Messenger.Chat> chats = Messenger.chats().stream().filter(c -> !Messenger.blocked(c)).limit(6).toList();
        if (chats.isEmpty() || Relay.status() != Relay.Status.ONLINE) {
            s.item(tr(chats.isEmpty() ? "uphone.photos.no_chats" : "uphone.settings.offline"), Ui.SECONDARY, () -> {
            });
        } else {
            for (Messenger.Chat c : chats) s.item(Draw.fit(c.title(), 200), () -> MessagesApp.sendPhoto(c, photo.file));
        }
        sheet = s;
    }

    private void closeTrimmer() {
        if (trimmer != null) trimmer.close();
        trimmer = null;
    }

    private void startTrim() {
        if (open == null || !open.video || trimmer != null) return;
        try {
            trimmer = new VideoTrimmer(open);
            if (player != null && player.playing()) player.toggle();
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not open the video of {} for trimming", open.file, e);
        }
    }

    private void closeEditor() {
        if (editor != null) editor.close();
        editor = null;
    }

    private void close() {
        closeEditor();
        closeTrimmer();
        tagging = false;
        sheet = null;
        if (player != null) player.close();
        player = null;
        open = null;
        full.clear();
        zoom.reset();
        askedAt = 0;
        dropping = false;
        dropNoteAt = 0;
    }

    @Override
    public void backgroundTick() {
        Drop.tick();
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        Gallery.refresh();
    }

    @Override
    public void hidden() {
        close();
        stopSelecting();
        scroll = 0;
    }

    private void stopSelecting() {
        selecting = false;
        marked.clear();
        askedAt = 0;
    }

    @Override
    public boolean dark() {
        return open != null;
    }

    @Override
    public int background() {
        return open != null ? 0xFF000000 : 0xFFFFFFFF;
    }

    /** Pictures in a row: the open Duo has room for twice as many. */
    private static int cols() {
        return Ui.broad() ? 6 : 3;
    }

    private static float cell() {
        return (Phone.W - (cols() - 1) * GAP) / cols();
    }

    private float maxScroll() {
        float rows = (float) Math.ceil(shown().size() / (float) cols());
        return Math.max(0, GRID_Y + rows * (cell() + GAP) - Phone.H + (selecting ? 62 : 10));
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        tabs = null;
        if (open != null) {
            renderOne(g, mx, my);
            return;
        }
        List<Gallery.Photo> photos = shown();
        Style.tabNames = new String[]{tr("uphone.tab.photos"), tr("uphone.tab.tube")};
        Style.tabSelected = onlyVideos ? 1 : 0;
        Style.tabBox = null;
        Ui.largeTitle(g, title(), Ui.LABEL);
        tabs = Style.tabBox;
        Style.tabNames = null;
        Style.tabBox = null;
        Draw.text(g, tr(onlyVideos ? "uphone.videos.count" : "uphone.photos.count", photos.size()), 16, GRID_Y - 13, Ui.SECONDARY);
        if (photos.isEmpty()) {
            selecting = false;
            Draw.centered(g, Draw.fit(tr(onlyVideos ? "uphone.videos.empty" : "uphone.photos.empty"), Phone.W - 16), Phone.W / 2f, 200, Ui.SECONDARY);
            return;
        }
        Draw.right(g, tr(selecting ? "uphone.photos.cancel" : "uphone.photos.select"), Phone.W - 16, GRID_Y - 13, Ui.BLUE);
        float c = cell();
        int cols = cols();
        scroll = Math.min(scroll, maxScroll()); // the grid is shorter after the Duo opens
        Draw.clip(g, 0, (int) GRID_Y, Phone.W, Phone.H);
        for (int i = 0; i < photos.size(); i++) {
            float x = (i % cols) * (c + GAP), y = GRID_Y + (i / cols) * (c + GAP) - scroll;
            if (y + c < GRID_Y || y > Phone.H) continue;
            Gallery.Photo p = photos.get(i);
            Gallery.want(p);
            if (p.tex == null) {
                Draw.rect(g, x, y, c, c, Ui.TINT);
                continue;
            }
            float s = Math.min(p.w, p.h);
            Draw.region(g, p.tex, x, y, c, c, (int) ((p.w - s) / 2), (int) ((p.h - s) / 2), (int) s, (int) s, p.w, p.h,
                    Draw.inside(mx, my, x, y, c, c) ? 0xFFDDDDDD : 0xFFFFFFFF);
            if (p.video || p.gif) {
                Draw.roundRect(g, x + 3, y + c - 14, 22, 11, 5, 0xAA000000);
                play(g, x + 14, y + c - 8.5f, 3, 0xFFFFFFFF);
            }
            if (selecting && marked.contains(p.file)) {
                Draw.rect(g, x, y, c, c, 0x55FFFFFF);
                Draw.circle(g, x + c - 9, y + c - 9, 7, 0xFFFFFFFF);
                Draw.circle(g, x + c - 9, y + c - 9, 6, Ui.BLUE);
                Draw.centered(g, "✔", x + c - 9, y + c - 13, 0xFFFFFFFF);
            }
        }
        g.disableScissor();
        if (selecting) {
            marked.removeIf(f -> photos.stream().noneMatch(p -> p.file.equals(f))); // deleted elsewhere meanwhile
            Draw.rect(g, 0, BUTTON_Y - 8, Phone.W, Phone.H - BUTTON_Y + 8, 0xF0FFFFFF);
            button(g, 0, tr("uphone.photos.all"), 0xFFFFFFFF, mx, my);
            float x = buttonX(1), w = buttonW() * 2 + 8;
            Draw.roundRect(g, x, BUTTON_Y, w, BUTTON_H, 12, Draw.inside(mx, my, x, BUTTON_Y, w, BUTTON_H) ? 0xFF48484A : 0xFF2C2C2E);
            Draw.centered(g, Draw.fit(tr(asking() ? "uphone.photos.delete_n_sure" : "uphone.photos.delete_n", marked.size()), w - 6),
                    x + w / 2, BUTTON_Y + 8, marked.isEmpty() ? Ui.SECONDARY : 0xFFFF453A);
        }
    }

    /** A tap on the grid while picking several. */
    private boolean clickSelecting(double mx, double my) {
        if (my >= BUTTON_Y - 8) {
            if (my >= BUTTON_Y && my < BUTTON_Y + BUTTON_H) {
                if (mx < buttonX(1)) {
                    if (marked.size() == shown().size()) marked.clear();
                    else shown().forEach(p -> marked.add(p.file));
                    askedAt = 0;
                } else if (!marked.isEmpty()) {
                    if (asking()) {
                        List<Gallery.Photo> gone = shown().stream().filter(p -> marked.contains(p.file)).toList();
                        gone.forEach(p -> PhotoTags.forget(p.file));
                        Gallery.delete(gone);
                        stopSelecting();
                    } else {
                        askedAt = System.currentTimeMillis();
                    }
                }
                phone.click();
            }
            return true;
        }
        Gallery.Photo p = at(mx, my);
        if (p == null) return false;
        if (!marked.remove(p.file)) marked.add(p.file);
        askedAt = 0; // the second tap confirms what was counted, nothing else
        phone.click();
        return true;
    }

    /** The picture of the grid at a place, or null. */
    private Gallery.Photo at(double mx, double my) {
        if (my < GRID_Y) return null;
        float c = cell();
        int col = (int) (mx / (c + GAP)), row = (int) ((my - GRID_Y + scroll) / (c + GAP));
        int i = row * cols() + col;
        List<Gallery.Photo> photos = shown();
        return col < cols() && i >= 0 && i < photos.size() ? photos.get(i) : null;
    }

    /** A "play" triangle made of rows. */
    static void play(GuiGraphicsExtractor g, float cx, float cy, float r, int color) {
        int rows = (int) Math.ceil(r * 2);
        for (int i = 0; i < rows; i++) {
            float y = cy - r + i * (2 * r / rows);
            float w = 1.6f * r * (1 - Math.abs(y + r / rows - cy) / r);
            if (w > 0) Draw.rect(g, cx - r * 0.7f, y, w, 2 * r / rows, color);
        }
    }

    private void renderOne(GuiGraphicsExtractor g, double mx, double my) {
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        String when = DateTimeFormatter.ofPattern("d MMM, HH:mm", Phone.locale())
                .format(Instant.ofEpochMilli(open.time).atZone(ZoneId.systemDefault()));
        Draw.right(g, when, Phone.W - 12, Phone.STATUS + 8, 0xFFFFFFFF);
        if (trimmer != null) {
            trimmer.draw(g, mx, my);
            return;
        }
        Gallery.want(open);
        Identifier shown = player != null ? player.picture() : null;
        int iw = shown != null ? player.width() : open.w, ih = shown != null ? player.height() : open.h;
        if (shown == null) shown = open.tex;
        if (shown == null) return;
        if (editor != null) {
            editor.draw(g, mx, my, full.ready() ? full.id : shown, full.ready() ? full.width() : iw,
                    full.ready() ? full.height() : ih);
            return;
        }
        float top = Phone.STATUS + (player == null ? 40 : 24), room = (droppable() ? DROP_Y - 6 : BUTTON_Y - 14) - top;
        if (player == null) {
            if (full.ready()) zoom.draw(g, full.id, full.width(), full.height(), 0, top, Phone.W, room);
            else zoom.draw(g, shown, iw, ih, 0, top, Phone.W, room);
            tools(g);
            if (zoom.scale() == 1) tags(g, iw, ih, top, room);
            if (sheet != null) {
                sheet.draw(g, mx, my);
                return;
            }
        } else {
            float w = Phone.W, h = w * ih / iw;
            if (h > room) {
                h = room;
                w = h * iw / ih;
            }
            float x = (Phone.W - w) / 2, y = top + (room - h) / 2;
            Draw.image(g, shown, x, y, w, h, iw, ih);
            if (!player.playing()) {
                Draw.circle(g, Phone.W / 2f, y + h / 2, 20, 0x99000000);
                play(g, Phone.W / 2f + 1, y + h / 2, 9, 0xFFFFFFFF);
            }
            Draw.roundRect(g, 12, BUTTON_Y - 10, Phone.W - 24, 3, 1.5f, 0x55FFFFFF);
            Draw.roundRect(g, 12, BUTTON_Y - 10, (Phone.W - 24) * player.progress(), 3, 1.5f, 0xFFFFFFFF);
        }
        if (choosingScreen) {
            Draw.centered(g, tr("uphone.photos.wp_which"), Phone.W / 2f, BUTTON_Y - 12, 0xFFFFFFFF);
            button(g, 0, tr("uphone.photos.wp_lock"), 0xFFFFFFFF, mx, my);
            button(g, 1, tr("uphone.photos.wp_home"), 0xFFFFFFFF, mx, my);
            button(g, 2, tr("uphone.photos.wp_both"), 0xFFFFFFFF, mx, my);
            return;
        }
        if (player == null) {
            button(g, 0, wallpaperSet ? tr("uphone.photos.wallpaper_done") : tr("uphone.photos.wallpaper"), 0xFFFFFFFF, mx, my);
        } else {
            int s = player.seconds();
            Draw.right(g, String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60), Phone.W - 14, BUTTON_Y - 24, Ui.SECONDARY);
            if (open.video) button(g, 0, tr("uphone.photos.trim"), 0xFFFFFFFF, mx, my);
        }
        boolean sure = asking();
        button(g, 1, tr(sure ? "uphone.photos.delete_sure" : "uphone.photos.delete"), 0xFFFF453A, mx, my);
        button(g, 2, tr("uphone.photos.folder"), 0xFFFFFFFF, mx, my);
        if (!droppable()) return;
        if (dropping) {
            renderDrop(g, mx, my);
            return;
        }
        float x = dropX(), w = dropW();
        boolean chosen = name(open).equals(PhoneConfig.get().widgetPhoto);
        float wx = x + w + 6;
        Draw.roundRect(g, wx, DROP_Y, w, BUTTON_H, 12, Draw.inside(mx, my, wx, DROP_Y, w, BUTTON_H) ? 0xFF48484A : 0xFF2C2C2E);
        Draw.centered(g, Draw.fit(tr(chosen ? "uphone.photos.widget_done" : "uphone.photos.widget"), w - 8), wx + w / 2,
                DROP_Y + 8, chosen ? 0xFF34C759 : 0xFFFFFFFF);
        Draw.roundRect(g, x, DROP_Y, w, BUTTON_H, 12, Draw.inside(mx, my, x, DROP_Y, w, BUTTON_H) ? 0xFF48484A : 0xFF2C2C2E);
        boolean noted = System.currentTimeMillis() - dropNoteAt < 3000;
        Draw.centered(g, Draw.fit(noted ? dropNote : tr("uphone.drop.button"), w - 8), x + w / 2, DROP_Y + 8, Ui.BLUE);
    }

    private void tools(GuiGraphicsExtractor g) {
        float w = (Phone.W - 32) / 3f;
        for (int i = 0; i < 3; i++) {
            float x = 8 + i * (w + 8);
            boolean on = i == 1 && tagging;
            Draw.roundRect(g, x, TOOL_Y, w, 15, 7.5f, on ? 0xFF0A84FF : 0xFF2C2C2E);
            Draw.centered(g, Draw.fit(tr(i == 0 ? "uphone.photos.draw" : i == 2 ? "uphone.photos.send" : on ? "uphone.photos.tag_where"
                    : "uphone.photos.tag"), w - 6), x + w / 2, TOOL_Y + 3.5f, 0xFFFFFFFF);
        }
    }

    /** Where the fitted picture is in the box: x, y, width, height. */
    private static float[] fitted(int iw, int ih, float top, float room) {
        float k = Math.min(Phone.W / (float) iw, room / ih);
        return new float[]{(Phone.W - iw * k) / 2, top + (room - ih * k) / 2, iw * k, ih * k};
    }

    /** The picture's place as drawn last, for taps while marking. */
    private float[] box;

    private void tags(GuiGraphicsExtractor g, int iw, int ih, float top, float room) {
        box = fitted(iw, ih, top, room);
        for (PhotoTags.Tag t : PhotoTags.of(open.file)) {
            float cx = box[0] + t.x() * box[2], y = box[1] + t.y() * box[3];
            float w = Draw.font().width(t.nick()) * 0.8f + 8;
            Draw.circle(g, cx, y, 2, 0xFFFFFFFF);
            Draw.roundRect(g, cx - w / 2, y + 3, w, 11, 5.5f, 0xCC000000);
            Draw.centered(g, t.nick(), cx, y + 5.5f, 0.8f, 0xFFFFFFFF);
        }
    }

    /** A tap on the picture while marking: an existing mark is taken off, elsewhere a player is chosen for the spot. */
    private void tag(double mx, double my) {
        if (box == null || !Draw.inside(mx, my, box[0], box[1], box[2], box[3])) {
            tagging = false;
            return;
        }
        Gallery.Photo photo = open;
        for (PhotoTags.Tag t : PhotoTags.of(photo.file)) {
            if (Math.abs(mx - box[0] - t.x() * box[2]) < 18 && Math.abs(my - box[1] - t.y() * box[3] - 6) < 9) {
                PhotoTags.remove(photo.file, t);
                return;
            }
        }
        float x = (float) ((mx - box[0]) / box[2]), y = (float) ((my - box[1]) / box[3]);
        var mc = Minecraft.getInstance();
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        names.add(mc.getUser().getName());
        names.addAll(Drop.nearby());
        if (mc.getConnection() != null) {
            for (var info : mc.getConnection().getListedOnlinePlayers()) names.add(info.getProfile().name());
        }
        Sheet s = new Sheet(tr("uphone.photos.tag_who"));
        names.stream().limit(9).forEach(n -> s.item(n, () -> PhotoTags.add(photo.file, new PhotoTags.Tag(n, x, y))));
        sheet = s;
    }

    @Override
    public boolean typing() {
        return editor != null && editor.typing();
    }

    @Override
    public void unfocus() {
        if (editor != null) editor.unfocus();
    }

    @Override
    public boolean key(KeyEvent event) {
        return editor != null && editor.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return editor != null && editor.chr(event);
    }

    /** A still picture can be handed to a player nearby; the relay takes no videos. */
    private boolean droppable() {
        return open != null && !open.video && !open.gif;
    }

    private static float dropW() {
        return (Math.min(Phone.W - 16, 190) - 6) / 2f; // two side by side: to a player, to the widget
    }

    private static float dropX() {
        return (Phone.W - 2 * dropW() - 6) / 2;
    }

    private static float sheetW() {
        return Math.min(Phone.W - 16, 260);
    }

    private static float sheetH(int rows) {
        return 36 + Math.max(1, Math.min(DROP_ROWS, rows)) * DROP_ROW + 28;
    }

    /** The sheet of players nearby, from the bottom of the screen. */
    private void renderDrop(GuiGraphicsExtractor g, double mx, double my) {
        nearby = Drop.nearby();
        float w = sheetW(), h = sheetH(nearby.size()), x = (Phone.W - w) / 2, y = BUTTON_Y + BUTTON_H - h;
        Draw.rect(g, 0, Phone.STATUS + 24, Phone.W, Phone.H - Phone.STATUS - 24, 0x99000000);
        Draw.roundRect(g, x, y, w, h, 14, 0xFF1C1C1E);
        Draw.centered(g, Draw.fit(tr("uphone.drop.title"), w - 16), Phone.W / 2f, y + 12, 0xFFFFFFFF);
        float list = y + 30, bottom = y + h - 28;
        if (nearby.isEmpty()) {
            String why = tr(Relay.status() == Relay.Status.ONLINE ? "uphone.drop.nobody" : "uphone.drop.offline");
            Draw.centered(g, Draw.fit(why, w - 12), Phone.W / 2f, list + 12, Ui.SECONDARY);
        } else {
            dropScroll = Math.min(dropScroll, Math.max(0, (nearby.size() - DROP_ROWS) * DROP_ROW));
            Draw.clip(g, (int) x, (int) list, (int) (x + w), (int) bottom);
            for (int i = 0; i < nearby.size(); i++) {
                float row = list + i * DROP_ROW - dropScroll;
                if (row < list - DROP_ROW || row > bottom) continue;
                boolean hover = Draw.inside(mx, my, x, row, w, DROP_ROW) && my >= list && my < bottom;
                if (hover) Draw.rect(g, x, row, w, DROP_ROW, 0xFF2C2C2E);
                Avatar.player(g, nearby.get(i), x + 10, row + 4, 22, hover ? 0xFF2C2C2E : 0xFF1C1C1E);
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(nearby.get(i)), w - 48), x + 40, row + 11, 0xFFFFFFFF);
            }
            g.disableScissor();
        }
        Draw.centered(g, tr("uphone.drop.cancel"), Phone.W / 2f, bottom + 10, Ui.BLUE);
    }

    private void clickDrop(double mx, double my) {
        float w = sheetW(), h = sheetH(nearby.size()), x = (Phone.W - w) / 2, y = BUTTON_Y + BUTTON_H - h;
        float list = y + 30, bottom = y + h - 28;
        if (Draw.inside(mx, my, x, list, w, bottom - list)) {
            int i = (int) ((my - list + dropScroll) / DROP_ROW);
            if (i < 0 || i >= nearby.size()) return;
            drop(nearby.get(i));
        }
        dropping = false; // "cancel", a player, or a tap anywhere else
    }

    private void drop(String nick) {
        if (!Drop.nearby().contains(nick)) { // walked away meanwhile
            note(tr("uphone.drop.gone"));
            return;
        }
        String name = PhoneConfig.nameOf(nick);
        note(tr("uphone.drop.sending", name));
        Drop.send(nick, open.file, sent -> note(tr(sent ? "uphone.drop.sent" : "uphone.drop.failed", name)));
    }

    private void note(String text) {
        dropNote = text;
        dropNoteAt = System.currentTimeMillis();
    }

    private boolean asking() {
        return System.currentTimeMillis() - askedAt < 3000;
    }

    private static float buttonW() {
        return (Phone.W - 32) / 3f;
    }

    private static float buttonX(int i) {
        return 8 + i * (buttonW() + 8);
    }

    private static void button(GuiGraphicsExtractor g, int i, String label, int ink, double mx, double my) {
        float x = buttonX(i), w = buttonW();
        Draw.roundRect(g, x, BUTTON_Y, w, BUTTON_H, 12, Draw.inside(mx, my, x, BUTTON_Y, w, BUTTON_H) ? 0xFF48484A : 0xFF2C2C2E);
        Draw.centered(g, Draw.fit(label, w - 4), x + w / 2, BUTTON_Y + 8, ink);
    }

    @Override
    public boolean click(double mx, double my) {
        if (open != null) {
            if (my < Phone.STATUS + 22) {
                if (editor != null || sheet != null || trimmer != null) back();
                else close();
            } else if (editor != null) {
                editor.press(mx, my, this::show);
                return true;
            } else if (trimmer != null) {
                trimmer.press(mx, my, this::show);
                return true;
            } else if (sheet != null) {
                if (!sheet.click(mx, my)) {
                    sheet = null;
                    tagging = false;
                }
            } else if (!dropping && !choosingScreen && player == null && my >= TOOL_Y && my < TOOL_Y + 15) {
                if (mx >= Phone.W * 2 / 3f) {
                    tagging = false;
                    zoom.reset();
                    share();
                } else if (mx >= Phone.W / 3f) {
                    tagging = !tagging;
                    zoom.reset();
                } else {
                    tagging = false;
                    zoom.reset();
                    editor = new PhotoEditor(open);
                }
            } else if (tagging && my < (droppable() ? DROP_Y : BUTTON_Y - 10)) {
                tag(mx, my);
            } else if (dropping) {
                clickDrop(mx, my);
            } else if (choosingScreen) {
                if (my >= BUTTON_Y && my < BUTTON_Y + BUTTON_H) {
                    setWallpaper(mx < buttonX(1) || mx >= buttonX(2), mx >= buttonX(1));
                }
                choosingScreen = false; // a tap anywhere else cancels
            } else if (my >= BUTTON_Y && my < BUTTON_Y + BUTTON_H) {
                if (mx >= buttonX(2)) {
                    Library.openFolder(Gallery.folder());
                } else if (mx >= buttonX(1)) {
                    if (asking()) {
                        Gallery.Photo gone = open;
                        close();
                        PhotoTags.forget(gone.file);
                        Gallery.delete(gone);
                    } else {
                        askedAt = System.currentTimeMillis();
                    }
                } else if (player == null) {
                    choosingScreen = true;
                } else if (open.video) {
                    startTrim();
                }
            } else if (droppable() && Draw.inside(mx, my, dropX(), DROP_Y, dropW(), BUTTON_H)) {
                dropping = true;
                dropScroll = 0;
                nearby = Drop.nearby();
            } else if (droppable() && Draw.inside(mx, my, dropX() + dropW() + 6, DROP_Y, dropW(), BUTTON_H)) {
                PhoneConfig cfg = PhoneConfig.get(); // a second tap gives the widget back to the newest
                cfg.widgetPhoto = name(open).equals(cfg.widgetPhoto) ? "" : name(open);
                cfg.save();
            } else if (player == null) {
                zoom.press(mx, my); // a tap or a drag: told apart when let go
                return true;
            } else if (my < BUTTON_Y - 14) {
                player.toggle();
            } else {
                return true;
            }
            phone.click();
            return true;
        }
        if (tabs != null && Draw.inside(mx, my, tabs[0], tabs[1], tabs[2], tabs[3])) {
            boolean videos = mx >= tabs[0] + tabs[2] / 2;
            if (videos != onlyVideos) {
                onlyVideos = videos;
                scroll = 0;
                selecting = false;
                phone.click();
            }
            return true;
        }
        if (my >= GRID_Y - 18 && my < GRID_Y && mx > Phone.W - 70 && !shown().isEmpty()) {
            if (selecting) stopSelecting();
            else selecting = true;
            phone.click();
            return true;
        }
        if (selecting) return clickSelecting(mx, my);
        Gallery.Photo p = at(mx, my);
        if (p == null) return false;
        show(p);
        phone.click();
        return true;
    }

    private void setWallpaper(boolean lock, boolean home) {
        try {
            PhoneConfig cfg = PhoneConfig.get();
            String name = Library.add(open.file, Library.wallpapers()).getFileName().toString();
            if (lock) cfg.setOwnWallpaper(true, name);
            if (home) cfg.setOwnWallpaper(false, name);
            cfg.save();
            wallpaperSet = true;
        } catch (IOException e) {
            UPhone.LOG.warn("Could not copy {} to the wallpapers", open.file, e);
        }
    }

    @Override
    public boolean back() {
        if (open == null && selecting) {
            stopSelecting();
            return true;
        }
        if (open == null) return false;
        if (sheet != null || tagging) {
            sheet = null;
            tagging = false;
        } else if (editor != null) {
            closeEditor();
        } else if (trimmer != null) {
            closeTrimmer();
        } else if (dropping) dropping = false;
        else close();
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (editor != null) editor.drag(mx, my);
        else if (trimmer != null) trimmer.drag(mx, my);
        else if (open != null && player == null) zoom.drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        if (editor != null) editor.release();
        else if (trimmer != null) trimmer.release();
        else if (open != null && player == null) zoom.release(mx, my);
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (dropping) {
            float max = Math.max(0, (nearby.size() - DROP_ROWS) * DROP_ROW);
            dropScroll = Math.max(0, Math.min(max, dropScroll - (float) amount * 20));
            return true;
        }
        if (editor != null) return editor.wheel(amount);
        if (open != null) return player == null && zoom.wheel(mx, my, amount);
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (float) amount * 30));
        return true;
    }
}
