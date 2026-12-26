package dev.vlads.uphone.server.core;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/** Who the owner and the artist are: names or UUIDs, lower case. Both are nobody until the server's owner says. */
public record Config(Set<String> owners, Set<String> artists, boolean offlineAllowed) {
    public static final String FILE = "uphone-server.properties";

    /** Lets the phones work on a server that checks no accounts. */
    static final String OFFLINE_ALLOW = "offline-mode-allow";

    private static final String TEMPLATE = """
            # UPhone server. Restart the server after a change.
            # Names or UUIDs, separated by commas. Empty means nobody.
            # owner: reads players' ideas and answers them, removes any feed post, sees everyone online.
            owner=
            # artist: keeps the skins app and uploads 3D models (the owner may too).
            artist=
            # Only for a server with online-mode=false. There anyone can join under another player's name, and the phone
            # answers before a login plugin (AuthMe and the like) has asked for the password: whoever joins under a name
            # reads its messages. Set to true only if players are checked before they get here: by a proxy (Velocity,
            # BungeeCord) with online-mode=true, or a whitelist of people you trust.
            offline-mode-allow=false
            """;

    public static Config of(String owners, String artists, boolean offlineAllowed) {
        return new Config(names(owners), names(artists), offlineAllowed);
    }

    /** Reads the file in the data folder, making it first when there is none. */
    public static Config load(Path folder, Platform platform) {
        Path file = folder.resolve(FILE);
        Properties p = new Properties();
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(folder);
                Files.writeString(file, TEMPLATE, StandardCharsets.UTF_8);
            }
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(in);
            }
        } catch (IOException | IllegalArgumentException e) {
            platform.warn("Could not read " + file + ": " + e);
        }
        return of(p.getProperty("owner", ""), p.getProperty("artist", ""),
                Boolean.parseBoolean(p.getProperty(OFFLINE_ALLOW, "").strip()));
    }

    private static Set<String> names(String list) {
        Set<String> out = new HashSet<>();
        for (String s : list.split("[,;\\s]+")) if (!s.isEmpty()) out.add(s.toLowerCase(Locale.ROOT));
        return Set.copyOf(out);
    }

    public boolean owner(String nick, UUID uuid) {
        return has(owners, nick, uuid);
    }

    /** The owner may do all the artist may. */
    public boolean artist(String nick, UUID uuid) {
        return has(artists, nick, uuid) || owner(nick, uuid);
    }

    public boolean namesAnyone() {
        return !owners.isEmpty() || !artists.isEmpty();
    }

    private static boolean has(Set<String> set, String nick, UUID uuid) {
        String id = uuid.toString();
        return set.contains(nick.toLowerCase(Locale.ROOT)) || set.contains(id) || set.contains(id.replace("-", ""));
    }
}
