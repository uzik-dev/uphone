package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Personal;
import dev.vlads.uphone.net.Shop;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * Stickers on the back of the phone, put, turned and sized as the player likes. One is a single number: its size *
 * 100000000 + turn * 1000000 + picture * 10000 + x * 100 + y, where x and y (0 to 99) are its middle as shares of the
 * back seen from behind and the turn is clockwise in steps of {@link #STEP} degrees. Size 0 is the usual one, so that
 * stickers put on before there were sizes keep their number. Pictures are drawn by tools/make_stickers.py, but for
 * {@link #CUSTOM}: that one is the player's own picture, approved by the seller.
 */
public final class Stickers {
    public static final int COUNT = 10, MAX = 3, CUSTOM = 99;
    public static final int STEP = 5, TURNS = 360 / STEP;
    /** A sticker's usual width as a share of the back's. */
    public static final float SIZE = 0.34f;
    /** Sizes go from 1 (0.6 of the usual width) to {@link #LARGEST} (twice it); {@link #USUAL} is kept as 0. */
    public static final int USUAL = 5, LARGEST = 15;
    private static final int SIZE_STEP = 100_000_000;

    private Stickers() {
    }

    public static int of(int picture, int x, int y) {
        return of(picture, x, y, 0);
    }

    public static int of(int picture, int x, int y, int turn) {
        return Math.floorMod(turn, TURNS) * 1000000 + picture * 10000
                + Math.max(0, Math.min(99, x)) * 100 + Math.max(0, Math.min(99, y));
    }

    public static int picture(int sticker) {
        return sticker / 10000 % 100;
    }

    /** In steps of {@link #STEP} degrees, clockwise. */
    public static int turn(int sticker) {
        return sticker / 1000000 % 100;
    }

    public static int size(int sticker) {
        int size = sticker / SIZE_STEP;
        return size == 0 ? USUAL : size;
    }

    /** Its width as a share of the back's. */
    public static float width(int sticker) {
        return SIZE * (5 + size(sticker)) / 10f;
    }

    /** The same sticker in another size. */
    public static int sized(int sticker, int size) {
        int kept = Math.max(1, Math.min(LARGEST, size));
        return (kept == USUAL ? 0 : kept * SIZE_STEP) + sticker % SIZE_STEP;
    }

    /** The same sticker, in its size, somewhere else or turned. */
    public static int moved(int sticker, int x, int y, int turn) {
        return sized(of(picture(sticker), x, y, turn), size(sticker));
    }

    /** The turn as an angle in radians. */
    public static float angle(int sticker) {
        return (float) Math.toRadians(turn(sticker) * STEP);
    }

    /** 0 to 1 across the back. */
    public static float x(int sticker) {
        return sticker / 100 % 100 / 100f;
    }

    public static float y(int sticker) {
        return sticker % 100 / 100f;
    }

    public static Identifier texture(int picture) {
        return UPhone.id("textures/sticker/" + picture + ".png");
    }

    /** The picture of a sticker on that player's phone; null while their own one is not here. */
    public static Identifier texture(int picture, String owner) {
        if (picture != CUSTOM) return texture(picture);
        var own = Personal.STICKER.picture(owner);
        return own == null ? null : own.tex();
    }

    /** The side of that texture in pixels. */
    public static final int PIXELS = 96;

    /** What the shop sells it as. */
    public static String item(int picture) {
        return "s" + picture;
    }

    private static boolean exists(int sticker) {
        int picture = picture(sticker);
        return sticker > 0 && sticker / SIZE_STEP <= LARGEST && turn(sticker) < TURNS
                && (picture >= 1 && picture <= COUNT || picture == CUSTOM);
    }

    /** Only stickers there can be pictures of, and no more than fit. */
    public static List<Integer> known(List<Integer> stickers) {
        if (stickers.isEmpty()) return List.of(); // most phones have none, and this runs every frame
        return stickers.stream().filter(s -> s != null && exists(s)).limit(MAX).toList();
    }

    /**
     * Keeps an edit of the own ones. Those not to be worn right now (offline, or a new own picture not yet paid for)
     * are not on the page, so they are carried over rather than thrown away, also past {@link #MAX}: they come back
     * once one of the others is taken off.
     */
    public static void save(List<Integer> edited) {
        PhoneConfig cfg = PhoneConfig.get();
        List<Integer> all = new java.util.ArrayList<>(edited);
        for (Integer sticker : cfg.stickers) {
            if (sticker != null && exists(sticker) && !Shop.wearable(item(picture(sticker)))) all.add(sticker);
        }
        cfg.stickers = all;
        cfg.save();
    }

    /** The own ones, as far as they were bought. */
    public static List<Integer> own() {
        List<Integer> known = known(PhoneConfig.get().stickers);
        return known.isEmpty() ? known : known.stream().filter(s -> Shop.wearable(item(picture(s)))).toList();
    }
}
