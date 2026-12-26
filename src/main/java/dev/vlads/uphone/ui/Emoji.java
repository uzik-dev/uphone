package dev.vlads.uphone.ui;

import dev.vlads.uphone.UPhone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.LinkedHashMap;
import java.util.Map;

/** The phone's own emoji: ordinary emoji characters, drawn with the mod's colour pictures instead of the game font. */
public final class Emoji {
    public static final String[] ALL = {"😀", "😂", "😉", "😎", "😢", "😡", "😍", "😱", "🤔",
            "😴", "❤", "🔥", "👍", "👎", "👌", "💀", "🎉", "⭐",
            "😅", "🤣", "😊", "😘", "😛", "😭", "🙄", "😏", "😳",
            "🤡", "💩", "👻", "💎", "💰", "⚔", "💣", "✅", "❌"};
    // White: the pictures keep their own colours whatever colour the text around them is.
    private static final Style STYLE = Style.EMPTY.withFont(new FontDescription.Resource(UPhone.id("emoji"))).withColor(0xFFFFFF);

    private Emoji() {
    }

    private static boolean ours(int codePoint) {
        for (String e : ALL) if (e.codePointAt(0) == codePoint) return true;
        return false;
    }

    /** The text with its emoji in the emoji font. */
    public static Component styled(String s) {
        MutableComponent out = Component.empty();
        int from = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i), n = Character.charCount(cp);
            boolean emoji = ours(cp), selector = cp == 0xFE0F; // "draw as emoji" mark: nothing to show
            if (emoji || selector) {
                if (i > from) out.append(Component.literal(s.substring(from, i)));
                if (emoji) out.append(Component.literal(s.substring(i, i + n)).setStyle(STYLE));
                from = i + n;
            }
            i += n;
        }
        if (from < s.length()) out.append(Component.literal(s.substring(from)));
        return out;
    }

    /** The last texts drawn or measured, ready made: lists ask for the same ones every frame. Never handed out. */
    private static final Map<String, Component> MADE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Component> eldest) {
            return size() > 256;
        }
    };

    private static Component made(String s) {
        Component c = MADE.get(s);
        if (c == null) MADE.put(s, c = styled(s));
        return c;
    }

    public static int width(String s) {
        return Draw.font().width(made(s));
    }

    public static void draw(GuiGraphicsExtractor g, String s, float x, float y, int argb) {
        g.text(Draw.font(), made(s), Math.round(x), Math.round(y), Draw.ink(argb), false);
    }

    /** Like {@link Draw#fit}, for text that may hold emoji. */
    public static String fit(String s, float width) {
        if (width(s) <= width) return s;
        // Halving, and no further than a line could ever hold: this runs every frame on text from other players.
        int lo = 0, hi = s.codePointCount(0, Math.min(s.length(), 200));
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (width(s.substring(0, s.offsetByCodePoints(0, mid)) + "…") <= width) lo = mid;
            else hi = mid - 1;
        }
        return s.substring(0, s.offsetByCodePoints(0, lo)) + "…";
    }
}
