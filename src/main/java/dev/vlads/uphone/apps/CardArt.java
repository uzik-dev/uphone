package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/** The faces and backs of both decks, drawn in code: suits and signs are shapes made into textures as needed. */
final class CardArt {
    /** The first four are the suits, in the order of {@link DurakRules#suit}. */
    static final int SPADE = 0, CLUB = 1, DIAMOND = 2, HEART = 3, SKIP = 4, TURN_BACK = 5;
    private static final int RED = 0xFFD0252F, BLACK = 0xFF1B1B22, PAPER = 0xFFF8F6F0, EDGE = 0x66000000;
    private static final int DIM = 0x73000000;
    /** The colours of UUNO: red, yellow, green, blue. */
    static final int[] COLOURS = {0xFFD63A3F, 0xFFE6A400, 0xFF2E9E4B, 0xFF2B68D8};

    private static final Map<Integer, Identifier> SHAPES = new HashMap<>();

    private CardArt() {
    }

    static void shape(GuiGraphicsExtractor g, int shape, float cx, float cy, float size, int color) {
        int px = Math.max(4, Math.min(160, Math.round(size * Draw.k)));
        Draw.image(g, texture(shape, px), cx - size / 2, cy - size / 2, size, size, px, px, color);
    }

    private static Identifier texture(int shape, int px) {
        return SHAPES.computeIfAbsent(px * 8 + shape, key -> {
            NativeImage img = new NativeImage(px, px, false);
            for (int y = 0; y < px; y++) {
                for (int x = 0; x < px; x++) {
                    int hits = 0;
                    for (int i = 0; i < 9; i++) {
                        float u = (x + (i % 3 + 0.5f) / 3) / px * 2 - 1;
                        float v = (y + (i / 3 + 0.5f) / 3) / px * 2 - 1;
                        if (covers(shape, u, v)) hits++;
                    }
                    img.setPixel(x, y, Draw.withAlpha(0xFFFFFF, hits / 9f));
                }
            }
            Identifier id = UPhone.id("cards/" + key);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone card sign", img));
            return id;
        });
    }

    /** Whether the point of a -1..1 square (v down) is inside the shape. */
    private static boolean covers(int shape, float u, float v) {
        return switch (shape) {
            case HEART -> heart(u * 1.2f, 0.12f - v * 1.2f);
            case DIAMOND -> Math.abs(u) / 0.74f + Math.abs(v) <= 1;
            case SPADE -> heart(u * 1.28f, v * 1.45f + 0.3f) || v > 0.3f && Math.abs(u) <= (v - 0.3f) * 0.45f + 0.04f;
            case CLUB -> disc(u, v + 0.48f) || disc(u + 0.49f, v - 0.18f) || disc(u - 0.49f, v - 0.18f)
                    || u * u + v * v <= 0.06f || v > 0 && Math.abs(u) <= v * 0.34f + 0.05f;
            case SKIP -> {
                float r = (float) Math.sqrt(u * u + v * v);
                yield r <= 0.96f && (r >= 0.66f || Math.abs(u - v) <= 0.22f);
            }
            default -> { // two arrows, one each way, along the rising diagonal
                float a = (u - v) * 0.7071f, b = (u + v) * 0.7071f;
                yield arrow(a, b + 0.36f) || arrow(-a, b - 0.36f);
            }
        };
    }

    private static boolean heart(float x, float y) {
        float k = x * x + y * y - 1;
        return k * k * k - x * x * y * y * y <= 0;
    }

    private static boolean disc(float u, float v) {
        return u * u + v * v <= 0.45f * 0.45f;
    }

    private static boolean arrow(float along, float across) {
        if (along >= -0.75f && along <= 0.3f) return Math.abs(across) <= 0.15f;
        return along > 0.3f && Math.abs(across) <= (0.98f - along) * 0.5f;
    }

    private static void paper(GuiGraphicsExtractor g, float x, float y, float w, float h, int fill) {
        Draw.roundRect(g, x - 0.7f, y - 0.7f, w + 1.4f, h + 1.4f, w * 0.14f + 0.7f, EDGE);
        Draw.roundRect(g, x, y, w, h, w * 0.14f, fill);
    }

    private static void dim(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        Draw.roundRect(g, x, y, w, h, w * 0.14f, DIM);
    }

    /** The middle of the text at (cx, cy). */
    private static void label(GuiGraphicsExtractor g, String s, float cx, float cy, float scale, int color) {
        Draw.centered(g, s, cx, cy - 3.5f * scale, scale, color);
    }

    /** The cloth of a card table: a darker rim, a lighter oval-cornered field, a faint weave and a stitched edge. */
    static void felt(GuiGraphicsExtractor g, int base) {
        felt(g, base, 104, 226);
    }

    /** The same on the field from {@code top} down {@code height}. */
    static void felt(GuiGraphicsExtractor g, int base, float top, float height) {
        int w = dev.vlads.uphone.ui.Phone.W;
        Draw.rect(g, 0, 0, w, dev.vlads.uphone.ui.Phone.H, 0x40000000);
        Draw.roundRect(g, 4, top, w - 8, height, 34, Draw.mix(base, 0xFF000000, 0.15f));
        Draw.roundRect(g, 6, top + 2, w - 12, height - 4, 32, Draw.mix(base, 0xFFFFFFFF, 0.1f));
        // The weave: thin lines of cloth, light and dark in turn.
        for (float x = 14; x < w - 14; x += 6) Draw.rect(g, x, top + 12, 1, height - 24, (int) (x / 6) % 2 == 0 ? 0x0CFFFFFF : 0x08000000);
        // The stitching along the edge.
        for (float x = 22; x < w - 22; x += 7) {
            Draw.rect(g, x, top + 7, 3, 1, 0x30FFFFFF);
            Draw.rect(g, x, top + height - 8, 3, 1, 0x30FFFFFF);
        }
    }

    // ---- the deck of thirty-six ----

    static String rank(int rank) {
        return rank < 5 ? Integer.toString(6 + rank) : App.tr("uphone.durak.rank" + rank);
    }

    static int suitColor(int suit) {
        return suit >= DIAMOND ? RED : BLACK;
    }

    static void playing(GuiGraphicsExtractor g, int card, float x, float y, float w, float h, boolean dimmed) {
        int suit = DurakRules.suit(card), ink = suitColor(suit);
        float s = w / 34f;
        paper(g, x, y, w, h, PAPER);
        label(g, rank(DurakRules.rank(card)), x + 7.5f * s, y + 7.5f * s, s, ink);
        shape(g, suit, x + 7.5f * s, y + 17 * s, 9 * s, ink);
        shape(g, suit, x + w * 0.6f, y + h * 0.66f, w * 0.52f, ink);
        if (dimmed) dim(g, x, y, w, h);
    }

    static void playingBack(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        paper(g, x, y, w, h, PAPER);
        Draw.roundRect(g, x + w * 0.08f, y + w * 0.08f, w * 0.84f, h - w * 0.16f, w * 0.1f, 0xFF8E2434);
        shape(g, DIAMOND, x + w / 2, y + h / 2, w * 0.72f, 0xFFE9C46A);
        shape(g, DIAMOND, x + w / 2, y + h / 2, w * 0.4f, 0xFF8E2434);
    }

    // ---- UUNO ----

    static void uuno(GuiGraphicsExtractor g, int card, float x, float y, float w, float h, boolean dimmed) {
        int colour = UnoRules.colour(card), value = UnoRules.value(card);
        int fill = colour < 0 ? BLACK : COLOURS[colour], ink = colour < 0 ? BLACK : fill;
        float s = w / 36f, cx = x + w / 2, cy = y + h / 2;
        paper(g, x, y, w, h, PAPER);
        Draw.roundRect(g, x + 2 * s, y + 2 * s, w - 4 * s, h - 4 * s, w * 0.1f, fill);
        shape(g, DIAMOND, cx, cy, w, PAPER); // our own mark: a tall rhombus, not an oval
        float cornerX = x + 8 * s, cornerY = y + 9 * s;
        switch (value) {
            case UnoRules.SKIP, UnoRules.REVERSE -> {
                int sign = value == UnoRules.SKIP ? SKIP : TURN_BACK;
                shape(g, sign, cx, cy, w * 0.52f, ink);
                shape(g, sign, cornerX, cornerY, 9 * s, PAPER);
            }
            case UnoRules.WILD -> {
                swatches(g, cx, cy, w * 0.19f);
                swatches(g, cornerX, cornerY, 3.5f * s);
            }
            default -> {
                String text = value == UnoRules.TWO ? "+2" : value == UnoRules.FOUR ? "+4" : Integer.toString(value);
                // a six and a nine are told apart by the line under them
                label(g, text, cx, cy, (text.length() > 1 ? 1.4f : 2.2f) * s, ink);
                if (value == 6 || value == 9) Draw.rect(g, cx - 5 * s, cy + 9 * s, 10 * s, 1.4f * s, ink);
                label(g, text, cornerX, cornerY, 0.9f * s, PAPER);
                if (value == UnoRules.FOUR) swatches(g, x + w - 8 * s, y + h - 9 * s, 3.5f * s);
            }
        }
        if (dimmed) dim(g, x, y, w, h);
    }

    /** The four colours in a square. */
    private static void swatches(GuiGraphicsExtractor g, float cx, float cy, float side) {
        for (int i = 0; i < 4; i++) {
            Draw.rect(g, cx + (i % 2 == 0 ? -side : 0), cy + (i < 2 ? -side : 0), side, side, COLOURS[i]);
        }
    }

    static void uunoBack(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        paper(g, x, y, w, h, PAPER);
        Draw.roundRect(g, x + w * 0.07f, y + w * 0.07f, w * 0.86f, h - w * 0.14f, w * 0.1f, 0xFF232048);
        for (int i = 0; i < 4; i++) {
            Draw.rect(g, x + w * (0.18f + 0.16f * i), y + h * (0.12f + 0.04f * i), w * 0.16f, h * 0.1f, COLOURS[i]);
            Draw.rect(g, x + w * (0.18f + 0.16f * i), y + h * (0.66f + 0.04f * i), w * 0.16f, h * 0.1f, COLOURS[i]);
        }
        label(g, "UU", x + w / 2, y + h / 2, w / 24f, PAPER);
    }
}
