package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The streamer mode in the game: banned words are starred where they are shown, on this screen only; nothing that is
 * kept or sent changes. The phone's text is caught as it is drawn ({@code mixin.TextCensorMixin}) while one of the
 * mod's HUD elements draws, the game's chat as it is laid into lines ({@code mixin.ChatCensorMixin}).
 */
public final class Censor {
    /** How deep the drawing is inside the phone's own HUD elements, and inside a box being typed in. */
    private static int phone, typing;
    private static CensorMatcher matcher;

    private Censor() {
    }

    public static void phone(boolean begin) {
        phone += begin ? 1 : -1;
    }

    /** What is typed is shown as it is: stars would not match the caret, and it is the player's own. */
    public static void typing(boolean begin) {
        typing += begin ? 1 : -1;
    }

    private static CensorMatcher matcher() {
        if (matcher == null) {
            PhoneConfig c = PhoneConfig.get();
            matcher = new CensorMatcher(c.censorBuiltin, c.censorWords);
        }
        return matcher;
    }

    /** The switch or the words changed: the chat already on screen is laid out again. */
    public static void changed() {
        matcher = null;
        Minecraft mc = Minecraft.getInstance();
        mc.gui.hud.getChat().rescaleChat();
    }

    /** A line about to be drawn: the same one unless it is the phone's and holds a banned word. */
    public static FormattedCharSequence drawn(FormattedCharSequence line) {
        if (phone == 0 || typing > 0 || !PhoneConfig.get().streamer) return line;
        StringBuilder text = new StringBuilder();
        line.accept((at, style, cp) -> {
            text.appendCodePoint(cp);
            return true;
        });
        boolean[] mask = matcher().mask(text.toString());
        if (mask == null) return line;
        return sink -> {
            int[] i = {0};
            return line.accept((at, style, cp) -> {
                boolean hide = mask[i[0]];
                i[0] += Character.charCount(cp);
                return sink.accept(at, style, hide ? '*' : cp);
            });
        };
    }

    private record Piece(Style style, String text) {
    }

    /** A chat message with its styles kept: the same object when there is nothing to hide. */
    public static Component chat(Component message) {
        if (!PhoneConfig.get().streamer) return message;
        List<Piece> pieces = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        message.visit((FormattedText.StyledContentConsumer<Object>) (style, part) -> {
            pieces.add(new Piece(style, part));
            text.append(part);
            return Optional.empty();
        }, Style.EMPTY);
        boolean[] mask = matcher().mask(text.toString());
        if (mask == null) return message;
        MutableComponent out = Component.empty();
        int at = 0;
        for (Piece p : pieces) {
            StringBuilder shown = new StringBuilder(p.text.length());
            for (int i = 0; i < p.text.length(); ) {
                int cp = p.text.codePointAt(i);
                if (mask[at + i]) shown.append('*');
                else shown.appendCodePoint(cp);
                i += Character.charCount(cp);
            }
            at += p.text.length();
            out.append(Component.literal(shown.toString()).setStyle(p.style));
        }
        return out;
    }
}
