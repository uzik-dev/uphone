package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Avatars;
import dev.vlads.uphone.net.Personal;
import dev.vlads.uphone.net.Shop;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * What a player puts on their phone: a case and a keychain charm. Both travel as one number, case * 100 + charm,
 * and an unknown one (from a newer version) is drawn as none. {@code owner} is whose picture is on a {@link
 * Case#CUSTOM} case: another player's nick, or empty for this player.
 */
public record PhoneStyle(Case cover, Charm charm, String owner) {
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
        PERSONAL(0xFF222228);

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

        public boolean seeThrough() {
            return (color >>> 24) < 255;
        }
    }

    /**
     * Charms: pixel pictures, one letter for each colour: o outline, d shade, b base, l light, a and c two more of the
     * charm's own, w a white glint, a dot is empty. The ring goes through the top of the middle column.
     */
    public enum Charm {
        NONE(new int[0]),
        HEART(new int[]{0xFF7A0F28, 0xFFC4213F, 0xFFEB3B56, 0xFFFF7C8E, 0, 0},
                "..ooo...ooo..", ".olllo.obbbo.", "olwwlbobbbbbo", "olwlbbbbbbbdo", "olbbbbbbbbbdo",
                "obbbbbbbbbbdo", ".obbbbbbbbdo.", ".obbbbbbbbdo.", "..obbbbbbdo..", "...obbbbdo...",
                "....obbdo....", ".....odo.....", "......o......"),
        STAR(new int[]{0xFF9A5B00, 0xFFF0A015, 0xFFFFCB2E, 0xFFFFE884, 0, 0},
                "......o......", ".....olo.....", ".....olo.....", "....olwbo....", "ooooolwbooooo",
                "olllwwbbbbbdo", ".ollwbbbbbdo.", "..olbbbbbdo..", "...obbbbbo...", "...obbbbbo...",
                "..obbdodbdo..", "..obdo.oddo..", "..oo.....oo.."),
        CAT(new int[]{0xFF101013, 0xFF28282E, 0xFF3A3A42, 0xFF6A6A76, 0xFFF28BAA, 0xFF9BE44C},
                ".o.........o.", "obo.......obo", "oabo.....obao", "oaabooooobaao", "oablbbbbbbbao",
                "obllbbbbbbbbo", "obbccbbbccbbo", "obbcobbbocbbo", "obbbbbabbbbbo", "olllbbobblllo",
                ".obbbolobbbo.", "..obbbbbbbo..", "...ooooooo..."),
        CLOVER(new int[]{0xFF0F4A24, 0xFF2C9648, 0xFF45B764, 0xFF8BE39B, 0xFF2E7D45, 0},
                "..oo.....oo..", ".ollo...obbo.", "olwlbo.obbbdo", "olbbbbobbbbdo", ".obbbbabbbdo.",
                "..ooobabooo..", ".olbbbabbbbo.", "olbbbbobbbbdo", "olbbbo.obbbdo", ".obbo.a.obdo.",
                "..oo..a..oo..", ".......a.....", "........aa..."),
        GEM(new int[]{0xFF0B4A66, 0xFF1E8FB0, 0xFF42D3E8, 0xFFA6F1FB, 0xFF14708F, 0},
                ".............", "...ooooooo...", "..olwwlbbdo..", ".olwlllbbbdo.", "olllllbbbbddo",
                "odddddddddddo", "oblllbbbdddao", ".obllbbdddao.", "..oblbbddao..", "...oblbdao...",
                "....oblao....", ".....oao.....", "......o......"),
        SKULL(new int[]{0xFF2A2A30, 0xFFB9B6AC, 0xFFDEDBD0, 0xFFF4F2EA, 0xFFE5484D, 0},
                "....ooooo....", "..oowwwlloo..", ".owwwlllllbo.", "owwllllllllbo", "owlllllllllbo",
                "olooolllooobo", "oloaolllaoobo", "olooolllooobo", ".ollllolllbo.", "..oolllllbo..",
                "..olololobo..", "..obobobobo..", "...ooooooo..."),
        MOON(new int[]{0xFF8A5A0A, 0xFFE8A722, 0xFFFFCF45, 0xFFFFEC9E, 0xFFC98A14, 0},
                "....oooo.....", "..oollbo.....", ".olwlbo......", ".olwbo.......", "olwlbo.......",
                "olllbo.......", "olalbo.......", "ollbbbo.....o", "olbbbaboooobo", ".obbbbbbbbdo.",
                ".odbbabbbdo..", "..oddbbbddo..", "....ooooo...."),
        KEY(new int[]{0xFF6E4608, 0xFFC48A18, 0xFFEBB534, 0xFFFFE38A, 0, 0},
                "....ooooo....", "...olwlbbo...", "..olbooobbo..", "..olo...obo..", "..obo...obo..",
                "..obbooobdo..", "...obbbbdo...", ".....olbo....", ".....olbooo..", ".....olbbbdo.",
                ".....olbooo..", ".....olbbbdo.", "......oooo..."),
        MUSHROOM(new int[]{0xFF4A1A18, 0xFFB5232C, 0xFFE23B3B, 0xFFFF7A6E, 0xFFF3DEBA, 0xFFCFB087},
                "....ooooo....", "..oollwbboo..", ".olbbwwwbbbo.", ".olwbbwbbwwo.", "olwwwbbbbwwdo",
                "olbwbbwwbbbdo", "obbbbbwwbbddo", ".ooooooooooo.", "...oaaaaaco..", "...oaoaaoco..",
                "...oaaaaaco..", "...oaaoaacco.", "....ooooooo.."),
        PAW(new int[]{0xFF6B3F2A, 0xFFD9A96F, 0xFFF2CE9C, 0xFFFFE9C9, 0xFFF2849E, 0xFFC95A78},
                "....ooooo....", "..oobbbbboo..", ".obbaabaabbo.", ".obbaabaabbo.", "oaabbbbbbbaao",
                "oaabbaaabbaao", "obbbaaaaabbbo", "obbawaaaaabbo", "obaawaaaaaabo", "obaaaaaaaacbo",
                ".obaacccacbo.", "..oobbbbboo..", "....ooooo...."),
        FLOWER(new int[]{0xFF8E2F5C, 0xFFE8689C, 0xFFFF93BC, 0xFFFFC4DA, 0xFFFFC928, 0xFFE08A10},
                ".....ooo.....", "....olllo....", ".oo.olwbo.oo.", "ollodlbbdolbo", "olwlldbbdbbbo",
                "olbbbdaaabbbo", ".obdaawaacdo.", "..oooaaccooo.", ".olbbdcccdbbo", ".olbbbodbbbbo",
                ".obbbdo.obbdo", "..obbo...obo.", "...oo.....o.."),
        CROWN(new int[]{0xFF6E4608, 0xFFC8901A, 0xFFF2BC35, 0xFFFFE58A, 0xFFE5384F, 0xFF38A8F0},
                "......o......", ".....oco.....", ".o...obo...o.", "oco.olbbo.oco", "obo.olbbo.obo",
                "olbooobooobdo", "olbbolbbobbdo", "olbbbbbbbbbdo", "olbbbbwbbbbdo", "obaabcccbaabo",
                "olbaabcbbaado", "odddddddddddo", ".ooooooooooo."),
        SWORD(new int[]{0xFF26303C, 0xFF8795A8, 0xFFB9C6D6, 0xFFEEF4FA, 0xFFF2BC35, 0xFF7A4A28},
                ".....ooo.....", "....oaaao....", ".....ooo.....", "....occco....", "....occco....",
                ".ooooooooooo.", "oaaaaawaaaaao", ".oooolwdoooo.", "....olwdo....", "....olwdo....",
                "....olbdo....", ".....obo.....", "......o......"),
        BEAR(new int[]{0xFF4A2A14, 0xFF8E5A30, 0xFFB57A45, 0xFFD6A06A, 0xFFE89AA6, 0xFFF0D6AE},
                ".oo.......oo.", "obbo.....obbo", "obabooooobabo", "oobllbbbbbboo", ".ollbbbbbbbo.",
                "olbbbbbbbbbbo", "obbwobbbwobbo", "obboobbboobbo", "obbbcccccbbbo", "obbcccoccbbbo",
                ".obccocoocbo.", "..obcccccbo..", "...ooooooo...");

        public final String[] rows;
        private final int[] colors;

        Charm(int[] colors, String... rows) {
            this.colors = colors;
            this.rows = rows;
        }

        /** The colour of one pixel of the picture, or 0 where there is nothing. */
        public int colorAt(int col, int row) {
            char c = rows[row].charAt(col);
            if (c == '.') return 0;
            return c == 'w' ? 0xFFFFFFFF : colors["odblac".indexOf(c)];
        }

        /** The first row with something in the middle column: where the ring goes through. */
        public int hangRow() {
            for (int row = 0; row < rows.length; row++) {
                if (rows[row].charAt(rows[row].length() / 2) != '.') return row;
            }
            return 0;
        }
    }

    public PhoneStyle(Case cover, Charm charm) {
        this(cover, charm, "");
    }

    /** The picture of the case: a custom one has its owner's. */
    public Identifier texture() {
        if (cover == Case.PERSONAL) {
            Avatars.Picture mine = owner.isEmpty() ? Personal.picture() : null;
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
                h >= 0 && h < Charm.values().length ? Charm.values()[h] : Charm.NONE, owner);
    }

    /** What this player has chosen in Settings, as far as they own it. */
    public static PhoneStyle own() {
        PhoneConfig cfg = PhoneConfig.get();
        return of((Shop.wearable("c" + cfg.phoneCase) ? cfg.phoneCase : 0) * 100 + (Shop.wearable("h" + cfg.charm) ? cfg.charm : 0));
    }

    public int code() {
        return cover.ordinal() * 100 + charm.ordinal();
    }
}
