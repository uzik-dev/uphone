package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Stories on top of the feed: a photo for a day, shown only to the players in one's Contacts. The row of circles, and
 * the full screen they open into.
 */
final class Stories {
    static final float ROW = 52;
    private static final float CELL = 46;
    private static final long SHOW_MS = 6000;

    private record Story(long id, String from, int w, int h, long ts, boolean seen, int views) {
    }

    private List<Story> all = new ArrayList<>();
    private long askedAt;
    private float slide, slideMax;
    /** Told what to say, as the feed's short note. */
    private final Consumer<String> say;
    /** The stories of one player being watched, and where we are in them. */
    private List<Story> watching = List.of();
    private int at;
    private long since;

    Stories(Consumer<String> say) {
        this.say = say;
        Messenger.HANDLERS.put("stories", m -> {
            List<Story> read = new ArrayList<>();
            for (JsonElement e : m.getAsJsonArray("list")) {
                JsonObject s = e.getAsJsonObject();
                read.add(new Story(s.get("id").getAsLong(), s.get("from").getAsString(), s.get("w").getAsInt(),
                        s.get("h").getAsInt(), s.get("ts").getAsLong(), s.get("seen").getAsBoolean(), s.get("views").getAsInt()));
            }
            all = read;
        });
        Messenger.HANDLERS.put("story_error", m -> say.accept(I18n.get("uphone.story.error." + m.get("code").getAsString())));
    }

    /** Another line: these stories are not there. */
    void forget() {
        all = new ArrayList<>();
        watching = List.of();
        reload();
    }

    void reload() {
        askedAt = 0;
    }

    private static boolean mine(Story s) {
        return s.from.equalsIgnoreCase(Messenger.me());
    }

    /** By author, one's own first, then those with something new. */
    private Map<String, List<Story>> authors() {
        Map<String, List<Story>> map = new LinkedHashMap<>();
        all.stream().filter(s -> !Messenger.blocked(s.from) && !Messenger.hidFromMe(s.from))
                .sorted((a, b) -> Boolean.compare(!mine(a), !mine(b)) != 0 ? Boolean.compare(!mine(a), !mine(b))
                        : Boolean.compare(a.seen, b.seen))
                .forEach(s -> map.computeIfAbsent(s.from.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(s));
        map.values().forEach(l -> l.sort((a, b) -> Long.compare(a.id, b.id)));
        return map;
    }

    void renderRow(GuiGraphicsExtractor g, float y) {
        if (System.currentTimeMillis() - askedAt > 20_000 && Relay.send(Relay.json("story_list"))) askedAt = System.currentTimeMillis();
        int w = Phone.W;
        Draw.clip(g, 0, (int) y, w, (int) (y + ROW));
        float x = 10 - slide;
        circle(g, x, y, Messenger.me(), Ui.BLUE);
        Draw.circle(g, x + 30, y + 26, 7, Ui.BLUE);
        Draw.centered(g, "+", x + 30.5f, y + 22, 0xFFFFFFFF);
        name(g, x, y, I18n.get("uphone.story.add"));
        x += CELL;
        for (List<Story> of : authors().values()) {
            boolean fresh = of.stream().anyMatch(s -> !s.seen);
            circle(g, x, y, of.getFirst().from, mine(of.getFirst()) ? 0xFF34C759 : fresh ? 0xFFFF2D55 : 0xFFC7C7CC);
            name(g, x, y, mine(of.getFirst()) ? I18n.get("uphone.story.yours") : PhoneConfig.nameOf(of.getFirst().from));
            x += CELL;
        }
        g.disableScissor();
        slideMax = Math.max(0, x + slide - w + 6);
        slide = Math.min(slide, slideMax);
    }

    private static void circle(GuiGraphicsExtractor g, float x, float y, String nick, int ring) {
        Draw.circle(g, x + 18, y + 18, 17, ring);
        Draw.circle(g, x + 18, y + 18, 15, Ui.GROUP_BG);
        Avatar.player(g, nick, x + 5, y + 5, 26, Ui.GROUP_BG);
    }

    private static void name(GuiGraphicsExtractor g, float x, float y, String text) {
        Draw.centered(g, Draw.fit(text, CELL - 2), x + 18, y + 39, Ui.SECONDARY);
    }

    void slide(double amount) {
        slide = Math.max(0, Math.min(slideMax, slide - (float) amount * 24));
    }

    /** A tap on the row: true when one's own "+" was tapped; else it may start watching. */
    boolean clickRow(double mx) {
        int i = (int) ((mx - 8 + slide) / CELL);
        if (i == 0) return true;
        List<List<Story>> list = new ArrayList<>(authors().values());
        if (i - 1 >= 0 && i - 1 < list.size()) {
            watching = list.get(i - 1);
            at = 0;
            while (at < watching.size() - 1 && watching.get(at).seen) at++;
            show();
        }
        return false;
    }

    boolean watching() {
        return !watching.isEmpty();
    }

    void close() {
        watching = List.of();
        reload();
    }

    private void show() {
        since = System.currentTimeMillis();
        Story s = watching.get(at);
        if (!mine(s) && !s.seen) {
            JsonObject o = Relay.json("story_see");
            o.addProperty("id", s.id);
            Relay.send(o);
        }
    }

    private void next(int by) {
        at += by;
        if (at >= watching.size()) close();
        else {
            at = Math.max(0, at);
            show();
        }
    }

    void render(GuiGraphicsExtractor g) {
        int w = Phone.W, h = Phone.H;
        Story s = watching.get(at);
        Draw.rect(g, 0, 0, w, h, 0xFF000000);
        ChatPictures.Picture p = ChatPictures.get("f-s" + s.id);
        if (p.tex != null) {
            float k = Math.min(w / (float) p.w, (h - 90f) / p.h);
            Draw.image(g, p.tex, (w - p.w * k) / 2, (h - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
        } else {
            Draw.centered(g, p.broken ? "✕" : "…", w / 2f, h / 2f, 0xFF888888);
            since = System.currentTimeMillis(); // the time runs once it is seen
        }
        float part = (w - 16f) / watching.size(), done = Math.min(1, (System.currentTimeMillis() - since) / (float) SHOW_MS);
        for (int i = 0; i < watching.size(); i++) {
            Draw.rect(g, 8 + i * part, Phone.STATUS + 2, part - 2, 2, 0x55FFFFFF);
            float full = i < at ? 1 : i == at ? done : 0;
            if (full > 0) Draw.rect(g, 8 + i * part, Phone.STATUS + 2, (part - 2) * full, 2, 0xFFFFFFFF);
        }
        Draw.text(g, "<", 12, Phone.STATUS + 12, 0xFFFFFFFF);
        long hours = Math.max(0, (System.currentTimeMillis() - s.ts) / 3_600_000);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(s.from), w - 80) + " · " + I18n.get("uphone.story.hours", hours),
                w / 2f, Phone.STATUS + 12, 0xFFFFFFFF);
        if (mine(s)) {
            Draw.centered(g, I18n.get("uphone.story.views", s.views), w / 2f, h - 40, 0xFFFFFFFF);
            Draw.right(g, "✕", w - 14, Phone.STATUS + 12, 0xFFFF453A);
        }
        if (done >= 1) next(1);
    }

    void click(double mx, double my) {
        Story s = watching.get(at);
        if (my < Phone.STATUS + 30 && mx < 50) {
            close();
        } else if (my < Phone.STATUS + 30 && mx > Phone.W - 36 && mine(s)) {
            JsonObject o = Relay.json("story_del");
            o.addProperty("id", s.id);
            Relay.send(o);
            close();
        } else {
            next(mx < Phone.W / 3f ? -1 : 1);
        }
    }

    /** How many will see a story posted now. */
    static int friends() {
        return PhoneConfig.get().contacts.size();
    }

    /** Shrinks the photo and posts it for the players in Contacts. */
    void post(Path file) {
        if (friends() == 0) {
            say.accept(I18n.get("uphone.story.no_friends"));
            return;
        }
        String line = Relay.scope();
        JsonArray to = new JsonArray();
        PhoneConfig.get().contacts.forEach(c -> to.add(c.nick));
        Frames.WORKER.execute(() -> {
            try (NativeImage img = Frames.decode(Files.readAllBytes(file), 960)) {
                float quality = 0.85f;
                byte[] jpeg = Frames.jpeg(img, quality);
                while (jpeg.length > 250_000 && quality > 0.3f) jpeg = Frames.jpeg(img, quality -= 0.15f);
                String data = Base64.getEncoder().encodeToString(jpeg);
                int w = img.getWidth(), h = img.getHeight();
                Minecraft.getInstance().execute(() -> {
                    if (!line.equals(Relay.scope())) {
                        say.accept(I18n.get("uphone.feed.error.failed"));
                        return;
                    }
                    JsonObject o = Relay.json("story_post");
                    o.addProperty("data", data);
                    o.addProperty("w", w);
                    o.addProperty("h", h);
                    o.add("to", to);
                    say.accept(I18n.get(Relay.send(o) ? "uphone.story.posted" : "uphone.feed.error.failed"));
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not post the story {}", file, e);
                Minecraft.getInstance().execute(() -> say.accept(I18n.get("uphone.feed.error.bad_photo")));
            }
        });
    }
}
