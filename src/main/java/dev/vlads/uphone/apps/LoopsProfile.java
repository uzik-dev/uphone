package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.video.Clip;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;

import java.io.IOException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A player's page in Tik-Tak, one's own or another's: what their videos add up to, and the videos in a list. */
final class LoopsProfile {
    /** What a tap on the page asks the app to do. */
    enum Tap {NONE, BACK, PLAY, FOLLOW, REPORTS}

    private static final float HEAD = Phone.STATUS + 24, BUTTON_Y = Phone.STATUS + 136, LIST_Y = Phone.STATUS + 166, ROW = 34;

    final List<LoopsApp.Loop> list = new ArrayList<>();
    String nick = "";
    boolean more, loaded, following;
    /** The id of the last video the relay sent, which the next page comes before: it stays when that one is deleted. */
    long cursor;
    /** The number of the loop tapped in the list. */
    int tapped;
    private int clips, views, likes, comments, followers;
    private float scroll, scrollMax;
    private long askedAt;

    /** A video's first picture, small; no texture while it is read, or when this phone never fetched the video. */
    private static final class Thumb {
        Identifier tex;
        int w, h;
    }

    /** By loop number, for the page that is open. */
    private final Map<Long, Thumb> thumbs = new HashMap<>();

    /** Made only of what is already on the disk, so that a list costs no traffic. */
    private Thumb thumb(LoopsApp.Loop l) {
        Thumb t = thumbs.get(l.id());
        if (t != null) return t;
        t = new Thumb();
        thumbs.put(l.id(), t);
        Thumb made = t;
        Frames.WORKER.execute(() -> {
            byte[] part = LoopCache.peek(l.id(), l.ts());
            byte[] jpeg = part == null ? null : Clip.poster(part);
            if (jpeg == null) return;
            try {
                NativeImage img = Frames.decodeRemote(jpeg, 64);
                Minecraft.getInstance().execute(() -> {
                    if (thumbs.get(l.id()) != made) {
                        img.close(); // the page has changed
                        return;
                    }
                    Identifier id = UPhone.id("loop_thumb/" + l.id());
                    made.w = img.getWidth();
                    made.h = img.getHeight();
                    Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone loop", img));
                    made.tex = id;
                });
            } catch (IOException e) {
                UPhone.LOG.debug("Bad picture in a loop", e);
            }
        });
        return t;
    }

    private void forgetThumbs() {
        for (Thumb t : thumbs.values()) if (t.tex != null) Minecraft.getInstance().getTextureManager().release(t.tex);
        thumbs.clear();
    }

    void open(String who) {
        nick = who;
        forgetThumbs();
        list.clear();
        more = loaded = following = false;
        cursor = 0;
        clips = views = likes = comments = followers = 0;
        scroll = 0;
        askedAt = 0;
    }

    private boolean own() {
        return nick.equalsIgnoreCase(Messenger.me());
    }

    private void ask(long before) {
        JsonObject o = Relay.json("loop_profile");
        o.addProperty("nick", nick);
        if (before > 0) o.addProperty("before", before);
        if (Relay.send(o)) askedAt = System.currentTimeMillis();
    }

    /** True when the answer was for this page. */
    boolean received(JsonObject m) {
        if (!m.get("nick").getAsString().equalsIgnoreCase(nick)) return false;
        long before = m.get("before").getAsLong();
        if (before == 0) {
            list.clear();
            cursor = 0;
        } else if (before != cursor) {
            return false;
        }
        for (JsonElement e : m.getAsJsonArray("list")) {
            LoopsApp.Loop l = LoopsApp.Loop.read(e.getAsJsonObject());
            cursor = l.id();
            list.add(l);
        }
        more = m.get("more").getAsBoolean();
        if (m.has("stats")) {
            JsonObject s = m.getAsJsonObject("stats");
            clips = s.get("clips").getAsInt();
            views = s.get("views").getAsInt();
            likes = s.get("likes").getAsInt();
            comments = s.get("comments").getAsInt();
            followers = s.get("followers").getAsInt();
            following = m.get("following").getAsBoolean();
        }
        loaded = true;
        askedAt = 0;
        return true;
    }

    void followed(boolean on, int count) {
        following = on;
        followers = count;
    }

    void gone(long id) {
        if (list.removeIf(l -> l.id() == id) && clips > 0) clips--;
    }

    void render(GuiGraphicsExtractor g) {
        int w = Phone.W, h = Phone.H;
        long now = System.currentTimeMillis();
        // Measured before the next page is thought of, or the second page is asked for at once.
        scrollMax = Math.max(0, list.size() * ROW - (h - LIST_Y - 8));
        scroll = Math.min(scroll, scrollMax);
        if (!loaded && now - askedAt > 5000) ask(0);
        else if (loaded && more && cursor > 0 && scroll >= scrollMax - 100 && now - askedAt > 5000) ask(cursor);
        Draw.rect(g, 0, 0, w, h, 0xFF000000);
        float y = LIST_Y - scroll;
        Draw.clip(g, 0, (int) LIST_Y, w, h);
        if (loaded && !more && list.isEmpty()) Draw.centered(g, I18n.get("uphone.loops.no_own"), w / 2f, LIST_Y + 30, 0xFFB4B4BC);
        for (LoopsApp.Loop l : list) {
            if (y + ROW >= LIST_Y && y <= h) {
                Draw.roundRect(g, 10, y, w - 20, ROW - 4, 6, 0xFF1C1C1E);
                String text = l.text().isEmpty() ? I18n.get("uphone.loops.no_caption") : l.text();
                Thumb t = thumb(l);
                Draw.roundRect(g, 14, y + 2, 26, 26, 4, 0xFF2A2A2C);
                if (t.tex != null) {
                    float k = Math.min(26f / t.w, 26f / t.h);
                    Draw.image(g, t.tex, 14 + (26 - t.w * k) / 2, y + 2 + (26 - t.h * k) / 2, t.w * k, t.h * k, t.w, t.h);
                } else {
                    Draw.centered(g, "▶", 27.5f, y + 11, 0xFF6A6A70);
                }
                Draw.text(g, Draw.fit(text, w - 60), 46, y + 5, 0xFFFFFFFF);
                Draw.text(g, Draw.fit(I18n.get("uphone.loops.row", l.views(), l.likes(), l.comments()), w - 60), 46, y + 17, 0xFFB4B4BC);
            }
            y += ROW;
        }
        g.disableScissor();

        Draw.text(g, "<", 12, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(nick), w - 60), w / 2f, Phone.STATUS + 8, 0xFFFFFFFF);
        Avatar.player(g, nick, w / 2f - 20, HEAD, 40, 0xFF000000);
        if (!loaded) {
            Draw.centered(g, I18n.get("uphone.loops.loading"), w / 2f, HEAD + 60, 0xFFB4B4BC);
            return;
        }
        float col = w / 2f;
        stat(g, col / 2, HEAD + 46, followers, "uphone.loops.followers");
        stat(g, col * 1.5f, HEAD + 46, likes, "uphone.loops.likes");
        stat(g, col / 2, HEAD + 74, views, "uphone.loops.views");
        stat(g, col * 1.5f, HEAD + 74, comments, "uphone.loops.comments");
        Draw.text(g, I18n.get("uphone.loops.videos", clips), 12, BUTTON_Y + 8, 0xFFB4B4BC);
        if (!own()) {
            button(g, I18n.get(following ? "uphone.loops.following" : "uphone.loops.follow"), following ? 0xFF2A2A2C : 0xFFFF3B30);
        } else if (Shop.seller()) {
            button(g, I18n.get("uphone.loops.reports"), 0xFF2A2A2C);
        }
    }

    private static void stat(GuiGraphicsExtractor g, float cx, float y, int n, String key) {
        Draw.centered(g, String.valueOf(n), cx, y, 0xFFFFFFFF);
        Draw.centered(g, I18n.get(key), cx, y + 11, 0xFFB4B4BC);
    }

    private static void button(GuiGraphicsExtractor g, String label, int colour) {
        float w = Phone.W / 2f - 12;
        Draw.roundRect(g, Phone.W - w - 10, BUTTON_Y, w, 24, 12, colour);
        Draw.centered(g, Draw.fit(label, w - 8), Phone.W - w / 2 - 10, BUTTON_Y + 8, 0xFFFFFFFF);
    }

    Tap click(double mx, double my) {
        if (my >= Phone.STATUS && my < HEAD && mx < 40) return Tap.BACK;
        if (loaded && Draw.inside(mx, my, Phone.W / 2f + 2, BUTTON_Y, Phone.W / 2f - 12, 24)) {
            if (!own()) return Tap.FOLLOW;
            if (Shop.seller()) return Tap.REPORTS;
        }
        if (my < LIST_Y) return Tap.NONE;
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i < 0 || i >= list.size()) return Tap.NONE;
        tapped = i;
        return Tap.PLAY;
    }

    void scroll(float by) {
        scroll = Math.max(0, Math.min(scrollMax, scroll + by));
    }
}
