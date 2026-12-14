package dev.vlads.uphone.apps;

import dev.vlads.uphone.net.Avatars;
import dev.vlads.uphone.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

/** Round avatars: the player's face when they are on this server, else a coloured circle with an initial. */
final class Avatar {
    private static final int[] COLORS = {0xFFFF9500, 0xFF34C759, 0xFF5856D6, 0xFFFF2D55, 0xFF5AC8FA, 0xFFAF52DE, 0xFFFFCC00, 0xFF30B0C7};

    private Avatar() {
    }

    static PlayerInfo info(String nick) {
        ClientPacketListener net = Minecraft.getInstance().getConnection();
        if (net == null) return null;
        for (PlayerInfo p : net.getOnlinePlayers()) if (p.getProfile().name().equalsIgnoreCase(nick)) return p;
        return null;
    }

    /** bg is the colour behind the avatar; it rounds off the square face. */
    static void player(GuiGraphicsExtractor g, String nick, float x, float y, float size, int bg) {
        // A pixel inside the round mask: rounded apart, the two would leave a line of the picture sticking out.
        float e = 1 / Draw.k;
        Avatars.Picture own = Avatars.CHAT.get(nick); // the picture that player chose, if any
        if (own != null) {
            Draw.image(g, own.tex(), Math.round(x) + e, Math.round(y) + e, Math.round(size) - 2 * e, Math.round(size) - 2 * e,
                    own.w(), own.h());
            // The mask takes the colour as it is: the dark theme's turn of it is asked for here.
            Draw.cornerMask(g, Math.round(x), Math.round(y), Math.round(size), Math.round(size), Math.round(size) / 2f, Draw.paper(bg));
            return;
        }
        PlayerInfo p = info(nick);
        if (p != null) {
            g.pose().pushMatrix();
            g.pose().translate(Math.round(x) + e, Math.round(y) + e);
            g.pose().scale((Math.round(size) - 2 * e) / Math.round(size));
            PlayerFaceExtractor.extractRenderState(g, p.getSkin(), 0, 0, Math.round(size));
            g.pose().popMatrix();
            Draw.cornerMask(g, Math.round(x), Math.round(y), Math.round(size), Math.round(size), Math.round(size) / 2f, Draw.paper(bg));
            return;
        }
        int color = COLORS[Math.floorMod(nick.toLowerCase().hashCode(), COLORS.length)];
        Draw.circle(g, x + size / 2, y + size / 2, size / 2, color);
        String initial = nick.isEmpty() ? "?" : nick.substring(0, 1).toUpperCase();
        float s = size >= 30 ? 2 : 1;
        Draw.centered(g, initial, x + size / 2 + 0.5f, y + size / 2 - 4 * s, s, 0xFFFFFFFF);
    }

    /** The group's own picture, or two heads on grey. bg is the colour behind it. */
    static void group(GuiGraphicsExtractor g, String chatId, float x, float y, float size, int bg) {
        Avatars.Picture own = Avatars.GROUP.get(chatId);
        if (own != null) {
            float e = 1 / Draw.k;
            Draw.image(g, own.tex(), Math.round(x) + e, Math.round(y) + e, Math.round(size) - 2 * e, Math.round(size) - 2 * e,
                    own.w(), own.h());
            Draw.cornerMask(g, Math.round(x), Math.round(y), Math.round(size), Math.round(size), Math.round(size) / 2f, Draw.paper(bg));
            return;
        }
        Draw.circle(g, x + size / 2, y + size / 2, size / 2, 0xFFB8BCC6);
        float u = size / 34f;
        Draw.circle(g, x + 12.5f * u, y + 13 * u, 4.5f * u, 0xFFFFFFFF);
        Draw.circle(g, x + 21.5f * u, y + 13 * u, 4.5f * u, 0xFFFFFFFF);
        Draw.roundRect(g, x + 6 * u, y + 19 * u, 13 * u, 8 * u, 4 * u, 0xFFFFFFFF);
        Draw.roundRect(g, x + 15 * u, y + 19 * u, 13 * u, 8 * u, 4 * u, 0xFFFFFFFF);
    }
}
