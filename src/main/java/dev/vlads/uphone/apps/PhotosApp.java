package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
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
    private static final float GRID_Y = 80, GAP = 2, COLS = 3;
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

    private static float cell() {
        return (Phone.W - (COLS - 1) * GAP) / COLS;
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
        g.enableScissor(0, (int) GRID_Y, Phone.W, Phone.H);
        for (int i = 0; i < photos.size(); i++) {
            float x = (i % 3) * (c + GAP), y = GRID_Y + (i / 3) * (c + GAP) - scroll;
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
        float top = Phone.STATUS + 24, room = BUTTON_Y - 14 - top;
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
    }

    private boolean asking() {
        return System.currentTimeMillis() - askedAt < 3000;
    }

    private static final float BUTTON_W = (Phone.W - 32) / 3f;

    private static float buttonX(int i) {
        return 8 + i * (BUTTON_W + 8);
    }

    private static void button(GuiGraphicsExtractor g, int i, String label, int ink, double mx, double my) {
        float x = buttonX(i);
        Draw.roundRect(g, x, BUTTON_Y, BUTTON_W, BUTTON_H, 12, Draw.inside(mx, my, x, BUTTON_Y, BUTTON_W, BUTTON_H) ? 0xFF48484A : 0xFF2C2C2E);
        Draw.centered(g, Draw.fit(label, BUTTON_W - 4), x + BUTTON_W / 2, BUTTON_Y + 8, ink);
    }

    @Override
    public boolean click(double mx, double my) {
        if (open != null) {
            if (my < Phone.STATUS + 24) close();
            else if (choosingScreen) {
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
        int i = row * 3 + col;
        List<Gallery.Photo> photos = shown();
        if (col < 3 && i >= 0 && i < photos.size()) {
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
        close();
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
        if (open != null) return player == null && zoom.wheel(mx, my, amount);
        float c = cell();
        float rows = (float) Math.ceil(shown().size() / 3f);
        float max = Math.max(0, GRID_Y + rows * (c + GAP) - Phone.H + 10);
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 30));
        return true;
    }
}
