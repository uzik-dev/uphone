package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * How the system looks inside apps. A UPhone keeps its own look; a Samsuzh is in the manner of One UI (big round
 * cards, the title in the middle); a Goozle in the manner of Material, its colour taken from the wallpaper.
 */
public final class Style {
    public enum Look {UPHONE, SAMSUZH, GOOZLE}

    /** The wallpapers' Material colours: aurora, sunset, ocean, forest. */
    private static final int[] SEEDS = {0xFF6750A4, 0xFF9C4234, 0xFF00668A, 0xFF386A20};

    private Style() {
    }

    public static Look look() {
        PhoneModel m = Phone.INSTANCE.model();
        if (!m.android()) return Look.UPHONE;
        return m == PhoneModel.SLATE ? Look.GOOZLE : Look.SAMSUZH;
    }

    public static boolean android() {
        return look() != Look.UPHONE;
    }

    private static int seed() {
        return SEEDS[Math.floorMod(PhoneConfig.get().wallpaper, SEEDS.length)];
    }

    /** The colour of things to tap. */
    public static int accent() {
        return switch (look()) {
            case UPHONE -> 0xFF0A84FF;
            case SAMSUZH -> 0xFF0A72E8;
            case GOOZLE -> seed();
        };
    }

    private static int washed(float white) {
        return Draw.mix(seed(), 0xFFFFFFFF, white);
    }

    public static int page() {
        return switch (look()) {
            case UPHONE -> 0xFFF2F2F7;
            case SAMSUZH -> 0xFFF1F1F3;
            case GOOZLE -> washed(0.96f);
        };
    }

    public static int cardColor() {
        return look() == Look.GOOZLE ? washed(0.9f) : 0xFFF9F9F9;
    }

    public static int separator() {
        return switch (look()) {
            case UPHONE -> 0xFFDCDCE0;
            case SAMSUZH -> 0xFFE4E4E7;
            case GOOZLE -> washed(0.82f);
        };
    }

    public static int text() {
        return look() == Look.GOOZLE ? 0xFF1D1B20 : 0xFF000000;
    }

    public static int faint() {
        return switch (look()) {
            case UPHONE -> 0xFF8A8A8E;
            case SAMSUZH -> 0xFF77777C;
            case GOOZLE -> 0xFF6F6978;
        };
    }

    /** A quiet fill: fields, secondary buttons. */
    public static int tint() {
        return switch (look()) {
            case UPHONE -> 0xFFE5E5EA;
            case SAMSUZH -> 0xFFE7E7EB;
            case GOOZLE -> washed(0.82f);
        };
    }

    public static int danger() {
        return look() == Look.GOOZLE ? 0xFFB3261E : 0xFFFF3B30;
    }

    /** The corners of a card. */
    public static int radius() {
        return switch (look()) {
            case UPHONE -> 11;
            case SAMSUZH -> 19;
            case GOOZLE -> 16;
        };
    }

    /** Set by a combined app while one of its parts draws: the tabs stand where the title would, and {@link #tabBox} says where. */
    public static String[] tabNames;
    public static int tabSelected;
    public static float[] tabBox;

    /** A row of tabs like a segmented control, in the place of a large title. */
    private static void drawTabs(GuiGraphicsExtractor g) {
        float x = 12, y = Phone.STATUS + 8, w = Math.min(Phone.W - 24 - 44, 64f * tabNames.length), h = 26;
        if (tabBox == null) tabBox = new float[]{x, y, w, h};
        Draw.roundRect(g, x, y, w, h, 9, tint());
        float cell = w / tabNames.length;
        for (int i = 0; i < tabNames.length; i++) {
            boolean on = i == tabSelected;
            if (on) Draw.roundRect(g, x + i * cell + 2, y + 2, cell - 4, h - 4, 7, cardColor());
            String name = tabNames[i];
            Draw.centered(g, name, x + i * cell + cell / 2, y + 9, Draw.shrink(name, 1, cell - 8), on ? text() : faint());
        }
    }

    /** The title of an app's first page. */
    public static void title(GuiGraphicsExtractor g, String title, int color) {
        if (tabNames != null) {
            drawTabs(g);
            return;
        }
        if (look() == Look.SAMSUZH) {
            Draw.centered(g, title, Phone.W / 2f, Phone.STATUS + 14, Draw.shrink(title, 2, Phone.W - 90), color);
        } else {
            Draw.text(g, title, 16, Phone.STATUS + 14, Draw.shrink(title, 2, Phone.W - 56), color);
        }
    }

    public static void header(GuiGraphicsExtractor g, String title) {
        title(g, title, text());
    }

    public static void card(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        Draw.roundRect(g, x, y, w, h, radius(), cardColor());
    }

    /** The box of a text or search field. */
    public static void field(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        Draw.roundRect(g, x, y, w, h, android() ? h / 2 : 9, tint());
    }

    /** A pill with a label: filled with the colour, or tinted by it. */
    public static void button(GuiGraphicsExtractor g, float x, float y, float w, float h, String label, int color,
                              boolean filled) {
        float r = look() == Look.UPHONE && h > 22 ? 9 : h / 2;
        Draw.roundRect(g, x, y, w, h, r, filled ? color : Draw.mix(color, 0xFFFFFFFF, 0.86f));
        Draw.centered(g, Draw.fit(label, w - 8), x + w / 2, y + (h - 8) / 2, filled ? 0xFFFFFFFF : color);
    }

    /** The switch: 34 by 20 units at (x, y). */
    public static void toggle(GuiGraphicsExtractor g, float x, float y, boolean on) {
        switch (look()) {
            case UPHONE -> {
                Draw.roundRect(g, x, y, 34, 20, 10, on ? 0xFF34C759 : 0xFFE5E5EA);
                Draw.circle(g, on ? x + 24 : x + 10, y + 10, 8.5f, 0xFFFFFFFF);
            }
            case SAMSUZH -> {
                Draw.roundRect(g, x + 2, y + 3, 30, 14, 7, on ? accent() : 0xFFB6B6BC);
                Draw.circle(g, on ? x + 24 : x + 10, y + 10, 8.5f, on ? accent() : 0xFFB6B6BC);
                Draw.circle(g, on ? x + 24 : x + 10, y + 10, 7, 0xFFF9F9F9);
            }
            case GOOZLE -> {
                Draw.roundRect(g, x, y, 34, 20, 10, on ? accent() : 0xFF79747E);
                if (on) {
                    Draw.circle(g, x + 24, y + 10, 8, 0xFFF9F9F9);
                    // the tick on the thumb
                    for (int i = 0; i < 3; i++) Draw.rect(g, x + 20 + i, y + 9 + i, 1.5f, 1.5f, accent());
                    for (int i = 0; i < 5; i++) Draw.rect(g, x + 22 + i, y + 11 - i, 1.5f, 1.5f, accent());
                } else {
                    Draw.roundRect(g, x + 1.5f, y + 1.5f, 31, 17, 8.5f, tint());
                    Draw.circle(g, x + 10, y + 10, 5, 0xFF79747E);
                }
            }
        }
    }

    /** The row of tabs at the bottom, from y down to the edge; {@code selected} is the one in front. */
    public static void tabs(GuiGraphicsExtractor g, float y, String[] names, int selected) {
        int w = Phone.W;
        Draw.rect(g, 0, y, w, Phone.H - y, android() ? cardColor() : 0xFFF9F9F9);
        if (!android()) Draw.rect(g, 0, y, w, 0.5f, separator());
        float cell = w / (float) names.length;
        for (int i = 0; i < names.length; i++) {
            float cx = cell * i + cell / 2;
            String name = names[i];
            float scale = Draw.shrink(name, 1, cell - 12); // a long word is drawn smaller, not cut or run to the edge
            if (android() && i == selected) {
                float pill = Math.min(cell - 4, Draw.font().width(name) * scale + 18);
                Draw.roundRect(g, cx - pill / 2, y + 6, pill, 20, 10, Draw.mix(accent(), 0xFFFFFFFF, 0.78f));
            }
            int color = i != selected ? faint() : android() ? text() : accent();
            Draw.centered(g, name, cx, y + 12, scale, color);
        }
    }

    /** Android's floating button with a plus, its middle at (cx, cy). */
    public static void fab(GuiGraphicsExtractor g, float cx, float cy) {
        int ink = fabBase(g, cx, cy);
        Draw.roundRect(g, cx - 8, cy - 1.5f, 16, 3, 1.5f, ink);
        Draw.roundRect(g, cx - 1.5f, cy - 8, 3, 16, 1.5f, ink);
    }

    /** The button without its sign; returns the colour to draw the sign in. */
    public static int fabBase(GuiGraphicsExtractor g, float cx, float cy) {
        float r = look() == Look.GOOZLE ? 13 : 21;
        Draw.roundRect(g, cx - 20, cy - 19, 42, 42, r, 0x26000000); // its shadow
        Draw.roundRect(g, cx - 21, cy - 21, 42, 42, r, Draw.mix(accent(), 0xFFFFFFFF, look() == Look.GOOZLE ? 0.75f : 0));
        return look() == Look.GOOZLE ? Draw.mix(accent(), 0xFF000000, 0.45f) : 0xFFFFFFFF;
    }

    /** Where an Android app's floating button stands: above the system buttons, by the right edge. */
    public static float fabX() {
        return Phone.W - 32;
    }

    public static float fabY() {
        return Phone.H - 50;
    }

    public static boolean onFab(double mx, double my) {
        return android() && Math.hypot(mx - fabX(), my - fabY()) < 23;
    }
}
