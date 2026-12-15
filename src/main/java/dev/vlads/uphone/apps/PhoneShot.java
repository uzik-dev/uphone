package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;

/**
 * A screenshot of the phone's own screen. The control centre asks for it, the shade slides away, and then the frame is
 * cut to the display the way a screen shared in a call is ({@link Phone#screenArea}). The picture is kept in the
 * gallery (the screenshots folder) and opened in the Photos' marker, where it can be drawn on (pen, colours, undo, words),
 * saved as a copy and sent to a chat.
 */
public final class PhoneShot {
    /** How long the shade has to go away, and how long to wait for the phone to be in plain sight before giving up. */
    private static final long WAIT_MS = 600, GIVE_UP_MS = 3000, LONGEST = 1600;
    private static boolean waiting, busy;
    private static long due;

    private PhoneShot() {
    }

    /** Takes the shot a moment from now. */
    public static void request() {
        if (busy) return;
        waiting = true;
        due = System.currentTimeMillis() + WAIT_MS;
    }

    /** Called when the whole frame is drawn, phone and all. */
    public static void frameDrawn() {
        if (!waiting || busy) return;
        long now = System.currentTimeMillis();
        if (now < due) return;
        float[] area = Phone.INSTANCE.screenArea();
        if (area == null) { // not in plain sight (a menu, the phone turned): wait a little, then let it be
            if (now > due + GIVE_UP_MS) waiting = false;
            return;
        }
        waiting = false;
        busy = true;
        Frames.grab(false, img -> Frames.WORKER.execute(() -> {
            NativeImage cut = null;
            try (img) {
                cut = Frames.cutRect(img, area[0], area[1], area[2], area[3], (int) LONGEST);
            } catch (RuntimeException e) {
                UPhone.LOG.warn("Could not cut the screenshot of the phone", e);
            }
            NativeImage shot = cut;
            Minecraft.getInstance().execute(() -> keep(shot));
        }));
    }

    private static void keep(NativeImage shot) {
        if (shot == null) {
            busy = false;
            return;
        }
        Gallery.save(shot, photo -> {
            busy = false;
            if (photo == null) {
                Banner.notify(Apps.PHOTOS, Apps.PHOTOS.title(), App.tr("uphone.shot.failed"));
                return;
            }
            Phone.INSTANCE.touch(true); // the marker is used with a finger
            ((PhotosApp) Apps.PHOTOS).edit(photo);
            Phone.INSTANCE.openApp(Apps.PHOTOS, null);
        });
    }
}
