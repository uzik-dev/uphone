package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Avatars;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Personal;
import dev.vlads.uphone.net.Shop;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

import java.util.List;
import java.util.Locale;

/**
 * What a player puts on their phone: a case and a keychain charm. Both travel as one number, case * 100 + charm,
 * and an unknown one (from a newer version) is drawn as none. {@code owner} is whose picture is on a {@link
 * Case#CUSTOM} case: another player's nick, or empty for this player.
 */
public record PhoneStyle(Case cover, Charm charm, String owner, List<Integer> stickers, Dangle.Spot spot) {
    /**
     * Cases, each with its picture (textures/case/NAME.png, drawn by tools/make_textures.py) and its main colour for
     * edges and buttons; a see-through colour marks a see-through case. Players' choices and the server's prices go
     * by the numbers, so new ones only ever go at the end.
     */
    public enum Case {
        NONE(0),
        BLACK(0xFF29292E),
        WHITE(0xFFE2E2E7),
        RED(0xFFBE2834),
        SKY(0xFF7DB9E6),
        CLEAR(0x55DDEEFF),
        CARBON(0xFF2C2E33),
        HEARTS(0xFFF09FB8),
        CAMO(0xFF5E6B3F),
        GALAXY(0xFF35225E),
        LEATHER(0xFF86502C),
        WOOD(0xFFA66E3E),
        MARBLE(0xFFD6D5D9),
        NEON(0xFF2A1048),
        DIAMOND(0xFF585E6C),
        NETHER(0xFF4C1618),
        SAKURA(0xFF5C3F74),
        GLITTER(0x99C0A0F0),
        DENIM(0xFFD6D2CB),
        CHHOKO(0xFF1A80DC),
        FLAME_BLACK(0xFF26262A, true),
        FLAME_PINK(0xFFE0A6AA, true),
        /** The owner's own picture, from {@code net.Avatars.CASE}; this texture until they choose one. */
        CUSTOM(0xFF222228),
        /** A picture the seller approved for this one player ({@code net.Personal}); others see a bare phone. */
        PERSONAL(0xFF222228),
        /** The owner's alone, from the boutique. */
        OWNER_GOLD(0xFFD1A94F),
        OWNER_ONYX(0xFF18161B);

        public final int color;
        public final Identifier texture;
        /** Has holes the phone shows through. */
        public final boolean cutout;

        Case(int color) {
            this(color, false);
        }

        Case(int color, boolean cutout) {
            this.cutout = cutout;
            this.color = color;
            this.texture = color == 0 ? null : UPhone.id("textures/case/" + name().toLowerCase(java.util.Locale.ROOT) + ".png");
        }

        /** Only the mod's owner is offered it, and only theirs is shown to others. */
        public boolean ownerOnly() {
            return this == OWNER_GOLD || this == OWNER_ONYX;
        }

        public boolean seeThrough() {
            return (color >>> 24) < 255;
        }
    }

    /**
     * Charms: little models, made by tools/make_charms.py, which writes a mesh and a picture of each. Their places in
     * this list are what is saved and sold, so new ones go at the end.
     */
    public enum Charm {
        NONE, HEART, STAR, CAT, CLOVER, GEM, SKULL, MOON, KEY, MUSHROOM, PAW, FLOWER, CROWN, SWORD, BEAR,
        /** The New Year ones: sold until the middle of January. */
        XMAS_BALL, SNOWMAN, GIFT,
        GOLD_CAT, GLOW_SKULL,
        /** Two halves of one heart, which shine while the other is near. */
        HEART_LEFT, HEART_RIGHT,
        /** A picture the seller approved for this one player ({@code net.Personal}); it has no model of its own. */
        CUSTOM,
        /** More paired halves (free, like the hearts): stars, and a sun with a moon. */
        STAR_LEFT, STAR_RIGHT, SUN_HALF, MOON_HALF;

        /** The name of its files. */
        public String file() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public PhoneStyle(Case cover, Charm charm) {
        this(cover, charm, "", List.of(), Dangle.Spot.UPPER);
    }

    public PhoneStyle with(List<Integer> stickers) {
        return new PhoneStyle(cover, charm, owner, Stickers.known(stickers), spot);
    }

    /** The same with the charm's ring at that place. */
    public PhoneStyle at(Dangle.Spot spot) {
        return new PhoneStyle(cover, charm, owner, stickers, spot);
    }

    /**
     * The charm is lit: the skull always, a half of the heart while a player with the other one stands near. A half
     * that is paired with someone beats instead ({@link #beats}).
     */
    public boolean glows() {
        if (charm == Charm.GLOW_SKULL) return true;
        Player holder = half(charm) ? holder() : null;
        if (holder == null || !mate(holder).isEmpty()) return false;
        Charm other = partner(charm);
        for (var p : holder.level().players()) {
            if (p != holder && p.distanceTo(holder) <= 10 && charmOf(p) == other) return true;
        }
        return false;
    }

    /** A half of a heart beats while the player it is paired with, both having named each other, is near. */
    public boolean beats() {
        Player holder = half(charm) ? holder() : null;
        if (holder == null) return false;
        String mate = mate(holder);
        if (mate.isEmpty()) return false;
        for (var p : holder.level().players()) {
            if (p != holder && p.getGameProfile().name().equalsIgnoreCase(mate))
                return p.distanceTo(holder) <= 10 && charmOf(p) == partner(charm);
        }
        return false;
    }

    /** The other half of a paired charm, or null for a charm that is not one of a pair. */
    public static Charm partner(Charm c) {
        return switch (c) {
            case HEART_LEFT -> Charm.HEART_RIGHT;
            case HEART_RIGHT -> Charm.HEART_LEFT;
            case STAR_LEFT -> Charm.STAR_RIGHT;
            case STAR_RIGHT -> Charm.STAR_LEFT;
            case SUN_HALF -> Charm.MOON_HALF;
            case MOON_HALF -> Charm.SUN_HALF;
            default -> null;
        };
    }

    private static boolean half(Charm c) {
        return partner(c) != null;
    }

    private Player holder() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        if (owner.isEmpty()) return mc.player;
        return mc.level.players().stream().filter(p -> p.getGameProfile().name().equalsIgnoreCase(owner)).findFirst().orElse(null);
    }

    /** The relay names a partner only when the two have named each other. */
    private static String mate(Player holder) {
        return Messenger.kit(holder.getGameProfile().name()).pair();
    }

    private static Charm charmOf(Player p) {
        return p == Minecraft.getInstance().player ? own().charm() : of(Messenger.kit(p.getGameProfile().name()).charm()).charm();
    }

    /** The picture of the case: a custom one has its owner's. */
    public Identifier texture() {
        if (cover == Case.PERSONAL) {
            Avatars.Picture mine = owner.isEmpty() ? Personal.CASE.picture() : null;
            return mine == null ? cover.texture : mine.tex();
        }
        if (cover != Case.CUSTOM) return cover.texture;
        String nick = owner.isEmpty() ? Minecraft.getInstance().getUser().getName() : owner;
        Avatars.Picture picture = Avatars.CASE.get(nick);
        return picture == null ? cover.texture : picture.tex();
    }

    public static final PhoneStyle PLAIN = new PhoneStyle(Case.NONE, Charm.NONE);

    public static PhoneStyle of(int code) {
        return of(code, "");
    }

    public static PhoneStyle of(int code, String owner) {
        int c = code / 100, h = code % 100;
        return new PhoneStyle(c >= 0 && c < Case.values().length ? Case.values()[c] : Case.NONE,
                h >= 0 && h < Charm.values().length ? Charm.values()[h] : Charm.NONE, owner, List.of(), Dangle.Spot.UPPER);
    }

    /** What this player has chosen in Settings, as far as they own it. */
    public static PhoneStyle own() {
        PhoneConfig cfg = PhoneConfig.get();
        return of((Shop.wearable("c" + cfg.phoneCase) ? cfg.phoneCase : 0) * 100 + (Shop.wearable("h" + cfg.charm) ? cfg.charm : 0))
                .with(Stickers.own()).at(Dangle.Spot.of(cfg.charmSpot));
    }

    public int code() {
        return cover.ordinal() * 100 + charm.ordinal();
    }
}
