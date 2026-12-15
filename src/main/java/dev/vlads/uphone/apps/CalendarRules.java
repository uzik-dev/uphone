package dev.vlads.uphone.apps;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Random;

/** The Calendar's dates and checks, with no game classes in them so that they can be tried alone. */
final class CalendarRules {
    static final int MAX_TITLE = 40, MAX_EVENTS = 120, MAX_GUESTS = 6;
    static final long MINUTE = 60_000L, DAY = 86_400_000L;
    /** How far ahead an event may lie, and how far back a frame's event may lie and still be taken. */
    static final long AHEAD = 400 * DAY, BEHIND = DAY;
    /** A reminder later than this is not shown any more (the game was shut at the time). */
    static final long LATE = 3_600_000L;
    /** Minutes before an event at which the reminder may come; the player picks one. */
    static final int[] REMIND = {0, 5, 15, 60, 1440};
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";

    private CalendarRules() {
    }

    /** A new id of an event: lower-case letters and digits, as a frame may carry it. */
    static String newId(Random random) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 10; i++) s.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        return s.toString();
    }

    static boolean id(String s) {
        return s != null && s.matches("[a-z0-9]{8,12}");
    }

    /** The title as it may be kept: no control characters, no edge spaces, not too long. */
    static String title(String s) {
        if (s == null) return "";
        String clean = s.replaceAll("[\\p{Cntrl}\\u2028\\u2029]", " ").strip();
        return clean.length() > MAX_TITLE ? clean.substring(0, MAX_TITLE).strip() : clean;
    }

    /** An event of a frame must lie within a year or so of now, and not far back. */
    static boolean fits(long at, long now) {
        return at >= now - BEHIND && at <= now + AHEAD;
    }

    /** The nearest allowed number of minutes. */
    static int remind(int minutes) {
        int best = REMIND[0];
        for (int m : REMIND) if (Math.abs(m - minutes) < Math.abs(best - minutes)) best = m;
        return best;
    }

    /** The next in the cycle of reminders. */
    static int nextRemind(int minutes) {
        int at = 0;
        for (int i = 0; i < REMIND.length; i++) if (REMIND[i] == remind(minutes)) at = i;
        return REMIND[(at + 1) % REMIND.length];
    }

    /** The moment the reminder is due. */
    static long remindAt(long at, int remind) {
        return at - remind * MINUTE;
    }

    /** True when the reminder is to be shown now: it has come, and not so long ago that it would be news from last week. */
    static boolean due(long at, int remind, boolean fired, long now) {
        long when = remindAt(at, remind);
        return !fired && now >= when && now <= when + LATE;
    }

    /** True when the reminder has passed unseen and is to be let go quietly. */
    static boolean missed(long at, int remind, boolean fired, long now) {
        return !fired && now > remindAt(at, remind) + LATE;
    }

    static int days(int year, int month) {
        return YearMonth.of(year, month).lengthOfMonth();
    }

    /** The column of the 1st in a week that begins on Monday: 0 to 6. */
    static int firstColumn(int year, int month) {
        return LocalDate.of(year, month, 1).getDayOfWeek().getValue() - 1;
    }

    static long epoch(LocalDateTime when, ZoneId zone) {
        return when.atZone(zone).toInstant().toEpochMilli();
    }

    static LocalDateTime time(long epoch, ZoneId zone) {
        return java.time.Instant.ofEpochMilli(epoch).atZone(zone).toLocalDateTime();
    }
}
