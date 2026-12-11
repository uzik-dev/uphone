package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.video.Frames;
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
    private enum Page {FEED, PICK, COMPOSE, PHOTO}

    private enum Tap {PHOTO, LIKE, DELETE}

    private static final float TOP = Phone.STATUS + 40, MARGIN = 10, GAP = 8, HEAD = 22, FOOT = 18, LINE = 10;
    private static final float PICK_Y = 62, FORM_W = 300, PREVIEW_Y = 52, PREVIEW_H = 220, FIELD_Y = 282, POST_Y = 336;
    private static final int MAX_CAPTION = 140, MAX_BYTES = 330_000;
    private static final int RED = 0xFFFF3B30;

    /** A post as the relay gave it; {@code photo} is the id its picture is fetched by, like one of a chat. */
    private record Post(long id, String from, String text, String photo, int w, int h, long ts, int likes, boolean liked) {
        Post like(int count, boolean mine) {
            return new Post(id, from, text, photo, w, h, ts, count, mine);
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

    public FeedApp() {
        super("feed");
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
            if (page == Page.PHOTO && viewed != null && viewed.id == id) page = Page.FEED;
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
                o.get("likes").getAsInt(), o.get("liked").getAsBoolean());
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
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        caption.placeholder = tr("uphone.feed.caption");
        asked = 0;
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
        return page == Page.PHOTO ? 0xFF000000 : Ui.GROUP_BG;
    }

    @Override
    public boolean dark() {
        return page == Page.PHOTO;
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public void unfocus() {
        caption.focus(false);
    }

    @Override
    public boolean typing() {
        return caption.focused();
    }

    @Override
    public boolean back() {
        if (page == Page.FEED) return false;
        unfocus();
        page = Page.FEED;
        return true;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        switch (page) {
            case FEED -> renderFeed(g);
            case PICK -> renderPick(g);
            case COMPOSE -> Ui.column(g, formX(), formW(), () -> renderCompose(g));
            case PHOTO -> renderPhoto(g);
        }
        if (page != Page.PHOTO && note != null && System.currentTimeMillis() - noteAt < 4000) {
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
        float h = p.w > 0 && p.h > 0 ? w * p.h / p.w : w * 0.75f;
        return Math.max(w * 0.5f, Math.min(h, Math.min(w * 1.25f, 220)));
    }

    private static List<FormattedCharSequence> wrap(String text, float w) {
        return text.isEmpty() ? List.of() : Draw.font().split(Emoji.styled(text), (int) w - 14);
    }

    private void renderFeed(GuiGraphicsExtractor g) {
        int w = Phone.W;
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

        float cw = cardW(), bottom = Phone.H - 12;
        float[] used = new float[columns()]; // how far down each column is filled
        g.enableScissor(0, (int) TOP, w, (int) bottom);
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
        Draw.roundRect(g, x, y, w, h, 10, Ui.CELL);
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
        Draw.rect(g, x, py, w, ph, 0xFFE5E5EA);
        ChatPictures.Picture picture = ChatPictures.get(p.photo);
        if (picture.tex == null) {
            Draw.centered(g, picture.broken ? "✕" : "…", x + w / 2, py + ph / 2 - 4, Ui.SECONDARY);
        } else {
            // cover the box, cutting what sticks out
            float k = Math.max(w / picture.w, ph / picture.h);
            g.enableScissor(Math.round(x), Math.round(py), Math.round(x + w), Math.round(py + ph));
            Draw.image(g, picture.tex, x + (w - picture.w * k) / 2, py + (ph - picture.h * k) / 2, picture.w * k,
                    picture.h * k, picture.w, picture.h);
            g.disableScissor();
        }
        hits.add(new Hit(x, py, w, ph, p, Tap.PHOTO));

        float fy = py + ph;
        heart(g, x + 14, fy + 9, p.liked ? RED : 0xFFC7C7CC);
        String count = String.valueOf(p.likes);
        Draw.text(g, count, x + 24, fy + 6, p.liked ? RED : Ui.SECONDARY);
        Draw.right(g, when(p.ts), x + w - 8, fy + 6, Ui.SECONDARY);
        hits.add(new Hit(x, fy, 34 + Draw.font().width(count), FOOT, p, Tap.LIKE));

        float ly = fy + FOOT;
        for (FormattedCharSequence line : lines) {
            g.text(Draw.font(), line, Math.round(x + 8), Math.round(ly), Ui.LABEL, false);
            ly += LINE;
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

    private static List<Gallery.Photo> pickable() {
        return Gallery.photos().stream().filter(p -> !p.video && !p.gif).toList();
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
        Draw.centered(g, tr("uphone.feed.pick"), Phone.W / 2f, Phone.STATUS + 22, Ui.LABEL);
        List<Gallery.Photo> list = pickable();
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.feed.no_photos"), Phone.W / 2f, 180, Ui.SECONDARY);
            return;
        }
        int cols = pickCols();
        float cw = pickW(), ch = pickH();
        pickScroll = Math.max(0, Math.min(pickScroll, pickMax(list.size()))); // the width may have changed
        g.enableScissor(0, (int) PICK_Y, Phone.W, Phone.H - 12);
        for (int i = 0; i < list.size(); i++) {
            float x = 4 + i % cols * (cw + 4), y = PICK_Y + i / cols * (ch + 4) - pickScroll;
            if (y < PICK_Y - ch || y > Phone.H) continue;
            Gallery.Photo p = list.get(i);
            Gallery.want(p);
            Draw.rect(g, x, y, cw, ch, 0xFFE5E5EA);
            if (p.tex == null) continue;
            float k = Math.max(cw / p.w, ch / p.h);
            g.enableScissor(Math.round(x), Math.round(y), Math.round(x + cw), Math.round(y + ch));
            Draw.image(g, p.tex, x + (cw - p.w * k) / 2, y + (ch - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
            g.disableScissor();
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
        Draw.roundRect(g, 12, PREVIEW_Y, w - 24, PREVIEW_H, 10, 0xFFE5E5EA);
        if (chosen != null) {
            Gallery.want(chosen);
            if (chosen.tex == null) {
                Draw.centered(g, chosen.failed ? "✕" : "…", w / 2f, PREVIEW_Y + PREVIEW_H / 2 - 4, Ui.SECONDARY);
            } else {
                float k = Math.min((w - 32f) / chosen.w, (PREVIEW_H - 8) / chosen.h);
                Draw.image(g, chosen.tex, (w - chosen.w * k) / 2, PREVIEW_Y + (PREVIEW_H - chosen.h * k) / 2,
                        chosen.w * k, chosen.h * k, chosen.w, chosen.h);
            }
        }
        Draw.roundRect(g, 12, FIELD_Y, w - 24, 26, 13, 0xFFFFFFFF);
        caption.render(g, 22, FIELD_Y + 9, w - 44, Ui.LABEL, 0xFFB0B0B5);
        Draw.right(g, caption.value().length() + "/" + MAX_CAPTION, w - 16, FIELD_Y + 31, Ui.SECONDARY);
        boolean ready = !posting && chosen != null && Relay.feed();
        Draw.roundRect(g, 12, POST_Y, w - 24, 26, 13, ready ? Ui.BLUE : 0xFFC7C7CC);
        Draw.centered(g, tr(posting ? "uphone.feed.posting" : "uphone.feed.post"), w / 2f, POST_Y + 9, 0xFFFFFFFF);
    }

    private void renderPhoto(GuiGraphicsExtractor g) {
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xFF000000);
        ChatPictures.Picture p = ChatPictures.get(viewed.photo);
        if (p.tex != null) {
            zoom.draw(g, p.tex, p.w, p.h, 0, Phone.STATUS + 24, Phone.W, Phone.H - 2 * (Phone.STATUS + 24));
        }
        Draw.text(g, "<", 12, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(viewed.from), Phone.W - 60), Phone.W / 2f, Phone.STATUS + 8, 0xFFFFFFFF);
        float y = Phone.H - Phone.STATUS - 20;
        List<FormattedCharSequence> lines = wrap(viewed.text, Phone.W - 6);
        for (int i = 0; i < Math.min(3, lines.size()); i++) {
            g.text(Draw.font(), lines.get(i), 10, Math.round(y + i * LINE), 0xFFFFFFFF, false);
        }
    }

    // ---- taps ----

    @Override
    public boolean click(double mx, double my) {
        switch (page) {
            case FEED -> {
                return clickFeed(mx, my);
            }
            case PICK -> clickPick(mx, my);
            case COMPOSE -> {
                int x = formX();
                Ui.column(formW(), () -> clickCompose(mx - x, my));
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
        if (!Relay.feed()) return false;
        if (my < TOP) {
            if (my < Phone.STATUS) return false;
            if (mx > Phone.W - 40) {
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
                page = Page.PHOTO;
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
            if (mx < 70 || my < Phone.STATUS + 20) back();
            phone.click();
            return;
        }
        List<Gallery.Photo> list = pickable();
        int cols = pickCols();
        int col = (int) ((mx - 4) / (pickW() + 4)), row = (int) ((my - PICK_Y + pickScroll) / (pickH() + 4));
        int i = row * cols + col;
        if (col < 0 || col >= cols || i < 0 || i >= list.size()) return;
        chosen = list.get(i);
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
        } else {
            return;
        }
        phone.click();
    }

    /** Shrinks the photo to a size the relay takes and posts it with the caption. */
    private void post() {
        if (chosen == null || posting || !Relay.feed()) return;
        posting = true;
        postingAt = System.currentTimeMillis();
        String sent = nonce = UUID.randomUUID().toString();
        Path file = chosen.file;
        String text = caption.value().strip();
        Frames.WORKER.execute(() -> {
            try (NativeImage img = Frames.decode(Files.readAllBytes(file), 960)) {
                float quality = 0.85f;
                byte[] jpeg = Frames.jpeg(img, quality);
                while (jpeg.length > 250_000 && quality > 0.3f) jpeg = Frames.jpeg(img, quality -= 0.15f);
                if (jpeg.length > MAX_BYTES) throw new IOException("still too large");
                byte[] data = jpeg;
                int w = img.getWidth(), h = img.getHeight();
                Minecraft.getInstance().execute(() -> {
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

    @Override
    public void drag(double mx, double my) {
        if (page == Page.PHOTO) zoom.drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        if (page == Page.PHOTO) zoom.release(mx, my);
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        switch (page) {
            case FEED -> scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 24));
            case PICK -> pickScroll = Math.max(0, Math.min(pickMax(pickable().size()), pickScroll - (float) amount * 24));
            case PHOTO -> zoom.wheel(mx, my, amount);
            case COMPOSE -> {
            }
        }
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (caption.focused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            post();
            return true;
        }
        return caption.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return caption.chr(event);
    }
}
