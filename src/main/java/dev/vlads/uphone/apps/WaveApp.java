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

/**
 * Music from the internet: what is popular now, and a search, from the open catalog of {@link Audius}. A track plays
 * through the music app's player ({@link MusicApp#playStream}), so it shows in the shade and on the island, goes on
 * when the phone is put away, and players nearby hear it. The tracks on the screen are the queue: when one ends the
 * next one starts. Tracks can be put into playlists, which the phone keeps in its settings.
 */
public class WaveApp extends App {
    private static final float SEARCH_Y = Phone.STATUS + 40, SEARCH_H = 24, HEAD_Y = SEARCH_Y + SEARCH_H + 10,
            LIST_Y = HEAD_Y + 14, ROW = 34, BAR_H = 72;
    /** In the bar of what plays, from its top: the line of the slider, and the line of the buttons; and the slider's side margin. */
    private static final float SLIDER_AT = 24, BUTTONS_AT = 50, SLIDER_X = 20;
    /** The buttons of the bar. */
    private static final int PREV = 1, PLAY = 2, NEXT = 3;

    private static final int MAX_LISTS = 20, MAX_SONGS = 100;

    /** What is on the screen: the catalog, the playlists, one playlist, or the choice of a playlist for a track. */
    private enum Page { CATALOG, LISTS, LIST, PICK }

    private Page page = Page.CATALOG;
    private PhoneConfig.Playlist opened;
    /** The track that is being put into a playlist. */
    private Audius.Track adding;
    /** "Delete playlist" was tapped once: the second tap does it. */
    private boolean sure;
    private final TextField query = new TextField(80);
    private final TextField listName = new TextField(30);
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
        show(Page.CATALOG);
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
        String name = t.artist().isEmpty() ? t.title() : t.artist() + " – " + t.title();
        music().playStream(name, () -> Audius.stream(t.id()), this::step);
    }

    private boolean canScrub() {
        return !queue.isEmpty() && queue.get(index).seconds() > 0 && (music().seekable() || music().resumableStream());
    }

    /** The second of the track a finger at {@code mx} on the slider points to. */
    private double scrubAt(double mx) {
        double total = queue.get(index).seconds();
        double part = Math.max(0, Math.min(1, (mx - SLIDER_X) / (Phone.W - 2 * SLIDER_X)));
        return Math.min(part * total, Math.max(0, total - 1));
    }

    /** Where the track is, or where it was just sent to while the player is still on its way. */
    private double shownPosition() {
        if (!music().streaming()) return music().resumeAt();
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
            default -> w / 2f;
        };
    }

    private static int buttonAt(double x, int w) {
        for (int b = PREV; b <= NEXT; b++) if (Math.abs(x - buttonX(b, w)) <= (b == PLAY ? 16 : 14)) return b;
        return 0;
    }

    /** A triangle that points the way, with a bar at its tip: to the next track ({@code dir} 1) or the one before (-1). */
    private static void skipIcon(GuiGraphicsExtractor g, float cx, float cy, int dir, int color) {
        for (int k = 0; k < 6; k++) {
            Draw.rect(g, dir > 0 ? cx - 4 + k : cx + 3 - k, cy - 5 + k * 0.8f, 1.2f, 10 - k * 1.6f, color);
        }
        Draw.rect(g, dir > 0 ? cx + 2.5f : cx - 4.5f, cy - 5, 2, 10, color);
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

    /** The bar shows while a track plays, and while one that was stopped waits to be gone on with. */
    private boolean bar() {
        return playingId != null && (music().streaming() || music().resumableStream());
    }

    // ---- playlists ----

    private static List<PhoneConfig.Playlist> lists() {
        return PhoneConfig.get().playlists;
    }

    private void show(Page p) {
        page = p;
        scroll = 0;
        sure = false;
        unfocus();
    }

    private static Audius.Track track(PhoneConfig.Song s) {
        return new Audius.Track(s.id, s.title, s.artist, s.seconds);
    }

    private static boolean has(PhoneConfig.Playlist p, String id) {
        return p.tracks.stream().anyMatch(s -> s.id.equals(id));
    }

    /** Puts the track into the playlist, or takes it out when it is there already. */
    private static void toggle(PhoneConfig.Playlist p, Audius.Track t) {
        if (!p.tracks.removeIf(s -> s.id.equals(t.id()))) {
            if (p.tracks.size() >= MAX_SONGS) return;
            var s = new PhoneConfig.Song();
            s.id = t.id();
            s.title = t.title();
            s.artist = t.artist();
            s.seconds = t.seconds();
            p.tracks.add(s);
        }
        PhoneConfig.get().save();
    }

    /** A new playlist under the typed name; on the choice screen the track goes straight into it. */
    private void create() {
        String name = listName.value().strip();
        if (name.isEmpty() || lists().size() >= MAX_LISTS) return;
        var p = new PhoneConfig.Playlist();
        p.name = name;
        lists().add(p);
        listName.set("");
        listName.focus(false);
        if (page == Page.PICK) toggle(p, adding);
        else PhoneConfig.get().save();
    }

    private float bottom() {
        return Phone.H - 14 - (bar() ? BAR_H : 0);
    }

    /** The tracks on the screen: of the catalog, or of the open playlist. */
    private List<Audius.Track> shownTracks() {
        return page == Page.LIST ? opened.tracks.stream().map(WaveApp::track).toList() : feed.tracks;
    }

    private void button(GuiGraphicsExtractor g, float x, float width, String key, int color) {
        Draw.roundRect(g, x, SEARCH_Y, width, SEARCH_H, 10, color);
        Draw.centered(g, Draw.fit(tr(key), (int) width - 6), x + width / 2, SEARCH_Y + 8, 0xFFFFFFFF);
    }

    private void trackRow(GuiGraphicsExtractor g, Audius.Track t, float y, boolean inList) {
        int w = Phone.W;
        boolean now = playing(t);
        Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
        Draw.text(g, Draw.fit(t.title(), w - 94), 20, y + 5, Ui.LABEL);
        String by = t.artist().isEmpty() ? time(t.seconds()) : t.artist() + " · " + time(t.seconds());
        Draw.text(g, Draw.fit(by, w - 94), 20, y + 17, Ui.SECONDARY);
        float cy = y + (ROW - 4) / 2f;
        Draw.circle(g, w - 52, cy, 10, Ui.TINT);
        Draw.centered(g, inList ? "×" : "+", w - 51.5f, cy - 4, Ui.BLUE);
        Draw.circle(g, w - 28, cy, 10, now ? 0xFFFF2D55 : Ui.BLUE);
        Draw.centered(g, now ? "■" : "▶", w - 27.5f, cy - 4, 0xFFFFFFFF);
    }

    /** White on green, drawn with squares: the font's own tick is a few pixels. */
    private static void tick(GuiGraphicsExtractor g, float cx, float cy) {
        Draw.circle(g, cx, cy, 9, 0xFF34C759);
        for (int k = 0; k < 4; k++) Draw.rect(g, cx - 5 + k, cy - 1 + k, 2, 2, 0xFFFFFFFF);
        for (int k = 0; k < 7; k++) Draw.rect(g, cx - 1.5f + k, cy + 2 - k, 2, 2, 0xFFFFFFFF);
    }

    /** The playlists, the inside of one, or the choice of one: a heading, a row on top and the rows below. */
    private void renderLists(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, "< " + tr(page == Page.LIST ? "uphone.wave.lists" : "uphone.wave.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        String head = page == Page.LIST ? opened.name : tr(page == Page.PICK ? "uphone.wave.pick" : "uphone.wave.lists");
        Draw.centered(g, Draw.fit(head, w - 24), w / 2f, Phone.STATUS + 24, Ui.LABEL);
        if (page == Page.LIST) {
            button(g, 12, w / 2f - 16, "uphone.wave.playall", opened.tracks.isEmpty() ? Ui.SECONDARY : Ui.BLUE);
            button(g, w / 2f + 4, w / 2f - 16, sure ? "uphone.wave.sure" : "uphone.wave.delete", 0xFFFF3B30);
        } else {
            Draw.roundRect(g, 12, SEARCH_Y, w - 90, SEARCH_H, 10, Ui.CELL);
            listName.placeholder = tr("uphone.wave.newname");
            listName.render(g, 20, SEARCH_Y + 8, w - 106, Ui.LABEL, 0xFF9A9AA0);
            button(g, w - 74, 62, "uphone.wave.create", Ui.BLUE);
            if (page == Page.PICK) Draw.text(g, Draw.fit(adding.title(), w - 32), 16, HEAD_Y, Ui.SECONDARY);
        }
        float bottom = bottom();
        int rows = page == Page.LIST ? opened.tracks.size() : lists().size();
        if (rows == 0) {
            Draw.centered(g, Draw.fit(tr(page == Page.LIST ? "uphone.wave.emptylist" : "uphone.wave.nolists"), w - 24), w / 2f, LIST_Y + 40, Ui.SECONDARY);
        }
        scrollMax = Math.max(0, rows * ROW + 6 - (bottom - LIST_Y));
        scroll = Math.min(scroll, scrollMax);
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < rows; i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            if (page == Page.LIST) {
                trackRow(g, track(opened.tracks.get(i)), y, true);
                continue;
            }
            PhoneConfig.Playlist p = lists().get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
            Draw.text(g, Draw.fit(p.name, w - 70), 20, y + 5, Ui.LABEL);
            Draw.text(g, tr("uphone.wave.count", p.tracks.size()), 20, y + 17, Ui.SECONDARY);
            boolean in = page == Page.PICK && has(p, adding.id());
            if (in) tick(g, w - 27, y + (ROW - 4) / 2f);
            else Draw.text(g, page == Page.PICK ? "+" : ">", w - 30, y + 11, Ui.BLUE);
        }
        g.disableScissor();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (page == Page.CATALOG) renderCatalog(g);
        else renderLists(g);
        renderBar(g);
    }

    private void renderCatalog(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        Draw.right(g, tr("uphone.wave.lists"), w - 14, Phone.STATUS + 8, Ui.BLUE);
        if (feed.query.isEmpty()) feed = Audius.trending(); // the same list until it is old
        boolean searching = !feed.query.isEmpty();

        Draw.roundRect(g, 12, SEARCH_Y, w - 90, SEARCH_H, 10, Ui.CELL);
        query.placeholder = tr("uphone.wave.search");
        query.render(g, 20, SEARCH_Y + 8, w - 106, Ui.LABEL, 0xFF9A9AA0);
        Draw.roundRect(g, w - 74, SEARCH_Y, 62, SEARCH_H, 10, Ui.BLUE);
        Draw.centered(g, Draw.fit(tr("uphone.wave.go"), 56), w - 43, SEARCH_Y + 8, 0xFFFFFFFF);

        Draw.text(g, Draw.fit(searching ? tr("uphone.wave.results", feed.query) : tr("uphone.wave.trending"), w - 50), 16, HEAD_Y, Ui.SECONDARY);
        if (searching) Draw.text(g, "×", w - 24, HEAD_Y - 1, Ui.BLUE);

        float bottom = bottom();
        List<Audius.Track> tracks = feed.tracks;
        if (tracks.isEmpty()) {
            String why = feed.loading ? "uphone.wave.loading" : feed.failed ? "uphone.wave.offline" : "uphone.wave.none";
            Draw.centered(g, Draw.fit(tr(why), w - 24), w / 2f, LIST_Y + 40, Ui.SECONDARY);
        }
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < tracks.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            trackRow(g, tracks.get(i), y, false);
        }
        float end = LIST_Y + tracks.size() * ROW - scroll;
        if (!tracks.isEmpty() && end < bottom) {
            Draw.centered(g, tr("uphone.wave.credit"), w / 2f, end + 4, Ui.SECONDARY);
            Draw.centered(g, Draw.fit(tr("uphone.wave.legal"), w - 24), w / 2f, end + 15, Ui.SECONDARY); // the API terms ask that users are shown these
        }
        g.disableScissor();
        scrollMax = Math.max(0, tracks.size() * ROW + 28 - (bottom - LIST_Y));
        scroll = Math.min(scroll, scrollMax);
    }

    private void renderBar(GuiGraphicsExtractor g) {
        int w = Phone.W;
        if (bar()) {
            float y = Phone.H - 14 - BAR_H;
            Draw.roundRect(g, 9, y - 1, w - 18, BAR_H - 5, 13, 0x30000000);
            Draw.roundRect(g, 10, y, w - 20, BAR_H - 8, 12, 0xFFFFFFFF);
            String line = queue.isEmpty() ? "" : queue.get(index).title();
            Draw.text(g, Draw.fit(line, w - 40), 20, y + 6, Ui.LABEL);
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
            boolean stopped = !music().streaming();
            if (stopped || music().pausable()) {
                float px = buttonX(PLAY, w);
                Draw.circle(g, px, cy, 13, 0xFFFF2D55);
                if (stopped || music().paused()) {
                    for (int k = 0; k < 10; k++) Draw.rect(g, px - 3.5f + k, cy - 7 + k * 0.7f, 1.2f, 14 - k * 1.4f, 0xFFFFFFFF);
                } else {
                    Draw.rect(g, px - 4, cy - 5, 3, 10, 0xFFFFFFFF);
                    Draw.rect(g, px + 1, cy - 5, 3, 10, 0xFFFFFFFF);
                }
            }
        } else if (playingId != null && music().streamFailed()) {
            Draw.centered(g, Draw.fit(tr("uphone.wave.fail"), w - 24), w / 2f, Phone.H - 30, 0xFFFF9500);
        }
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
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
            else if (b == PLAY) {
                if (music().streaming()) music().togglePause();
                else music().resume();
            }
            else return false;
            phone.click();
            return true;
        }
        if (page == Page.CATALOG ? clickCatalog(mx, my) : clickLists(mx, my)) {
            phone.click();
            return true;
        }
        return query.focused() || listName.focused();
    }

    private boolean clickCatalog(double mx, double my) {
        int w = Phone.W;
        query.focus(Draw.inside(mx, my, 12, SEARCH_Y, w - 90, SEARCH_H));
        if (query.focused()) return false;
        if (Draw.inside(mx, my, w - 80, Phone.STATUS + 2, 74, 20)) {
            show(Page.LISTS);
            return true;
        }
        if (Draw.inside(mx, my, w - 74, SEARCH_Y, 62, SEARCH_H)) {
            search();
            return true;
        }
        if (!feed.query.isEmpty() && Draw.inside(mx, my, w - 40, HEAD_Y - 6, 30, 18)) {
            feed = Audius.trending();
            scroll = 0;
            return true;
        }
        return clickTrack(mx, my);
    }

    private boolean clickTrack(double mx, double my) {
        if (my < LIST_Y || my >= bottom()) return false;
        int w = Phone.W, i = (int) ((my - LIST_Y + scroll) / ROW);
        List<Audius.Track> tracks = shownTracks();
        if (i < 0 || i >= tracks.size()) return false;
        Audius.Track tapped = tracks.get(i);
        if (mx >= w - 64 && mx < w - 40) { // the small circle: into a playlist, or out of this one
            if (page == Page.LIST) toggle(opened, tapped);
            else {
                adding = tapped;
                show(Page.PICK);
            }
        } else if (playing(tapped)) music().silence(); // stopped, but kept: the bar goes on from here
        else if (tapped.id().equals(playingId) && music().resumableStream()) music().resume();
        else play(tracks, i);
        return true;
    }

    private boolean clickLists(double mx, double my) {
        int w = Phone.W;
        listName.focus(page != Page.LIST && Draw.inside(mx, my, 12, SEARCH_Y, w - 90, SEARCH_H));
        if (listName.focused()) return false;
        if (Draw.inside(mx, my, 6, Phone.STATUS + 2, 80, 20)) return back();
        if (Draw.inside(mx, my, 12, SEARCH_Y, w - 24, SEARCH_H)) {
            if (page != Page.LIST) {
                if (mx < w - 74) return false;
                create();
            } else if (mx < w / 2f) {
                if (opened.tracks.isEmpty()) return false;
                play(shownTracks(), 0);
            } else if (sure) {
                lists().remove(opened);
                PhoneConfig.get().save();
                show(Page.LISTS);
            } else sure = true;
            return true;
        }
        sure = false;
        if (page == Page.LIST) return clickTrack(mx, my);
        if (my < LIST_Y || my >= bottom()) return false;
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i < 0 || i >= lists().size()) return false;
        if (page == Page.PICK) toggle(lists().get(i), adding);
        else {
            opened = lists().get(i);
            show(Page.LIST);
        }
        return true;
    }

    @Override
    public boolean back() {
        if (page == Page.CATALOG) return false;
        show(page == Page.LIST ? Page.LISTS : Page.CATALOG);
        return true;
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
        listName.focus(false);
    }

    @Override
    public void hidden() {
        scrubbing = false;
        unfocus();
    }

    @Override
    public boolean typing() {
        return query.focused() || listName.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        TextField field = query.focused() ? query : listName.focused() ? listName : null;
        if (field == null) return false;
        if (event.key() != InputConstants.KEY_RETURN) field.key(event);
        else if (field == query) search();
        else create();
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return (listName.focused() ? listName : query).chr(event);
    }

    @Override
    public void removed() {
        if (playingId != null && music().streaming()) music().silence(); // kept to go on with, with its place in the queue
    }
}
