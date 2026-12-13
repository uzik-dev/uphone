package dev.vlads.uphone.apps;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/** What the browser's address bar makes of the typed text. No game classes here. */
final class Address {
    static final String SEARCH = "https://duckduckgo.com/?q=";
    private static final Pattern DOMAIN = Pattern.compile("([\\p{L}\\p{N}-]+\\.)+(\\p{L}{2,}|xn--[a-z0-9-]+)\\.?");
    private static final Pattern LOCAL = Pattern.compile("localhost|(\\d{1,3}\\.){3}\\d{1,3}");

    private Address() {
    }

    /** A web address for the typed text: the address itself, or a search for it. Null for nothing typed. */
    static String resolve(String typed) {
        String text = typed.strip();
        if (text.isEmpty()) return null;
        if (!text.contains(" ")) {
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.startsWith("https://") || lower.startsWith("http://")) return text;
            String host = authority(text).replaceFirst(":\\d{1,5}$", "");
            if (!text.contains("@")) {
                if (LOCAL.matcher(host).matches()) return "http://" + text;
                if (DOMAIN.matcher(host).matches()) return "https://" + text;
            }
        }
        return SEARCH + URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    /** The site's name to show in the bar: without scheme, path, a name before "@" or a leading "www.". */
    static String host(String url) {
        int scheme = url.indexOf("://");
        String host = authority(scheme < 0 ? url : url.substring(scheme + 3));
        host = host.substring(host.lastIndexOf('@') + 1);
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    /**
     * The host cut to the width from its front, not its end: the end of a name says whose site it is, so
     * "accounts.google.com.evil.tk" must never show as "accounts.goo…".
     */
    static String fitHost(String host, float width, ToIntFunction<String> measure) {
        if (measure.applyAsInt(host) <= width) return host;
        int from = 0;
        while (from < host.length() && measure.applyAsInt("…" + host.substring(from)) > width) {
            from = host.offsetByCodePoints(from, 1);
        }
        return "…" + host.substring(from);
    }

    /** Up to the path, the query or the fragment. A browser reads "\" as "/". */
    private static String authority(String rest) {
        for (int i = 0; i < rest.length(); i++) {
            if ("/\\?#".indexOf(rest.charAt(i)) >= 0) return rest.substring(0, i);
        }
        return rest;
    }
}
