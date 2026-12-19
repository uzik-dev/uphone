package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Audius;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.util.List;

/**
 * Music from the internet: what is popular now, and a search, from the open catalog of {@link Audius}. A track plays
 * through the music app's player ({@link MusicApp#playStream}), so it shows in the shade and on the island, goes on
 * when the phone is put away, and players nearby hear it. The tracks on the screen are the queue: when one ends the
 * next one starts.
 */
public class WaveApp extends App {
    private static final float SEARCH_Y = Phone.STATUS + 40, SEARCH_H = 24, HEAD_Y = SEARCH_Y + SEARCH_H + 10,
            LIST_Y = HEAD_Y + 14, ROW = 34, BAR_H = 64;

    private final TextField query = new TextField(80);
    private Audius.Feed feed;
    /** What goes on after the one that plays: the tracks as they were on the screen when it was tapped. */
    private List<Audius.Track> queue = List.of();
    private int index;
    private String playingId;
    private float scroll, scrollMax;

    public WaveApp() {
        super("wave");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        scroll = 0;
        if (feed == null) feed = Audius.trending();
    }

    private static MusicApp music() {
        return (MusicApp) Apps.MUSIC;
    }

    private boolean playing(Audius.Track t) {
        return t.id().equals(playingId) && music().streaming();
    }

    private void play(List<Audius.Track> list, int i) {
        if (list.isEmpty()) return;
        queue = list;
        index = Math.floorMod(i, list.size());
        Audius.Track t = queue.get(index);
        playingId = t.id();
        String name = t.artist().isEmpty() ? t.title() : t.artist() + " – " + t.title();
        music().playStream(name, () -> Audius.stream(t.id()), this::step);
    }

    /** 1 for the next track, -1 for the one before, 0 to play the same one again. */
    private void step(int by) {
        if (queue.isEmpty()) return;
        play(queue, index + by);
    }

    @Override
    public void backgroundTick() {
        if (playingId == null || !music().streamEnded()) return;
        if (queue.size() > 1) step(1);
        else playingId = null;
    }

    private void search() {
        Audius.Feed f = Audius.search(query.value());
        if (f != null) {
            feed = f;
            scroll = 0;
        }
        query.focus(false);
    }

    private static String time(int seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    private boolean bar() {
        return playingId != null && music().streaming();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (feed.query.isEmpty()) feed = Audius.trending(); // the same list until it is old
        boolean searching = !feed.query.isEmpty();

        Draw.roundRect(g, 12, SEARCH_Y, w - 90, SEARCH_H, 10, Ui.CELL);
        query.placeholder = tr("uphone.wave.search");
        query.render(g, 20, SEARCH_Y + 8, w - 106, Ui.LABEL, 0xFF9A9AA0);
        Draw.roundRect(g, w - 74, SEARCH_Y, 62, SEARCH_H, 10, Ui.BLUE);
        Draw.centered(g, Draw.fit(tr("uphone.wave.go"), 56), w - 43, SEARCH_Y + 8, 0xFFFFFFFF);

        Draw.text(g, Draw.fit(searching ? tr("uphone.wave.results", feed.query) : tr("uphone.wave.trending"), w - 50), 16, HEAD_Y, Ui.SECONDARY);
        if (searching) Draw.text(g, "×", w - 24, HEAD_Y - 1, Ui.BLUE);

        float bottom = Phone.H - 14 - (bar() ? BAR_H : 0);
        List<Audius.Track> tracks = feed.tracks;
        if (tracks.isEmpty()) {
            String why = feed.loading ? "uphone.wave.loading" : feed.failed ? "uphone.wave.offline" : "uphone.wave.none";
            Draw.centered(g, Draw.fit(tr(why), w - 24), w / 2f, LIST_Y + 40, Ui.SECONDARY);
        }
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < tracks.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Audius.Track t = tracks.get(i);
            boolean now = playing(t);
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
            Draw.text(g, Draw.fit(t.title(), w - 70), 20, y + 5, Ui.LABEL);
            String by = t.artist().isEmpty() ? time(t.seconds()) : t.artist() + " · " + time(t.seconds());
            Draw.text(g, Draw.fit(by, w - 70), 20, y + 17, Ui.SECONDARY);
            Draw.circle(g, w - 28, y + (ROW - 4) / 2f, 10, now ? 0xFFFF2D55 : Ui.BLUE);
            Draw.centered(g, now ? "■" : "▶", w - 27.5f, y + (ROW - 4) / 2f - 4, 0xFFFFFFFF);
        }
        float end = LIST_Y + tracks.size() * ROW - scroll;
        if (!tracks.isEmpty() && end < bottom) Draw.centered(g, tr("uphone.wave.credit"), w / 2f, end + 4, Ui.SECONDARY);
        g.disableScissor();
        scrollMax = Math.max(0, tracks.size() * ROW + 16 - (bottom - LIST_Y));
        scroll = Math.min(scroll, scrollMax);

        if (bar()) {
            float y = Phone.H - 14 - BAR_H;
            Draw.roundRect(g, 9, y - 1, w - 18, BAR_H - 5, 13, 0x30000000);
            Draw.roundRect(g, 10, y, w - 20, BAR_H - 8, 12, 0xFFFFFFFF);
            String line = queue.isEmpty() ? "" : queue.get(index).title();
            boolean failed = music().streamFailed();
            Draw.text(g, Draw.fit(failed ? tr("uphone.wave.fail") : line, w - 40), 20, y + 6, failed ? 0xFFFF9500 : Ui.LABEL);
            int total = queue.isEmpty() ? 0 : queue.get(index).seconds();
            Draw.roundRect(g, 20, y + 18, w - 40, 3, 1.5f, Ui.TINT);
            if (total > 0) {
                float done = (float) Math.min(1, music().position() / total);
                Draw.roundRect(g, 20, y + 18, Math.max(3, (w - 40) * done), 3, 1.5f, 0xFFFF2D55);
            }
            Draw.text(g, MusicApp.clock(music().position()), 20, y + 24, Ui.SECONDARY);
            if (total > 0) {
                String t = MusicApp.clock(total);
                Draw.text(g, t, w - 20 - Draw.font().width(t), y + 24, Ui.SECONDARY);
            }
            float cy = y + 41;
            music().drawButtons(g, w, cy, false);
            Draw.centered(g, "«", 24, cy - 4, Ui.BLUE);
            Draw.centered(g, "»", w - 24, cy - 4, Ui.BLUE);
        } else if (playingId != null && music().streamFailed()) {
            Draw.centered(g, Draw.fit(tr("uphone.wave.fail"), w - 24), w / 2f, Phone.H - 30, 0xFFFF9500);
        }
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        boolean field = Draw.inside(mx, my, 12, SEARCH_Y, w - 90, SEARCH_H);
        query.focus(field);
        if (field) return true;
        if (Draw.inside(mx, my, w - 74, SEARCH_Y, 62, SEARCH_H)) {
            search();
            phone.click();
            return true;
        }
        if (!feed.query.isEmpty() && Draw.inside(mx, my, w - 40, HEAD_Y - 6, 30, 18)) {
            feed = Audius.trending();
            scroll = 0;
            phone.click();
            return true;
        }
        if (bar() && my >= Phone.H - 14 - BAR_H) {
            if (my < Phone.H - 14 - BAR_H + 28) return false;
            if (mx < 40) step(-1);
            else if (mx > w - 40) step(1);
            else {
                int b = MusicApp.buttonAt(mx, w);
                if (b == MusicApp.PAUSE) music().togglePause();
                else if (b == MusicApp.BACK && music().seekable()) music().seek(-10);
                else if (b == MusicApp.FORWARD && music().seekable()) music().seek(10);
                else return false;
            }
            phone.click();
            return true;
        }
        if (my >= LIST_Y && my < Phone.H - 14 - (bar() ? BAR_H : 0)) {
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            List<Audius.Track> tracks = feed.tracks;
            if (i < 0 || i >= tracks.size()) return false;
            if (playing(tracks.get(i))) music().silence();
            else play(tracks, i);
            phone.click();
            return true;
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 20));
        return true;
    }

    @Override
    public void unfocus() {
        query.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return query.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!query.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) search();
        else query.key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return query.chr(event);
    }

    @Override
    public void removed() {
        if (playingId != null && music().streaming()) music().silence();
        playingId = null;
    }
}
