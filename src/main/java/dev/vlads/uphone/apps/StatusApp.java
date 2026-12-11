package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.Locale;

/**
 * The state of the player and the world in a few lines: health, food, place, biome, day, time, frame rate and ping. In
 * two columns on the open Duo.
 */
public class StatusApp extends App {
    private static final long STARTED = System.currentTimeMillis();
    private static final float TOP = 76, ROW = 24;

    public StatusApp() {
        super("status");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    private static String biome(Minecraft mc) {
        var key = mc.level.getBiome(mc.player.blockPosition()).unwrapKey();
        if (key.isEmpty()) return "?";
        var id = key.get().identifier();
        String k = "biome." + id.getNamespace() + "." + id.getPath();
        String name = I18n.get(k);
        return name.equals(k) ? id.getPath().replace('_', ' ') : name;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (mc.player == null || mc.level == null) return;
        long day = mc.level.getOverworldClockTime();
        int ticks = (int) ((day % 24000 + 6000) % 24000);
        String[][] rows = {
                {tr("uphone.status.health"), String.format(Locale.ROOT, "%.0f / %.0f", mc.player.getHealth(), mc.player.getMaxHealth())},
                {tr("uphone.status.food"), mc.player.getFoodData().getFoodLevel() + " / 20"},
                {tr("uphone.status.level"), String.valueOf(mc.player.experienceLevel)},
                {tr("uphone.status.position"), mc.player.getBlockX() + " " + mc.player.getBlockY() + " " + mc.player.getBlockZ()},
                {tr("uphone.status.biome"), biome(mc)},
                {tr("uphone.status.day"), String.valueOf(day / 24000 + 1)},
                {tr("uphone.status.time"), String.format(Locale.ROOT, "%02d:%02d", ticks / 1000, ticks % 1000 * 60 / 1000)},
                {tr("uphone.status.fps"), String.valueOf(mc.getFps())},
                {tr("uphone.status.ping"), ping(mc)},
                {tr("uphone.status.session"), String.format(Locale.ROOT, "%d:%02d", (System.currentTimeMillis() - STARTED) / 3600000, (System.currentTimeMillis() - STARTED) / 60000 % 60)}};
        if (Ui.broad()) { // the player on the left, the world and the game on the right
            int half = Phone.W / 2, split = rows.length / 2;
            Ui.column(g, 0, half, () -> list(g, rows, 0, split));
            Ui.column(g, half, half, () -> list(g, rows, split, rows.length));
        } else {
            list(g, rows, 0, rows.length);
        }
    }

    private static void list(GuiGraphicsExtractor g, String[][] rows, int from, int to) {
        Ui.group(g, TOP, to - from, ROW);
        for (int i = from; i < to; i++) {
            float y = TOP + (i - from) * ROW + 8;
            Draw.text(g, rows[i][0], 24, y, Ui.LABEL);
            String v = Draw.fit(rows[i][1], Phone.W - 110);
            Draw.text(g, v, Phone.W - 24 - Draw.font().width(v), y, Ui.SECONDARY);
        }
    }

    private static String ping(Minecraft mc) {
        var conn = mc.getConnection();
        var info = conn == null ? null : conn.getPlayerInfo(mc.player.getUUID());
        return info == null ? "-" : info.getLatency() + " ms";
    }
}
