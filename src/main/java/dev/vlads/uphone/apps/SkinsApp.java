package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.SkinShop;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.SkinTryOn;
import dev.vlads.uphone.ui.TextArea;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.DateFormat;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A showcase of the works of a skin artist and a form to order one. The works are listed in
 * {@code assets/uphone/skins.json} and their pictures sit beside it, so a new work is a new file in the mod. The relay
 * adds what changes by itself: hearts, reviews of buyers, and the artist's notice of orders and the queue. An order is a
 * text that is copied and the artist's Telegram opened, where it is pasted.
 */
public class SkinsApp extends App {
    /** One work: its picture is {@code textures/skins/<id>.png}, a 64 by 64 skin in the new layout. */
    static final class Work {
        public String id = "", name = "", arms = "slim", days = "", price = "";
        /** The day the skin was released, as 2026-12-08. */
        public String released = "";
        /** "skin", or "model" for a 3D model, shown by a square picture of it. */
        public String kind = "skin";
        /** For a rework: the id of the picture of the skin as it was. */
        public String before = "";
        public List<String> tags = new ArrayList<>();
        public boolean featured, demo, free;

        boolean slim() {
            return !"classic".equalsIgnoreCase(arms);
        }

        boolean modelKind() {
            return "model".equals(kind);
        }
    }

    /** A review that ships with the mod, such as one the artist was sent in a chat. */
    static final class Note {
        public String work = "", nick = "", text = "", photo = "";
        public boolean demo;
    }

    /** The whole file. {@code orders} is "open" or "paused". */
    static final class Data {
        public String channel = "JuliaJins", contact = "JuliaJins", orders = "paused";
        public int queue;
        /** Starting prices by kind of order: new, redo, pair. */
        public Map<String, String> prices = Map.of();
        public List<Work> works = new ArrayList<>();
        public List<Note> reviews = new ArrayList<>();
    }

    private enum Page {
        SHOWCASE, VIEW, ORDER, MODEL
    }

    /** Something drawn that can be tapped, as it was drawn last. */
    private record Hit(float x, float y, float w, float h, Runnable run) {
    }

    private static final int BG = 0xFF151517, CARD = 0xFF232327, LINE = 0xFF34343A;
    private static final int TEXT = 0xFFF4F4F6, FAINT = 0xFF97979F, PINK = 0xFFFF8DB2, INK = 0xFF18181B;
    private static final int ORANGE = 0xFFFFB84D, GREEN = 0xFF4CD471, DARK = 0xD91B1B1F, GOLD = 0xFFFFD66E;
    private static final float TOP = 64, BAR_Y = Phone.H - 54, BAR_H = 38, GAP = 8;
    private static final float HERO_H = 112, ART_TILE = 100, TILE_H = 130, ART_H = 192;
    /** How the models stand when nobody has turned them: a little to the side, seen a little from above. */
    private static final float REST_YAW = -0.5f, REST_PITCH = 0.14f;
    /** The three small views: face on, from the side, from behind. */
    private static final float[] THUMBS = {0, -1.5708f, 3.1416f};
    private static final String FREE = "#free", MODELS = "#models";
    /** The order is always written in Russian: the artist reads it, whatever language the player's game is in. */
    private static final String[] KINDS = {"с нуля", "переделать мой скин", "парные скины"};
    private static final String[] KIND_KEYS = {"uphone.skins.kind.new", "uphone.skins.kind.redo", "uphone.skins.kind.pair"};
    private static final String[] PRICE_KEYS = {"new", "redo", "pair"};

    private static Data data;

    private Page page = Page.SHOWCASE;
    private Work open;
    private float yaw = REST_YAW, pitch = REST_PITCH;
    private String tag = "";
    private float scroll, viewScroll;
    /** Where the picture of the open work and the slider under it were drawn last. */
    private float artTop = TOP, sliderTop = -100;
    /** Before and after: the share of the picture, from the left, that shows the skin as it was. */
    private float split = 0.5f;
    private final List<Hit> hits = new ArrayList<>();

    private boolean pressed, dragged, turning, sliding;
    private double pressX, pressY;
    private float fromScroll, fromYaw, fromPitch;

    private int kind;
    private boolean slimArms = true;
    private String lastIdea = "";
    private final TextField nick = new TextField(16);
    private final TextField when = new TextField(40);
    private final TextArea description = new TextArea(400);

    private boolean writing, waitingCode;
    private final TextField reviewCode = new TextField(10);
    private final TextArea reviewText = new TextArea(200);

    private final ModelShelf shelf = new ModelShelf(this);

    public SkinsApp() {
        super("skins");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        SkinShop.refresh();
        if (tag.equals(MODELS)) shelf.refresh();
    }

    @Override
    public void backgroundTick() {
        shelf.idle();
    }

    @Override
    public void removed() {
        if (page == Page.MODEL) page = Page.SHOWCASE; // its model is let go, there is nothing to show
        shelf.close();
    }

    private static boolean idOk(String id) {
        return id != null && id.matches("[a-z0-9_]{1,40}");
    }

    /** The works and the artist's handles, read once from the mod's own file. */
    static Data data() {
        if (data != null) return data;
        Data d = new Data();
        var found = Minecraft.getInstance().getResourceManager().getResource(UPhone.id("skins.json"));
        if (found.isPresent()) {
            try (var reader = new InputStreamReader(found.get().open(), StandardCharsets.UTF_8)) {
                Data read = new Gson().fromJson(reader, Data.class);
                if (read != null) d = read;
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("The skins list could not be read", e);
            }
        }
        if (d.works == null) d.works = new ArrayList<>();
        if (d.reviews == null) d.reviews = new ArrayList<>();
        if (d.prices == null) d.prices = Map.of();
        d.works.removeIf(w -> w == null || !idOk(w.id));
        for (Work w : d.works) {
            if (w.name == null) w.name = w.id;
            if (w.tags == null) w.tags = new ArrayList<>();
            w.tags.removeIf(t -> t == null || t.isBlank() || t.startsWith("#"));
            if (w.days == null) w.days = "";
            if (w.price == null) w.price = "";
            if (w.kind == null) w.kind = "skin";
            if (!idOk(w.before)) w.before = "";
            if (dayOf(w.released) == null) w.released = "";
        }
        // The newest first: the dates are written so that they sort as text.
        d.works.sort(Comparator.comparing((Work w) -> w.released).reversed());
        d.reviews.removeIf(n -> n == null || !idOk(n.work) || n.nick == null || n.text == null);
        for (Note n : d.reviews) if (!idOk(n.photo)) n.photo = "";
        // A handle goes into a link: nothing but what Telegram allows.
        if (d.channel == null || !d.channel.matches("[A-Za-z0-9_]{4,32}")) d.channel = "JuliaJins";
        if (d.contact == null || !d.contact.matches("[A-Za-z0-9_]{4,32}")) d.contact = d.channel;
        return data = d;
    }

    /** The artist's word from the relay where there is one, else what the mod came with. */
    private static boolean paused() {
        String said = SkinShop.orders();
        return !"open".equalsIgnoreCase(said.isEmpty() ? data().orders : said);
    }

    private static int queue() {
        return SkinShop.queue() >= 0 ? SkinShop.queue() : data().queue;
    }

    private List<Work> shown() {
        List<Work> list = new ArrayList<>();
        for (Work w : data().works) {
            if (tag.isEmpty() || (tag.equals(FREE) ? w.free : tag.equals(MODELS) ? w.modelKind() : w.tags.contains(tag))) list.add(w);
        }
        return list;
    }

    private static List<String> tags() {
        List<String> all = new ArrayList<>();
        for (Work w : data().works) for (String t : w.tags) if (!all.contains(t)) all.add(t);
        all.add(MODELS);
        if (data().works.stream().anyMatch(w -> w.free)) all.add(FREE);
        return all;
    }

    private static Work featured() {
        for (Work w : data().works) if (w.featured) return w;
        return null;
    }

    private static String tagName(String t) {
        if (t.equals(FREE)) return tr("uphone.skins.free");
        if (t.equals(MODELS)) return tr("uphone.skins.models");
        String key = "uphone.skins.tag." + t;
        return Language.getInstance().has(key) ? tr(key) : t;
    }

    private static String priceOf(Work w) {
        if (w.free) return tr("uphone.skins.free");
        return w.price.isBlank() ? tr("uphone.skins.on_request") : w.price;
    }

    private static String daysOf(Work w) {
        return w.days.isBlank() ? "-" : tr("uphone.skins.days", w.days);
    }

    /** The starting price of the kind of order chosen, or nothing where the file does not say. */
    private String startingPrice() {
        String p = data().prices.get(PRICE_KEYS[kind]);
        return p == null ? "" : p;
    }

    private static LocalDate dayOf(String written) {
        if (written == null) return null;
        try {
            return LocalDate.parse(written);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** A date in the player's language. */
    private static String date(LocalDate day, String pattern) {
        Locale chosen = Locale.forLanguageTag(Minecraft.getInstance().getLanguageManager().getSelected().replace('_', '-'));
        // A joke language of the game has no month names of its own: Java would write "M12".
        boolean known = Arrays.stream(DateFormat.getAvailableLocales()).anyMatch(l -> l.getLanguage().equals(chosen.getLanguage()));
        return DateTimeFormatter.ofPattern(pattern, known ? chosen : Locale.ENGLISH).format(day);
    }

    /** The release date, or nothing where the file does not say. */
    private static String released(Work w, String pattern) {
        LocalDate day = dayOf(w.released);
        return day == null ? "" : date(day, pattern);
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        listen();
        hits.clear();
        switch (page) {
            case SHOWCASE -> showcase(g);
            case VIEW -> look(g);
            case ORDER -> order(g);
            case MODEL -> {
                header(g, shelf.title(), shelf.under());
                shelf.render(g);
            }
        }
    }

    /** What the relay answered since the last frame. */
    private void listen() {
        shelf.listen();
        String error = SkinShop.takeError();
        if (!error.isEmpty()) {
            waitingCode = false;
            String key = switch (error) {
                case "bad_code" -> "uphone.skins.review.bad_code";
                case "text" -> "uphone.skins.review.short";
                case "slow_down" -> "uphone.skins.review.slow";
                default -> "uphone.skins.offline";
            };
            Banner.notify(this, title(), tr(key));
        }
        if (!SkinShop.takeReviewed().isEmpty()) {
            writing = false;
            reviewCode.set("");
            reviewText.set("");
            unfocus();
            Banner.notify(this, title(), tr("uphone.skins.review.sent"));
        }
        if (waitingCode && open != null && !SkinShop.code(open.id).isEmpty()) {
            waitingCode = false;
            Minecraft.getInstance().keyboardHandler.setClipboard(SkinShop.code(open.id));
            Banner.notify(this, title(), tr("uphone.skins.code.copied", SkinShop.code(open.id)));
        }
    }

    void hit(float x, float y, float w, float h, Runnable run) {
        hits.add(new Hit(x, y, w, h, run));
    }

    /** A tap target inside a scrolled page: only the part in sight counts. */
    void hitScrolled(float x, float y, float w, float h, float bottom, Runnable run) {
        float top = Math.max(y, TOP - 4), end = Math.min(y + h, bottom);
        if (end > top) hit(x, top, w, end - top, run);
    }

    private static Identifier art(String name) {
        return UPhone.id("textures/gui/skins/" + name + ".png");
    }

    static void picture(GuiGraphicsExtractor g, String name, float x, float y, float w, float h, int texW, int texH) {
        Draw.image(g, art(name), x, y, w, h, texW, texH);
    }

    /** A work standing on its shadow, its middle at cx, cy; a 3D model shows as its picture. */
    private static void model(GuiGraphicsExtractor g, Work work, String skin, float yaw, float pitch, float cx, float cy, float s) {
        if (work.modelKind()) {
            Draw.image(g, SkinFigure.texture(skin), cx - 17 * s, cy - 17 * s, 34 * s, 34 * s, 512, 512);
            return;
        }
        picture(g, "shadow", cx - 10 * s, cy + 14.2f * s, 20 * s, 5 * s, 128, 40);
        SkinFigure.draw(g, SkinFigure.texture(skin), work.slim(), yaw, pitch, cx, cy, s);
    }

    private static void heart(GuiGraphicsExtractor g, boolean full, float x, float y, float size) {
        Draw.image(g, art(full ? "heart_full" : "heart"), x, y, size, size, 32, 32, full ? PINK : TEXT);
    }

    private void like(Work work) {
        if (SkinShop.like(work.id)) phone.click();
        else Banner.notify(this, title(), tr("uphone.skins.offline"));
    }

    private void showcase(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, "JULIA JINS", 14, Phone.STATUS + 2, FAINT);
        Draw.text(g, title(), 13, Phone.STATUS + 14, 1.7f, TEXT);

        Work week = featured();
        List<Work> list = shown();
        List<Chip> chips = chips();
        float chipsY = week == null ? 0 : HERO_H + 8;
        float tilesY = chipsY + chipsHeight(chips);
        // Under the "3D models" filter the published models come first, then the pictures of models that ship with the mod.
        float modelsY = tilesY;
        if (tag.equals(MODELS)) tilesY += shelf.height();
        float end = tilesY + (list.size() + 1) / 2 * (TILE_H + GAP);
        float max = Math.max(0, TOP + end - BAR_Y);
        scroll = Math.max(0, Math.min(max, scroll));

        Draw.clip(g, 0, TOP - 4, w, Phone.H);
        float y0 = TOP - scroll;

        if (week != null) {
            picture(g, "hero", 12, y0, w - 24, HERO_H, 528, 336);
            float sway = REST_YAW + 0.45f * (float) Math.sin(System.currentTimeMillis() % 6283 / 1000f);
            model(g, week, week.id, sway, REST_PITCH, w - 54, y0 + 54, 2.9f);
            pill(g, 20, y0 + 7, tr(paused() ? "uphone.skins.orders_paused" : "uphone.skins.orders_open"), paused() ? ORANGE : GREEN);
            if (queue() > 0) pill(g, 20, y0 + 25, tr("uphone.skins.queue", queue()), PINK);
            Draw.text(g, tr("uphone.skins.week"), 22, y0 + 46, 0xFF3E3D47);
            int line = 0;
            for (String part : ModsText.lines(week.name, (w - 112) / 1.25f)) {
                if (line == 2) break;
                Draw.text(g, part, 22, y0 + 58 + line++ * 13, 1.25f, INK);
            }
            Draw.text(g, Draw.fit(released(week, "d MMMM yyyy"), w - 108), 22, y0 + 61 + line * 13, 0xFF3E3D47);
            if (week.demo) demoBadge(g, 22, y0 + 99);
            hitScrolled(12, y0, w - 24, HERO_H, BAR_Y, () -> show(week));
        }

        for (Chip c : chips) {
            boolean on = c.tag.equals(tag);
            float cy = y0 + chipsY + c.y;
            Draw.roundRect(g, c.x, cy, c.w, 18, 9, on ? TEXT : LINE);
            if (!on) Draw.roundRect(g, c.x + 0.5f, cy + 0.5f, c.w - 1, 17, 8.5f, CARD);
            Draw.text(g, c.name, c.x + 7, cy + 5, on ? INK : TEXT);
            hitScrolled(c.x, cy, c.w, 18, BAR_Y, () -> {
                tag = c.tag;
                scroll = 0;
                if (tag.equals(MODELS)) shelf.refresh();
                phone.click();
            });
        }

        if (tag.equals(MODELS)) shelf.section(g, y0 + modelsY, BAR_Y);
        else if (list.isEmpty()) {
            String none = tr("uphone.skins.empty");
            Draw.centered(g, Draw.fit(none, w - 24), w / 2f, y0 + tilesY + 30, FAINT);
        }
        float tw = (w - 24 - GAP) / 2f;
        for (int i = 0; i < list.size(); i++) {
            float x = 12 + i % 2 * (tw + GAP), ty = y0 + tilesY + i / 2 * (TILE_H + GAP);
            if (ty > Phone.H || ty + TILE_H < TOP - 4) continue;
            Work work = list.get(i);
            picture(g, "tile", x, ty, tw, ART_TILE, 264, 312);
            model(g, work, work.id, REST_YAW, REST_PITCH, x + tw / 2, ty + 49, 2.55f);
            if (work.demo) demoBadge(g, x + 5, ty + 5);
            // The heart and its count, at the foot of the picture.
            String count = SkinShop.likes(work.id) > 0 ? String.valueOf(SkinShop.likes(work.id)) : "";
            float hw = count.isEmpty() ? 16 : 20 + Draw.font().width(count);
            float hx = x + tw - hw - 4, hy = ty + ART_TILE - 18;
            Draw.roundRect(g, hx, hy, hw, 14, 7, DARK);
            heart(g, SkinShop.liked(work.id), hx + 3, hy + 2, 10);
            Draw.text(g, count, hx + 15, hy + 3, TEXT);
            hitScrolled(hx - 2, hy - 3, hw + 4, 20, BAR_Y, () -> like(work));
            Draw.text(g, Draw.fit(work.name, tw - 2), x + 2, ty + ART_TILE + 5, TEXT);
            String price = work.free ? tr("uphone.skins.free") : work.price;
            String under = released(work, "dd.MM.yy");
            if (!price.isBlank()) under = under.isEmpty() ? price : price + " · " + under;
            Draw.text(g, Draw.fit(under, tw - 2), x + 2, ty + ART_TILE + 17, work.free ? GREEN : FAINT);
            hitScrolled(x, ty, tw, TILE_H, BAR_Y, () -> show(work));
        }
        g.disableScissor();
        bar(g, 0);
    }

    /** A filter: its place from the top left of the filters. */
    private record Chip(String tag, String name, float x, float y, float w) {
    }

    /** The filters, going on to a new row where one does not fit. */
    private static List<Chip> chips() {
        List<Chip> chips = new ArrayList<>();
        List<String> all = new ArrayList<>();
        all.add("");
        all.addAll(tags());
        float x = 12, y = 0;
        for (String t : all) {
            String name = t.isEmpty() ? tr("uphone.skins.all") : tagName(t);
            float cw = Math.min(Phone.W - 24, Draw.font().width(name) + 14);
            if (x + cw > Phone.W - 12) {
                x = 12;
                y += 22;
            }
            chips.add(new Chip(t, name, x, y, cw));
            x += cw + 4;
        }
        return chips;
    }

    private static float chipsHeight(List<Chip> chips) {
        return chips.isEmpty() ? 0 : chips.get(chips.size() - 1).y + 28;
    }

    /** A short notice over a picture, with a coloured dot. */
    private static void pill(GuiGraphicsExtractor g, float x, float y, String text, int dot) {
        String s = Draw.fit(text, Phone.W - 90);
        Draw.roundRect(g, x, y, Draw.font().width(s) + 22, 15, 7.5f, DARK);
        Draw.circle(g, x + 9, y + 7.5f, 2.5f, dot);
        Draw.text(g, s, x + 15, y + 3.5f, TEXT);
    }

    private static void demoBadge(GuiGraphicsExtractor g, float x, float y) {
        String s = tr("uphone.skins.demo");
        float w = Draw.font().width(s) + 10;
        Draw.roundRect(g, x, y, w, 12, 6, DARK);
        Draw.text(g, s, x + 5, y + 2.5f, GOLD);
    }

    /** The head of an inner page: a round back button and the title in the middle. */
    private void header(GuiGraphicsExtractor g, String title, String under) {
        Draw.circle(g, 24, Phone.STATUS + 15, 11, LINE);
        Draw.circle(g, 24, Phone.STATUS + 15, 10.5f, CARD);
        Draw.centered(g, "<", 23.5f, Phone.STATUS + 11, TEXT);
        float y = under.isEmpty() ? Phone.STATUS + 10 : Phone.STATUS + 5;
        Draw.centered(g, Draw.fit(title, (Phone.W - 80) / 1.2f), Phone.W / 2f, y, 1.2f, TEXT);
        if (!under.isEmpty()) Draw.centered(g, Draw.fit(under, Phone.W - 76), Phone.W / 2f, y + 15, FAINT);
        hit(0, Phone.STATUS, 44, 30, () -> {
            back();
            phone.click();
        });
    }

    private void look(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Work work = open;
        if (work == null) return;
        String day = released(work, "d MMM yyyy");
        header(g, work.name, day.isEmpty() ? "" : tr("uphone.skins.released", day));
        Draw.circle(g, w - 24, Phone.STATUS + 15, 11, CARD);
        heart(g, SkinShop.liked(work.id), w - 30, Phone.STATUS + 9, 12);
        hit(w - 40, Phone.STATUS + 1, 32, 28, () -> like(work));

        Draw.clip(g, 0, TOP - 4, w, Phone.H);
        float y = TOP - viewScroll;
        artTop = y;
        sliderTop = -100;

        picture(g, "view", 12, y, w - 24, ART_H, 528, 576);
        if (work.before.isEmpty()) {
            model(g, work, work.id, yaw, pitch, w / 2f, y + 90, 4.7f);
        } else {
            // The left of the line shows the skin as it was, the right of it as it is.
            float cut = 12 + split * (w - 24);
            float low = Math.max(y, TOP - 4);
            if (y + ART_H > low) {
                Draw.clip(g, 12, low, cut, y + ART_H);
                model(g, work, work.before, yaw, pitch, w / 2f, y + 90, 4.7f);
                g.disableScissor();
                Draw.clip(g, cut, low, w - 12, y + ART_H);
                model(g, work, work.id, yaw, pitch, w / 2f, y + 90, 4.7f);
                g.disableScissor();
                Draw.rect(g, cut - 0.5f, y + 6, 1, ART_H - 12, 0xCCFFFFFF);
                String was = tr("uphone.skins.was"), now = tr("uphone.skins.now");
                Draw.roundRect(g, 20, y + ART_H - 36, Draw.font().width(was) + 10, 12, 6, DARK);
                Draw.text(g, was, 25, y + ART_H - 33.5f, TEXT);
                float nw = Draw.font().width(now) + 10;
                Draw.roundRect(g, w - 20 - nw, y + ART_H - 36, nw, 12, 6, DARK);
                Draw.text(g, now, w - 15 - nw, y + ART_H - 33.5f, TEXT);
            }
        }
        if (!work.modelKind()) {
            String hint = tr("uphone.skins.turn");
            Draw.roundRect(g, 20, y + 8, Draw.font().width(hint) + 14, 14, 7, DARK);
            Draw.text(g, hint, 27, y + 11, TEXT);
        }
        if (work.demo) demoBadge(g, 20, y + ART_H - 19);
        y += ART_H + 8;

        if (!work.before.isEmpty()) {
            sliderTop = y - 3;
            Draw.roundRect(g, 16, y + 3, w - 32, 4, 2, LINE);
            Draw.roundRect(g, 16, y + 3, split * (w - 32), 4, 2, PINK);
            Draw.circle(g, 16 + split * (w - 32), y + 5, 6, TEXT);
            y += 20;
        }

        if (!work.modelKind()) {
            float tw = (w - 24 - 2 * GAP) / 3f;
            for (int i = 0; i < 3; i++) {
                float x = 12 + i * (tw + GAP);
                if (Math.abs(Math.IEEEremainder(yaw - THUMBS[i], 2 * Math.PI)) < 0.05) {
                    Draw.roundRect(g, x - 1.5f, y - 1.5f, tw + 3, 59, 11, PINK);
                }
                picture(g, "tile", x, y, tw, 56, 264, 312);
                SkinFigure.draw(g, SkinFigure.texture(work.id), work.slim(), THUMBS[i], 0.1f, x + tw / 2, y + 28, 1.45f);
                float turn = THUMBS[i];
                hitScrolled(x, y, tw, 56, Phone.H, () -> {
                    yaw = turn;
                    pitch = 0.1f;
                    phone.click();
                });
            }
            y += 64;
        }

        // Arms, term, price.
        Draw.roundRect(g, 12, y, w - 24, 36, 12, CARD);
        float[] share = {0.27f, 0.33f, 0.4f};
        String[] top = {work.slim() ? "Slim" : "Classic", daysOf(work), priceOf(work)};
        String[] under = {tr("uphone.skins.arms"), tr("uphone.skins.term"), tr("uphone.skins.price")};
        float cx = 12;
        for (int i = 0; i < 3; i++) {
            float cell = (w - 24) * share[i];
            Draw.centered(g, Draw.fit(top[i], cell - 4), cx + cell / 2, y + 8, TEXT);
            Draw.centered(g, Draw.fit(under[i], cell - 4), cx + cell / 2, y + 21, FAINT);
            cx += cell;
        }
        y += 44;

        float half = (w - 24 - GAP) / 2f;
        boolean skin = !work.modelKind();
        float mainW = skin ? half : w - 24;
        if (work.free) button(g, 12, y, mainW, 28, tr("uphone.skins.download"));
        else button(g, 12, y, mainW, 28, tr("uphone.skins.similar"));
        hitScrolled(12, y, mainW, 28, Phone.H, () -> {
            if (work.free) download(work);
            else wantLike(work);
        });
        if (skin) {
            card(g, 12 + half + GAP, y, half, 28, tr(SkinTryOn.on() ? "uphone.skins.try_off" : "uphone.skins.try"));
            hitScrolled(12 + half + GAP, y, half, 28, Phone.H, () -> {
                if (SkinTryOn.on()) {
                    SkinTryOn.stop();
                    phone.click();
                } else tryOn(work);
            });
        }
        y += 36;

        if (SkinShop.artist()) {
            card(g, 12, y, w - 24, 24, tr("uphone.skins.code.make"));
            hitScrolled(12, y, w - 24, 24, Phone.H, () -> {
                waitingCode = SkinShop.makeCode(work.id);
                if (!waitingCode) Banner.notify(this, title(), tr("uphone.skins.offline"));
            });
            y += 32;
        }

        y = reviews(g, work, y);

        g.disableScissor();
        float max = Math.max(0, y + viewScroll - (Phone.H - 14));
        viewScroll = Math.max(0, Math.min(max, viewScroll));
    }

    /** The reviews under a work and the way to write one. Returns the y under them. */
    private float reviews(GuiGraphicsExtractor g, Work work, float y) {
        int w = Phone.W;
        Draw.text(g, tr("uphone.skins.reviews"), 14, y + 4, 1.25f, TEXT);
        y += 22;
        boolean any = false;
        for (SkinShop.Review r : SkinShop.reviews(work.id)) {
            any = true;
            LocalDate day = Instant.ofEpochMilli(r.ts()).atZone(ZoneId.systemDefault()).toLocalDate();
            y = review(g, y, r.nick(), date(day, "d MMM"), r.text(), "", false, SkinShop.artist() ? r.id() : 0);
        }
        for (Note n : data().reviews) {
            if (!n.work.equals(work.id)) continue;
            any = true;
            y = review(g, y, n.nick, "", n.text, n.photo, n.demo, 0);
        }
        if (!any) {
            Draw.text(g, tr("uphone.skins.no_reviews"), 14, y + 2, FAINT);
            y += 18;
        }
        if (!writing) {
            int line = 0;
            for (String s : ModsText.lines(tr("uphone.skins.review.write"), w - 28)) Draw.text(g, s, 14, y + 4 + line++ * 10, PINK);
            hitScrolled(12, y, w - 24, 8 + line * 10, Phone.H, () -> {
                writing = true;
                viewScroll += 130;
                phone.click();
            });
            return y + 14 + line * 10;
        }
        field(g, 12, y, w - 24, 32, tr("uphone.skins.review.code"));
        reviewCode.render(g, 20, y + 18, w - 40, TEXT, FAINT);
        hitScrolled(12, y, w - 24, 32, Phone.H, () -> {
            unfocus();
            reviewCode.focus(true);
        });
        y += 38;
        field(g, 12, y, w - 24, 52, tr("uphone.skins.review.text"));
        reviewText.render(g, 20, y + 18, w - 40, 30, TEXT, FAINT);
        hitScrolled(12, y, w - 24, 52, Phone.H, () -> {
            unfocus();
            reviewText.focus(true);
            reviewText.click(pressX, pressY);
        });
        y += 58;
        button(g, 12, y, w - 24, 28, tr("uphone.skins.review.send"));
        hitScrolled(12, y, w - 24, 28, Phone.H, () -> {
            unfocus();
            if (!SkinShop.review(work.id, reviewCode.value().strip(), reviewText.value().strip())) Banner.notify(this, title(), tr("uphone.skins.offline"));
        });
        return y + 36;
    }

    /** One review; {@code removable} is its number where the artist may take it down, else 0. */
    private float review(GuiGraphicsExtractor g, float y, String who, String day, String text, String photo, boolean demo, int removable) {
        int w = Phone.W;
        List<String> lines = new ArrayList<>(ModsText.lines(text, w - 40));
        float photoH = photo.isEmpty() ? 0 : (w - 40) * 9 / 16f + 6;
        float h = 24 + lines.size() * 10 + photoH + (removable > 0 ? 12 : 0);
        Draw.roundRect(g, 12, y, w - 24, h, 10, CARD);
        Draw.text(g, Draw.fit(who, w - 90), 20, y + 6, PINK);
        if (demo) demoBadge(g, w - 20 - Draw.font().width(tr("uphone.skins.demo")) - 10, y + 4);
        else Draw.text(g, day, w - 20 - Draw.font().width(day), y + 6, FAINT);
        float ty = y + 18;
        for (String s : lines) {
            Draw.text(g, s, 20, ty, TEXT);
            ty += 10;
        }
        if (!photo.isEmpty()) Draw.image(g, art("reviews/" + photo), 20, ty + 3, w - 40, (w - 40) * 9 / 16f, 528, 297);
        if (removable > 0) {
            String remove = tr("uphone.skins.review.remove");
            Draw.text(g, remove, 20, y + h - 12, FAINT);
            hitScrolled(16, y + h - 15, Draw.font().width(remove) + 8, 15, Phone.H, () -> SkinShop.removeReview(removable));
        }
        return y + h + 6;
    }

    private static void button(GuiGraphicsExtractor g, float x, float y, float w, float h, String label) {
        picture(g, "button", x, y, w, h, 528, 78);
        label(g, x + w / 2, y + h / 2, w - 8, label, 0xFFFFFFFF);
    }

    /** A plain button on a card. */
    private static void card(GuiGraphicsExtractor g, float x, float y, float w, float h, String label) {
        Draw.roundRect(g, x, y, w, h, 10, LINE);
        Draw.roundRect(g, x + 0.5f, y + 0.5f, w - 1, h - 1, 9.5f, CARD);
        label(g, x + w / 2, y + h / 2, w - 8, label, TEXT);
    }

    /** Centred, and drawn smaller where it is too long rather than cut. */
    private static void label(GuiGraphicsExtractor g, float cx, float cy, float room, String text, int color) {
        float size = Math.min(1, room / Draw.font().width(text));
        Draw.centered(g, text, cx, cy - 4 * size, size, color);
    }

    private static final float SEND_H = 28, NOTICE_Y = Phone.STATUS + 34, DESC_H = 56;

    /** The y of the first label of the order form: lower where a notice takes room. */
    private static float formTop() {
        return paused() || SkinShop.artist() ? NOTICE_Y + 42 : NOTICE_Y + 4;
    }

    private void order(GuiGraphicsExtractor g) {
        int w = Phone.W;
        header(g, tr("uphone.skins.order.title"), "");
        if (SkinShop.artist()) {
            artistPanel(g);
        } else if (paused()) {
            Draw.roundRect(g, 12, NOTICE_Y, w - 24, 36, 10, 0x26FFB84D);
            int line = 0;
            for (String s : ModsText.lines(tr("uphone.skins.order.paused"), w - 40)) {
                if (line == 3) break;
                Draw.text(g, s, 20, NOTICE_Y + 4 + line++ * 10, ORANGE);
            }
        }
        float y = formTop();
        Draw.text(g, tr("uphone.skins.kind"), 14, y, FAINT);
        segments(g, y + 11, kind, new String[]{tr(KIND_KEYS[0]), tr(KIND_KEYS[1]), tr(KIND_KEYS[2])}, i -> kind = i);
        Draw.text(g, tr("uphone.skins.arms"), 14, y + 40, FAINT);
        segments(g, y + 51, slimArms ? 0 : 1, new String[]{"Slim", "Classic"}, i -> slimArms = i == 0);

        field(g, 12, y + 80, w - 24, 32, tr("uphone.skins.nick"));
        nick.placeholder = Minecraft.getInstance().getUser().getName();
        nick.render(g, 20, y + 98, w - 40, TEXT, FAINT);
        hit(12, y + 80, w - 24, 32, () -> nick.focus(true));
        field(g, 12, y + 118, w - 24, 32, tr("uphone.skins.when"));
        when.placeholder = tr("uphone.skins.when_hint");
        when.render(g, 20, y + 136, w - 40, TEXT, FAINT);
        hit(12, y + 118, w - 24, 32, () -> when.focus(true));
        field(g, 12, y + 156, w - 24, DESC_H, tr("uphone.skins.desc"));
        description.placeholder = tr("uphone.skins.desc_hint");
        description.render(g, 20, y + 174, w - 40, DESC_H - 24, TEXT, FAINT);
        hit(12, y + 156, w - 24, DESC_H, () -> {
            description.focus(true);
            description.click(pressX, pressY);
        });

        card(g, 12, y + 216, w - 24, 20, tr("uphone.skins.idea"));
        hit(12, y + 216, w - 24, 20, this::idea);
        String from = startingPrice();
        if (!from.isEmpty()) {
            String about = tr("uphone.skins.estimate", tr("uphone.skins.from", from));
            label(g, w / 2f, y + 245, w - 24, about, GOLD);
        }
        button(g, 12, y + 254, w - 24, SEND_H, tr("uphone.skins.send"));
        hit(12, y + 254, w - 24, SEND_H, this::send);
        Draw.centered(g, Draw.fit(tr("uphone.skins.refs"), w - 16), w / 2f, y + 286, FAINT);
    }

    /** The artist's own switches, in place of the notice: whether orders are taken and how many wait. */
    private void artistPanel(GuiGraphicsExtractor g) {
        int w = Phone.W;
        float y = NOTICE_Y + 4;
        card(g, 12, y, 70, 26, tr(paused() ? "uphone.skins.artist.open" : "uphone.skins.artist.pause"));
        hit(12, y, 70, 26, () -> notice(paused() ? "open" : "paused", queue()));
        card(g, 88, y, 24, 26, "-");
        hit(88, y, 24, 26, () -> notice(paused() ? "paused" : "open", Math.max(0, queue() - 1)));
        label(g, 138, y + 13, 46, tr("uphone.skins.artist.queue", queue()), TEXT);
        card(g, w - 36, y, 24, 26, "+");
        hit(w - 36, y, 24, 26, () -> notice(paused() ? "paused" : "open", Math.min(99, queue() + 1)));
    }

    private void notice(String orders, int queue) {
        if (SkinShop.notice(orders, queue)) phone.click();
        else Banner.notify(this, title(), tr("uphone.skins.offline"));
    }

    /** A card with its label inside, above what is typed. */
    private static void field(GuiGraphicsExtractor g, float x, float y, float w, float h, String label) {
        Draw.roundRect(g, x, y, w, h, 10, LINE);
        Draw.roundRect(g, x + 0.5f, y + 0.5f, w - 1, h - 1, 9.5f, CARD);
        Draw.text(g, Draw.fit(label, w - 16), x + 8, y + 6, FAINT);
    }

    private void segments(GuiGraphicsExtractor g, float y, int selected, String[] names, java.util.function.IntConsumer pick) {
        float cell = (Phone.W - 24) / (float) names.length;
        Draw.roundRect(g, 12, y, Phone.W - 24, 22, 11, CARD);
        for (int i = 0; i < names.length; i++) {
            if (i == selected) Draw.roundRect(g, 12 + i * cell + 2, y + 2, cell - 4, 18, 9, TEXT);
            label(g, 12 + i * cell + cell / 2, y + 11, cell - 6, names[i], i == selected ? INK : FAINT);
            int at = i;
            hit(12 + i * cell, y, cell, 22, () -> {
                pick.accept(at);
                phone.click();
            });
        }
    }

    /** The floating bar at the foot: the showcase, the order, the channel. */
    private void bar(GuiGraphicsExtractor g, int selected) {
        int w = Phone.W;
        Draw.roundRect(g, 12, BAR_Y, w - 24, BAR_H, BAR_H / 2, LINE);
        Draw.roundRect(g, 12.5f, BAR_Y + 0.5f, w - 25, BAR_H - 1, BAR_H / 2 - 0.5f, 0xFA232327);
        String[] icons = {"tab_shop", "tab_order", "tab_channel"};
        String[] names = {tr("uphone.skins.tab.shop"), tr("uphone.skins.tab.order"), tr("uphone.skins.tab.channel")};
        float cell = (w - 24) / 3f;
        for (int i = 0; i < 3; i++) {
            float cx = 12 + cell * i + cell / 2;
            int color = i == selected ? PINK : FAINT;
            Draw.image(g, art(icons[i]), cx - 7, BAR_Y + 5, 14, 14, 32, 32, color);
            Draw.centered(g, Draw.fit(names[i], cell - 2), cx, BAR_Y + 24, color);
            int at = i;
            hit(12 + cell * i, BAR_Y, cell, BAR_H, () -> tab(at));
        }
    }

    // ---- what the buttons do ----

    private void tab(int at) {
        phone.click();
        switch (at) {
            case 0 -> page = Page.SHOWCASE;
            case 1 -> startOrder();
            default -> {
                Blaze3D.openUri(URI.create("https://t.me/" + data().channel));
                Banner.notify(this, title(), tr("uphone.skins.channel_done"));
            }
        }
    }

    private void show(Work work) {
        open = work;
        yaw = REST_YAW;
        pitch = REST_PITCH;
        viewScroll = 0;
        split = 0.5f;
        writing = false;
        waitingCode = false;
        reviewCode.set("");
        reviewText.set("");
        page = Page.VIEW;
        SkinShop.refresh();
        phone.click();
    }

    private void wantLike(Work work) {
        kind = 0;
        slimArms = work.slim();
        String wish = tr("uphone.skins.like", work.name);
        if (!description.value().contains(wish)) description.set(description.value().isBlank() ? wish : description.value() + "\n" + wish);
        phone.click();
        startOrder();
    }

    private void tryOn(Work work) {
        Banner.notify(this, title(), tr("uphone.skins.try_on", SkinTryOn.SECONDS));
        SkinTryOn.start(SkinFigure.texture(work.id), work.slim());
    }

    /** A free skin is copied out of the mod, so that it can be put on the account. */
    private void download(Work work) {
        Minecraft mc = Minecraft.getInstance();
        var found = mc.getResourceManager().getResource(SkinFigure.texture(work.id));
        boolean saved = false;
        if (found.isPresent()) {
            try (var in = found.get().open()) {
                Path folder = mc.gameDirectory.toPath().resolve("uphone-skins");
                Files.createDirectories(folder);
                Files.copy(in, folder.resolve(work.id + ".png"), StandardCopyOption.REPLACE_EXISTING);
                saved = true;
            } catch (IOException e) {
                UPhone.LOG.warn("A skin could not be saved", e);
            }
        }
        phone.click();
        Banner.notify(this, title(), tr(saved ? "uphone.skins.downloaded" : "uphone.skins.download_failed"));
    }

    private static String anyOf(String key) {
        String[] all = tr(key).split(",");
        return all[ThreadLocalRandom.current().nextInt(all.length)].strip();
    }

    /** For one who does not know what they want: a style, a colour and a detail, over the last such idea. */
    private void idea() {
        String idea = anyOf("uphone.skins.idea.style") + " + " + anyOf("uphone.skins.idea.color") + " + " + anyOf("uphone.skins.idea.detail");
        String text = description.value();
        if (!lastIdea.isEmpty() && text.contains(lastIdea)) text = text.replace(lastIdea, idea);
        else text = text.isBlank() ? idea : text + "\n" + idea;
        description.set(text);
        lastIdea = idea;
        phone.click();
    }

    private void startOrder() {
        page = Page.ORDER;
        if (nick.value().isEmpty()) nick.set(Minecraft.getInstance().getUser().getName());
    }

    /** The order as the artist will read it. */
    String request() {
        String name = nick.value().isBlank() ? Minecraft.getInstance().getUser().getName() : nick.value().strip();
        String text = description.value().isBlank() ? "-" : description.value().strip();
        String date = when.value().isBlank() ? "не срочно" : when.value().strip();
        String price = startingPrice();
        return "Заявка на скин\nНик: " + name + "\nЧто нужно: " + KINDS[kind] + "\nРуки: " + (slimArms ? "Slim" : "Classic")
                + "\nОписание: " + text + "\nКогда нужен: " + date + (price.isEmpty() ? "" : "\nЦена в приложении: от " + price)
                + "\n(из телефона UPhone)";
    }

    private void send() {
        Minecraft.getInstance().keyboardHandler.setClipboard(request());
        Blaze3D.openUri(URI.create("https://t.me/" + data().contact));
        phone.click();
        Banner.notify(this, title(), tr("uphone.skins.sent"));
    }

    /** A model's page was opened from the list. */
    void showModel() {
        page = Page.MODEL;
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        pressed = true;
        dragged = false;
        turning = page == Page.VIEW && my >= TOP - 4 && Draw.inside(mx, my, 12, artTop, Phone.W - 24, ART_H)
                || page == Page.MODEL && ModelShelf.onArt(mx, my);
        sliding = page == Page.VIEW && my >= TOP - 4 && Draw.inside(mx, my, 12, sliderTop, Phone.W - 24, 16);
        pressX = mx;
        pressY = my;
        fromScroll = page == Page.VIEW ? viewScroll : scroll;
        fromYaw = page == Page.MODEL ? shelf.yaw : yaw;
        fromPitch = page == Page.MODEL ? shelf.pitch : pitch;
        if (sliding) slide(mx);
        return true;
    }

    private void slide(double mx) {
        split = Math.max(0, Math.min(1, (float) (mx - 16) / (Phone.W - 32)));
    }

    @Override
    public void drag(double mx, double my) {
        if (!pressed) return;
        if (sliding) {
            slide(mx);
            return;
        }
        if (Math.abs(mx - pressX) > 3 || Math.abs(my - pressY) > 3) dragged = true;
        if (!dragged) return;
        if (turning && page == Page.MODEL) {
            // A model may be looked at from any side, from above and from below too.
            shelf.yaw = fromYaw + (float) (mx - pressX) * 0.035f;
            shelf.pitch = Math.max(-1.4f, Math.min(1.4f, fromPitch + (float) (my - pressY) * 0.02f));
        } else if (turning) {
            yaw = fromYaw + (float) (mx - pressX) * 0.035f;
            pitch = Math.max(-0.3f, Math.min(0.6f, fromPitch + (float) (my - pressY) * 0.012f));
        } else if (page == Page.SHOWCASE) {
            scroll = fromScroll - (float) (my - pressY);
        } else if (page == Page.VIEW) {
            viewScroll = Math.max(0, fromScroll - (float) (my - pressY));
        }
    }

    @Override
    public void release(double mx, double my) {
        if (!pressed) return;
        pressed = false;
        if (dragged || sliding) return;
        if (page == Page.ORDER || page == Page.MODEL) unfocus();
        // What was drawn last lies on top.
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (Draw.inside(mx, my, h.x, h.y, h.w, h.h)) {
                h.run.run();
                return;
            }
        }
        unfocus();
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (page == Page.MODEL) shelf.wheel(amount);
        else if (page == Page.SHOWCASE) scroll -= (float) amount * 30;
        else if (page == Page.VIEW) viewScroll = Math.max(0, viewScroll - (float) amount * 30);
        else if (Draw.inside(mx, my, 12, formTop() + 156, Phone.W - 24, DESC_H)) description.scroll(amount);
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (page == Page.MODEL) return shelf.key(event);
        for (TextField f : new TextField[]{nick, when, reviewCode}) {
            if (!f.focused()) continue;
            if (event.key() == InputConstants.KEY_RETURN) f.focus(false);
            else f.key(event);
            return true;
        }
        if (description.focused()) return description.key(event);
        return reviewText.focused() && reviewText.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (shelf.name.focused()) return shelf.name.chr(event);
        if (nick.focused()) return nick.chr(event);
        if (when.focused()) return when.chr(event);
        if (reviewCode.focused()) return reviewCode.chr(event);
        if (description.focused()) return description.chr(event);
        return reviewText.focused() && reviewText.chr(event);
    }

    @Override
    public boolean typing() {
        return nick.focused() || when.focused() || description.focused() || reviewCode.focused() || reviewText.focused()
                || shelf.name.focused();
    }

    @Override
    public void unfocus() {
        nick.focus(false);
        when.focus(false);
        description.focus(false);
        reviewCode.focus(false);
        reviewText.focus(false);
        shelf.name.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
        pressed = false;
    }

    @Override
    public boolean back() {
        if (page == Page.SHOWCASE) return false;
        unfocus();
        if (page == Page.MODEL) shelf.close();
        page = Page.SHOWCASE;
        return true;
    }
}
