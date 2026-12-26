package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Attachments;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.net.Audius;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.video.Clip;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import dev.vlads.uphone.video.Track;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fStack;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Tik-Tak (the id and the messages still say "loops"): short videos of the players, one on the whole screen, a swipe up
 * for the next. Each is filmed with the phone's camera (ten seconds at most) and sent in parts, and the relay keeps
 * about two hundred. Only the clip in view is held, with the next one ahead of it so that a swipe finds it ready; what
 * was fetched stays on the disk ({@link LoopCache}), so that a swipe back costs nothing. Videos are liked and talked
 * about, every author has a page ({@link LoopsProfile}) and can be followed. One's own loop can be deleted, and the
 * seller can delete any.
 */
public class LoopsApp extends App {
    private enum Page {PLAY, COMMENTS, PROFILE, REPORTS, COMPOSE, PICK, FIND, FILM}

    private enum Tap {LIKE, DELETE, RECORD, GALLERY, COMMENTS, REPORT, SHARE, AUTHOR, ME, TAB_ALL, TAB_FOLLOWING, TAG, SEARCH}

    /** Which videos are swiped through: all, those of the players followed, one author's, a hashtag's, or one from a chat. */
    private enum Source {ALL, FOLLOWING, AUTHOR, TAG, LINK}

    record Loop(long id, String from, String text, int parts, long ts, int likes, boolean liked, int views, int comments,
                Audius.Track track, String replyFrom) {
        /** A relay from before profiles names no views and no comments. */
        static Loop read(JsonObject o) {
            return new Loop(o.get("id").getAsLong(), o.get("from").getAsString(), o.get("text").getAsString(),
                    o.get("parts").getAsInt(), o.get("ts").getAsLong(), o.get("likes").getAsInt(), o.get("liked").getAsBoolean(),
                    o.has("views") ? o.get("views").getAsInt() : 0, o.has("comments") ? o.get("comments").getAsInt() : 0,
                    o.has("track") ? track(o.getAsJsonObject("track")) : null,
                    o.has("replyFrom") ? o.get("replyFrom").getAsString() : null);
        }

        private static Audius.Track track(JsonObject t) {
            return new Audius.Track(t.get("id").getAsString(), t.get("title").getAsString(), t.get("artist").getAsString(), 0);
        }

        Loop like(int count, boolean mine) {
            return new Loop(id, from, text, parts, ts, count, mine, views, comments, track, replyFrom);
        }

        Loop commented(int count) {
            return new Loop(id, from, text, parts, ts, likes, liked, views, count, track, replyFrom);
        }
    }

    /** A place on the screen to tap; {@code word} is the hashtag of a {@link Tap#TAG}. */
    private record Hit(float x, float y, float w, float h, Tap tap, String word) {
        Hit(float x, float y, float w, float h, Tap tap) {
            this(x, y, w, h, tap, null);
        }
    }

    /** The clip of one loop as it is fetched, put together and shown. */
    private static final class Slot {
        long id;
        Clip clip;
        boolean broken;
        /** The parts that are here, held until all are, and which of them came from the disk. */
        byte[][] parts;
        boolean[] kept;
        /** Its first picture is in the texture beside the playing one, ready for a swipe. */
        volatile boolean poster;
        boolean posterAsked;

        void reset() {
            id = 0;
            clip = null;
            broken = false;
            parts = null;
            kept = null;
            poster = false;
            posterAsked = false;
        }
    }

    private static final int RED = 0xFFFF3B30, INK = 0xFFFFFFFF, DIM = 0xFFB4B4BC, YELLOW = 0xFFFFD60A;
    private static final float FOOT = 14, RAIL = 22, SWIPE_TAP = 8;
    private static final float FORM_W = 300, PREVIEW_Y = 52, PREVIEW_H = 230, FIELD_Y = 292, POST_Y = 346, MUSIC_Y = 380;
    private static final float SHEET = 150;
    /** A view counts after this long, and views are told to the relay in one go: by ten, or once a minute. */
    private static final long VIEW_AFTER_MS = 1500, TELL_VIEWS_MS = 60_000;
    private static final int TELL_VIEWS = 10;

    private Page page = Page.PLAY;
    private final List<Loop> list = new ArrayList<>();
    private boolean more, loaded;
    private long askedPageAt;
    /** The id of the last loop the relay sent, which the next page is asked to come before. */
    private long cursor;
    private int at;

    private final Slot cur = new Slot(), nxt = new Slot();
    private LiveTexture screen = new LiveTexture(UPhone.id("loops_a")), peek = new LiveTexture(UPhone.id("loops_b"));
    /** Bumped when another loop takes the screen, so a picture still being decoded for the old one is dropped. */
    private volatile int epoch;
    private volatile boolean decoding;
    private Track track;
    private long clipStart, pausedAt = -1;
    private int shownFrame = -1;

    /** The swipe: how far the next card has come, in screens (-1 to 1), and where it is heading. */
    private float slide, target;
    private boolean pressed, dragging;
    private double pressX, pressY;
    private long wheelAt;
    /** The gallery picker: how far the grid is scrolled, and where it was when the finger went down. */
    private float pickScroll, pickStart;
    private boolean pickMoved;

    private final List<Hit> hits = new ArrayList<>();
    private long asked, askedAt;
    private long likedAt;
    private int liking;

    private String note;
    private long noteAt;

    private Source source = Source.ALL;
    private String author = "";
    private String tag = "";
    /** The video a chat message points to, and whether the app is being opened for it. */
    private long linkId;
    private boolean linkFresh;
    private final LoopsFind find = new LoopsFind();
    /** The page the music was asked from, and the chosen track as it plays in the ears while filming. */
    private Page findFrom = Page.COMPOSE;
    private Track backing;
    private String backingId = "";
    private static final float FILM_MUSIC_Y = Phone.STATUS + 52;
    private Sheet sheet;
    /** For the video being made: the one it answers as a duet, and the music under it. */
    private Loop duetOf;
    private Clip duetClip;
    private Audius.Track music;
    private final LoopsProfile profile = new LoopsProfile();
    private final LoopsReports reports = new LoopsReports();
    private final Comments comments = new Comments("loop", SHEET, true,
            (id, n) -> list.replaceAll(l -> l.id() == id ? l.commented(n) : l));
    /** The reported loop waits for a second tap, like a deletion. */
    private long reportAsked, reportAskedAt;
    /** Loops watched this run, those still to be told to the relay, and since when. */
    private final Set<Long> watched = new HashSet<>();
    private final List<Long> unsent = new ArrayList<>();
    private long unsentAt, watchId, watchAt;

    /** A video that was filmed and waits for its words and the post button: its poster picture. */
    private Path pending;
    private Gallery.Photo preview;
    private final TextField caption = new TextField(LoopsRules.MAX_TEXT);
    private boolean posting;
    private long postingAt;
    private String nonce = "";

    public LoopsApp() {
        super("loops");
        Messenger.HANDLERS.put("loops", this::received);
        Messenger.HANDLERS.put("loop_posted", this::posted);
        Messenger.HANDLERS.put("loop_like", m -> {
            if (liking > 0) liking--;
            long id = m.get("id").getAsLong();
            list.replaceAll(l -> l.id == id ? l.like(m.get("likes").getAsInt(), m.get("liked").getAsBoolean()) : l);
        });
        Messenger.HANDLERS.put("loop_gone", m -> {
            long id = m.get("id").getAsLong();
            LoopCache.remove(id);
            profile.gone(id);
            gone(id);
            if (source == Source.LINK && id == linkId) { // the video a message led to is no more
                loaded = true;
                more = false;
            }
        });
        Messenger.HANDLERS.put("loop_profile", m -> {
            if (!profile.received(m)) return;
            // Swiping through one author's videos goes on into their older ones.
            if (source == Source.AUTHOR && author.equalsIgnoreCase(profile.nick) && m.get("before").getAsLong() == cursor && cursor > 0) {
                for (JsonElement e : m.getAsJsonArray("list")) {
                    Loop l = Loop.read(e.getAsJsonObject());
                    cursor = l.id;
                    list.add(l);
                }
                more = m.get("more").getAsBoolean();
                askedPageAt = 0;
            }
        });
        Messenger.HANDLERS.put("loop_follow", m -> {
            if (m.get("nick").getAsString().equalsIgnoreCase(profile.nick)) {
                profile.followed(m.get("on").getAsBoolean(), m.get("followers").getAsInt());
            }
        });
        Messenger.HANDLERS.put("loop_one", m -> {
            Loop l = Loop.read(m.getAsJsonObject("loop"));
            if (source != Source.LINK || l.id != linkId) return;
            list.clear();
            list.add(l);
            at = 0;
            more = false;
            loaded = true;
            askedPageAt = 0;
        });
        Messenger.HANDLERS.put("loop_news", m -> {
            if (Home.has(this)) {
                Banner.notify(this, title(), tr("uphone.loops.news", m.get("likes").getAsInt(), m.get("comments").getAsInt(), m.get("follows").getAsInt()));
            }
        });
        Messenger.HANDLERS.put("loop_reported", m -> {
            say(tr("uphone.loops.reported"));
            if (m.has("comment")) comments.drop(m.get("comment").getAsLong());
            else gone(m.get("id").getAsLong());
        });
        Messenger.HANDLERS.put("loop_complaint", m -> Banner.notify(this, title(), tr("uphone.loops.complaint")));
        Messenger.HANDLERS.put("loop_error", m -> {
            String code = m.get("code").getAsString();
            if (m.has("nonce") && nonce.equals(m.get("nonce").getAsString())) posting = false;
            // A like that may have been lost has the list read again, to show what the relay has.
            if (code.equals("slow_down") && liking > 0) reload();
            if (page == Page.COMMENTS) comments.restore();
            say(tr(LoopsRules.errorKey(code)));
        });
    }

    // ---- the list ----

    private void received(JsonObject m) {
        // An answer for the tab that is no longer open.
        if (source == Source.AUTHOR || source == Source.LINK || m.has("following") != (source == Source.FOLLOWING)) return;
        if (source == Source.TAG ? !m.has("tag") || !m.get("tag").getAsString().equals(tag) : m.has("tag")) return;
        long before = m.get("before").getAsLong();
        askedPageAt = 0;
        if (before == 0) {
            list.clear();
            at = 0;
            cursor = 0;
            forgetClips();
        } else if (before != cursor) {
            return; // an answer to a list that has changed
        }
        for (JsonElement e : m.getAsJsonArray("list")) {
            Loop l = Loop.read(e.getAsJsonObject());
            cursor = l.id;
            if (!Messenger.blocked(l.from) && !Messenger.hidFromMe(l.from)) list.add(l);
        }
        more = m.get("more").getAsBoolean();
        loaded = true;
    }

    private void posted(JsonObject m) {
        Loop made = Loop.read(m.getAsJsonObject("loop"));
        if (!nonce.equals(m.get("nonce").getAsString())) return;
        // The new one is shown at the top of all the videos; what another tab held is not theirs, so theirs is asked for.
        if (source != Source.ALL) {
            source = Source.ALL;
            list.clear();
            more = false;
            cursor = 0;
            reload();
        }
        list.removeIf(l -> l.id == made.id);
        list.addFirst(made);
        posting = false;
        pending = null;
        forgetExtras();
        releasePreview();
        caption.set("");
        caption.focus(false);
        page = Page.PLAY;
        at = 0;
        forgetClips();
        say(tr("uphone.loops.posted"));
    }

    private void gone(long id) {
        if (page == Page.COMMENTS && comments.post() == id) { // its comments go with it
            comments.unfocus();
            page = Page.PLAY;
        }
        int i = indexOf(id);
        if (i < 0) return;
        int was = at;
        list.remove(i);
        at = LoopsRules.afterRemoval(at, i, list.size() + 1);
        if (i == was) {
            forgetClips(); // the one in view is gone; the one after it takes its place
        } else if (i == was + 1) {
            epoch++;
            nxt.reset();
            peek.clear();
        }
    }

    private int indexOf(long id) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == id) return i;
        return -1;
    }

    private Loop at(int i) {
        return i >= 0 && i < list.size() ? list.get(i) : null;
    }

    private void load(long before) {
        JsonObject o = Relay.json(source == Source.AUTHOR ? "loop_profile" : source == Source.LINK ? "loop_get" : "loop_list");
        if (source == Source.LINK) o.addProperty("id", linkId);
        if (source == Source.TAG) o.addProperty("tag", tag);
        if (source == Source.AUTHOR) o.addProperty("nick", author);
        if (source == Source.FOLLOWING) o.addProperty("following", true);
        if (before > 0) o.addProperty("before", before);
        if (Relay.send(o)) askedPageAt = System.currentTimeMillis();
    }

    /** Another tab: its own list, from the top. */
    private void show(Source what) {
        source = what;
        page = Page.PLAY;
        list.clear();
        more = false;
        at = 0;
        cursor = 0;
        forgetClips();
        reload();
    }

    /** Shows the one video a chat message points to; the app is opened right after. */
    void showLoop(long id) {
        linkId = id;
        linkFresh = true;
        source = Source.LINK;
        list.clear();
        more = false;
        at = 0;
        cursor = 0;
        forgetClips();
        reload();
    }

    /** Nothing answered and no music: what a new video starts with. */
    private void forgetExtras() {
        duetOf = null;
        duetClip = null;
        music = null;
    }

    /** Films an answer that will stand beside this video, the one in view. */
    private void duet(Loop l) {
        if (cur.clip == null || cur.id != l.id) {
            say(tr("uphone.loops.loading"));
            return;
        }
        pending = null;
        releasePreview();
        duetOf = l;
        duetClip = cur.clip;
        music = l.track;
        record();
    }

    /** The chats this video can be sent to, the latest first. */
    private Sheet sendTo(Loop l) {
        Sheet s = new Sheet(tr("uphone.loops.send_chat"));
        String text = ChatText.shareLoop(l.id, l.from, l.text);
        Messenger.chats().stream().filter(c -> !Messenger.blocked(c) && ChatSync.mayWrite(c)).limit(8).forEach(c ->
                s.item(c.shown(), () -> {
                    if (Messenger.send(c, text)) say(tr("uphone.loops.sent"));
                }));
        return s;
    }

    private void share(Loop l) {
        Sheet s = new Sheet(tr("uphone.loops.share"));
        s.item(tr("uphone.loops.send_chat"), () -> sheet = sendTo(l));
        s.item(tr("uphone.loops.duet"), () -> duet(l));
        sheet = s;
    }

    private void openProfile(String who) {
        comments.unfocus();
        silence();
        profile.open(who);
        page = Page.PROFILE;
    }

    /** The videos of the page's author, from the one tapped. */
    private void playProfile(int i) {
        source = Source.AUTHOR;
        author = profile.nick;
        list.clear();
        list.addAll(profile.list);
        at = i;
        cursor = profile.cursor;
        more = profile.more;
        loaded = true;
        page = Page.PLAY;
        forgetClips();
    }

    /** Tells the relay what has been watched since last time. */
    private void tellViews() {
        if (unsent.isEmpty() || !Relay.loops2()) return;
        JsonObject o = Relay.json("loop_seen");
        JsonArray ids = new JsonArray();
        unsent.forEach(ids::add);
        o.add("ids", ids);
        if (Relay.send(o)) unsent.clear();
    }

    private void watch(Loop l, long now) {
        if (watchId != l.id) {
            watchId = l.id;
            watchAt = now;
        } else if (cur.clip != null && now - watchAt > VIEW_AFTER_MS && watched.add(l.id) && !l.from.equalsIgnoreCase(Messenger.me())) {
            if (unsent.isEmpty()) unsentAt = now;
            unsent.add(l.id);
        }
        if (unsent.size() >= TELL_VIEWS || !unsent.isEmpty() && now - unsentAt > TELL_VIEWS_MS) tellViews();
    }

    private void reload() {
        loaded = false;
        askedPageAt = 0;
        liking = 0;
    }

    private void say(String text) {
        note = text;
        noteAt = System.currentTimeMillis();
    }

    // ---- life of the app ----

    @Override
    public void open(Phone phone) {
        super.open(phone);
        caption.placeholder = tr("uphone.loops.caption");
        asked = 0;
        slide = target = 0;
        pressed = dragging = false;
        sheet = null;
        if (pending != null && !linkFresh) {
            page = Page.COMPOSE;
        } else {
            page = Page.PLAY;
            if (source == Source.AUTHOR || source == Source.TAG || source == Source.LINK && !linkFresh) {
                source = Source.ALL;
                list.clear();
                at = 0;
            }
            reload();
        }
        linkFresh = false;
    }

    @Override
    public void hidden() {
        if (page == Page.FILM || page == Page.FIND && findFrom == Page.FILM) {
            page = Page.PLAY;
            camera().hidden(); // a video being filmed is stopped and kept
        }
        silenceBacking();
        sheet = null;
        find.unfocus();
        tellViews();
        comments.unfocus();
        caption.focus(false);
        pressed = dragging = false;
        slide = target = 0;
        forgetClips();
        screen.clear();
        peek.clear();
    }

    @Override
    public void lineChanged() {
        forgetClips();
        screen.clear();
        peek.clear();
        list.clear();
        source = Source.ALL;
        sheet = null;
        Audius.Track kept = pending != null ? music : null; // a duet's partner stays behind, the music does not
        forgetExtras();
        music = kept;
        if (page == Page.FILM || page == Page.FIND && findFrom == Page.FILM) {
            camera().hidden();
            silenceBacking();
        }
        if (page != Page.COMPOSE && page != Page.PICK) page = Page.PLAY;
        unsent.clear();
        watched.clear();
        more = loaded = posting = false;
        nonce = "";
        askedPageAt = cursor = 0;
        at = 0;
        liking = 0;
    }

    @Override
    public void removed() {
        hidden();
        list.clear();
        pending = null;
        forgetExtras();
        releasePreview();
    }

    @Override
    public void unfocus() {
        find.unfocus();
        caption.focus(false);
        comments.unfocus();
    }

    @Override
    public boolean typing() {
        return caption.focused() || comments.typing() || find.typing();
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF000000;
    }

    @Override
    public boolean back() {
        if (sheet != null) {
            sheet = null;
            return true;
        }
        if (page == Page.FIND) {
            find.unfocus();
            page = find.music ? findFrom : Page.PLAY;
            return true;
        }
        if (page == Page.FILM) return false; // the home bar leaves the app at once; its own arrow leads to the feed
        if (page == Page.PLAY && (source == Source.TAG || source == Source.LINK)) {
            show(Source.ALL);
            return true;
        }
        if (page == Page.COMMENTS) {
            comments.unfocus();
            page = Page.PLAY;
            return true;
        }
        if (page == Page.REPORTS) {
            openProfile(profile.nick);
            return true;
        }
        if (page == Page.PROFILE) {
            if (source == Source.AUTHOR) show(Source.ALL);
            else page = Page.PLAY;
            return true;
        }
        if (page == Page.PLAY && source == Source.AUTHOR) {
            openProfile(author);
            return true;
        }
        if (page == Page.PICK) {
            page = pending != null ? Page.COMPOSE : Page.PLAY;
            return true;
        }
        if (page == Page.COMPOSE) {
            caption.focus(false);
            if (!posting) {
                pending = null;
                forgetExtras();
                releasePreview();
            }
            page = Page.PLAY;
            reload();
            return true;
        }
        return false;
    }

    /** What is held of the clips goes: the picture, the sound and the parts. */
    private void forgetClips() {
        epoch++;
        silence();
        cur.reset();
        nxt.reset();
        shownFrame = -1;
        pausedAt = -1;
        screen.clear();
        peek.clear();
    }

    private void silence() {
        if (track != null) track.stop();
        track = null;
    }

    private void releasePreview() {
        preview = null;
    }

    // ---- the clips ----

    @Override
    public void tick() {
        long now = System.currentTimeMillis();
        if (posting && (!Relay.loops() || now - postingAt > 30_000)) {
            posting = false;
            say(tr("uphone.loops.error.failed"));
        }
        if (!Relay.loops()) {
            loaded = false;
            return;
        }
        if (page != Page.PLAY && page != Page.COMMENTS) return;
        if (!loaded) {
            if (now - askedPageAt > 5_000) load(0);
            return;
        }
        // An emptied list (the last one deleted) is filled again too.
        if ((LoopsRules.wantsPage(at, list.size(), more) || more && list.isEmpty()) && now - askedPageAt > 4_000) load(cursor);
        Loop here = at(at);
        if (here != null) {
            watch(here, now);
            feed(cur, here);
            // The next is fetched only when this one is here, so that a quick swiper does not flood the relay.
            Loop ahead = at(at + 1);
            if (ahead != null && cur.clip != null) feed(nxt, ahead);
            else if (ahead == null) nxt.reset();
        }
    }

    /** Asks for the parts of the loop and puts them together when all are here. */
    private void feed(Slot s, Loop l) {
        if (s.id != l.id) {
            s.reset();
            s.id = l.id;
        }
        if (s.clip != null || s.broken) return;
        int count = LoopsRules.parts(l.parts);
        if (s.parts == null) {
            s.parts = new byte[count][];
            s.kept = new boolean[count];
        }
        byte[][] parts = s.parts;
        boolean[] kept = s.kept;
        boolean all = true;
        for (int i = 0; i < count; i++) {
            if (parts[i] != null) continue; // read once: this runs every tick until the last part is here
            String id = LoopsRules.partId(l.id, i);
            parts[i] = LoopCache.get(l.id, l.ts, i);
            kept[i] = parts[i] != null;
            if (parts[i] == null) parts[i] = Attachments.get(id);
            if (parts[i] == null) all = false;
            if (Attachments.gone(id)) s.broken = true;
        }
        if (s.broken || !all) return;
        try {
            s.clip = Clip.read(parts);
            for (boolean k : kept) {
                if (k) continue;
                LoopCache.put(l.id, l.ts, parts);
                break;
            }
        } catch (IOException e) {
            s.broken = true;
            LoopCache.remove(l.id);
        }
        s.parts = null;
        s.kept = null;
        for (int i = 0; i < count; i++) Attachments.forget(LoopsRules.partId(l.id, i));
        if (s == cur) {
            clipStart = System.currentTimeMillis();
            shownFrame = -1;
        }
    }

    /** Plays the loop over and over; false while it has no picture to show yet. */
    private boolean playing() {
        Clip clip = cur.clip;
        if (clip == null) return false;
        long total = Math.max(1, clip.frames.size() * 1000L / clip.fps);
        boolean paused = pausedAt >= 0;
        long played = paused ? pausedAt : (System.currentTimeMillis() - clipStart) % total;
        // A video with music names its track; until that has come it plays without sound.
        Loop here = at(at);
        short[] sound = clip.sound;
        if (here != null && here.track != null && here.id == cur.id) {
            short[] tune = LoopMusic.get(here.track.id());
            sound = tune == null ? null : tune.length > 0 ? tune : clip.sound;
        }
        if (sound != null && !paused && slide == 0) {
            // A duet keeps the voices over its music.
            if (track == null) track = new Track(here != null && here.replyFrom != null && sound != clip.sound
                    ? Clip.mix(clip.sound, sound, (int) (total * Mic.RATE / 1000)) : sound);
            track.play(played / 1000.0);
        } else if (track != null) {
            silence();
        }
        int frame = (int) (played * clip.fps / 1000 % clip.frames.size());
        if (frame != shownFrame && !decoding) {
            decoding = true;
            shownFrame = frame;
            decode(clip.frames.get(frame), screen, null);
        }
        return screen.ready();
    }

    /** The first picture of the clip ahead goes beside the playing one, so that the swipe shows it. */
    private void prepareNext() {
        Clip clip = nxt.clip;
        if (clip == null || nxt.posterAsked) return;
        nxt.posterAsked = true;
        decode(clip.frames.getFirst(), peek, nxt);
    }

    /** Decodes a picture off the game's thread; one for a loop that is no longer in view is thrown away. */
    private void decode(byte[] jpeg, LiveTexture into, Slot poster) {
        int mine = epoch;
        Frames.WORKER.execute(() -> {
            try {
                NativeImage img = Frames.decodeRemote(jpeg, 640);
                if (mine != epoch) {
                    img.close();
                } else {
                    into.offer(img);
                    if (poster != null) poster.poster = true;
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Bad picture in a loop", e);
            } finally {
                if (poster == null) decoding = false;
            }
        });
    }

    /** The swipe has come all the way: the loop that came in is the one in view. */
    private void commit(int dir) {
        silence();
        epoch++;
        decoding = false;
        shownFrame = -1;
        pausedAt = -1;
        if (dir > 0 && at + 1 < list.size()) {
            at++;
            if (nxt.id == list.get(at).id && nxt.clip != null) {
                // What was ahead is here now, with its first picture already on the second texture.
                LiveTexture t = screen;
                screen = peek;
                peek = t;
                peek.clear();
                swapSlots();
                nxt.reset();
                clipStart = System.currentTimeMillis();
                return;
            }
        } else if (dir < 0 && at > 0) {
            at--;
        } else {
            return;
        }
        cur.reset();
        nxt.reset();
        screen.clear();
        peek.clear();
    }

    /** What the next slot holds becomes the current one's. */
    private void swapSlots() {
        cur.id = nxt.id;
        cur.clip = nxt.clip;
        cur.broken = nxt.broken;
        cur.parts = nxt.parts;
        cur.kept = nxt.kept;
        cur.poster = false;
        cur.posterAsked = false;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (page == Page.PICK) {
            renderPick(g);
        } else if (page == Page.FIND) {
            find.render(g);
        } else if (page == Page.FILM) {
            renderFilm(g, mx, my);
        } else if (page == Page.PROFILE) {
            profile.render(g);
        } else if (page == Page.REPORTS) {
            reports.render(g);
        } else if (page == Page.COMMENTS) {
            renderPlay(g);
            hits.clear();
            Ui.column(g, formX(), formW(), () -> comments.render(g));
        } else if (page == Page.COMPOSE) {
            Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xFF000000);
            Ui.column(g, formX(), formW(), () -> renderCompose(g));
        } else {
            renderPlay(g);
        }
        if (sheet != null) sheet.draw(g, mx, my);
        if (note != null && System.currentTimeMillis() - noteAt < 4000) {
            String shown = Draw.fit(note, Phone.W - 40);
            float w = Draw.font().width(shown) + 20;
            Draw.roundRect(g, (Phone.W - w) / 2, Phone.STATUS + 30, w, 20, 10, 0xE6333336);
            Draw.centered(g, shown, Phone.W / 2f, Phone.STATUS + 36, 0xFFFFFFFF);
        }
    }

    private void renderPlay(GuiGraphicsExtractor g) {
        int w = Phone.W, h = Phone.H;
        Draw.rect(g, 0, 0, w, h, 0xFF000000);
        hits.clear();
        String status = Relay.status() != Relay.Status.ONLINE ? tr("uphone.loops.offline")
                : !Relay.loops() ? tr("uphone.loops.old_server")
                : list.isEmpty() ? tr(!loaded || more ? "uphone.loops.loading"
                        : source == Source.LINK ? "uphone.loops.gone"
                        : source == Source.FOLLOWING ? "uphone.loops.no_following" : "uphone.loops.empty") : null;
        if (status != null) {
            Draw.centered(g, Draw.fit(status, w - 24), w / 2f, 180, DIM);
            top(g);
            if (Relay.loops() && loaded) {
                recordButton(g, w / 2f - 24, h - 60, true);
                galleryButton(g, w / 2f + 24, h - 60, true);
            }
            return;
        }
        // The card eases to where it is going; the swipe that has come all the way changes the loop.
        if (!dragging && slide != target) {
            slide += (target - slide) * 0.28f;
            if (Math.abs(target - slide) < 0.01f) {
                slide = target;
                int dir = Math.round(target);
                slide = target = 0;
                if (dir != 0) commit(dir);
            }
        }
        if (nxt.clip != null) prepareNext();
        boolean moving = slide != 0;
        boolean live = playing();
        Draw.clip(g, 0, 0, w, h);
        Loop here = at(at);
        drawCard(g, here, live ? screen : null, cur.broken, -slide * h, !moving);
        if (slide > 0) {
            Loop ahead = at(at + 1);
            if (ahead != null) drawCard(g, ahead, nxt.poster ? peek : null, nxt.broken, h - slide * h, false);
        } else if (slide < 0) {
            Loop before = at(at - 1);
            if (before != null) drawCard(g, before, null, false, -h - slide * h, false);
        }
        g.disableScissor();
        top(g);
        if (!moving) pager(g);
    }

    /** One loop on the whole screen, {@code dy} down from its place: the picture, then the words and the buttons. */
    private void drawCard(GuiGraphicsExtractor g, Loop l, LiveTexture tex, boolean broken, float dy, boolean active) {
        int w = Phone.W, h = Phone.H;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, dy);
        Draw.rect(g, 0, 0, w, h, 0xFF000000);
        if (tex != null && tex.ready()) {
            // A tall picture fills the screen and loses its sides; a wide one stays whole.
            int tw = tex.width(), th = tex.height();
            boolean tall = tw < th && !Ui.broad(); // a wide screen shows the whole picture
            float k = tall ? Math.max(w / (float) tw, h / (float) th) : Math.min(w / (float) tw, h / (float) th);
            float dw = tw * k, dh = th * k;
            float sx = Math.max(0, (dw - w) / 2 / k), sy = Math.max(0, (dh - h) / 2 / k);
            int u = Math.round(sx), v = Math.round(sy);
            int rw = Math.max(1, tw - 2 * u), rh = Math.max(1, th - 2 * v);
            Draw.region(g, tex.id, Math.max(0, (w - dw) / 2), Math.max(0, (h - dh) / 2), Math.min(w, dw), Math.min(h, dh),
                    u, v, rw, rh, tw, th, 0xFFFFFFFF);
        } else {
            Draw.centered(g, broken ? tr("uphone.loops.broken") : "…", w / 2f, h / 2f - 4, DIM);
        }
        if (pausedAt >= 0 && active) pauseMark(g, w / 2f, h / 2f);
        for (int i = 0; i < 8; i++) Draw.rect(g, 0, h - 140 + i * 17.5f, w, 17.6f, Draw.withAlpha(0x000000, 0.07f * (i + 1)));
        if (l != null) words(g, l, active);
        if (l != null) rail(g, l, active);
        pose.popMatrix();
    }

    private void words(GuiGraphicsExtractor g, Loop l, boolean active) {
        int h = Phone.H;
        float room = Phone.W - RAIL * 2 - 22;
        List<FormattedCharSequence> lines = l.text.isEmpty() ? List.of() : Draw.font().split(Emoji.styled(l.text), (int) room);
        int shown = Math.min(2, lines.size());
        float y = h - FOOT - 22 - shown * 10;
        Avatar.over(g, l.from, 10, y - 6, 16);
        Draw.text(g, Draw.fit(PhoneConfig.nameOf(l.from), room - 22), 30, y - 2, INK);
        for (int i = 0; i < shown; i++) {
            g.text(Draw.font(), lines.get(i), 10, Math.round(y + 14 + i * 10), 0xFFFFFFFF, false);
        }
        // Above the name: the music with its author, whom a duet answers, and the hashtags to tap.
        float above = y - 20;
        if (l.track != null) {
            String by = l.track.artist().isEmpty() ? l.track.title() : l.track.artist() + " – " + l.track.title();
            Draw.text(g, Draw.fit("♪ Audius · " + by, room), 10, above, INK);
            above -= 12;
        }
        if (l.replyFrom != null) {
            Draw.text(g, Draw.fit(tr("uphone.loops.duet_with", PhoneConfig.nameOf(l.replyFrom)), room), 10, above, INK);
            above -= 12;
        }
        float x = 10;
        for (String word : Relay.loops3() ? LoopsRules.tags(l.text) : List.<String>of()) {
            String chip = Draw.fit("#" + word, 70);
            float wide = Draw.font().width(chip) + 8;
            if (x + wide > room) break;
            Draw.roundRect(g, x, above - 3, wide, 13, 6, 0x66000000);
            Draw.text(g, chip, x + 4, above, YELLOW);
            if (active) hits.add(new Hit(x, above - 4, wide, 15, Tap.TAG, word));
            x += wide + 4;
        }
    }

    /** The buttons on the right edge: the author, a like, the comments, the bin or the complaint, and the record button. */
    private void rail(GuiGraphicsExtractor g, Loop l, boolean active) {
        int h = Phone.H;
        float x = Phone.W - RAIL;
        boolean full = Relay.loops2();
        float ly = h - (full ? 232 : 178); // one button more on a relay with profiles: sharing
        if (full) {
            Avatar.over(g, l.from, x - 12, ly - 46, 24);
            if (active) hits.add(new Hit(x - 14, ly - 48, 28, 28, Tap.AUTHOR));
        }
        Draw.circle(g, x, ly, 14, 0x66000000);
        heart(g, x, ly + 1, l.liked ? RED : INK);
        Draw.centered(g, String.valueOf(l.likes), x, ly + 17, INK);
        if (active) hits.add(new Hit(x - 16, ly - 16, 32, full ? 36 : 46, Tap.LIKE));
        if (full) {
            float cy = ly + 40;
            Draw.circle(g, x, cy, 14, 0x66000000);
            bubble(g, x, cy);
            Draw.centered(g, String.valueOf(l.comments), x, cy + 17, INK);
            if (active) hits.add(new Hit(x - 16, cy - 16, 32, 40, Tap.COMMENTS));
            if (Relay.loops3()) {
                float sy = ly + 78;
                Draw.circle(g, x, sy, 12, 0x66000000);
                arrow(g, x, sy);
                if (active) hits.add(new Hit(x - 15, sy - 14, 30, 30, Tap.SHARE));
            }
            if (!l.from.equalsIgnoreCase(Messenger.me()) && !Shop.seller()) {
                float ry = ly + 114;
                boolean again = reportAsked == l.id && System.currentTimeMillis() - reportAskedAt < 3000;
                Draw.circle(g, x, ry, 11, again ? RED : 0x66000000);
                Draw.centered(g, "!", x, ry - 4, INK);
                if (again) Draw.centered(g, tr("uphone.loops.report_sure"), x - 4, ry + 14, RED);
                if (active) hits.add(new Hit(x - 14, ry - 13, 28, 34, Tap.REPORT));
            }
        }
        if (LoopsRules.canDelete(l.from, Messenger.me(), Shop.seller())) {
            float dy = ly + (full ? 114 : 50);
            boolean sure = sure(l);
            Draw.circle(g, x, dy, 13, sure ? RED : 0x66000000);
            bin(g, x, dy);
            if (sure) Draw.centered(g, tr("uphone.loops.delete_sure"), x - 1, dy + 16, RED);
            if (active) hits.add(new Hit(x - 15, dy - 15, 30, 44, Tap.DELETE));
        }
        galleryButton(g, x, h - FOOT - 64, active);
        recordButton(g, x, h - FOOT - 24, active);
    }

    /** An arrow that points away: send it on. */
    private static void arrow(GuiGraphicsExtractor g, float cx, float cy) {
        Draw.rect(g, cx - 6, cy - 1.5f, 8, 3, INK);
        for (int i = 0; i < 6; i++) Draw.rect(g, cx + 1 + i, cy - 6 + i, 1.2f, 12 - i * 2, INK);
    }

    /** A speech bubble: the comments. */
    private static void bubble(GuiGraphicsExtractor g, float cx, float cy) {
        Draw.roundRect(g, cx - 7, cy - 6, 14, 10, 4, INK);
        for (int i = 0; i < 4; i++) Draw.rect(g, cx - 4, cy + 3 + i, 4 - i, 1.2f, INK);
    }

    /** A small picture frame: pick a video that is already in the Photos app. */
    private void galleryButton(GuiGraphicsExtractor g, float cx, float cy, boolean active) {
        Draw.roundRect(g, cx - 13, cy - 11, 26, 22, 5, 0xFFFFFFFF);
        Draw.roundRect(g, cx - 11.5f, cy - 9.5f, 23, 19, 4, 0xFF000000);
        Draw.circle(g, cx + 4, cy - 3.5f, 2.2f, INK);
        for (int i = 0; i < 6; i++) Draw.rect(g, cx - 9 + i * 1.3f, cy + 7 - i * 1.5f, 14 - i * 2.2f + 2, 1.5f, INK);
        if (active && Relay.loops()) hits.add(new Hit(cx - 15, cy - 13, 30, 26, Tap.GALLERY));
    }

    /** A ring with a red dot and a looping arrow around it: the sign of this app. */
    private void recordButton(GuiGraphicsExtractor g, float cx, float cy, boolean active) {
        Draw.circle(g, cx, cy, 15, 0xFFFFFFFF);
        Draw.circle(g, cx, cy, 12.5f, 0xFF000000);
        Draw.circle(g, cx, cy, 8, RED);
        Draw.rect(g, cx - 3.5f, cy - 1, 7, 2, 0xFFFFFFFF);
        Draw.rect(g, cx - 1, cy - 3.5f, 2, 7, 0xFFFFFFFF);
        if (active) hits.add(new Hit(cx - 17, cy - 17, 34, 34, Tap.RECORD));
    }

    private static void heart(GuiGraphicsExtractor g, float cx, float cy, int color) {
        Draw.circle(g, cx - 3.5f, cy - 3, 4.2f, color);
        Draw.circle(g, cx + 3.5f, cy - 3, 4.2f, color);
        for (int i = 0; i < 8; i++) {
            float half = 7.4f - i * 0.95f;
            Draw.rect(g, cx - half, cy - 2 + i, half * 2, 1, color);
        }
    }

    private static void bin(GuiGraphicsExtractor g, float cx, float cy) {
        Draw.rect(g, cx - 5, cy - 5, 10, 1.5f, INK);
        Draw.rect(g, cx - 2, cy - 7, 4, 2, INK);
        Draw.roundRect(g, cx - 4, cy - 3, 8, 9, 1.5f, INK);
        Draw.rect(g, cx - 1.2f, cy - 1, 0.8f, 5, 0xFF555555);
        Draw.rect(g, cx + 0.5f, cy - 1, 0.8f, 5, 0xFF555555);
    }

    private static void pauseMark(GuiGraphicsExtractor g, float cx, float cy) {
        Draw.circle(g, cx, cy, 20, 0x99000000);
        for (int i = 0; i < 18; i++) {
            float half = (18 - i) * 0.62f;
            Draw.rect(g, cx - 7 + i * 0.8f, cy - half, 0.9f, 2 * half, INK);
        }
    }

    /** The name, how far the loop has played, and the place among the loops, over the picture. */
    private void top(GuiGraphicsExtractor g) {
        int w = Phone.W;
        if (!Relay.loops2()) {
            String title = tr("app.uphone.loops");
            float tw = Draw.font().width(title) + 22;
            Draw.roundRect(g, 8, Phone.STATUS + 4, tw, 16, 8, 0x80000000);
            Draw.circle(g, 17, Phone.STATUS + 12, 3.2f, RED);
            Draw.text(g, title, 25, Phone.STATUS + 8, INK);
        } else if (source == Source.AUTHOR) {
            Draw.text(g, "< " + Draw.fit(PhoneConfig.nameOf(author), w - 60), 12, Phone.STATUS + 8, INK);
            if (page == Page.PLAY) hits.add(new Hit(0, Phone.STATUS, w / 2f, 22, Tap.AUTHOR));
        } else if (source == Source.TAG || source == Source.LINK) {
            Draw.text(g, "< " + Draw.fit(source == Source.TAG ? "#" + tag : title(), w - 60), 12, Phone.STATUS + 8, INK);
            if (page == Page.PLAY) hits.add(new Hit(0, Phone.STATUS, w / 2f, 22, Tap.TAB_ALL));
        } else {
            if (Relay.loops3()) {
                Draw.circle(g, 13, Phone.STATUS + 11, 5, INK);
                Draw.circle(g, 13, Phone.STATUS + 11, 3.5f, 0xFF000000);
                for (int i = 0; i < 4; i++) Draw.rect(g, 16 + i, Phone.STATUS + 14 + i, 1.8f, 1.8f, INK);
                if (page == Page.PLAY) hits.add(new Hit(2, Phone.STATUS, 26, 24, Tap.SEARCH));
            }
            tab(g, tr("uphone.loops.tab_following"), w / 2f - 36, source == Source.FOLLOWING, Tap.TAB_FOLLOWING);
            tab(g, tr("uphone.loops.tab_all"), w / 2f + 36, source == Source.ALL, Tap.TAB_ALL);
            String me = Messenger.me();
            if (me != null) {
                Avatar.over(g, me, w - 24, Phone.STATUS + 4, 16);
                if (page == Page.PLAY) hits.add(new Hit(w - 30, Phone.STATUS, 30, 24, Tap.ME));
            }
        }
        Clip clip = cur.clip;
        if (clip != null && list.size() > 0) {
            long total = Math.max(1, clip.frames.size() * 1000L / clip.fps);
            long played = pausedAt >= 0 ? pausedAt : (System.currentTimeMillis() - clipStart) % total;
            float done = Math.min(1, played / (float) total);
            Draw.rect(g, 0, Phone.STATUS + 1, w, 1.5f, 0x44FFFFFF);
            Draw.rect(g, 0, Phone.STATUS + 1, w * done, 1.5f, YELLOW);
        }
    }

    private void tab(GuiGraphicsExtractor g, String label, float cx, boolean on, Tap tap) {
        String shown = Draw.fit(label, 68);
        Draw.centered(g, shown, cx, Phone.STATUS + 8, on ? INK : DIM);
        if (on) Draw.rect(g, cx - 8, Phone.STATUS + 19, 16, 1.5f, INK);
        if (page == Page.PLAY) hits.add(new Hit(cx - 35, Phone.STATUS, 70, 24, tap));
    }

    /** Notches at the left edge, one for each loop near this one, the one in view long and bright. */
    private void pager(GuiGraphicsExtractor g) {
        if (list.size() < 2) return;
        int from = Math.max(0, Math.min(at - 3, list.size() - 7)), to = Math.min(list.size(), from + 7);
        float y0 = Phone.H / 2f - (to - from) * 6 / 2f;
        for (int i = from; i < to; i++) {
            boolean on = i == at;
            Draw.roundRect(g, 3, y0 + (i - from) * 6, on ? 4 : 2, 3.5f, 1.5f, on ? YELLOW : 0x66FFFFFF);
        }
    }

    private boolean sure(Loop l) {
        return asked == l.id && System.currentTimeMillis() - askedAt < 3000;
    }

    // ---- the form of a new loop ----

    private static int formW() {
        return (int) Math.min(Phone.W, FORM_W);
    }

    private static int formX() {
        return (Phone.W - formW()) / 2;
    }

    private void renderCompose(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, "<", 12, Phone.STATUS + 8, INK);
        Draw.centered(g, tr("uphone.loops.new"), w / 2f, Phone.STATUS + 8, INK);
        Draw.roundRect(g, 12, PREVIEW_Y, w - 24, PREVIEW_H, 10, 0xFF1C1C1E);
        if (preview == null && pending != null) preview = Gallery.of(List.of(pending)).getFirst();
        if (preview != null) {
            Gallery.want(preview);
            if (preview.tex == null) {
                Draw.centered(g, preview.failed ? "✕" : "…", w / 2f, PREVIEW_Y + PREVIEW_H / 2 - 4, DIM);
            } else {
                float k = Math.min((w - 32f) / preview.w, (PREVIEW_H - 8) / preview.h);
                Draw.image(g, preview.tex, (w - preview.w * k) / 2, PREVIEW_Y + (PREVIEW_H - preview.h * k) / 2,
                        preview.w * k, preview.h * k, preview.w, preview.h);
            }
        }
        Draw.centered(g, Draw.fit(tr("uphone.loops.up_to", Clip.LOOP_SECONDS), w - 40), w / 2f, PREVIEW_Y + PREVIEW_H - 14, DIM);
        Draw.centered(g, Draw.fit(tr("uphone.loops.pick_hint"), w - 40), w / 2f, PREVIEW_Y + PREVIEW_H - 26, DIM);
        Draw.roundRect(g, 12, FIELD_Y, w - 24, 26, 13, 0xFFFFFFFF);
        caption.render(g, 22, FIELD_Y + 9, w - 44, 0xFF000000, 0xFFB0B0B5);
        Draw.right(g, caption.value().length() + "/" + LoopsRules.MAX_TEXT, w - 16, FIELD_Y + 31, DIM);
        boolean ready = !posting && Relay.loops();
        if (duetOf != null) {
            Draw.centered(g, Draw.fit(tr("uphone.loops.duet_with", PhoneConfig.nameOf(duetOf.from)), w - 40), w / 2f, PREVIEW_Y + 10, YELLOW);
        }
        if (Relay.loops3()) {
            Draw.roundRect(g, 12, MUSIC_Y, w - 24, 24, 12, 0xFF2A2A2C);
            Draw.centered(g, Draw.fit(music == null ? tr("uphone.loops.music") : "♪ " + music.title(), w - 40), w / 2f, MUSIC_Y + 8, INK);
        }
        float half = (w - 30) / 2f;
        Draw.roundRect(g, 12, POST_Y, half, 26, 13, 0xFF2A2A2C);
        Draw.centered(g, Draw.fit(tr("uphone.loops.retake"), half - 8), 12 + half / 2, POST_Y + 9, INK);
        Draw.roundRect(g, 18 + half, POST_Y, half, 26, 13, ready ? Ui.BLUE : 0xFF555559);
        Draw.centered(g, Draw.fit(tr(posting ? "uphone.loops.posting" : "uphone.loops.post"), half - 8), 18 + half * 1.5f, POST_Y + 9, INK);
    }

    // ---- touch ----

    @Override
    public boolean click(double mx, double my) {
        if (sheet != null) {
            Sheet up = sheet;
            if (!up.click(mx, my) && sheet == up) sheet = null; // unless a row put another in its place
            phone.click();
            return true;
        }
        if (page == Page.FIND) {
            found(find.click(mx, my));
            return true;
        }
        if (page == Page.FILM) {
            clickFilm(mx, my);
            return true;
        }
        if (page == Page.PICK) {
            pressed = true;
            pickMoved = false;
            pressX = mx;
            pressY = my;
            pickStart = pickScroll;
            return true;
        }
        if (page == Page.COMPOSE) {
            int x = formX();
            Ui.column(formW(), () -> clickCompose(mx - x, my));
            return true;
        }
        if (my < Phone.STATUS) return false; // the shade pulls down from there
        if (page == Page.COMMENTS) {
            int x = formX();
            Ui.column(formW(), () -> {
                // A tap above the sheet or on its arrow closes it.
                if (my < SHEET || !comments.click(mx - x, my) && mx - x < 40) back();
            });
            return true;
        }
        if (page == Page.REPORTS) {
            pressed = true;
            pickMoved = false;
            pressX = mx;
            pressY = my;
            return true;
        }
        if (page == Page.PROFILE) {
            pressed = true;
            pickMoved = false;
            pressX = mx;
            pressY = my;
            return true;
        }
        pressed = true;
        dragging = false;
        pressX = mx;
        pressY = my;
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (sheet != null) return;
        if (page == Page.FILM) { // the camera's row of masks
            camera().drag(mx, my);
            return;
        }
        if (pressed && page == Page.PICK) {
            if (Math.abs(my - pressY) > SWIPE_TAP) pickMoved = true;
            if (pickMoved) pickScroll = clampPick(pickStart - (float) (my - pressY));
            return;
        }
        if (pressed && (page == Page.PROFILE || page == Page.REPORTS)) {
            if (Math.abs(my - pressY) > SWIPE_TAP) pickMoved = true;
            if (pickMoved) {
                if (page == Page.PROFILE) profile.scroll((float) (pressY - my));
                else reports.scroll((float) (pressY - my));
                pressY = my;
            }
            return;
        }
        if (!pressed || page != Page.PLAY || list.isEmpty()) return;
        double dy = my - pressY;
        if (!dragging && Math.abs(dy) > SWIPE_TAP && Math.abs(dy) > Math.abs(mx - pressX)) {
            dragging = true;
            target = 0;
        }
        if (!dragging) return;
        float pull = (float) (-dy / Phone.H);
        boolean room = pull > 0 ? at + 1 < list.size() : at > 0;
        slide = Math.max(-1, Math.min(1, room ? pull : pull * 0.2f));
    }

    @Override
    public void release(double mx, double my) {
        if (page == Page.FILM) {
            camera().release(mx, my);
            return;
        }
        if (!pressed) return;
        pressed = false;
        if (page == Page.PICK) {
            if (!pickMoved) pickTap(mx, my);
            return;
        }
        if (page == Page.PROFILE) {
            if (!pickMoved) profileTap(mx, my);
            return;
        }
        if (page == Page.REPORTS) {
            if (!pickMoved) {
                if (!reports.click(mx, my)) back();
                phone.click();
            }
            return;
        }
        if (page != Page.PLAY) return;
        double dx = mx - pressX, dy = my - pressY;
        if (dragging) {
            dragging = false;
            int dir = LoopsRules.swipe(dx, dy);
            boolean room = dir > 0 ? at + 1 < list.size() : dir < 0 && at > 0;
            target = room ? dir : 0;
            if (dir > 0 && !room) {
                if (more && Relay.loops()) say(tr("uphone.loops.loading"));
                else say(tr("uphone.loops.last"));
            }
            return;
        }
        if (Math.hypot(dx, dy) < SWIPE_TAP) tap(pressX, pressY);
    }

    private void tap(double mx, double my) {
        for (Hit h : hits) {
            if (!Draw.inside(mx, my, h.x, h.y, h.w, h.h)) continue;
            press(h);
            phone.click();
            return;
        }
        // A tap on the picture stops the loop, and the next one starts it again.
        Clip clip = cur.clip;
        if (clip == null || slide != 0) return;
        if (pausedAt >= 0) {
            clipStart = System.currentTimeMillis() - pausedAt;
            pausedAt = -1;
        } else {
            pausedAt = (System.currentTimeMillis() - clipStart) % Math.max(1, clip.frames.size() * 1000L / clip.fps);
        }
    }

    private void found(LoopsFind.Done done) {
        if (done == LoopsFind.Done.NONE) return;
        phone.click();
        find.unfocus();
        if (done == LoopsFind.Done.BACK) {
            back();
        } else if (find.music) {
            music = find.track;
            page = findFrom;
        } else {
            tag = find.tag;
            show(Source.TAG);
        }
    }

    private void profileTap(double mx, double my) {
        LoopsProfile.Tap tap = profile.click(mx, my);
        if (tap == LoopsProfile.Tap.NONE) return;
        phone.click();
        switch (tap) {
            case BACK -> back();
            case PLAY -> playProfile(profile.tapped);
            case REPORTS -> {
                page = Page.REPORTS;
                reports.open();
            }
            case FOLLOW -> {
                JsonObject o = Relay.json("loop_follow");
                o.addProperty("nick", profile.nick);
                o.addProperty("on", !profile.following);
                Relay.send(o);
            }
        }
    }

    private void press(Hit h) {
        Loop l = at(at);
        switch (h.tap) {
            case TAB_ALL -> show(Source.ALL);
            case TAB_FOLLOWING -> show(Source.FOLLOWING);
            case ME -> openProfile(Messenger.me());
            case AUTHOR -> openProfile(source == Source.AUTHOR ? author : l == null ? Messenger.me() : l.from);
            case COMMENTS -> {
                if (l == null) return;
                comments.open(l.id, l.from.equalsIgnoreCase(Messenger.me()));
                page = Page.COMMENTS;
            }
            case REPORT -> {
                if (l == null) return;
                if (reportAsked == l.id && System.currentTimeMillis() - reportAskedAt < 3000) {
                    JsonObject o = Relay.json("loop_report");
                    o.addProperty("id", l.id);
                    Relay.send(o); // it goes when the relay has taken the complaint
                    reportAsked = 0;
                } else {
                    reportAsked = l.id;
                    reportAskedAt = System.currentTimeMillis();
                }
            }
            case RECORD -> {
                pending = null;
                releasePreview();
                forgetExtras();
                record();
            }
            case GALLERY -> {
                if (pending == null) forgetExtras();
                openPick();
            }
            case SHARE -> {
                if (l != null) share(l);
            }
            case TAG -> {
                tag = h.word;
                show(Source.TAG);
            }
            case SEARCH -> {
                silence();
                find.open(false);
                page = Page.FIND;
            }
            case LIKE -> {
                long now = System.currentTimeMillis();
                if (l == null || now - likedAt < 400) return;
                likedAt = now;
                JsonObject o = Relay.json("loop_like");
                o.addProperty("id", l.id);
                o.addProperty("on", !l.liked);
                if (!Relay.send(o)) return;
                liking++;
                // Shown at once; the relay's answer brings the true count.
                list.replaceAll(x -> x.id == l.id ? x.like(x.likes + (l.liked ? -1 : 1), !l.liked) : x);
            }
            case DELETE -> {
                if (l == null) return;
                if (sure(l)) {
                    JsonObject o = Relay.json("loop_delete");
                    o.addProperty("id", l.id);
                    Relay.send(o); // it goes when the relay says it is gone
                    asked = 0;
                } else {
                    asked = l.id;
                    askedAt = System.currentTimeMillis();
                }
            }
        }
    }

    /** The camera opens ready to film a loop; what it saves comes back to {@link #recorded}. */
    private void record() {
        if (!Relay.loops()) {
            say(tr("uphone.loops.old_server"));
            return;
        }
        silence();
        camera().embed(phone, this, this::recorded);
        page = Page.FILM;
    }

    private static CameraApp camera() {
        return (CameraApp) Apps.CAMERA;
    }

    // ---- filming, inside the app ----

    private static float musicW() {
        return Math.min(150, Phone.W - 90);
    }

    private void renderFilm(GuiGraphicsExtractor g, double mx, double my) {
        CameraApp camera = camera();
        camera.render(g, mx, my);
        float filmed = camera.filmed();
        // The chosen music plays while the video is being filmed; the video itself only names it.
        if (filmed < 0 || music == null) {
            silenceBacking();
        } else {
            short[] pcm = LoopMusic.get(music.id());
            if (pcm != null && pcm.length > 0) {
                if (backing == null || !backingId.equals(music.id())) {
                    silenceBacking();
                    backing = new Track(pcm);
                    backingId = music.id();
                }
                backing.play(filmed);
            }
        }
        if (filmed >= 0) return;
        if (!camera.busy()) { // the video could not be kept: there is nothing to wait for
            page = Page.PLAY;
            reload();
            return;
        }
        Draw.circle(g, 18, FILM_MUSIC_Y + 8, 10, 0x99000000);
        Draw.centered(g, "<", 18, FILM_MUSIC_Y + 4, INK);
        if (!Relay.loops3()) return;
        float wide = musicW(), x = (Phone.W - wide) / 2f;
        Draw.roundRect(g, x, FILM_MUSIC_Y, wide, 16, 8, music == null ? 0x99000000 : 0xE0FE2C55);
        Draw.centered(g, Draw.fit(music == null ? tr("uphone.loops.music") : "♪ " + music.title(), wide - 12),
                Phone.W / 2f, FILM_MUSIC_Y + 4, INK);
    }

    private void clickFilm(double mx, double my) {
        CameraApp camera = camera();
        if (camera.filmed() < 0) {
            if (Math.hypot(mx - 18, my - FILM_MUSIC_Y - 8) < 14) {
                camera.hidden();
                page = Page.PLAY;
                phone.click();
                reload();
                return;
            }
            if (Relay.loops3() && Draw.inside(mx, my, (Phone.W - musicW()) / 2f, FILM_MUSIC_Y, musicW(), 16)) {
                findFrom = Page.FILM;
                find.open(true);
                page = Page.FIND;
                phone.click();
                return;
            }
        }
        camera.click(mx, my);
    }

    private void silenceBacking() {
        if (backing != null) backing.stop();
        backing = null;
    }

    /** The camera has saved the video; it waits for its words and the post button. */
    private void recorded(Path poster) {
        pending = poster;
        preview = null;
        caption.set("");
        silenceBacking();
        Phone p = Phone.INSTANCE;
        if (p.isOut() && p.app() == this && page == Page.FILM) page = Page.COMPOSE;
        else Banner.notify(this, title(), tr("uphone.loops.ready"));
    }

    private void clickCompose(double mx, double my) {
        int w = Phone.W;
        caption.focus(Draw.inside(mx, my, 12, FIELD_Y, w - 24, 26));
        float half = (w - 30) / 2f;
        if (my < Phone.STATUS + 24) {
            back();
        } else if (Draw.inside(mx, my, 12, PREVIEW_Y, w - 24, PREVIEW_H) && !posting) {
            caption.focus(false);
            openPick();
        } else if (Relay.loops3() && Draw.inside(mx, my, 12, MUSIC_Y, w - 24, 24) && !posting) {
            caption.focus(false);
            findFrom = Page.COMPOSE;
            find.open(true);
            page = Page.FIND;
        } else if (Draw.inside(mx, my, 12, POST_Y, half, 26) && !posting) {
            caption.focus(false);
            pending = null;
            releasePreview();
            record();
            return;
        } else if (Draw.inside(mx, my, 18 + half, POST_Y, half, 26)) {
            post();
        } else {
            return;
        }
        phone.click();
    }

    // ---- the picker: a video that is already in the gallery ----

    private static final float PICK_TOP = Phone.STATUS + 26, PICK_GAP = 4;

    private List<Gallery.Photo> pickable() {
        return Gallery.videos().stream().filter(p -> p.video).toList();
    }

    private float pickCell() {
        return (Phone.W - PICK_GAP * 4) / 3f;
    }

    private float clampPick(float v) {
        int rows = (pickable().size() + 2) / 3;
        float total = rows * (pickCell() + PICK_GAP) + PICK_GAP;
        float room = Phone.H - PICK_TOP;
        return Math.max(0, Math.min(Math.max(0, total - room), v));
    }

    private void openPick() {
        if (!Relay.loops()) {
            say(tr("uphone.loops.old_server"));
            return;
        }
        Gallery.refresh();
        pickScroll = 0;
        page = Page.PICK;
    }

    private void renderPick(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.rect(g, 0, 0, w, Phone.H, 0xFF000000);
        List<Gallery.Photo> vids = pickable();
        float cell = pickCell();
        if (vids.isEmpty()) {
            Draw.centered(g, Draw.fit(tr("uphone.loops.no_videos"), w - 24), w / 2f, 180, DIM);
        }
        pickScroll = clampPick(pickScroll);
        for (int i = 0; i < vids.size(); i++) {
            float x = PICK_GAP + (i % 3) * (cell + PICK_GAP);
            float y = PICK_TOP + PICK_GAP + (i / 3) * (cell + PICK_GAP) - pickScroll;
            if (y + cell < PICK_TOP || y > Phone.H) continue;
            Gallery.Photo p = vids.get(i);
            Gallery.want(p);
            Draw.roundRect(g, x, y, cell, cell, 4, 0xFF1C1C1E);
            if (p.tex != null) {
                float k = Math.min(cell / p.w, cell / p.h);
                Draw.image(g, p.tex, x + (cell - p.w * k) / 2, y + (cell - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
            }
        }
        // The header is drawn over the grid, which scrolls under it.
        Draw.rect(g, 0, 0, w, PICK_TOP, 0xFF000000);
        Draw.text(g, "<", 12, Phone.STATUS + 8, INK);
        Draw.centered(g, tr("uphone.loops.pick"), w / 2f, Phone.STATUS + 8, INK);
    }

    private void pickTap(double mx, double my) {
        if (my < PICK_TOP) {
            if (my >= Phone.STATUS) {
                phone.click();
                back();
            }
            return;
        }
        List<Gallery.Photo> vids = pickable();
        float cell = pickCell();
        for (int i = 0; i < vids.size(); i++) {
            float x = PICK_GAP + (i % 3) * (cell + PICK_GAP);
            float y = PICK_TOP + PICK_GAP + (i / 3) * (cell + PICK_GAP) - pickScroll;
            if (!Draw.inside(mx, my, x, y, cell, cell)) continue;
            phone.click();
            if (pending == null) caption.set("");
            pending = vids.get(i).file;
            preview = null;
            page = Page.COMPOSE;
            return;
        }
    }

    /** Packs the video into its parts off the game's thread, sends them, and then says what is under it. */
    private void post() {
        if (posting || pending == null || !Relay.loops()) return;
        posting = true;
        postingAt = System.currentTimeMillis();
        String sent = nonce = UUID.randomUUID().toString();
        String text = LoopsRules.caption(caption.value());
        Path avi = Gallery.aviOf(pending);
        Clip beside = duetClip;
        long answers = duetOf == null ? 0 : duetOf.id;
        Audius.Track tune = music;
        Frames.WORKER.execute(() -> {
            try {
                Clip.Packed video = Clip.pack(avi, 1, 2, Clip.LOOP_PART, beside, Clip.LOOP_SECONDS);
                Minecraft.getInstance().execute(() -> {
                    if (!sent.equals(nonce) || !posting) return;
                    for (int i = 0; i < video.parts().length; i++) {
                        JsonObject o = Relay.json("feed_part");
                        o.addProperty("nonce", sent);
                        o.addProperty("i", i);
                        o.addProperty("data", Base64.getEncoder().encodeToString(video.parts()[i]));
                        if (!Relay.send(o)) posting = false;
                    }
                    JsonObject o = Relay.json("loop_post");
                    o.addProperty("nonce", sent);
                    o.addProperty("parts", video.parts().length);
                    o.addProperty("text", text);
                    if (answers > 0) o.addProperty("reply", answers);
                    if (tune != null) {
                        JsonObject t = new JsonObject();
                        t.addProperty("id", tune.id());
                        t.addProperty("title", tune.title());
                        t.addProperty("artist", tune.artist());
                        o.add("track", t);
                    }
                    postingAt = System.currentTimeMillis();
                    if (!Relay.send(o)) posting = false;
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not pack the loop {}", avi, e);
                Minecraft.getInstance().execute(() -> {
                    posting = false;
                    say(tr("uphone.loops.error.bad_video"));
                });
            }
        });
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (page == Page.FILM) return camera().scroll(mx, my, amount);
        if (page == Page.PICK) {
            pickScroll = clampPick(pickScroll - (float) amount * 30);
            return true;
        }
        if (sheet != null) return true;
        if (page == Page.FIND) {
            find.scroll((float) -amount * 30);
            return true;
        }
        if (page == Page.PROFILE) {
            profile.scroll((float) -amount * 30);
            return true;
        }
        if (page == Page.REPORTS) {
            reports.scroll((float) -amount * 30);
            return true;
        }
        if (page == Page.COMMENTS) {
            comments.scroll(amount);
            return true;
        }
        if (page != Page.PLAY || list.isEmpty() || slide != 0 || target != 0) return true;
        long now = System.currentTimeMillis();
        if (now - wheelAt < 350) return true;
        wheelAt = now;
        int dir = amount < 0 ? 1 : -1; // the wheel turned towards the player goes on
        if (dir > 0 ? at + 1 < list.size() : at > 0) {
            pausedAt = -1;
            target = dir;
            slide = dir * 0.02f;
        }
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (page == Page.COMMENTS) return comments.key(event);
        if (page == Page.FIND) {
            boolean typed = find.typing();
            found(find.key(event));
            return typed;
        }
        if (page != Page.COMPOSE) return false;
        if (caption.focused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            post();
            return true;
        }
        return caption.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (page == Page.COMMENTS) return comments.chr(event);
        if (page == Page.FIND) return find.chr(event);
        return page == Page.COMPOSE && caption.chr(event);
    }
}
