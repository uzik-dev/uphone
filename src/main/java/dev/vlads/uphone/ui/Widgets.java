package dev.vlads.uphone.ui;

import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.Home;
import dev.vlads.uphone.apps.NotesApp;
import dev.vlads.uphone.apps.PhotosApp;
import dev.vlads.uphone.apps.WeatherApp;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The cards of the widgets page, left of the first home page, and the small ones on the open Duo's home screen.
 * Tapping a card opens its app.
 */
final class Widgets {
    /** The apps that have a widget, in the order of the widgets page. */
    static final java.util.List<App> ALL = java.util.List.of(Apps.CLOCK, Apps.WEATHER, Apps.SETTINGS, Apps.MESSAGES,
            Apps.NOTES, Apps.PHOTOS, Apps.COMPASS, Apps.STATUS);

    private static final int PANEL = 0x66101018, WHITE = 0xFFFFFFFF, SOFT = 0xCCFFFFFF, YELLOW = 0xFFFFD60A;

    /** One card: the app it opens and where it is: x, y, width, height. */
    record Card(App app, float[] r) {
    }

    /** The room of the widgets page: under the status bar and above the dock with its page dots. */
    private static final float TOP = 40, BOTTOM = Phone.DOCK_Y - 14;
    private static float scrolled;

    private Widgets() {
    }

    /**
     * The widgets page of a screen that starts at {@code left} and is {@code width} wide: the clock and the photo
     * take a whole row, the others stand in pairs. Those of apps that are not installed are left out.
     */
    private static Card[] page(float left, float width) {
        Card[] cards = laid(left, width);
        scrolled = Math.max(0, Math.min(scrolled, overflow(cards)));
        for (Card c : cards) c.r[1] -= scrolled;
        return cards;
    }

    private static Card[] laid(float left, float width) {
        float x = left + 12, w = width - 24, half = (w - 8) / 2, y = TOP;
        java.util.List<Card> cards = new java.util.ArrayList<>();
        boolean second = false;
        for (App app : ALL) {
            if (!Home.has(app)) continue;
            boolean wide = app == Apps.CLOCK || app == Apps.PHOTOS || app == Apps.WEATHER;
            float h = app == Apps.CLOCK ? 74 : 66;
            if (wide && second) {
                y += 74;
                second = false;
            }
            cards.add(new Card(app, new float[]{second ? x + half + 8 : x, y, wide ? w : half, h}));
            if (wide) {
                y += h + 8;
            } else {
                if (second) y += 74;
                second = !second;
            }
        }
        return cards.toArray(Card[]::new);
    }

    /** How far the cards reach under the room above the dock. */
    private static float overflow(Card[] cards) {
        float bottom = 0;
        for (Card c : cards) bottom = Math.max(bottom, c.r[1] + c.r[3]);
        return Math.max(0, bottom - (BOTTOM - 2));
    }

    /** Rolls the widgets page by the wheel; false when it cannot go further that way. */
    static boolean scroll(double amount, float width) {
        float next = Math.max(0, Math.min(overflow(laid(0, width)), scrolled - (float) Math.signum(amount) * 40));
        if (next == scrolled) return false;
        scrolled = next;
        return true;
    }

    /** The card at a point of the widgets page, or null. */
    static Card at(double mx, double my, float left, float width) {
        return my < TOP - 4 || my > BOTTOM ? null : at(mx, my, page(left, width));
    }

    static Card at(double mx, double my, Card[] cards) {
        for (Card c : cards) {
            if (Draw.inside(mx, my, c.r[0], c.r[1], c.r[2], c.r[3])) return c;
        }
        return null;
    }

    static void drawPage(GuiGraphicsExtractor g, double mx, double my, float left, float width, boolean live) {
        drawPage(g, mx, my, left, width, live, 0);
    }

    /** The same while the home screen slides: moved by {@code dx}, and only the part still over the display is drawn. */
    static void drawPage(GuiGraphicsExtractor g, double mx, double my, float left, float width, boolean live, float dx) {
        // cards that do not fit are rolled to, not under the dock
        Draw.clip(g, left + Math.max(dx, 0), TOP - 4, left + width + Math.min(dx, 0), BOTTOM);
        draw(g, mx, my > BOTTOM ? -1 : my, page(left + dx, width), live);
        g.disableScissor();
    }

    static void draw(GuiGraphicsExtractor g, double mx, double my, Card[] cards, boolean live) {
        for (Card c : cards) {
            float x = c.r[0], y = c.r[1], w = c.r[2], h = c.r[3];
            Draw.roundRect(g, x, y, w, h, 14, PANEL);
            if (c.app == Apps.CLOCK) clock(g, x, y, w, h);
            else if (c.app == Apps.WEATHER) weather(g, x, y, w);
            else if (c.app == Apps.COMPASS) place(g, x, y, w);
            else if (c.app == Apps.STATUS) experience(g, x, y, w);
            else if (c.app == Apps.SETTINGS) battery(g, x, y, w);
            else if (c.app == Apps.MESSAGES) messages(g, x, y, w);
            else if (c.app == Apps.NOTES) note(g, x, y, w);
            else photo(g, x, y, w, h);
            if (live && Draw.inside(mx, my, x, y, w, h)) Draw.roundRect(g, x, y, w, h, 14, 0x18FFFFFF);
        }
    }

    private static void clock(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        String time = Phone.clock();
        float scale = Draw.shrink(time, h > 70 ? 4 : 3, w - 16);
        Draw.centered(g, time, x + w / 2, y + 10, scale, WHITE);
        String date = DateTimeFormatter.ofPattern("EEEE, d MMMM", Phone.locale()).format(LocalDateTime.now());
        date = Character.toUpperCase(date.charAt(0)) + date.substring(1);
        Draw.centered(g, Draw.fit(date, w - 12), x + w / 2, y + h - 18, SOFT);
    }

    private static void weather(GuiGraphicsExtractor g, float x, float y, float w) {
        Draw.text(g, WeatherApp.gameClock(), x + 8, y + 9, 1.5f, WHITE);
        String sky = WeatherApp.widget(g, x + w - 14, y + 15);
        Draw.text(g, Draw.fit(sky, w - 16), x + 8, y + 34, WHITE);
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        long time = level.getOverworldClockTime(), tick = Math.floorMod(time, 24000L);
        int phase = (int) Math.floorMod(time / 24000, 8L);
        String day = I18n.get("uphone.weather.day") + " " + (time / 24000 + 1);
        if (w < 140) { // half a row: the ticks and the moon
            Draw.text(g, Draw.fit(tick + " " + I18n.get("uphone.widget.ticks"), w - 34), x + 8, y + 48, SOFT);
            moon(g, x + w - 14, y + 46, 7, phase);
            return;
        }
        Draw.text(g, Draw.fit(day, w / 2 - 12), x + 8, y + 48, SOFT);
        float cx = x + w * 0.72f;
        moon(g, cx, y + 18, 11, phase);
        String name = I18n.get("uphone.moon." + phase);
        Draw.centered(g, name, cx, y + 34, Draw.shrink(name, 1, w / 2 - 10), WHITE);
        String at = tick + " " + I18n.get("uphone.widget.ticks") + " · " + I18n.get(partOfDay(tick));
        Draw.centered(g, at, cx, y + 48, Draw.shrink(at, 1, w / 2 - 6), SOFT);
    }

    /** Morning, day, evening or night, by the game's own ticks. */
    private static String partOfDay(long tick) {
        return "uphone.daytime." + (tick < 3000 ? "morning" : tick < 12000 ? "day" : tick < 13800 ? "evening"
                : tick < 22500 ? "night" : "morning");
    }

    /** The moon as the game counts its phases: 0 full, 4 new, waning first and waxing after. */
    private static void moon(GuiGraphicsExtractor g, float cx, float cy, int r, int phase) {
        Draw.circle(g, cx, cy, r, 0x40FFFFFF);
        float turn = (float) Math.cos(phase * Math.PI / 4);
        for (int row = -r; row < r; row++) {
            float half = (float) Math.sqrt(Math.max(0, r * r - (row + 0.5f) * (row + 0.5f)));
            float from = phase <= 4 ? -half : -half * turn, to = phase <= 4 ? half * turn : half;
            if (to - from > 0.4f) Draw.rect(g, cx + from, cy + row, to - from, 1, 0xFFF4EDC8);
        }
    }

    /** Where the player stands: the block, the dimension and the biome. */
    private static void place(GuiGraphicsExtractor g, float x, float y, float w) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var at = mc.player.blockPosition();
        Draw.text(g, Draw.fit("X " + at.getX() + "  Z " + at.getZ(), w - 12), x + 8, y + 7, WHITE);
        Draw.text(g, "Y " + at.getY(), x + 8, y + 19, SOFT);
        Draw.text(g, Draw.fit(dimension(mc.level.dimension().identifier()), w - 12), x + 8, y + 32, YELLOW);
        String biome = mc.level.getBiome(at).unwrapKey()
                .map(k -> I18n.get("biome." + k.identifier().getNamespace() + "." + k.identifier().getPath())).orElse("?");
        Draw.text(g, Draw.fit(biome, w - 12), x + 8, y + 45, SOFT);
    }

    static String dimension(net.minecraft.resources.Identifier id) {
        String key = "uphone.dimension." + id.getPath();
        return id.getNamespace().equals("minecraft") && net.minecraft.locale.Language.getInstance().has(key) ? I18n.get(key) : id.getPath();
    }

    /** The level and how far the next one is. */
    private static void experience(GuiGraphicsExtractor g, float x, float y, float w) {
        var p = Minecraft.getInstance().player;
        if (p == null) return;
        Draw.text(g, Draw.fit(I18n.get("uphone.status.level"), w - 16), x + 8, y + 7, SOFT);
        Draw.text(g, String.valueOf(p.experienceLevel), x + 8, y + 19, 2, 0xFF80FF20);
        float room = w - 16, full = room * Math.max(0, Math.min(1, p.experienceProgress));
        Draw.roundRect(g, x + 8, y + 39, room, 6, 3, 0x44FFFFFF);
        if (full > 0) Draw.roundRect(g, x + 8, y + 39, Math.max(6, full), 6, 3, 0xFF7ACB1C);
        int need = p.getXpNeededForNextLevel();
        Draw.text(g, Draw.fit(Math.round(p.experienceProgress * need) + " / " + need + " XP", w - 16), x + 8, y + 48, SOFT);
    }

    private static void battery(GuiGraphicsExtractor g, float x, float y, float w) {
        boolean charging = Battery.charging();
        String label = I18n.get(charging ? "uphone.battery.charging" : "uphone.battery.title");
        Draw.text(g, Draw.fit(label, w - 16), x + 8, y + 9, SOFT);
        Draw.text(g, Battery.percent() + "%", x + 8, y + 22, 2, WHITE);
        float room = w - 16, full = room * Battery.level() / 100;
        Draw.roundRect(g, x + 8, y + 48, room, 8, 4, 0x44FFFFFF);
        if (full > 0) {
            int color = charging || Battery.level() > 20 ? 0xFF34C759 : 0xFFFF3B30;
            Draw.roundRect(g, x + 8, y + 48, Math.max(8, full), 8, 4, color);
        }
    }

    private static void messages(GuiGraphicsExtractor g, float x, float y, float w) {
        int unread = Messenger.unreadTotal();
        Draw.image(g, Apps.MESSAGES.icon(), x + 8, y + 8, 20, 20, 96, 96);
        Draw.text(g, String.valueOf(unread), x + 34, y + 11, 2, WHITE);
        Messenger.Chat latest = unread == 0 ? null : Messenger.chats().stream()
                .filter(c -> c.unread > 0 && !Messenger.blocked(c)).findFirst().orElse(null);
        if (latest == null) {
            Draw.text(g, Draw.fit(I18n.get("uphone.widget.no_unread"), w - 16), x + 8, y + 40, SOFT);
            return;
        }
        Draw.text(g, Draw.fit(latest.shown(), w - 16), x + 8, y + 34, WHITE);
        Messenger.Msg last = latest.last;
        if (last != null && !Messenger.blocked(last.from)) {
            String text = last.media == null ? last.text : I18n.get("uphone.msg." + last.media.kind());
            Emoji.draw(g, Emoji.fit(text, w - 16), x + 8, y + 48, SOFT);
        }
    }

    private static void note(GuiGraphicsExtractor g, float x, float y, float w) {
        Draw.text(g, Draw.fit(Apps.NOTES.title(), w - 16), x + 8, y + 9, YELLOW);
        String[] note = ((NotesApp) Apps.NOTES).latest();
        if (note == null) {
            Draw.text(g, Draw.fit(I18n.get("uphone.notes.empty"), w - 16), x + 8, y + 28, SOFT);
            return;
        }
        String head = note[0].isBlank() ? I18n.get("uphone.notes.untitled") : note[0];
        Emoji.draw(g, Emoji.fit(head, w - 16), x + 8, y + 28, WHITE);
        Emoji.draw(g, Emoji.fit(note[1].strip().replace('\n', ' '), w - 16), x + 8, y + 44, SOFT);
    }

    private static void photo(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        if (((PhotosApp) Apps.PHOTOS).widget(g, x, y, w, h, 14)) return;
        Draw.image(g, Apps.PHOTOS.icon(), x + 12, y + (h - 32) / 2, 32, 32, 96, 96);
        Draw.text(g, Draw.fit(I18n.get("uphone.msg.no_photos"), w - 60), x + 52, y + h / 2 - 4, SOFT);
    }
}
