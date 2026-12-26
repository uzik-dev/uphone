package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Attachments;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * The photo feed: a photo from the gallery with a few words, seen by everyone with the phone, with likes. One's own
 * posts can be deleted, and the seller can delete any. The relay leaves out the posts of those who are blocked and of
 * those who blocked this player. On the open Duo the posts stand in a grid.
 */
public class FeedApp extends App {
    private enum Page {FEED, PICK, COMPOSE, PHOTO, COMMENTS}

    private enum Tap {PHOTO, LIKE, DELETE, COMMENT}

    private static final float ROW_Y = Phone.STATUS + 40, TOP = ROW_Y + Stories.ROW, MARGIN = 10, GAP = 8, HEAD = 22, FOOT = 18, LINE = 10;
    private static final float PICK_Y = 62, FORM_W = 300, PREVIEW_Y = 52, PREVIEW_H = 220, FIELD_Y = 282, POST_Y = 336;
    private static final int MAX_CAPTION = 140, MAX_BYTES = 330_000;
    private static final int RED = 0xFFFF3B30;

    /** A post as the relay gave it; {@code photo} is the id its picture is fetched by, like one of a chat. */
    private record Post(long id, String from, String text, String photo, int w, int h, long ts, int likes, boolean liked,
                        int comments, int video) {
        Post like(int count, boolean mine) {
            return new Post(id, from, text, photo, w, h, ts, count, mine, comments, video);
        }

        Post commented(int count) {
            return new Post(id, from, text, photo, w, h, ts, likes, liked, count, video);
        }
    }

    private record Hit(float x, float y, float w, float h, Post post, Tap tap) {
    }

    private Page page = Page.FEED;
    private final List<Post> posts = new ArrayList<>();
    private boolean more, loaded;
    /** When a page was asked for; 0 once it came. */
    private long askedPageAt;
    private float scroll, scrollMax, pickScroll;
    /** What can be tapped in the feed, as drawn last. */
    private final List<Hit> hits = new ArrayList<>();
    private Gallery.Photo chosen;
    private final TextField caption = new TextField(MAX_CAPTION);
    private boolean posting;
    /** A post of words only, written without choosing a photo. */
    private boolean textOnly;
    private long postingAt;
    /** Likes sent and not answered yet. */
    private int liking;
    private String nonce = "";
    private String note;
    private long noteAt;
    /** The post whose cross was tapped once: a second tap within three seconds deletes it. */
    private long asked;
    private long askedAt;
    private Post viewed; // the photo of the PHOTO page
    private final Zoom zoom = new Zoom();
    private final Comments comments;
    private final Stories stories;
    /** The stories' camera, a swipe to the right of the feed. */
    private final StoryCamera camera;
    /** A finger on the feed: whether it was a tap or a swipe is known when it is let go. */
    private boolean touched;
    private double touchX, touchY;
    /** The photo being picked goes into a story, not into a post. */
    private boolean forStory;
    /** The video of the post on the PHOTO page: its parts put together, and the picture now shown. */
    private final LiveTexture screen = new LiveTexture(UPhone.id("feed_clip"));
    private Clip clip;
    private Track track;
    private boolean clipBroken;
    private volatile boolean decoding;
    private long clipStart;
    private int shownFrame;

    public FeedApp() {
        super("feed");
        comments = new Comments((id, count) -> posts.replaceAll(p -> p.id == id ? p.commented(count) : p));
        stories = new Stories(this::say);
        camera = new StoryCamera(this, stories::post);
        Messenger.HANDLERS.put("feed", this::received);
        Messenger.HANDLERS.put("feed_posted", this::posted);
        Messenger.HANDLERS.put("feed_like", m -> {
            if (liking > 0) liking--;
            long id = m.get("id").getAsLong();
            posts.replaceAll(p -> p.id == id ? p.like(m.get("likes").getAsInt(), m.get("liked").getAsBoolean()) : p);
        });
        Messenger.HANDLERS.put("feed_gone", m -> {
            long id = m.get("id").getAsLong();
            posts.removeIf(p -> p.id == id);
            if (page == Page.PHOTO && viewed != null && viewed.id == id || page == Page.COMMENTS && comments.post() == id) {
                unfocus();
                page = Page.FEED;
            }
        });
        Messenger.HANDLERS.put("feed_error", m -> {
            String code = m.get("code").getAsString();
            // A frame that was dropped for coming too fast does not say which it was: a lost post is left to the time
            // limit, and a like that may be lost has the feed read again, to show what the relay has.
            if (m.has("nonce") && nonce.equals(m.get("nonce").getAsString())) posting = false;
            if (code.equals("slow_down") && liking > 0) reload();
            say(tr("uphone.feed.error." + code));
        });
    }

    private static Post read(JsonObject o) {
        return new Post(o.get("id").getAsLong(), o.get("from").getAsString(), o.get("text").getAsString(),
                o.get("photo").getAsString(), o.get("w").getAsInt(), o.get("h").getAsInt(), o.get("ts").getAsLong(),
                o.get("likes").getAsInt(), o.get("liked").getAsBoolean(),
                o.has("comments") ? o.get("comments").getAsInt() : 0, o.has("video") ? o.get("video").getAsInt() : 0);
    }

    private void received(JsonObject m) {
        long before = m.get("before").getAsLong();
        askedPageAt = 0;
        if (before == 0) posts.clear();
        else if (posts.isEmpty() || posts.getLast().id != before) return; // an answer to a list that has changed
        for (JsonElement e : m.getAsJsonArray("posts")) posts.add(read(e.getAsJsonObject()));
        more = m.get("more").getAsBoolean();
        loaded = true;
    }

    private void posted(JsonObject m) {
        Post post = read(m.getAsJsonObject("post"));
        posts.removeIf(p -> p.id == post.id);
        posts.addFirst(post);
        if (!nonce.equals(m.get("nonce").getAsString())) return;
        posting = false;
        chosen = null;
        textOnly = false;
        caption.set("");
        scroll = 0;
        if (page == Page.COMPOSE) {
            unfocus();
            page = Page.FEED;
        }
        say(tr("uphone.feed.posted"));
    }

    private void say(String text) {
        note = text;
        noteAt = System.currentTimeMillis();
    }

    /** Asks for the posts older than that one, or for the newest with 0. */
    private void load(long before) {
        JsonObject o = Relay.json("feed");
        if (before > 0) o.addProperty("before", before);
        if (Relay.send(o)) askedPageAt = System.currentTimeMillis();
    }

    private void reload() {
        loaded = false;
        askedPageAt = 0;
        liking = 0;
        scroll = 0;
        stories.reload();
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        caption.placeholder = tr("uphone.feed.caption");
        asked = 0;
        if (stories.watching()) stories.close();
        camera.close();
        reload();
    }

    @Override
    public void lineChanged() {
        unfocus();
        silence();
        posts.clear();
        more = posting = false;
        nonce = "";
        viewed = null;
        clip = null;
        screen.clear();
        stories.forget();
        if (page == Page.PHOTO || page == Page.COMMENTS) page = Page.FEED;
        reload();
    }

    @Override
    public void tick() {
        long now = System.currentTimeMillis();
        if (posting && (!Relay.feed() || now - postingAt > 30_000)) {
            posting = false;
            say(tr("uphone.feed.error.failed"));
        }
        // Also after the line came back; asked again when no answer comes.
        if (!Relay.feed()) loaded = false;
        else if (!loaded && now - askedPageAt > 5_000) load(0);
    }

    @Override
    public int background() {
        return dark() ? 0xFF000000 : Ui.GROUP_BG;
    }

    @Override
    public boolean dark() {
        return page == Page.PHOTO || page == Page.FEED && (stories.watching() || camera.isOpen());
    }

    @Override
    public void hidden() {
        unfocus();
        camera.close();
        silence();
    }

    /** The open video's sound stops; it starts again when the video is drawn. */
    private void silence() {
        if (track != null) track.stop();
        track = null;
    }

    @Override
    public void unfocus() {
        caption.focus(false);
        comments.unfocus();
    }

    @Override
    public boolean typing() {
        return caption.focused() || comments.typing();
    }

    @Override
    public boolean back() {
        if (camera.isOpen()) {
            camera.back();
            return true;
        }
        if (page == Page.FEED && stories.watching()) {
            stories.close();
            return true;
        }
        if (page == Page.FEED) return false;
        unfocus();
        silence();
        page = Page.FEED;
        return true;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        switch (page) {
            case FEED -> {
                if (camera.isOpen()) camera.render(g, mx, my);
                else renderFeed(g);
            }
            case PICK -> renderPick(g);
            case COMPOSE -> Ui.column(g, formX(), formW(), () -> renderCompose(g));
            case PHOTO -> renderPhoto(g);
            case COMMENTS -> Ui.column(g, formX(), formW(), () -> comments.render(g));
        }
        if (!dark() && note != null && System.currentTimeMillis() - noteAt < 4000) {
            String shown = Draw.fit(note, Phone.W - 40);
            float w = Draw.font().width(shown) + 20;
            Draw.roundRect(g, (Phone.W - w) / 2, Phone.H - 40, w, 20, 10, 0xE6333336);
            Draw.centered(g, shown, Phone.W / 2f, Phone.H - 34, 0xFFFFFFFF);
        }
    }

    private List<Post> visible() {
        return posts.stream().filter(p -> !Messenger.blocked(p.from) && !Messenger.hidFromMe(p.from)).toList();
    }

    private static int columns() {
        return Ui.broad() ? 3 : 1;
    }

    private static float cardW() {
        return (Phone.W - 2 * MARGIN - (columns() - 1) * GAP) / columns();
    }

    private static float photoH(Post p, float w) {
        if (p.photo.isEmpty()) return 0; // words only
        float h = p.w > 0 && p.h > 0 ? w * p.h / p.w : w * 0.75f;
        return Math.max(w * 0.5f, Math.min(h, Math.min(w * 1.25f, 220)));
    }

    private static List<FormattedCharSequence> wrap(String text, float w) {
        return text.isEmpty() ? List.of() : Draw.font().split(Emoji.styled(text), (int) w - 14);
    }

    private void renderFeed(GuiGraphicsExtractor g) {
        int w = Phone.W;
        if (stories.watching()) {
            stories.render(g);
            return;
        }
        Ui.largeTitle(g, title(), Ui.LABEL);
        hits.clear();
        List<Post> list = visible();
        String status = Relay.status() != Relay.Status.ONLINE ? tr("uphone.feed.offline")
                : !Relay.feed() ? tr("uphone.feed.old_server")
                : !list.isEmpty() ? null
                : loaded && !more ? tr("uphone.feed.empty") : tr("uphone.feed.loading");
        if (Relay.feed()) {
            Draw.circle(g, w - 24, Phone.STATUS + 21, 10, Ui.BLUE);
            Draw.rect(g, w - 29, Phone.STATUS + 20.25f, 10, 1.5f, 0xFFFFFFFF);
            Draw.rect(g, w - 24.75f, Phone.STATUS + 16, 1.5f, 10, 0xFFFFFFFF);
        }
        if (status != null) {
            Draw.centered(g, Draw.fit(status, w - 20), w / 2f, 180, Ui.SECONDARY);
        }
        if (!Relay.feed()) return;
        if (Relay.more()) stories.renderRow(g, ROW_Y);

        float cw = cardW(), bottom = Phone.H - 12;
        float[] used = new float[columns()]; // how far down each column is filled
        Draw.clip(g, 0, (int) TOP, w, (int) bottom);
        for (Post p : list) {
            int col = 0;
            for (int i = 1; i < used.length; i++) if (used[i] < used[col]) col = i;
            float ph = photoH(p, cw);
            List<FormattedCharSequence> lines = wrap(p.text, cw);
            float h = HEAD + ph + FOOT + (lines.isEmpty() ? 0 : lines.size() * LINE + 5);
            float x = MARGIN + col * (cw + GAP), y = TOP + used[col] - scroll;
            used[col] += h + GAP;
            if (y + h < TOP || y > bottom) continue; // photos are fetched only once they are seen
            card(g, p, x, y, cw, ph, h, lines);
        }
        g.disableScissor();

        float total = 0;
        for (float u : used) total = Math.max(total, u);
        scrollMax = Math.max(0, total - (bottom - TOP));
        scroll = Math.min(scroll, scrollMax); // posts went, or the phone was unfolded
        if (loaded && more && !posts.isEmpty() && scroll >= scrollMax - 150 && System.currentTimeMillis() - askedPageAt > 5_000) {
            load(posts.getLast().id);
        }
    }

    private void card(GuiGraphicsExtractor g, Post p, float x, float y, float w, float ph, float h, List<FormattedCharSequence> lines) {
        Draw.roundRect(g, x, y, w, h, Ui.RADIUS, Ui.CELL);
        Avatar.player(g, p.from, x + 7, y + 4, 14, Ui.CELL);
        boolean sure = sure(p);
        float cross = sure ? 70 : 20;
        boolean removable = p.from.equalsIgnoreCase(Messenger.me()) || Shop.seller();
        Draw.text(g, Draw.fit(PhoneConfig.nameOf(p.from), w - 34 - (removable ? cross : 0)), x + 26, y + 7, Ui.LABEL);
        if (removable) {
            if (sure) Draw.right(g, tr("uphone.feed.delete_sure"), x + w - 7, y + 7, RED);
            else Draw.right(g, "✕", x + w - 8, y + 7, Ui.SECONDARY);
            hits.add(new Hit(x + w - cross - 4, y, cross + 4, HEAD, p, Tap.DELETE));
        }

        float py = y + HEAD;
        boolean bare = p.photo.isEmpty();
        if (!bare) Draw.rect(g, x, py, w, ph, Ui.TINT);
        ChatPictures.Picture picture = bare ? null : ChatPictures.get(p.photo);
        if (bare) {
            // no picture: the words stand under the name
        } else if (picture.tex == null) {
            Draw.centered(g, picture.broken ? "✕" : "…", x + w / 2, py + ph / 2 - 4, Ui.SECONDARY);
        } else {
            // cover the box, cutting what sticks out
            float k = Math.max(w / picture.w, ph / picture.h);
            Draw.clip(g, Math.round(x), Math.round(py), Math.round(x + w), Math.round(py + ph));
            Draw.image(g, picture.tex, x + (w - picture.w * k) / 2, py + (ph - picture.h * k) / 2, picture.w * k,
                    picture.h * k, picture.w, picture.h);
            g.disableScissor();
        }
        if (p.video > 0) play(g, x + w / 2, py + ph / 2, 15);
        if (!bare) hits.add(new Hit(x, py, w, ph, p, Tap.PHOTO));

        float fy = py + ph;
        heart(g, x + 14, fy + 9, p.liked ? RED : 0xFFC7C7CC);
        String count = String.valueOf(p.likes);
        Draw.text(g, count, x + 24, fy + 6, p.liked ? RED : Ui.SECONDARY);
        Draw.right(g, when(p.ts), x + w - 8, fy + 6, Ui.SECONDARY);
        hits.add(new Hit(x, fy, 34 + Draw.font().width(count), FOOT, p, Tap.LIKE));
        // A speech bubble and how many comments.
        float bx = x + 40 + Draw.font().width(count);
        Draw.roundRect(g, bx, fy + 4, 12, 9, 4, Ui.SECONDARY);
        Draw.rect(g, bx + 2, fy + 12, 3, 2.5f, Ui.SECONDARY);
        String said = String.valueOf(p.comments);
        Draw.text(g, said, bx + 16, fy + 6, Ui.SECONDARY);
        hits.add(new Hit(bx - 3, fy, 24 + Draw.font().width(said), FOOT, p, Tap.COMMENT));

        float ly = fy + FOOT;
        for (FormattedCharSequence line : lines) {
            g.text(Draw.font(), line, Math.round(x + 8), Math.round(ly), Draw.ink(Ui.LABEL), false);
            ly += LINE;
        }
    }

    /** The round "play" mark over a video. */
    private static void play(GuiGraphicsExtractor g, float cx, float cy, float r) {
        Draw.circle(g, cx, cy, r, 0x99000000);
        for (int i = 0; i < r; i++) {
            float half = (r - i) * 0.55f;
            Draw.rect(g, cx - r * 0.3f + i * 0.8f, cy - half, 0.8f, 2 * half, 0xFFFFFFFF);
        }
    }

    private static void heart(GuiGraphicsExtractor g, float cx, float cy, int color) {
        Draw.circle(g, cx - 2.5f, cy - 2, 3, color);
        Draw.circle(g, cx + 2.5f, cy - 2, 3, color);
        for (int i = 0; i < 6; i++) {
            float half = 5.3f - i;
            Draw.rect(g, cx - half, cy - 1 + i, half * 2, 1, color);
        }
    }

    /** The time of a post from today, else its day. */
    private static String when(long ts) {
        ZonedDateTime t = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault());
        String pattern = t.toLocalDate().equals(LocalDate.now()) ? "HH:mm" : "d MMM";
        return DateTimeFormatter.ofPattern(pattern, Phone.locale()).format(t);
    }

    private boolean sure(Post p) {
        return asked == p.id && System.currentTimeMillis() - askedAt < 3000;
    }

    /** A story takes a photo; a post takes a video too. */
    private List<Gallery.Photo> pickable() {
        return Gallery.photos().stream().filter(p -> !p.gif && (!p.video || !forStory)).toList();
    }

    // The picker's grid: three across on a narrow screen, more where there is room.
    private static int pickCols() {
        return Math.max(3, Phone.W / 65);
    }

    private static float pickW() {
        return (Phone.W - 4f) / pickCols() - 4;
    }

    private static float pickH() {
        return pickW() * 30 / 23;
    }

    private static float pickMax(int count) {
        return Math.max(0, (count + pickCols() - 1) / pickCols() * (pickH() + 4) - (Phone.H - 12 - PICK_Y));
    }

    private void renderPick(GuiGraphicsExtractor g) {
        Draw.text(g, tr("uphone.feed.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        if (!forStory && Relay.plain()) Draw.right(g, tr("uphone.feed.text_only"), Phone.W - 12, Phone.STATUS + 8, Ui.BLUE);
        String title = forStory ? tr("uphone.story.pick", Stories.friends()) : tr("uphone.feed.pick");
        Draw.centered(g, Draw.fit(title, Phone.W - 12), Phone.W / 2f, Phone.STATUS + 22, Ui.LABEL);
        List<Gallery.Photo> list = pickable();
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.feed.no_photos"), Phone.W / 2f, 180, Ui.SECONDARY);
            return;
        }
        int cols = pickCols();
        float cw = pickW(), ch = pickH();
        pickScroll = Math.max(0, Math.min(pickScroll, pickMax(list.size()))); // the width may have changed
        Draw.clip(g, 0, (int) PICK_Y, Phone.W, Phone.H - 12);
        for (int i = 0; i < list.size(); i++) {
            float x = 4 + i % cols * (cw + 4), y = PICK_Y + i / cols * (ch + 4) - pickScroll;
            if (y < PICK_Y - ch || y > Phone.H) continue;
            Gallery.Photo p = list.get(i);
            Gallery.want(p);
            Draw.rect(g, x, y, cw, ch, Ui.TINT);
            if (p.tex == null) continue;
            float k = Math.max(cw / p.w, ch / p.h);
            Draw.clip(g, Math.round(x), Math.round(y), Math.round(x + cw), Math.round(y + ch));
            Draw.image(g, p.tex, x + (cw - p.w * k) / 2, y + (ch - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
            g.disableScissor();
            if (p.video) play(g, x + cw / 2, y + ch / 2, 10);
        }
        g.disableScissor();
    }

    /** The new post is a column in the middle of a wide screen. */
    private static int formW() {
        return (int) Math.min(Phone.W, FORM_W);
    }

    private static int formX() {
        return (Phone.W - formW()) / 2;
    }

    private void renderCompose(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, "<", 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.feed.new"), w / 2f, Phone.STATUS + 8, Ui.LABEL);
        Draw.roundRect(g, 12, PREVIEW_Y, w - 24, PREVIEW_H, 10, Ui.TINT);
        if (chosen == null && textOnly) Draw.centered(g, Draw.fit(tr("uphone.feed.text_only"), w - 40), w / 2f, PREVIEW_Y + PREVIEW_H / 2 - 4, Ui.SECONDARY);
        if (chosen != null) {
            Gallery.want(chosen);
            if (chosen.tex == null) {
                Draw.centered(g, chosen.failed ? "✕" : "…", w / 2f, PREVIEW_Y + PREVIEW_H / 2 - 4, Ui.SECONDARY);
            } else {
                float k = Math.min((w - 32f) / chosen.w, (PREVIEW_H - 8) / chosen.h);
                Draw.image(g, chosen.tex, (w - chosen.w * k) / 2, PREVIEW_Y + (PREVIEW_H - chosen.h * k) / 2,
                        chosen.w * k, chosen.h * k, chosen.w, chosen.h);
                if (chosen.video) {
                    play(g, w / 2f, PREVIEW_Y + PREVIEW_H / 2, 16);
                    Draw.centered(g, tr("uphone.feed.video_note", Clip.SECONDS), w / 2f, PREVIEW_Y + PREVIEW_H - 14, Ui.SECONDARY);
                }
            }
        }
        Draw.roundRect(g, 12, FIELD_Y, w - 24, 26, 13, 0xFFFFFFFF);
        caption.render(g, 22, FIELD_Y + 9, w - 44, Ui.LABEL, 0xFFB0B0B5);
        Draw.right(g, caption.value().length() + "/" + MAX_CAPTION, w - 16, FIELD_Y + 31, Ui.SECONDARY);
        boolean ready = !posting && (chosen != null || textOnly && !caption.value().isBlank()) && Relay.feed();
        Draw.roundRect(g, 12, POST_Y, w - 24, 26, 13, ready ? Ui.BLUE : 0xFFC7C7CC);
        Draw.centered(g, tr(posting ? "uphone.feed.posting" : "uphone.feed.post"), w / 2f, POST_Y + 9, 0xFFFFFFFF);
        if (chosen == null || !chosen.video) return;
        PhoneConfig cfg = PhoneConfig.get();
        for (int row = 0; row < 2; row++) {
            float y = POST_Y + 32 + row * 17;
            Draw.text(g, Draw.fit(tr(row == 0 ? "uphone.feed.clip_quality" : "uphone.feed.clip_size"), 56), 12, y + 3, Ui.SECONDARY);
            float each = (w - 80) / 3f;
            for (int i = 0; i < 3; i++) {
                boolean on = (row == 0 ? cfg.clipQuality : cfg.clipSize) == i;
                Draw.roundRect(g, 70 + i * each, y, each - 2, 14, 7, on ? Ui.BLUE : Ui.TINT);
                Draw.centered(g, Draw.fit(tr("uphone.feed.clip." + row + "." + i), each - 4), 70 + i * each + each / 2 - 1, y + 3,
                        on ? 0xFFFFFFFF : Ui.LABEL);
            }
        }
    }

    private void renderPhoto(GuiGraphicsExtractor g) {
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xFF000000);
        ChatPictures.Picture p = ChatPictures.get(viewed.photo);
        boolean moving = viewed.video > 0 && renderClip(g);
        if (!moving && p.tex != null) {
            zoom.draw(g, p.tex, p.w, p.h, 0, Phone.STATUS + 24, Phone.W, Phone.H - 2 * (Phone.STATUS + 24));
            if (viewed.video > 0) {
                Draw.centered(g, tr(clipBroken ? "uphone.feed.video_broken" : "uphone.feed.loading"), Phone.W / 2f, Phone.H - 70, 0xFFAAAAAA);
            }
        }
        Draw.text(g, "<", 12, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(viewed.from), Phone.W - 60), Phone.W / 2f, Phone.STATUS + 8, 0xFFFFFFFF);
        float y = Phone.H - Phone.STATUS - 20;
        List<FormattedCharSequence> lines = wrap(viewed.text, Phone.W - 6);
        for (int i = 0; i < Math.min(3, lines.size()); i++) {
            g.text(Draw.font(), lines.get(i), 10, Math.round(y + i * LINE), 0xFFFFFFFF, false);
        }
    }

    /** Plays the post's video over and over; false while it is not here yet. */
    private boolean renderClip(GuiGraphicsExtractor g) {
        if (clip == null && !clipBroken) {
            byte[][] parts = new byte[Math.min(viewed.video, Clip.PARTS)][];
            boolean all = true;
            for (int i = 0; i < parts.length; i++) {
                String id = "f-v" + viewed.id + "." + i;
                parts[i] = Attachments.get(id);
                if (parts[i] == null) all = false;
                if (Attachments.gone(id)) clipBroken = true;
            }
            if (all) {
                try {
                    clip = Clip.read(parts);
                    clipStart = System.currentTimeMillis();
                    shownFrame = -1;
                } catch (IOException e) {
                    clipBroken = true;
                }
            }
        }
        if (clip == null) return false;
        long played = (System.currentTimeMillis() - clipStart) % (clip.frames.size() * 1000L / clip.fps);
        if (clip.sound != null) {
            if (track == null) track = new Track(clip.sound);
            track.play(played / 1000.0);
        }
        int frame = (int) (played * clip.fps / 1000 % clip.frames.size());
        if (frame != shownFrame && !decoding) {
            decoding = true;
            shownFrame = frame;
            byte[] jpeg = clip.frames.get(frame);
            Frames.WORKER.execute(() -> {
                try {
                    screen.offer(Frames.decodeRemote(jpeg, 640));
                } catch (IOException | RuntimeException e) {
                    UPhone.LOG.debug("Bad picture in a video", e);
                }
                decoding = false;
            });
        }
        if (!screen.ready()) return false;
        float top = Phone.STATUS + 24, h = Phone.H - 2 * top;
        float k = Math.min(Phone.W / (float) screen.width(), h / screen.height());
        Draw.image(g, screen.id, (Phone.W - screen.width() * k) / 2, top + (h - screen.height() * k) / 2,
                screen.width() * k, screen.height() * k, screen.width(), screen.height());
        return true;
    }

    // ---- taps ----

    @Override
    public boolean click(double mx, double my) {
        switch (page) {
            case FEED -> {
                if (camera.isOpen()) camera.press(mx, my);
                else if (stories.watching()) return clickFeed(mx, my);
                else {
                    touched = true;
                    touchX = mx;
                    touchY = my;
                }
            }
            case PICK -> clickPick(mx, my);
            case COMPOSE -> {
                int x = formX();
                Ui.column(formW(), () -> clickCompose(mx - x, my));
            }
            case COMMENTS -> {
                int x = formX();
                Ui.column(formW(), () -> {
                    if (!comments.click(mx - x, my) && my >= Phone.STATUS && mx - x < 60) back();
                });
                phone.click();
            }
            case PHOTO -> {
                if (my < Phone.STATUS + 24) {
                    back();
                    phone.click();
                } else {
                    zoom.press(mx, my);
                }
            }
        }
        return true;
    }

    private boolean clickFeed(double mx, double my) {
        if (stories.watching()) {
            stories.click(mx, my);
            phone.click();
            return true;
        }
        if (!Relay.feed()) return false;
        if (my >= ROW_Y && my < TOP && Relay.more()) {
            if (stories.clickRow(mx)) {
                forStory = true;
                pickScroll = 0;
                Gallery.refresh();
                page = Page.PICK;
            }
            phone.click();
            return true;
        }
        if (my < TOP) {
            if (my < Phone.STATUS) return false;
            if (mx > Phone.W - 40) {
                forStory = false;
                pickScroll = 0;
                Gallery.refresh();
                page = Page.PICK;
            } else {
                reload(); // a tap on the title: back to the top, read anew
            }
            phone.click();
            return true;
        }
        if (my >= Phone.H - 12) return false;
        for (Hit h : hits) {
            if (!Draw.inside(mx, my, h.x, h.y, h.w, h.h)) continue;
            tap(h);
            phone.click();
            return true;
        }
        return false;
    }

    private void tap(Hit h) {
        Post p = h.post;
        switch (h.tap) {
            case PHOTO -> {
                viewed = p;
                zoom.reset();
                clip = null;
                silence();
                clipBroken = false;
                screen.clear();
                page = Page.PHOTO;
            }
            case COMMENT -> {
                if (!Relay.more()) return;
                comments.open(p.id, p.from.equalsIgnoreCase(Messenger.me()));
                page = Page.COMMENTS;
            }
            case LIKE -> {
                JsonObject o = Relay.json("feed_like");
                o.addProperty("id", p.id);
                o.addProperty("on", !p.liked);
                if (!Relay.send(o)) return;
                liking++;
                // Shown at once; the relay's answer brings the true count.
                posts.replaceAll(x -> x.id == p.id ? x.like(x.likes + (p.liked ? -1 : 1), !p.liked) : x);
            }
            case DELETE -> {
                if (sure(p)) {
                    JsonObject o = Relay.json("feed_delete");
                    o.addProperty("id", p.id);
                    Relay.send(o); // the card goes when the relay says it is gone
                    asked = 0;
                } else {
                    asked = p.id;
                    askedAt = System.currentTimeMillis();
                }
            }
        }
    }

    private void clickPick(double mx, double my) {
        if (my < PICK_Y) {
            if (!forStory && Relay.plain() && mx > Phone.W - 90 && my < Phone.STATUS + 20) {
                chosen = null;
                textOnly = true;
                page = Page.COMPOSE;
                phone.click();
                return;
            }
            if (mx < 70 || my < Phone.STATUS + 20) back();
            phone.click();
            return;
        }
        List<Gallery.Photo> list = pickable();
        int cols = pickCols();
        int col = (int) ((mx - 4) / (pickW() + 4)), row = (int) ((my - PICK_Y + pickScroll) / (pickH() + 4));
        int i = row * cols + col;
        if (col < 0 || col >= cols || i < 0 || i >= list.size()) return;
        if (forStory) {
            stories.post(list.get(i).file);
            page = Page.FEED;
            phone.click();
            return;
        }
        chosen = list.get(i);
        textOnly = false;
        page = Page.COMPOSE;
        phone.click();
    }

    private void clickCompose(double mx, double my) {
        int w = Phone.W;
        caption.focus(Draw.inside(mx, my, 12, FIELD_Y, w - 24, 26));
        if (my < Phone.STATUS + 24) {
            back();
        } else if (Draw.inside(mx, my, 12, PREVIEW_Y, w - 24, PREVIEW_H)) {
            pickScroll = 0;
            Gallery.refresh();
            page = Page.PICK; // another photo; the words stay
        } else if (Draw.inside(mx, my, 12, POST_Y, w - 24, 26)) {
            post();
        } else if (chosen != null && chosen.video && my >= POST_Y + 32 && my < POST_Y + 66 && mx >= 70 && mx < w - 10) {
            PhoneConfig cfg = PhoneConfig.get();
            int i = Math.min(2, (int) ((mx - 70) / ((w - 80) / 3f)));
            if (my < POST_Y + 49) cfg.clipQuality = i;
            else cfg.clipSize = i;
            cfg.save();
        } else {
            return;
        }
        phone.click();
    }

    /** Shrinks the photo to a size the relay takes and posts it with the caption. */
    private void post() {
        if (posting || !Relay.feed() || chosen == null && !(textOnly && !caption.value().isBlank())) return;
        posting = true;
        postingAt = System.currentTimeMillis();
        String sent = nonce = UUID.randomUUID().toString();
        String text = caption.value().strip();
        if (chosen == null) { // words only
            JsonObject o = Relay.json("feed_post");
            o.addProperty("text", text);
            o.addProperty("nonce", sent);
            if (!Relay.send(o)) posting = false;
            return;
        }
        Path file = chosen.file;
        if (chosen.video) {
            postVideo(Gallery.aviOf(file), text, sent);
            return;
        }
        Frames.WORKER.execute(() -> {
            try (NativeImage img = Frames.decode(Files.readAllBytes(file), 960)) {
                float quality = 0.85f;
                byte[] jpeg = Frames.jpeg(img, quality);
                while (jpeg.length > 250_000 && quality > 0.3f) jpeg = Frames.jpeg(img, quality -= 0.15f);
                if (jpeg.length > MAX_BYTES) throw new IOException("still too large");
                byte[] data = jpeg;
                int w = img.getWidth(), h = img.getHeight();
                Minecraft.getInstance().execute(() -> {
                    if (!sent.equals(nonce)) return; // the line has changed meanwhile
                    JsonObject o = Relay.json("feed_post");
                    o.addProperty("text", text);
                    o.addProperty("data", Base64.getEncoder().encodeToString(data));
                    o.addProperty("w", w);
                    o.addProperty("h", h);
                    o.addProperty("nonce", sent);
                    if (!Relay.send(o)) posting = false;
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not post the photo {}", file, e);
                Minecraft.getInstance().execute(() -> {
                    posting = false;
                    say(tr("uphone.feed.error.bad_photo"));
                });
            }
        });
    }

    /** The video goes ahead in parts; the post then names how many there are. */
    private void postVideo(Path avi, String text, String sent) {
        if (!Relay.more()) {
            posting = false;
            say(tr("uphone.feed.old_server"));
            return;
        }
        Frames.WORKER.execute(() -> {
            try {
                Clip.Packed video = Clip.pack(avi, PhoneConfig.get().clipQuality, PhoneConfig.get().clipSize);
                Minecraft.getInstance().execute(() -> {
                    if (!sent.equals(nonce)) return;
                    for (int i = 0; i < video.parts().length; i++) {
                        JsonObject o = Relay.json("feed_part");
                        o.addProperty("nonce", sent);
                        o.addProperty("i", i);
                        o.addProperty("data", Base64.getEncoder().encodeToString(video.parts()[i]));
                        if (!Relay.send(o)) posting = false;
                    }
                    JsonObject o = Relay.json("feed_post");
                    o.addProperty("text", text);
                    o.addProperty("data", Base64.getEncoder().encodeToString(video.poster()));
                    o.addProperty("w", video.width());
                    o.addProperty("h", video.height());
                    o.addProperty("video", video.parts().length);
                    o.addProperty("nonce", sent);
                    postingAt = System.currentTimeMillis();
                    if (!Relay.send(o)) posting = false;
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not post the video {}", avi, e);
                Minecraft.getInstance().execute(() -> {
                    posting = false;
                    say(tr("uphone.feed.error.bad_video"));
                });
            }
        });
    }

    @Override
    public void drag(double mx, double my) {
        if (page == Page.PHOTO) zoom.drag(mx, my);
        else if (page == Page.FEED && camera.isOpen()) camera.drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        boolean was = touched;
        touched = false;
        if (page == Page.PHOTO) {
            zoom.release(mx, my);
        } else if (page == Page.FEED && camera.isOpen()) {
            camera.release(mx, my);
        } else if (page == Page.FEED && was) {
            double dx = mx - touchX, dy = my - touchY;
            if (dx > 50 && dx > Math.abs(dy) * 1.5) camera.open(phone);
            else if (Math.hypot(dx, dy) < 8) clickFeed(touchX, touchY);
        }
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        switch (page) {
            case FEED -> {
                if (camera.isOpen()) camera.wheel(amount);
                else if (my >= ROW_Y && my < TOP) stories.slide(amount);
                else scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 24));
            }
            case COMMENTS -> comments.scroll(amount);
            case PICK -> pickScroll = Math.max(0, Math.min(pickMax(pickable().size()), pickScroll - (float) amount * 24));
            case PHOTO -> zoom.wheel(mx, my, amount);
            case COMPOSE -> {
            }
        }
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (page == Page.COMMENTS) return comments.key(event);
        if (caption.focused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            post();
            return true;
        }
        return caption.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return page == Page.COMMENTS ? comments.chr(event) : caption.chr(event);
    }
}
