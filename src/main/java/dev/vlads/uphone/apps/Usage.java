package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;

/**
 * How often each app is opened and for how long, kept on this computer only (config/uphone-usage.json). Nothing is
 * sent anywhere: a player who wants the author to see it copies the author report, which lists the busiest apps.
 */
public final class Usage {
    /** A session longer than this is a phone put away with an app open, not time spent in it. */
    private static final long LONGEST_MS = 10 * 60_000;
    private static final int SAVE_EVERY = 8;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-usage.json");
    private static final Gson GSON = new Gson();

    public static final class Entry {
        public int opens;
        public long seconds;
    }

    private static Map<String, Entry> data;
    private static String current;
    private static long since;
    private static int unsaved;

    private Usage() {
    }

    private static Map<String, Entry> data() {
        if (data == null) {
            data = new TreeMap<>();
            try {
                if (Files.exists(FILE)) {
                    Map<String, Entry> read = GSON.fromJson(Files.readString(FILE), new TypeToken<Map<String, Entry>>() { }.getType());
                    if (read != null) data.putAll(read);
                }
            } catch (Exception e) {
                UPhone.LOG.warn("Could not read {}, starting the counts over", FILE, e);
            }
        }
        return data;
    }

    /** An app was opened (a part of a combined app counts under its own id). */
    public static synchronized void opened(String id) {
        closed();
        data().computeIfAbsent(id, k -> new Entry()).opens++;
        current = id;
        since = System.currentTimeMillis();
        if (++unsaved >= SAVE_EVERY) save();
    }

    /** The phone came out again with an app still open: its time runs on, and that is not another opening. */
    public static synchronized void resumed(String id) {
        closed();
        current = id;
        since = System.currentTimeMillis();
    }

    /** The app that was open is left: its time is counted. */
    public static synchronized void closed() {
        if (current == null) return;
        data().computeIfAbsent(current, k -> new Entry()).seconds += Math.min(LONGEST_MS, System.currentTimeMillis() - since) / 1000;
        current = null;
        unsaved++;
    }

    public static synchronized void save() {
        unsaved = 0;
        if (data == null) return;
        try {
            UPhone.write(FILE, GSON.toJson(data));
        } catch (Exception e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    /** The busiest apps, one to a line: opens and minutes. */
    public static synchronized String top(int n) {
        StringBuilder s = new StringBuilder();
        data().entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<String, Entry> e) -> e.getValue().opens).reversed())
                .limit(n)
                .forEach(e -> s.append("  ").append(e.getKey()).append(": ").append(e.getValue().opens).append(" opens, ")
                        .append(e.getValue().seconds / 60).append(" min\n"));
        return s.length() == 0 ? "  none yet\n" : s.toString();
    }
}
