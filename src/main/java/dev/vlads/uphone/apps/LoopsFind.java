package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Audius;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.util.List;

/** Tik-Tak's page with one field: a hashtag to look for, or the music to put under a video. */
final class LoopsFind {
    /** What a tap or a key asks the app to do. */
    enum Done {NONE, BACK, PICKED}

    private static final float FIELD_Y = Phone.STATUS + 28, LIST_Y = FIELD_Y + 34, ROW = 30;

    boolean music;
    /** The tag looked for, or the track chosen; a null track is "no music". */
    String tag;
    Audius.Track track;
    private final TextField query = new TextField(40);
    private Audius.Feed feed;
    /** The songs kept in Wave's playlists, offered first until something is searched for. */
    private final java.util.List<Audius.Track> kept = new java.util.ArrayList<>();
    private float scroll, scrollMax;

    void open(boolean forMusic) {
        music = forMusic;
        query.set("");
        query.focus(true);
        scroll = 0;
        feed = forMusic ? Audius.trending() : null;
        kept.clear();
        if (!forMusic) return;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (PhoneConfig.Playlist list : PhoneConfig.get().playlists) {
            for (PhoneConfig.Song s : list.tracks) {
                if (seen.add(s.id)) kept.add(new Audius.Track(s.id, s.title, s.artist, s.seconds));
            }
        }
    }

    private List<Audius.Track> tracks() {
        if (kept.isEmpty()) return feed.tracks;
        List<Audius.Track> all = new java.util.ArrayList<>(kept);
        all.addAll(feed.tracks);
        return all;
    }

    void unfocus() {
        query.focus(false);
    }

    boolean typing() {
        return query.focused();
    }

    void render(GuiGraphicsExtractor g) {
        int w = Phone.W, h = Phone.H;
        Draw.rect(g, 0, 0, w, h, 0xFF000000);
        Draw.text(g, "<", 12, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.centered(g, App.tr(music ? "uphone.loops.music_title" : "uphone.loops.search_tag"), w / 2f, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.roundRect(g, 10, FIELD_Y, w - 20, 24, 12, 0xFFFFFFFF);
        query.placeholder = App.tr(music ? "uphone.wave.search" : "uphone.loops.tag_hint");
        query.render(g, 20, FIELD_Y + 8, w - 40, 0xFF000000, 0xFFB0B0B5);
        if (!music) return;
        List<Audius.Track> tracks = tracks();
        Draw.clip(g, 0, (int) LIST_Y, w, h - 14);
        for (int i = 0; i <= tracks.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > h) continue;
            Draw.roundRect(g, 10, y, w - 20, ROW - 4, 6, 0xFF1C1C1E);
            if (i == 0) {
                Draw.text(g, App.tr("uphone.loops.music_none"), 18, y + 9, 0xFFFF3B30);
                continue;
            }
            Audius.Track t = tracks.get(i - 1);
            Draw.text(g, Draw.fit((i <= kept.size() ? "♫ " : "") + t.title(), w - 36), 18, y + 3, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(t.artist(), w - 36), 18, y + 15, 0xFFB4B4BC);
        }
        if (tracks.isEmpty()) {
            String why = feed.loading ? "uphone.wave.loading" : feed.failed ? "uphone.wave.offline" : "uphone.wave.none";
            Draw.centered(g, Draw.fit(App.tr(why), w - 24), w / 2f, LIST_Y + ROW + 20, 0xFFB4B4BC);
        }
        g.disableScissor();
        scrollMax = Math.max(0, (tracks.size() + 1) * ROW - (h - 14 - LIST_Y));
        scroll = Math.min(scroll, scrollMax);
    }

    Done click(double mx, double my) {
        query.focus(Draw.inside(mx, my, 10, FIELD_Y, Phone.W - 20, 24));
        if (my >= Phone.STATUS && my < FIELD_Y && mx < 40) return Done.BACK;
        if (!music || my < LIST_Y) return Done.NONE;
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        List<Audius.Track> tracks = tracks();
        if (i < 0 || i > tracks.size()) return Done.NONE;
        track = i == 0 ? null : tracks.get(i - 1);
        return Done.PICKED;
    }

    void scroll(float by) {
        scroll = Math.max(0, Math.min(scrollMax, scroll + by));
    }

    Done key(KeyEvent event) {
        if (!query.focused()) return Done.NONE;
        if (event.key() != InputConstants.KEY_RETURN && event.key() != InputConstants.KEY_NUMPADENTER) {
            query.key(event);
            return Done.NONE;
        }
        if (music) {
            Audius.Feed found = Audius.search(query.value());
            if (found != null) {
                feed = found;
                kept.clear();
                scroll = 0;
            }
            return Done.NONE;
        }
        String word = query.value().strip().replace("#", "");
        if (!LoopsRules.tag(word)) return Done.NONE;
        tag = word.toLowerCase(java.util.Locale.ROOT);
        return Done.PICKED;
    }

    boolean chr(CharacterEvent event) {
        return query.chr(event);
    }
}
