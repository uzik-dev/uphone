package dev.vlads.uphone.ui;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds banned words in a text and says which of its characters to put stars over. No Minecraft here: see
 * {@code tools/censor_test}.
 *
 * <p>A text becomes words of "units", a letter each with everything it may be read as (look-alike Latin and Cyrillic
 * letters, digits and signs). Colour codes, invisible characters and accents are passed over, a letter repeated is one
 * letter, and a word spelled with spaces or dots between its letters is put together again, while whole words next to
 * each other never are.
 */
public final class CensorMatcher {
    private static final int WORD = 0, STEM = 1, ANY = 2;
    private static final int JOINED = 6, CACHED = 1024;
    private static final boolean[] CLEAN = new boolean[0];

    private record Entry(String pattern, int kind, boolean prefixed, boolean own) {
    }

    /** One letter of the text: what it may be read as and where it stands in the original. */
    private static final class Unit {
        final char base;
        final String reads;
        /** A letter, not a digit or a sign read as one. */
        final boolean letter;
        final int from;
        int to;

        Unit(char base, String reads, boolean letter, int from, int to) {
            this.base = base;
            this.reads = reads;
            this.letter = letter;
            this.from = from;
            this.to = to;
        }

        boolean is(char c) {
            return reads.indexOf(c) >= 0;
        }
    }

    private static final class Token {
        final List<Unit> units = new ArrayList<>();
        /** Whether there is white space between this word and the one before. */
        boolean spaced;
        /** What follows an apostrophe or a dot after another word: the "s" of "let's", which begins nothing. */
        boolean tied;
    }

    private final Map<Character, List<Entry>> entries = new java.util.HashMap<>();
    private final List<String[]> phrases = new ArrayList<>();
    private final Map<String, boolean[]> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, boolean[]> eldest) {
            return size() > CACHED;
        }
    };

    /**
     * @param builtin whether {@link CensorWords} is in force
     * @param own     the streamer's own words: up to three letters as whole words, longer ones also as the start of one
     */
    public CensorMatcher(boolean builtin, Collection<String> own) {
        if (builtin) {
            for (String s : CensorWords.BANNED) {
                char mark = s.charAt(0);
                int kind = mark == '=' ? WORD : mark == '*' ? ANY : STEM;
                add(new Entry(mark == '=' || mark == '*' || mark == '+' ? s.substring(1) : s, kind, mark == '+', false));
            }
        }
        for (String word : own) {
            String[] parts = tokens(word).stream().map(CensorMatcher::base).toArray(String[]::new);
            if (parts.length == 1) add(new Entry(parts[0], parts[0].length() <= 3 ? WORD : STEM, false, true));
            else if (parts.length > 1) phrases.add(parts);
        }
    }

    private void add(Entry e) {
        if (e.pattern.isEmpty() || e.pattern.length() > 60) return;
        entries.computeIfAbsent(e.pattern.charAt(0), c -> new ArrayList<>()).add(e);
    }

    /** The text with stars over the banned words; the same object when there are none. */
    public String censor(String s) {
        boolean[] mask = mask(s);
        if (mask == null) return s;
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (mask[i]) out.append('*');
            else out.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    /** Which chars of the text to hide, or null for none. The array is cached: do not change it. */
    public boolean[] mask(String s) {
        boolean[] mask = cache.get(s);
        if (mask == null) {
            mask = find(s);
            cache.put(s, mask);
        }
        return mask == CLEAN ? null : mask;
    }

    private boolean[] find(String s) {
        List<Token> words = tokens(s);
        boolean[] mask = new boolean[s.length()];
        boolean found = false;
        for (Token t : words) {
            found |= word(mask, t.units, false);
            // The rest of a word too long to be read at once.
            for (int i = 32; i + 31 < t.units.size(); i += 32) {
                found |= word(mask, t.units.subList(i, Math.min(t.units.size(), i + 63)), true);
            }
        }
        for (int i = 0; i < words.size(); i++) {
            found |= joined(mask, words, i);
            found |= phrase(mask, words, i);
        }
        // A word spelled letter by letter: "f u c k". Anything may begin anywhere in it, as after "я" in "я х у й".
        List<Unit> run = new ArrayList<>();
        for (int i = 0; i <= words.size(); i++) {
            if (i < words.size() && words.get(i).units.size() == 1) {
                run.add(words.get(i).units.getFirst());
                continue;
            }
            if (run.size() >= 3) found |= spelled(mask, run);
            run.clear();
        }
        if (!found) return CLEAN;
        for (int i = 0; i + 1 < s.length(); i++) {
            if (s.charAt(i) == '§') mask[i] = mask[i + 1] = false; // colour codes stay
        }
        return mask;
    }

    private static boolean hide(boolean[] mask, List<Unit> w, int from, int end) {
        for (int i = w.get(from).from; i < w.get(end - 1).to; i++) mask[i] = true;
        return true;
    }

    /** One word of the text, or a part {@code within} one, which begins and ends nothing. */
    private boolean word(boolean[] mask, List<Unit> w, boolean within) {
        boolean found = false;
        for (int p = 0; p < w.size(); p++) {
            for (Entry e : at(w.get(p))) {
                if (e.kind != ANY && (within || !starts(w, p, e.prefixed))) continue;
                long ends = match(e.pattern, w, p);
                for (int end = w.size(); end > p; end--) {
                    if (!has(ends, end) || e.kind == WORD && !tail(w, end) || !fair(e, w, p, end)) continue;
                    found |= hide(mask, w, p, end);
                    break;
                }
            }
        }
        return found;
    }

    /** A word cut in pieces, "sh.it" or "fuc k": pieces around white space are joined only next to a single letter. */
    private boolean joined(boolean[] mask, List<Token> words, int i) {
        List<Unit> w = new ArrayList<>(words.get(i).units);
        int first = w.size();
        List<Integer> bounds = new ArrayList<>();
        boolean spaced = false, found = false;
        for (int j = i + 1; j < words.size() && j < i + JOINED; j++) {
            Token next = words.get(j);
            if (next.spaced && words.get(j - 1).units.size() > 1 && next.units.size() > 1) break;
            if (next.spaced && j == i + 1 && words.get(i).tied) break; // "let's hit it"
            // "as s" is not a letter cut off: the same letter on both sides of a space is two words.
            if (next.spaced && w.getLast().base == next.units.getFirst().base) break;
            spaced |= next.spaced;
            w.addAll(next.units);
            bounds.add(w.size());
            int p = first(w);
            for (int from : p > 0 ? new int[]{0, p} : new int[]{0}) {
                for (Entry e : at(w.get(from))) {
                    long ends = match(e.pattern, w, from);
                    if (e.prefixed) ends |= prefixedEnds(e.pattern, w, from);
                    for (int end : bounds) {
                        // Across white space, or a whole word, only up to the end of a piece.
                        if (end <= first) continue;
                        int stop = end;
                        if (!spaced && e.kind != WORD) {
                            stop = 0;
                            for (int k = end; k > first; k--) {
                                if (has(ends, k)) {
                                    stop = k;
                                    break;
                                }
                            }
                        }
                        if (stop > 0 && has(ends, stop) && fair(e, w, from, stop)
                                && (!spaced || letters(w, first, stop) > 0)) found |= hide(mask, w, from, stop); // not "a 55"
                    }
                }
            }
        }
        return found;
    }

    private boolean spelled(boolean[] mask, List<Unit> w) {
        boolean found = false;
        for (int p = 0; p < w.size(); p++) {
            for (Entry e : at(w.get(p))) {
                long ends = match(e.pattern, w, p);
                for (int end = w.size(); end > p; end--) {
                    if (!has(ends, end) || e.kind == WORD && end != w.size() || !fair(e, w, p, end)
                            || letters(w, p, end) < 2) continue; // "a 5 5"
                    found |= hide(mask, w, p, end);
                    break;
                }
            }
        }
        return found;
    }

    /** The streamer's own words with spaces in them. */
    private boolean phrase(boolean[] mask, List<Token> words, int i) {
        boolean found = false;
        for (String[] parts : phrases) {
            if (i + parts.length > words.size()) continue;
            boolean all = true;
            for (int k = 0; all && k < parts.length; k++) {
                List<Unit> w = words.get(i + k).units;
                all = w.size() < 63 && has(match(parts[k], w, 0), w.size());
            }
            if (!all) continue;
            List<Unit> last = words.get(i + parts.length - 1).units;
            for (int c = words.get(i).units.getFirst().from; c < last.getLast().to; c++) mask[c] = true;
            found = true;
        }
        return found;
    }

    private List<Entry> at(Unit u) {
        if (u.reads.length() == 1) return entries.getOrDefault(u.reads.charAt(0), List.of());
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < u.reads.length(); i++) out.addAll(entries.getOrDefault(u.reads.charAt(i), List.of()));
        return out;
    }

    /** How many real letters there are, not counting digits and signs. */
    private static int letters(List<Unit> w, int from, int end) {
        int n = 0;
        for (int i = from; i < end; i++) if (w.get(i).letter) n++;
        return n;
    }

    /** The first real letter: digits and signs may be stuck in front of a word. */
    private static int first(List<Unit> w) {
        for (int i = 0; i < w.size(); i++) if (w.get(i).letter) return i;
        return 0;
    }

    private static boolean starts(List<Unit> w, int p, boolean prefixed) {
        int real = first(w);
        if (p == 0 || p == real) return true;
        if (!prefixed) return false;
        for (String prefix : CensorWords.PREFIXES) {
            if (has(match(prefix, w, 0), p) || real > 0 && has(match(prefix, w, real), p)) return true;
        }
        return false;
    }

    private static long prefixedEnds(String pattern, List<Unit> w, int from) {
        long ends = 0;
        for (String prefix : CensorWords.PREFIXES) {
            long after = match(prefix, w, from);
            for (int p = from + 1; p < Math.min(63, w.size()); p++) {
                if (has(after, p)) ends |= match(pattern, w, p);
            }
        }
        return ends;
    }

    /** Only digits and signs are left from there. */
    private static boolean tail(List<Unit> w, int end) {
        for (int i = end; i < w.size(); i++) if (w.get(i).letter) return false;
        return true;
    }

    private static boolean has(long ends, int end) {
        return end < 64 && (ends & 1L << end) != 0;
    }

    /**
     * Where the pattern, begun at {@code from}, can end: bit n for "before unit n". Each letter of the pattern takes one
     * unit or more, so "fuuuck" is "fuck" while "as" is not "ass". Words longer than 63 letters are read no further.
     */
    private static long match(String pattern, List<Unit> w, int from) {
        int n = pattern.length(), size = Math.min(63, w.size());
        if (from >= size || !w.get(from).is(pattern.charAt(0))) return 0;
        long states = 1, ends = n == 1 ? 1L << from + 1 : 0;
        for (int t = from + 1; t < size && states != 0; t++) {
            Unit u = w.get(t);
            long next = 0;
            for (int i = 0; i < n; i++) {
                if ((states & 1L << i) == 0) continue;
                if (u.is(pattern.charAt(i))) next |= 1L << i;
                if (i + 1 < n && u.is(pattern.charAt(i + 1))) next |= 1L << i + 1;
            }
            states = next;
            if ((states & 1L << n - 1) != 0) ends |= 1L << t + 1;
        }
        return ends;
    }

    private static boolean cyrillic(char c) {
        return c >= 'Ѐ' && c <= 'ӿ';
    }

    /** Whether a match found is one to hide. */
    private static boolean fair(Entry e, List<Unit> w, int from, int end) {
        if (e.own) return true;
        boolean letter = false, russian = true;
        for (int i = from; i < end; i++) {
            letter |= w.get(i).letter;
            russian &= cyrillic(w.get(i).base);
        }
        if (!letter) return false; // "455" is a number
        if (russian && !cyrillic(e.pattern.charAt(0))) return false; // "сим" is not an English word
        int real = first(w);
        for (String allowed : CensorWords.ALLOWED) {
            long ends = match(allowed, w, 0) | match(allowed, w, real);
            if (ends >>> end != 0) return false;
        }
        return true;
    }

    private static String base(Token t) {
        StringBuilder out = new StringBuilder();
        for (Unit u : t.units) out.append(u.base);
        return out.toString();
    }

    private static List<Token> tokens(String s) {
        List<Token> out = new ArrayList<>();
        Token token = null;
        boolean space = false;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i), n = Character.charCount(cp);
            if (cp == '§' && i + 1 < s.length()) {
                i += 2;
                continue;
            }
            int type = Character.getType(cp);
            boolean mark = type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK
                    || type == Character.COMBINING_SPACING_MARK;
            if (mark || type == Character.FORMAT || cp == 'ᅟ' || cp == 'ᅠ' || cp == 'ㅤ' || cp == 'ﾠ') {
                if (mark && token != null) {
                    Unit last = token.units.getLast();
                    if (last.to == i) { // the accent goes with its letter
                        if (cp == 0x306 && last.base == 'и') {
                            token.units.set(token.units.size() - 1, new Unit('й', "й", true, last.from, i + n));
                        } else {
                            last.to = i + n;
                        }
                    }
                }
                i += n;
                continue;
            }
            String plain = cp < 128 ? String.valueOf((char) Character.toLowerCase(cp))
                    : Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
            for (int k = 0; k < plain.length(); k++) {
                Unit u = unit(plain.charAt(k), s, i, i + n);
                if (u == null) {
                    token = null;
                    space |= Character.isWhitespace(plain.charAt(k)) || Character.isSpaceChar(plain.charAt(k));
                    continue;
                }
                if (token == null) {
                    token = new Token();
                    token.spaced = space;
                    token.tied = !out.isEmpty() && out.getLast().units.getLast().letter && i > 0
                            && out.getLast().units.getLast().to == i - 1 && ".'’`´ʼ".indexOf(s.charAt(i - 1)) >= 0;
                    space = false;
                    out.add(token);
                }
                token.units.add(u);
            }
            i += n;
        }
        return out;
    }

    /** Small capitals and the hooked f, which servers like to write in, and what they are. */
    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀꜱᴛᴜᴠᴡʏᴢƒ", SMALL_ARE = "abcdefghijklmnoprstuvwyzf";

    /** The unit a character makes, or null for one that parts words. */
    private static Unit unit(char c, String s, int from, int to) {
        if (Character.isLetter(c)) {
            int small = SMALL.indexOf(c);
            if (small >= 0) c = SMALL_ARE.charAt(small);
            if (c == 'ё') c = 'е';
            else if (c >= 128 && c != 'й') c = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
            return new Unit(c, reads(c), true, from, to);
        }
        // "!" and "|" are letters only inside a word: "sh!t", not "shit!".
        if ((c == '!' || c == '|') && !(to < s.length() && Character.isLetterOrDigit(s.charAt(to)))) return null;
        String reads = switch (c) {
            case '0' -> "оo";
            case '1', '!', '|' -> "il";
            case '3' -> "зеe";
            case '4' -> "чaа";
            case '5' -> "sѕ";
            case '6' -> "б";
            case '7' -> "тt";
            case '8' -> "в";
            case '9' -> "g";
            case '@' -> "aа";
            case '$' -> "sс";
            case '€' -> "eе";
            case '2' -> "2";
            default -> null;
        };
        return reads == null ? null : new Unit(c, c + reads, false, from, to);
    }

    /** The letter itself and the letters of the other alphabet it passes for. */
    private static String reads(char c) {
        return switch (c) {
            case 'a', 'α' -> c + "aа";
            case 'b' -> "bбьв";
            case 'c' -> "cс";
            case 'd' -> "dд";
            case 'e', 'ε' -> c + "eе";
            case 'h' -> "hн";
            case 'i', 'ι', 'і' -> "iі";
            case 'k', 'κ' -> c + "kк";
            case 'm' -> "mм";
            case 'n' -> "nп";
            case 'o', 'ο' -> c + "oо";
            case 'p', 'ρ' -> c + "pр";
            case 'r' -> "rг";
            case 't', 'τ' -> c + "tт";
            case 'u', 'υ' -> c + "uи";
            case 'x', 'χ' -> c + "xх";
            case 'y' -> "yу";
            case 'ν' -> "νv";
            case 'а' -> "аa";
            case 'в' -> "вb";
            case 'е' -> "еe";
            case 'и' -> "иu";
            case 'к' -> "кk";
            case 'м' -> "мm";
            case 'н' -> "нh";
            case 'о' -> "оo";
            case 'р' -> "рp";
            case 'с' -> "сc";
            case 'т' -> "тt";
            case 'у' -> "уy";
            case 'х' -> "хx";
            case 'ѕ' -> "ѕs";
            case 'ј' -> "јj";
            case 'ԁ' -> "ԁd";
            case 'һ' -> "һh";
            case 'ԛ' -> "ԛq";
            case 'ԝ' -> "ԝw";
            default -> String.valueOf(c);
        };
    }
}
