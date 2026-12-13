package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.FormattedText;

import java.util.ArrayList;
import java.util.List;

/** Pieces shared by the small apps: a page in the middle of a wide screen, buttons, wrapped text, friends. */
final class Pocket {
    interface Drawing {
        void draw(GuiGraphicsExtractor g, double mx, double my);
    }

    interface Touch {
        boolean at(double mx, double my);
    }

    private Pocket() {
    }

    private static int columnW() {
        return Math.min(Phone.W, 300);
    }

    private static float columnX() {
        return (Phone.W - columnW()) / 2f;
    }

    /** Draws a page made for a phone in the middle of a wide screen; the page sees the column's own width. */
    static void page(GuiGraphicsExtractor g, double mx, double my, Drawing page) {
        float x = columnX();
        Ui.column(g, x, columnW(), () -> page.draw(g, mx - x, my));
    }

    /** The same for a tap. */
    static boolean tap(double mx, double my, Touch page) {
        float x = columnX();
        boolean[] hit = new boolean[1];
        Ui.column(columnW(), () -> hit[0] = page.at(mx - x, my));
        return hit[0];
    }

    static void button(GuiGraphicsExtractor g, double mx, double my, float x, float y, float w, float h, String label, int fill, int ink) {
        Draw.roundRect(g, x, y, w, h, Math.min(11, h / 2),
                Draw.inside(mx, my, x, y, w, h) ? Draw.mix(fill, 0xFF000000, 0.12f) : fill);
        Draw.centered(g, Draw.fit(label, w - 6), x + w / 2, y + h / 2 - 4, ink);
    }

    /** Text in as many lines as it takes, {@code center}ed on x or starting there. Returns the y under it. */
    static float wrap(GuiGraphicsExtractor g, String text, float x, float y, float width, int color, boolean center) {
        for (var line : Draw.font().split(FormattedText.of(text), Math.max(20, (int) width))) {
            int at = center ? Math.round(x - Draw.font().width(line) / 2f) : Math.round(x);
            g.text(Draw.font(), line, at, Math.round(y), Draw.ink(color), false);
            y += 10;
        }
        return y;
    }

    /** The nick this phone is known by, also before the relay has answered. */
    static String me() {
        return Messenger.me().isEmpty() ? Minecraft.getInstance().getUser().getName() : Messenger.me();
    }

    static boolean nick(String s) {
        return s != null && s.matches("[A-Za-z0-9_]{1,16}");
    }

    /** Whether the list has that nick, however it is spelled. */
    static boolean has(List<String> nicks, String nick) {
        return nicks.stream().anyMatch(nick::equalsIgnoreCase);
    }

    /** Friends: the contacts and the people talked to one to one, without the blocked. */
    static List<String> friends() {
        List<String> out = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (PhoneConfig.Contact c : PhoneConfig.get().contacts) names.add(c.nick);
        for (Messenger.Chat c : Messenger.chats()) if (!c.group()) names.add(c.title());
        for (String n : names) {
            if (nick(n) && !n.equalsIgnoreCase(me()) && !Messenger.blocked(n) && !has(out, n)) out.add(n);
        }
        return out;
    }

    /** The one-to-one chat with that player, or null while there is none. */
    static Messenger.Chat dm(String nick) {
        for (Messenger.Chat c : Messenger.chats()) if (!c.group() && c.title().equalsIgnoreCase(nick)) return c;
        return null;
    }

    /** How far the player is from a spot, over the ground. */
    static long far(double x, double z) {
        var player = Minecraft.getInstance().player;
        return player == null ? 0 : Math.round(Math.hypot(x - player.getX(), z - player.getZ()));
    }

    /** The way to a spot by where the player looks: up is straight ahead. */
    static String arrow(double x, double z) {
        var player = Minecraft.getInstance().player;
        if (player == null) return "";
        double to = Math.toDegrees(Math.atan2(-(x - player.getX()), z - player.getZ()));
        int eighth = Math.floorMod((int) Math.round((to - player.getYRot()) / 45), 8);
        return new String[]{"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"}[eighth];
    }

    /** An item drawn at any size. */
    static void item(GuiGraphicsExtractor g, net.minecraft.world.item.ItemStack stack, float x, float y, float scale) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.fakeItem(stack, 0, 0);
        g.pose().popMatrix();
    }

    /** The key of the dimension the player is in, "overworld", or empty outside a world. */
    static String dimension() {
        var mc = Minecraft.getInstance();
        return mc.level == null ? "" : mc.level.dimension().identifier().getPath();
    }

    static String dimensionName(String dim) {
        return switch (dim) {
            case "overworld", "the_nether", "the_end" -> I18n.get("uphone.pocket.dim." + dim);
            default -> dim.replace('_', ' ');
        };
    }
}
