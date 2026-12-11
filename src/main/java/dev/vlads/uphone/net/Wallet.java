package dev.vlads.uphone.net;

import com.google.gson.Gson;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The transfers of NeftGames money this phone has seen: money received, by the server's own line about it (checked
 * as {@link Shop} checks it), and money sent, by the player's own /pay command. It is a note of what passed by, not
 * a balance, and a sent command may have been turned down by the server. Both come from {@link Shop}, only on
 * NeftGames. Sums are in hundredths. Kept in config/uphone-wallet.json, apart for each nick. Game thread.
 */
public final class Wallet {
    public static final class Entry {
        public boolean sent;
        public String nick = "", note = "";
        public long cents, at;
    }

    /** Sums received and sent. */
    public record Totals(long received, long sent) {
    }

    private static final class Account {
        long received, sent;
        List<Entry> history = new ArrayList<>();
    }

    private static final class Saved {
        Map<String, Account> accounts = new HashMap<>();
    }

    /** Older lines are dropped; the all-time sums keep counting them. */
    private static final int KEEP = 500;
    private static final long MAX_CENTS = 100_000_000_000L;
    private static final Pattern PAY = Pattern.compile("(?i)pay +([A-Za-z0-9_]{1,16}) +([0-9]{1,9}(?:[.,][0-9]{1,2})?)(?: +(.*))?");
    private static Saved saved;

    private Wallet() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone-wallet.json");
    }

    private static Saved saved() {
        if (saved == null) {
            Path file = file();
            try {
                if (Files.exists(file)) saved = new Gson().fromJson(Files.readString(file), Saved.class);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", file, e);
                UPhone.keepBroken(file);
            }
            if (saved == null) saved = new Saved();
            if (saved.accounts == null) saved.accounts = new HashMap<>();
            saved.accounts.values().removeIf(a -> a == null);
            for (Account a : saved.accounts.values()) {
                if (a.history == null) a.history = new ArrayList<>();
                a.history.removeIf(e -> e == null || e.nick == null || e.note == null);
            }
        }
        return saved;
    }

    private static String me() {
        return Minecraft.getInstance().getUser().getName();
    }

    private static Account account() {
        return saved().accounts.computeIfAbsent(me().toLowerCase(Locale.ROOT), n -> new Account());
    }

    /** Newest first. */
    public static List<Entry> history() {
        return List.copyOf(account().history);
    }

    public static Totals allTime() {
        Account a = account();
        return new Totals(a.received, a.sent);
    }

    public static Totals today() {
        ZoneId zone = ZoneId.systemDefault();
        long from = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli();
        long received = 0, sent = 0;
        for (Entry e : account().history) {
            if (e.at < from || e.at > Instant.now().toEpochMilli()) continue;
            if (e.sent) sent += e.cents;
            else received += e.cents;
        }
        return new Totals(received, sent);
    }

    /** "300", or "2.50" when there are hundredths. */
    public static String format(long cents) {
        return cents % 100 == 0 ? Long.toString(cents / 100) : String.format(Locale.ROOT, "%d.%02d", cents / 100, cents % 100);
    }

    /** A system message of the server. */
    static void received(String text) {
        Matcher m = Shop.RECEIVED.matcher(text.replaceAll("§.", ""));
        while (m.find()) add(false, m.group(1), Shop.amount(m.group(2)), m.group(3));
    }

    /** A command the player's client is sending, without the slash. */
    static void sent(String command) {
        Matcher m = PAY.matcher(command.strip());
        if (m.matches() && !m.group(1).equalsIgnoreCase(me())) add(true, m.group(1), Shop.amount(m.group(2)), m.group(3));
    }

    private static void add(boolean sent, String nick, double money, String note) {
        long cents = Math.min(MAX_CENTS, Math.round(money * 100));
        if (cents <= 0) return;
        Entry e = new Entry();
        e.sent = sent;
        e.nick = nick;
        e.note = note == null ? "" : note.length() > 100 ? note.substring(0, 100) : note;
        e.cents = cents;
        e.at = System.currentTimeMillis();
        Account a = account();
        a.history.add(0, e);
        while (a.history.size() > KEEP) a.history.removeLast();
        if (sent) a.sent += cents;
        else a.received += cents;
        try {
            UPhone.write(file(), new Gson().toJson(saved()));
        } catch (IOException ex) {
            UPhone.LOG.warn("Could not save {}", file(), ex);
        }
    }
}
