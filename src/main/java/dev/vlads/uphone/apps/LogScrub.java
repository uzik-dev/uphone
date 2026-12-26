package dev.vlads.uphone.apps;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Pattern;

/**
 * Makes the tail of the game's log fit to send with a bug report: chat is left out altogether, and what tells who and
 * where the player is (folders with their name, nick, addresses, tokens, ids) is blotted out. Plain Java.
 */
final class LogScrub {
    static final int LINES = 500, CHARS = 45_000, LINE = 600;
    /** A line that begins a record of the log, told by its time; the rest (stack traces, long chat) belongs to the one above. */
    private static final Pattern RECORD = Pattern.compile("^\\[(\\d{2}:\\d{2}:\\d{2}|\\d{2}[^\\]\\s]{1,10}\\d{4} )"); // NeoForge writes the month in the computer's language
    /** Records that are left out whole: chat, however it was logged, and who came, went and where they stood. */
    private static final Pattern PRIVATE = Pattern.compile("\\[CHAT]|System chat:|\\[Not Secure]|Setting user:|UUID of player"
            + "|(\\]:|\\(Minecraft\\))\\s*(<[^>]{1,40}>|\\* )|\\(Minecraft\\)\\s*\\["
            // What /say and commands tell everyone, as the server writes it without the (Minecraft) mark.
            + "|\\[Server thread/INFO]( \\[[^\\]]*MinecraftServer[^\\]]*])?:\\s*\\[|has (made the advancement|completed the challenge|reached the goal) "
            + "|joined the game|left the game|lost connection|logged in with entity id|issued server command|moved (too quickly|wrongly)|Named entity ");
    private static final String[][] RULES = {
            {"(?i)([A-Z]:[\\\\/]+Users[\\\\/]+)[^\\\\/\\r\\n\"']+", "$1<user>"},
            {"(/(?:home|Users)/)[^/\\s\"']+", "$1<user>"},
            {"(?i)(--(?:accessToken|uuid|xuid|username|clientId)[ =,]+)[^\\s,\\]]+", "$1<secret>"},
            {"(?i)Bearer\\s+\\S+", "Bearer <secret>"},
            {"(?i)((?:access[_ ]?token|session[_ ]?id|token|password|passwd|secret|api[_-]?key)[\"']?\\s*[:= ]\\s*[\"']?)(?!<)[^\\s\"',;\\])]{4,}", "$1<secret>"},
            {"eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+", "<secret>"},
            {"(https?://[^\\s\"'?]+)\\?[^\\s\"']+", "$1?<query>"},
            {"(?i)(https?://)[^/\\s\"'<>]+", "$1<host>"},
            {"(?i)((?:UnknownHost|Connect|NoRouteToHost|ConnectTimeout)Exception: )(?![A-Za-z ]+$)[^\\r\\n]+", "$1<server>"},
            {"(?i)(Connecting to )[^\\r\\n]+", "$1<server>"},
            {"(?i)[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+", "<email>"},
            {"(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b", "<uuid>"},
            {"\\b(?:\\d{1,3}\\.){3}\\d{1,3}(:\\d{1,5})?\\b", "<ip>"},
            {"(?i)\\b(?:[0-9a-f]{1,4}:){4,7}[0-9a-f]{1,4}\\b", "<ip>"},
            {"(?i)(?<![\\w:])(?=[0-9a-f:]*::)(?=[0-9a-f:]*\\d)[0-9a-f]{0,4}(?::[0-9a-f]{0,4}){2,7}(?![\\w:])", "<ip>"},
            {"(?i)[\\w-]+(\\.[\\w-]+)+/(?=\\[?<ip>)", "<server>/"},
            {"(?i)\\b[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(?!java:|kt:)[a-z]{2,}:\\d{2,5}\\b", "<server>"},
            {"\\b(?=[A-Za-z_+=-]*\\d)[A-Za-z0-9_+=-]{40,}", "<long>"},
    };
    private static final Pattern[] FIND = java.util.Arrays.stream(RULES).map(r -> Pattern.compile(r[0])).toArray(Pattern[]::new);

    private LogScrub() {
    }

    /** {@code names}: the player's nick, the computer's user name and the server, blotted wherever they stand alone. */
    static String scrub(Iterable<String> lines, String... names) {
        return clean(lines, false, names);
    }

    /** The same for a piece of the log itself: what stands before its first record may be the rest of a chat line. */
    static String scrubLog(Iterable<String> lines, String... names) {
        return clean(lines, true, names);
    }

    private static String clean(Iterable<String> lines, boolean dropping, String[] names) {
        Deque<String> kept = new ArrayDeque<>();
        for (String line : lines) {
            if (RECORD.matcher(line).find()) dropping = PRIVATE.matcher(line).find();
            else if (line.contains("[CHAT]")) dropping = true;
            if (dropping) continue;
            String s = line.length() > LINE ? line.substring(0, LINE) + "…" : line;
            s = s.replace("\t", "    "); // the game's font has no tab
            for (int i = 0; i < FIND.length; i++) s = FIND[i].matcher(s).replaceAll(RULES[i][1]);
            for (String name : names) {
                if (name == null || name.length() < 3) continue;
                s = Pattern.compile("(?i)(?<![A-Za-z0-9_])" + Pattern.quote(name) + "(?![A-Za-z0-9_])").matcher(s).replaceAll("<me>");
            }
            if (kept.size() >= LINES) kept.removeFirst();
            kept.addLast(s);
        }
        int size = 0;
        for (String s : kept) size += s.length() + 1;
        while (size > CHARS) size -= kept.removeFirst().length() + 1;
        return String.join("\n", kept);
    }
}
