package dev.vlads.uphone.ui;

import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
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
    private static final int PANEL = 0x66101018, WHITE = 0xFFFFFFFF, SOFT = 0xCCFFFFFF, YELLOW = 0xFFFFD60A;

    /** One card: the app it opens and where it is: x, y, width, height. */
    record Card(App app, float[] r) {
    }

    private Widgets() {
    }

    /** The widgets page of a screen that starts at {@code left} and is {@code width} wide. */
    private static Card[] page(float left, float width) {
        float x = left + 12, w = width - 24, half = (w - 8) / 2, second = x + half + 8;
        return new Card[]{
                new Card(Apps.CLOCK, new float[]{x, 40, w, 74}),
                new Card(Apps.WEATHER, new float[]{x, 122, half, 66}),
                new Card(Apps.SETTINGS, new float[]{second, 122, half, 66}),
                new Card(Apps.MESSAGES, new float[]{x, 196, half, 66}),
                new Card(Apps.NOTES, new float[]{second, 196, half, 66}),
                new Card(Apps.PHOTOS, new float[]{x, 270, w, 66}),
        };
    }

    /** The card at a point of the widgets page, or null. */
    static Card at(double mx, double my, float left, float width) {
        return at(mx, my, page(left, width));
    }

    static Card at(double mx, double my, Card[] cards) {
        for (Card c : cards) {
            if (Draw.inside(mx, my, c.r[0], c.r[1], c.r[2], c.r[3])) return c;
        }
        return null;
    }

    static void drawPage(GuiGraphicsExtractor g, double mx, double my, float left, float width, boolean live) {
        draw(g, mx, my, page(left, width), live);
    }

    static void draw(GuiGraphicsExtractor g, double mx, double my, Card[] cards, boolean live) {
        for (Card c : cards) {
            float x = c.r[0], y = c.r[1], w = c.r[2], h = c.r[3];
            Draw.roundRect(g, x, y, w, h, 14, PANEL);
            if (c.app == Apps.CLOCK) clock(g, x, y, w, h);
            else if (c.app == Apps.WEATHER) weather(g, x, y, w);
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
        if (level != null) {
            String day = I18n.get("uphone.weather.day") + " " + (level.getOverworldClockTime() / 24000 + 1);
            Draw.text(g, Draw.fit(day, w - 16), x + 8, y + 48, SOFT);
        }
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
