package dev.vlads.uphone.apps;

import java.util.Set;

/**
 * What the Loops app decides without the game: which part a fetch asks for, which swipe counts, when the next page of
 * the list is wanted, who may delete a loop and what an error of the relay is called. Nothing here touches Minecraft,
 * so it is checked on its own.
 */
public final class LoopsRules {
    /** The most parts a loop has, and the words under it (the relay cuts them at 100). */
    public static final int MAX_PARTS = 4, MAX_TEXT = 100;
    /** How far a finger must travel, and how much more up or down than sideways. */
    public static final float SWIPE = 40, STRAIGHT = 1.2f;
    /** Pages are asked for when this few loops are left ahead. */
    public static final int AHEAD = 2;
    private static final Set<String> ERRORS = Set.of("limit", "busy", "bad_video", "failed", "slow_down", "not_yours",
            "comment_limit", "limit_follow");

    private LoopsRules() {
    }

    /** The id a part of a loop is fetched by from the relay. */
    public static String partId(long loop, int part) {
        return "f-l" + loop + "." + part;
    }

    /** How many parts to ask for: what the list says, kept to what a loop can have. */
    public static int parts(int declared) {
        return Math.max(1, Math.min(MAX_PARTS, declared));
    }

    /** 1 for a swipe up (the next loop), -1 for one down (the one before), 0 when it was no swipe. */
    public static int swipe(double dx, double dy) {
        if (Math.abs(dy) < SWIPE || Math.abs(dy) < Math.abs(dx) * STRAIGHT) return 0;
        return dy < 0 ? 1 : -1;
    }

    /** Whether the list should be asked for its next page: there is one, and few loops are left to swipe to. */
    private static final java.util.regex.Pattern TAG = java.util.regex.Pattern.compile("#([\\p{L}\\p{N}_]{1,30})");

    /** The hashtags of a caption as the relay reads them: in small letters, each once, five at most. */
    public static java.util.List<String> tags(String text) {
        java.util.List<String> found = new java.util.ArrayList<>();
        var m = TAG.matcher(text.toLowerCase(java.util.Locale.ROOT));
        while (found.size() < 5 && m.find()) if (!found.contains(m.group(1))) found.add(m.group(1));
        return found;
    }

    /** Whether a word can be looked for as a hashtag. */
    public static boolean tag(String word) {
        return TAG.matcher("#" + word).matches();
    }

    public static boolean wantsPage(int at, int size, boolean more) {
        return more && size > 0 && size - 1 - at <= AHEAD;
    }

    /** A loop may be deleted by whoever posted it, and by the seller, who looks after the feeds. */
    public static boolean canDelete(String from, String me, boolean seller) {
        return seller || me != null && from.equalsIgnoreCase(me);
    }

    /** The language key of an error the relay named; one this version does not know has a general line. */
    public static String errorKey(String code) {
        return "uphone.loops.error." + (ERRORS.contains(code) ? code : "other");
    }

    /** Words under a loop, trimmed and kept to the length the relay takes. */
    public static String caption(String text) {
        String one = text == null ? "" : text.strip().replaceAll("\\s+", " ");
        return one.length() > MAX_TEXT ? one.substring(0, MAX_TEXT) : one;
    }

    /** The part sizes of a loop (the relay takes parts up to 330 000 bytes, and four of them). */
    public static boolean fits(int[] sizes, int partMax) {
        if (sizes.length < 1 || sizes.length > MAX_PARTS) return false;
        for (int s : sizes) if (s < 1 || s > partMax) return false;
        return true;
    }

    /** The index to stand on after the loop at {@code gone} left a list of {@code size}, from {@code at}. */
    public static int afterRemoval(int at, int gone, int size) {
        int left = size - 1;
        if (left <= 0) return 0;
        int next = gone < at ? at - 1 : at;
        return Math.max(0, Math.min(left - 1, next));
    }
}
