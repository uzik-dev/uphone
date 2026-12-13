package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Util;
import net.minecraft.world.level.biome.Biome;

/**
 * The weather where the player stands: biome, a temperature made from it, rain and the in-game time. On the open Duo
 * the weather now stands on the left and what comes next on the right.
 */
public class WeatherApp extends App {
    enum Sky {CLEAR, NIGHT, RAIN, SNOW, STORM}

    public WeatherApp() {
        super("weather");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return top(sky());
    }

    private static int top(Sky s) {
        return switch (s) {
            case CLEAR -> 0xFF3A8EE6;
            case NIGHT -> 0xFF0E1630;
            case RAIN, SNOW -> 0xFF5C6B7A;
            case STORM -> 0xFF2E3440;
        };
    }

    private static int bottom(Sky s) {
        return switch (s) {
            case CLEAR -> 0xFF8CC8FF;
            case NIGHT -> 0xFF2B3B66;
            case RAIN, SNOW -> 0xFF8E9AA6;
            case STORM -> 0xFF4C566A;
        };
    }

    static long gameTime() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? 6000 : level.getOverworldClockTime();
    }

    public static boolean night() {
        long t = Math.floorMod(gameTime(), 24000L);
        return t >= 13000 && t < 23000;
    }

    /** The time of the game's day as a clock shows it. */
    public static String gameClock() {
        long day = Math.floorMod(gameTime(), 24000L);
        return String.format("%d:%02d", (day / 1000 + 6) % 24, day % 1000 * 60 / 1000);
    }

    /** For the home screen's widget: draws the little picture of the sky now and gives its name. */
    public static String widget(GuiGraphicsExtractor g, float cx, float cy) {
        Sky s = sky();
        drawSmallSymbol(g, s, cx, cy);
        return tr("uphone.weather." + s.name().toLowerCase());
    }

    static Sky sky() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return Sky.CLEAR;
        if (level.isThundering()) return Sky.STORM;
        if (level.isRaining()) {
            Biome.Precipitation p = level.getBiome(mc.player.blockPosition()).value().getPrecipitationAt(mc.player.blockPosition(), 63);
            if (p == Biome.Precipitation.SNOW) return Sky.SNOW;
            if (p == Biome.Precipitation.RAIN) return Sky.RAIN;
        }
        return night() ? Sky.NIGHT : Sky.CLEAR;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        int w = Phone.W, h = Phone.H;
        Sky sky = sky();
        g.fillGradient(0, 0, w, h, Draw.safe(top(sky)), Draw.safe(bottom(sky)));
        if (mc.level == null || mc.player == null) return;

        BlockPos pos = mc.player.blockPosition();
        Holder<Biome> biome = mc.level.getBiome(pos);
        String place = biome.unwrapKey().map(k -> tr(Util.makeDescriptionId("biome", k.identifier()))).orElse("?");
        int temp = Math.round(biome.value().getBaseTemperature() * 25 - 5 - Math.max(0, pos.getY() - 80) / 12f)
                - (night() ? 4 : 0);

        if (Ui.broad()) {
            Ui.column(g, 0, w / 2, () -> {
                g.pose().translate(0, 90);
                now(g, sky, place, temp);
            });
            Ui.column(g, w / 2f, w / 2, () -> {
                g.pose().translate(0, -76);
                later(g, sky, temp);
            });
        } else {
            now(g, sky, place, temp);
            later(g, sky, temp);
        }
    }

    private void now(GuiGraphicsExtractor g, Sky sky, String place, int temp) {
        int w = Phone.W;
        Draw.centered(g, Draw.fit(place, w - 30), w / 2f, 56, 2, 0xFFFFFFFF);
        Draw.centered(g, temp + "°", w / 2f + 4, 80, 6, 0xFFFFFFFF);
        Draw.centered(g, tr("uphone.weather." + sky.name().toLowerCase()), w / 2f, 134, 0xFFFFFFFF);
        drawSymbol(g, sky, w / 2f, 170);
    }

    private void later(GuiGraphicsExtractor g, Sky sky, int temp) {
        int w = Phone.W;

        long t = gameTime();
        long day = Math.floorMod(t, 24000L);
        int hours = (int) ((day / 1000 + 6) % 24), minutes = (int) (day % 1000 * 60 / 1000);
        Draw.roundRect(g, 14, 214, w - 28, 116, 14, 0x33FFFFFF);
        Draw.text(g, tr("uphone.weather.forecast").toUpperCase(Phone.locale()), 26, 224, 0xBBFFFFFF);
        Draw.rect(g, 26, 236, w - 52, 0.5f, 0x55FFFFFF);
        // The next five in-game hours.
        for (int i = 0; i < 5; i++) {
            int hr = (hours + i) % 24;
            float cx = 34 + i * (w - 68) / 4f;
            Draw.centered(g, i == 0 ? tr("uphone.weather.now") : hr + "", cx, 246, 0xFFFFFFFF);
            boolean dark = hr >= 19 || hr < 6;
            Sky s = sky == Sky.CLEAR || sky == Sky.NIGHT ? (dark ? Sky.NIGHT : Sky.CLEAR) : sky;
            drawSmallSymbol(g, s, cx, 272);
            Draw.centered(g, (temp + (dark ? -3 : 0) + (i % 2)) + "°", cx, 292, 0xFFFFFFFF);
        }

        Draw.roundRect(g, 14, 340, (w - 36) / 2f, 60, 14, 0x33FFFFFF);
        Draw.roundRect(g, 22 + (w - 36) / 2f, 340, (w - 36) / 2f, 60, 14, 0x33FFFFFF);
        Draw.text(g, tr("uphone.weather.time").toUpperCase(Phone.locale()), 24, 350, 0xBBFFFFFF);
        Draw.text(g, String.format("%d:%02d", hours, minutes), 24, 366, 2, 0xFFFFFFFF);
        float rx = 32 + (w - 36) / 2f;
        Draw.text(g, tr("uphone.weather.day").toUpperCase(Phone.locale()), rx, 350, 0xBBFFFFFF);
        Draw.text(g, String.valueOf(t / 24000 + 1), rx, 366, 2, 0xFFFFFFFF);
    }

    private static void drawSymbol(GuiGraphicsExtractor g, Sky s, float cx, float cy) {
        switch (s) {
            case CLEAR -> {
                Draw.circle(g, cx, cy, 16, 0x55FFD60A);
                Draw.circle(g, cx, cy, 12, 0xFFFFD60A);
            }
            case NIGHT -> {
                Draw.circle(g, cx, cy, 12, Ui.GROUP_BG);
                Draw.circle(g, cx + 6, cy - 4, 10, Draw.mix(top(s), bottom(s), 0.4f));
            }
            default -> {
                cloud(g, cx, cy, 1, Ui.GROUP_BG);
                int drop = s == Sky.SNOW ? 0xFFFFFFFF : 0xFF7FC4FF;
                for (int i = -1; i <= 1; i++) Draw.roundRect(g, cx + i * 8 - 1, cy + 12, 2.5f, s == Sky.SNOW ? 2.5f : 6, 1.2f, drop);
                if (s == Sky.STORM) Draw.roundRect(g, cx + 2, cy + 10, 3, 9, 1, 0xFFFFD60A);
            }
        }
    }

    private static void drawSmallSymbol(GuiGraphicsExtractor g, Sky s, float cx, float cy) {
        switch (s) {
            case CLEAR -> Draw.circle(g, cx, cy, 6, 0xFFFFD60A);
            case NIGHT -> {
                Draw.circle(g, cx, cy, 6, Ui.GROUP_BG);
                Draw.circle(g, cx + 3, cy - 2, 5, 0xFF6B7FAF);
            }
            default -> cloud(g, cx, cy, 0.45f, Ui.GROUP_BG);
        }
    }

    private static void cloud(GuiGraphicsExtractor g, float cx, float cy, float s, int color) {
        Draw.circle(g, cx - 7 * s, cy + 2 * s, 8 * s, color);
        Draw.circle(g, cx + 4 * s, cy - 3 * s, 11 * s, color);
        Draw.roundRect(g, cx - 15 * s, cy + 2 * s, 32 * s, 9 * s, 4.5f * s, color);
    }
}
