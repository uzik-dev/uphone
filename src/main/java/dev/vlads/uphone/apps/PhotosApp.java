package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Drop;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import dev.vlads.uphone.video.VideoPlayer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The photos and videos from the Camera and the game's own screenshots, newest first. The same class with
 * {@code onlyVideos} is the Video app.
 */
public class PhotosApp extends App {
    private static long listedAt;

    /** The newest picture, cut to a rounded box (the open Duo's home screen); false while there is none to show. */
    public boolean widget(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius) {
        if (System.currentTimeMillis() - listedAt > 5000) {
            listedAt = System.currentTimeMillis();
            Gallery.refresh();
        }
        if (Gallery.photos().isEmpty()) return false;
        Gallery.Photo p = Gallery.photos().getFirst();
        Gallery.want(p);
        if (p.tex == null) return false;
        float want = w / h, have = (float) p.w / p.h;
        float du = have > want ? want / have : 1, dv = have > want ? 1 : have / want;
        PhoneModel.picture(g, p.tex, x, y, w, h, radius, (1 - du) / 2, (1 - dv) / 2, (1 + du) / 2, (1 + dv) / 2);
        return true;
    }

    private static final float GRID_Y = 80, GAP = 2;
    private static final float BUTTON_Y = Phone.H - 52, BUTTON_H = 24;
    private float scroll;
    private volatile Gallery.Photo open;
    private VideoPlayer player;
    private boolean wallpaperSet;
    /** "Set as wallpaper" was tapped: the three buttons ask for which screen. */
    private boolean choosingScreen;
    private final boolean onlyVideos;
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

    public PhotosApp() {
        this("photos", false);
    }

    PhotosApp(String id, boolean onlyVideos) {
        super(id);
        this.onlyVideos = onlyVideos;
        full = new LiveTexture(UPhone.id("open_" + id));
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

    private void close() {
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
        scroll = 0;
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
        return Math.max(0, GRID_Y + rows * (cell() + GAP) - Phone.H + 10);
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (open != null) {
            renderOne(g, mx, my);
            return;
        }
        List<Gallery.Photo> photos = shown();
        Ui.largeTitle(g, title(), Ui.LABEL);
        Draw.text(g, tr(onlyVideos ? "uphone.videos.count" : "uphone.photos.count", photos.size()), 16, GRID_Y - 13, Ui.SECONDARY);
        if (photos.isEmpty()) {
            Draw.centered(g, Draw.fit(tr(onlyVideos ? "uphone.videos.empty" : "uphone.photos.empty"), Phone.W - 16), Phone.W / 2f, 200, Ui.SECONDARY);
            return;
        }
        float c = cell();
        int cols = cols();
        scroll = Math.min(scroll, maxScroll()); // the grid is shorter after the Duo opens
        g.enableScissor(0, (int) GRID_Y, Phone.W, Phone.H);
        for (int i = 0; i < photos.size(); i++) {
            float x = (i % cols) * (c + GAP), y = GRID_Y + (i / cols) * (c + GAP) - scroll;
            if (y + c < GRID_Y || y > Phone.H) continue;
            Gallery.Photo p = photos.get(i);
            Gallery.want(p);
            if (p.tex == null) {
                Draw.rect(g, x, y, c, c, 0xFFE5E5EA);
                continue;
            }
            float s = Math.min(p.w, p.h);
            Draw.region(g, p.tex, x, y, c, c, (int) ((p.w - s) / 2), (int) ((p.h - s) / 2), (int) s, (int) s, p.w, p.h,
                    Draw.inside(mx, my, x, y, c, c) ? 0xFFDDDDDD : 0xFFFFFFFF);
            if (p.video || p.gif) {
                Draw.roundRect(g, x + 3, y + c - 14, 22, 11, 5, 0xAA000000);
                play(g, x + 14, y + c - 8.5f, 3, 0xFFFFFFFF);
            }
        }
        g.disableScissor();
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
        Gallery.want(open);
        Identifier shown = player != null ? player.picture() : null;
        int iw = shown != null ? player.width() : open.w, ih = shown != null ? player.height() : open.h;
        if (shown == null) shown = open.tex;
        if (shown == null) return;
        float top = Phone.STATUS + 24, room = (droppable() ? DROP_Y - 6 : BUTTON_Y - 14) - top;
        if (player == null) {
            if (full.ready()) zoom.draw(g, full.id, full.width(), full.height(), 0, top, Phone.W, room);
            else zoom.draw(g, shown, iw, ih, 0, top, Phone.W, room);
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
            Draw.text(g, String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60), 20, BUTTON_Y + 8, 0xFF8A8A8E);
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
        Draw.roundRect(g, x, DROP_Y, w, BUTTON_H, 12, Draw.inside(mx, my, x, DROP_Y, w, BUTTON_H) ? 0xFF48484A : 0xFF2C2C2E);
        boolean noted = System.currentTimeMillis() - dropNoteAt < 3000;
        Draw.centered(g, Draw.fit(noted ? dropNote : tr("uphone.drop.button"), w - 8), Phone.W / 2f, DROP_Y + 8, Ui.BLUE);
    }

    /** A still picture can be handed to a player nearby; the relay takes no videos. */
    private boolean droppable() {
        return open != null && !open.video && !open.gif;
    }

    private static float dropW() {
        return Math.min(Phone.W - 16, 180);
    }

    private static float dropX() {
        return (Phone.W - dropW()) / 2;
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
            g.enableScissor((int) x, (int) list, (int) (x + w), (int) bottom);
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
            if (my < Phone.STATUS + 24) close();
            else if (dropping) {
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
                        Gallery.delete(gone);
                    } else {
                        askedAt = System.currentTimeMillis();
                    }
                } else if (player == null) {
                    choosingScreen = true;
                }
            } else if (droppable() && Draw.inside(mx, my, dropX(), DROP_Y, dropW(), BUTTON_H)) {
                dropping = true;
                dropScroll = 0;
                nearby = Drop.nearby();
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
        if (my < GRID_Y) return false;
        float c = cell();
        int col = (int) (mx / (c + GAP)), row = (int) ((my - GRID_Y + scroll) / (c + GAP));
        int i = row * cols() + col;
        List<Gallery.Photo> photos = shown();
        if (col < cols() && i >= 0 && i < photos.size()) {
            show(photos.get(i));
            phone.click();
            return true;
        }
        return false;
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
        if (open == null) return false;
        if (dropping) dropping = false;
        else close();
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (open != null && player == null) zoom.drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        if (open != null && player == null) zoom.release(mx, my);
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (dropping) {
            float max = Math.max(0, (nearby.size() - DROP_ROWS) * DROP_ROW);
            dropScroll = Math.max(0, Math.min(max, dropScroll - (float) amount * 20));
            return true;
        }
        if (open != null) return player == null && zoom.wheel(mx, my, amount);
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (float) amount * 30));
        return true;
    }
}
