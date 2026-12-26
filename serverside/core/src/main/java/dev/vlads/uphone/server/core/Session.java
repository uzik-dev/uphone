package dev.vlads.uphone.server.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A phone that said hello. Gone, with all of this, when its player leaves the server. */
final class Session {
    final UUID uuid;
    final String nick, key;

    /** Names (lower case) this phone asked to see; null when it never said. */
    Set<String> follow;
    boolean deaf, plain;
    String lastOnline, lastPhones;

    // the phone in the hand
    boolean phoneOut, ear, shut;
    int look, style, buds, charm, spot, cracked;
    String pair = "";
    List<Integer> stickers = new ArrayList<>();

    // calls
    String ringing, peer, room;

    // music and radio
    List<String> musicTo = List.of();
    int musicDisc = -1;
    String radioName;
    int radioDisc = -1;
    final Set<String> listeners = new HashSet<>();
    String tuned;

    /** Video parts waiting for their post. */
    String partsNonce = "";
    final Map<Integer, byte[]> parts = new HashMap<>();

    private final Map<String, long[]> rates = new HashMap<>();

    Session(UUID uuid, String nick) {
        this.uuid = uuid;
        this.nick = nick;
        this.key = Json.key(nick);
    }

    /** Counts one more in the ten seconds going; true when it is too many, or too many bytes. */
    boolean limited(String what, long now, int max, long bytes, long maxBytes) {
        long[] r = rates.computeIfAbsent(what, k -> new long[]{now, 0, 0});
        if (now - r[0] > 10_000) {
            r[0] = now;
            r[1] = r[2] = 0;
        }
        r[2] += bytes;
        return ++r[1] > max || r[2] > maxBytes;
    }

    boolean limited(String what, long now, int max) {
        return limited(what, now, max, 0, Long.MAX_VALUE);
    }

    boolean onAir() {
        return radioName != null;
    }
}
