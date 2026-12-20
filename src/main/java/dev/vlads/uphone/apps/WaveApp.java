package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Audius;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Music from the internet: what is popular now, and a search, from the open catalog of {@link Audius}. A track plays
 * through the music app's player ({@link MusicApp#playStream}), so it shows in the shade and on the island, goes on
 * when the phone is put away, and players nearby hear it. The tracks on the screen are the queue: when one ends the
 * next one starts.
 */
public class WaveApp extends App {
    private static final float SEARCH_Y = Phone.STATUS + 40, SEARCH_H = 24, HEAD_Y = SEARCH_Y + SEARCH_H + 10,
            LIST_Y = HEAD_Y + 14, ROW = 34, BAR_H = 72;
    /** In the bar of what plays, from its top: the line of the slider, and the line of the buttons; and the slider's side margin. */
    private static final float SLIDER_AT = 24, BUTTONS_AT = 50, SLIDER_X = 20;
    /** The buttons of the bar. */
    private static final int PREV = 1, PLAY = 2, NEXT = 3, SAVE = 4;
    private static final int RUNNING = 0, DONE = 1, FAILED = 2;

    /** A track being saved to the phone: the music folder, where the Music app shows it among the own files. */
    private static final class Download {
        final String id;
        volatile float done;
        volatile int state = RUNNING;
        boolean told;

        Download(String id) {
            this.id = id;
        }
    }

    private final TextField query = new TextField(80);
    private Audius.Feed feed;
    /** What goes on after the one that plays: the tracks as they were on the screen when it was tapped. */
    private List<Audius.Track> queue = List.of();
    private int index;
    private String playingId;
    private float scroll, scrollMax;
    /** The slider is held: where it points, in seconds. */
    private boolean scrubbing;
    private double scrubTo;
    /** Where a jump just asked for was to, shown until the player gets there (it takes a moment), or -1. */
    private double shownSeek = -1;
    private long shownSeekAt;
    private Download job;
    /** The track that plays is already in the music folder. */
    private boolean saved;
    private String note;
    private long noteUntil;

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
        scrubbing = false;
        shownSeek = -1;
        note = null;
        refreshSaved();
        String name = t.artist().isEmpty() ? t.title() : t.artist() + " – " + t.title();
        music().playStream(name, () -> Audius.stream(t.id()), this::step);
    }

    private void refreshSaved() {
        saved = !queue.isEmpty() && Files.exists(Library.music().resolve(Audius.fileName(queue.get(index))));
    }

    private void note(String text) {
        note = text;
        noteUntil = System.currentTimeMillis() + 3500;
    }

    /** Saves the track that plays to the music folder, if its artist allows it. */
    private void save() {
        if (queue.isEmpty()) return;
        Audius.Track t = queue.get(index);
        if (job != null && job.state == RUNNING) {
            if (!job.id.equals(t.id())) note(tr("uphone.wave.busy"));
            return;
        }
        if (!t.downloadable()) {
            note(tr("uphone.wave.no_save"));
            return;
        }
        Path target = Library.music().resolve(Audius.fileName(t));
        if (Files.exists(target)) {
            saved = true;
            note(tr("uphone.wave.have"));
            return;
        }
        Download d = new Download(t.id());
        job = d;
        Thread thread = new Thread(() -> {
            try {
                Audius.download(t.id(), target, p -> d.done = (float) p);
                d.state = DONE;
            } catch (Exception e) {
                d.state = FAILED;
                UPhone.LOG.warn("Could not save the track {}: {}", t.id(), e.toString());
            }
        }, "UPhone download");
        thread.setDaemon(true);
        thread.start();
    }

    /** Tells, once, how a download ended. */
    private void finishJob() {
        Download d = job;
        if (d == null || d.state == RUNNING || d.told) return;
        d.told = true;
        note(tr(d.state == DONE ? "uphone.wave.saved" : "uphone.wave.save_fail"));
        refreshSaved();
    }

    private boolean canScrub() {
        return !queue.isEmpty() && queue.get(index).seconds() > 0 && music().seekable();
    }

    /** The second of the track a finger at {@code mx} on the slider points to. */
    private double scrubAt(double mx) {
        double total = queue.get(index).seconds();
        double part = Math.max(0, Math.min(1, (mx - SLIDER_X) / (Phone.W - 2 * SLIDER_X)));
        return Math.min(part * total, Math.max(0, total - 1));
    }

    /** Where the track is, or where it was just sent to while the player is still on its way. */
    private double shownPosition() {
        double at = music().position();
        if (shownSeek >= 0) {
            if (System.currentTimeMillis() - shownSeekAt > 2000 || Math.abs(at - shownSeek) < 1.5) shownSeek = -1;
            else return shownSeek;
        }
        return at;
    }

    private static float buttonX(int button, int w) {
        return switch (button) {
            case PREV -> w / 2f - 38;
            case NEXT -> w / 2f + 38;
            case SAVE -> w - 26;
            default -> w / 2f;
        };
    }

    private static int buttonAt(double x, int w) {
        for (int b = PREV; b <= SAVE; b++) if (Math.abs(x - buttonX(b, w)) <= (b == PLAY ? 16 : 14)) return b;
        return 0;
    }

    /** A triangle that points the way, with a bar at its tip: to the next track ({@code dir} 1) or the one before (-1). */
    private static void skipIcon(GuiGraphicsExtractor g, float cx, float cy, int dir, int color) {
        for (int k = 0; k < 6; k++) {
            Draw.rect(g, dir > 0 ? cx - 4 + k : cx + 3 - k, cy - 5 + k * 0.8f, 1.2f, 10 - k * 1.6f, color);
        }
        Draw.rect(g, dir > 0 ? cx + 2.5f : cx - 4.5f, cy - 5, 2, 10, color);
    }

    /** The save button: an arrow down (dim when the artist does not allow it), the percent while it saves, a tick once it is saved. */
    private void drawSave(GuiGraphicsExtractor g, float cx, float cy) {
        Audius.Track t = queue.isEmpty() ? null : queue.get(index);
        Download d = job != null && t != null && job.id.equals(t.id()) ? job : null;
        if (d != null && d.state == RUNNING) {
            Draw.circle(g, cx, cy, 12, Ui.TINT);
            Draw.centered(g, Math.round(d.done * 100) + "%", cx, cy - 4, 0.8f, Ui.BLUE);
        } else if (saved) {
            Draw.circle(g, cx, cy, 11, 0xFF34C759);
            for (int k = 0; k < 4; k++) Draw.rect(g, cx - 5 + k * 1.2f, cy - 0.5f + k, 2, 2, 0xFFFFFFFF);
            for (int k = 0; k < 6; k++) Draw.rect(g, cx - 1 + k, cy + 2.5f - k, 2, 2, 0xFFFFFFFF);
        } else {
            int color = t != null && t.downloadable() ? Ui.BLUE : 0xFFC7C7CC;
            Draw.circle(g, cx, cy, 11, Ui.TINT);
            Draw.rect(g, cx - 1, cy - 7, 2, 7, color);
            for (int i = 0; i < 5; i++) Draw.rect(g, cx - (4 - i) - 0.5f, cy - 1 + i, 2 * (4 - i) + 1, 1, color);
            Draw.rect(g, cx - 5.5f, cy + 6, 11, 1.6f, color);
        }
    }

    /** 1 for the next track, -1 for the one before, 0 to play the same one again. */
    private void step(int by) {
        if (queue.isEmpty()) return;
        play(queue, index + by);
    }

    @Override
    public void backgroundTick() {
        finishJob();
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
            boolean noted = note != null && System.currentTimeMillis() < noteUntil;
            String line = noted ? note : queue.isEmpty() ? "" : queue.get(index).title();
            Draw.text(g, Draw.fit(line, w - 40), 20, y + 6, noted ? 0xFFFF9500 : Ui.LABEL);
            int total = queue.isEmpty() ? 0 : queue.get(index).seconds();
            double at = scrubbing ? scrubTo : shownPosition();
            float sy = y + SLIDER_AT;
            Draw.roundRect(g, SLIDER_X, sy - 2, w - 2 * SLIDER_X, 4, 2, Ui.TINT);
            if (total > 0) {
                float done = (float) Math.max(0, Math.min(1, at / total));
                float knob = SLIDER_X + (w - 2 * SLIDER_X) * done;
                Draw.roundRect(g, SLIDER_X, sy - 2, Math.max(4, knob - SLIDER_X), 4, 2, 0xFFFF2D55);
                Draw.circle(g, knob, sy, scrubbing ? 6 : 5, 0xFFFF2D55);
                Draw.circle(g, knob, sy, 2, 0xFFFFFFFF);
            }
            Draw.text(g, MusicApp.clock(at), SLIDER_X, y + 33, Ui.SECONDARY);
            if (total > 0) {
                String t = MusicApp.clock(total);
                Draw.text(g, t, w - SLIDER_X - Draw.font().width(t), y + 33, Ui.SECONDARY);
            }
            float cy = y + BUTTONS_AT;
            if (queue.size() > 1) Draw.text(g, (index + 1) + "/" + queue.size(), SLIDER_X, cy - 4, Ui.SECONDARY);
            Draw.circle(g, buttonX(PREV, w), cy, 11, Ui.TINT);
            skipIcon(g, buttonX(PREV, w), cy, -1, Ui.BLUE);
            Draw.circle(g, buttonX(NEXT, w), cy, 11, Ui.TINT);
            skipIcon(g, buttonX(NEXT, w), cy, 1, Ui.BLUE);
            if (music().pausable()) {
                float px = buttonX(PLAY, w);
                Draw.circle(g, px, cy, 13, 0xFFFF2D55);
                if (music().paused()) {
                    for (int k = 0; k < 10; k++) Draw.rect(g, px - 3.5f + k, cy - 7 + k * 0.7f, 1.2f, 14 - k * 1.4f, 0xFFFFFFFF);
                } else {
                    Draw.rect(g, px - 4, cy - 5, 3, 10, 0xFFFFFFFF);
                    Draw.rect(g, px + 1, cy - 5, 3, 10, 0xFFFFFFFF);
                }
            }
            drawSave(g, buttonX(SAVE, w), cy);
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
            float y = Phone.H - 14 - BAR_H;
            if (my >= y + SLIDER_AT - 9 && my < y + SLIDER_AT + 9 && mx >= SLIDER_X - 8 && mx <= w - SLIDER_X + 8) {
                if (!canScrub()) return false;
                scrubbing = true;
                scrubTo = scrubAt(mx);
                return true;
            }
            if (my < y + BUTTONS_AT - 14) return false;
            int b = buttonAt(mx, w);
            if (b == PREV) step(-1);
            else if (b == NEXT) step(1);
            else if (b == PLAY) music().togglePause();
            else if (b == SAVE) save();
            else return false;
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
    public void drag(double mx, double my) {
        if (scrubbing && canScrub()) scrubTo = scrubAt(mx);
    }

    /** Letting go of the slider jumps to where it points. */
    @Override
    public void release(double mx, double my) {
        if (!scrubbing) return;
        scrubbing = false;
        if (!canScrub()) return;
        scrubTo = scrubAt(mx);
        music().seekTo(scrubTo);
        shownSeek = scrubTo;
        shownSeekAt = System.currentTimeMillis();
    }

    @Override
    public void unfocus() {
        query.focus(false);
    }

    @Override
    public void hidden() {
        scrubbing = false;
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
