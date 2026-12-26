package dev.vlads.uphone.apps;

import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Relay;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;

/** What a player can send the author when something breaks: versions, other mods and the last app failures. No nick, no chats. */
public final class Report {
    private static final int KEEP = 5;
    private static final Deque<String> FAILURES = new ArrayDeque<>();

    private Report() {
    }

    /** An app failed: kept short, with the first lines of where it happened. */
    public static synchronized void failure(String app, String what, Throwable e) {
        StringBuilder s = new StringBuilder(app).append(" failed in ").append(what).append(": ").append(e);
        StackTraceElement[] trace = e.getStackTrace();
        for (int i = 0; i < Math.min(8, trace.length); i++) s.append("\n    at ").append(trace[i]);
        if (FAILURES.size() >= KEEP) FAILURES.removeFirst();
        FAILURES.addLast(s.toString());
    }

    public static synchronized String text() {
        StringBuilder s = new StringBuilder("UPhone report\n");
        s.append("UPhone ").append(version(UPhone.MOD_ID)).append('\n');
        s.append("Minecraft ").append(version("minecraft")).append(", Java ").append(System.getProperty("java.version"))
                .append(", ").append(System.getProperty("os.name")).append('\n');
        s.append("Relay: ").append(Relay.status()).append(Relay.game() ? " (game server)" : "").append('\n');
        s.append("Mods:\n");
        FabricLoader.getInstance().getAllMods().stream()
                .map(ModContainer::getMetadata)
                .filter(m -> !m.getId().startsWith("fabric-") && !m.getId().startsWith("java") && !m.getId().equals("mixinextras"))
                .sorted(Comparator.comparing(m -> m.getId()))
                .forEach(m -> s.append("  ").append(m.getId()).append(' ').append(m.getVersion().getFriendlyString()).append('\n'));
        s.append("Busiest apps on this phone:\n").append(Usage.top(15));
        s.append("Last app failures: ").append(FAILURES.isEmpty() ? "none" : "").append('\n');
        for (String f : FAILURES) s.append(f).append('\n');
        return s.toString();
    }

    private static String version(String id) {
        return FabricLoader.getInstance().getModContainer(id).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }
}
