package dev.vlads.uphone.apps;

import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Two kinds of message that the relay passes on as plain words, so that a phone of an older version still shows them
 * as readable text: a reply, that quotes the message it answers ("↪Nick: the start of it¦the answer"), and a poll
 * ("Poll: the question", then a line "- option" for each). Pure text, no screen.
 */
public final class ChatText {
    /** What a reply starts with, and what ends its quote. */
    private static final String MARK = "\u21AA", END = "\u00A6";
    private static final String POLL = "Poll: ";
    public static final int MAX_TEXT = 1000, QUOTE = 40, QUESTION = 80, OPTION = 40, MIN_OPTIONS = 2, MAX_OPTIONS = 6;
    private static final Pattern HEAD = Pattern.compile("([A-Za-z0-9_]{1,16}): (.*)", Pattern.DOTALL);

    /** A reply: whom it answers, the start of what was said, and the reply itself. */
    public record Quote(String nick, String snippet, String body) {
    }

    /** A poll: the question and the options. */
    public record Poll(String question, List<String> options) {
    }

    private ChatText() {
    }

    // ---- replies ----

    /** The words of a message cut to one short line, as they stand in a quote. */
    static String snippet(String text) {
        String line = text.replaceAll("\\p{Cntrl}", " ").replace(END, "|").replace(MARK, "").strip();
        return line.length() > QUOTE ? line.substring(0, QUOTE - 1).stripTrailing() + "\u2026" : line;
    }

    /** What goes out for {@code body} said in answer to {@code nick}'s message; cut to what the relay takes. */
    static String reply(String nick, String quoted, String body) {
        String head = MARK + nick + ": " + snippet(quoted) + END;
        return head + (body.length() > MAX_TEXT - head.length() ? body.substring(0, MAX_TEXT - head.length()) : body);
    }

    /** The reply in a text, or null when it is not one. */
    public static Quote quote(String text) {
        if (text == null || !text.startsWith(MARK)) return null;
        int end = text.indexOf(END);
        if (end < 0) return null;
        Matcher m = HEAD.matcher(text.substring(MARK.length(), end));
        return m.matches() ? new Quote(m.group(1), m.group(2), text.substring(end + END.length())) : null;
    }

    /** The text with the quote in front taken off. */
    public static String body(String text) {
        Quote q = quote(text);
        return q == null ? text : q.body;
    }

    /** The quote in front of a text, to be put back after a change of the words; empty when there is none. */
    static String head(String text) {
        Quote q = quote(text);
        return q == null ? "" : text.substring(0, text.length() - q.body.length());
    }

    // ---- a video of Tik-Tak ----

    private static final String LOOP = "\u25B6 Tik-Tak #";
    private static final Pattern LOOP_HEAD = Pattern.compile(Pattern.quote(LOOP) + "(\\d{1,12})\\b.*", Pattern.DOTALL);

    /** What is sent to a chat to show a video: plain words, so that an older phone reads them too. */
    static String shareLoop(long id, String from, String caption) {
        return LOOP + id + " \u00B7 " + from + (caption.isEmpty() ? "" : ": " + snippet(caption));
    }

    /** The video a text points to, or -1. */
    static long loop(String text) {
        Matcher m = LOOP_HEAD.matcher(body(text));
        return m.matches() ? Long.parseLong(m.group(1)) : -1;
    }

    // ---- polls ----

    /** The text to send for "question; option; option", or null while it is not a poll yet. */
    static String compose(String typed) {
        String[] parts = typed.split(";");
        List<String> options = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            String o = clean(parts[i], OPTION);
            if (!o.isEmpty() && !options.contains(o)) options.add(o);
        }
        String question = clean(parts[0], QUESTION);
        if (question.isEmpty() || options.size() < MIN_OPTIONS || options.size() > MAX_OPTIONS) return null;
        StringBuilder out = new StringBuilder(POLL).append(question);
        for (String o : options) out.append("\n- ").append(o);
        return out.toString();
    }

    private static String clean(String s, int max) {
        String line = s.replaceAll("\\p{Cntrl}", " ").strip();
        return line.length() > max ? line.substring(0, max) : line;
    }

    /** The poll in a text, or null when it is not one. */
    public static Poll poll(String text) {
        if (text == null || !text.startsWith(POLL)) return null;
        String[] lines = text.split("\n", -1);
        if (lines.length - 1 < MIN_OPTIONS || lines.length - 1 > MAX_OPTIONS) return null;
        List<String> options = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            if (!lines[i].startsWith("- ") || lines[i].length() > OPTION + 2) return null;
            options.add(lines[i].substring(2));
        }
        String question = lines[0].substring(POLL.length());
        return question.isBlank() || question.length() > QUESTION ? null : new Poll(question, options);
    }

    // ---- for lines that show a message in one line ----

    /** A message in one line, as a notification or the list of chats shows it: its words without a quote, a poll by its question. */
    public static String preview(String text) {
        Poll poll = poll(text);
        if (poll != null) return I18n.get("uphone.poll.preview", poll.question);
        return body(text);
    }
}
