package dev.vlads.uphone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Settings the player changes in the phone's Settings app. Saved to config/uphone.json. */
public final class PhoneConfig {
    public static final String[] WALLPAPERS = {"aurora", "sunset", "ocean", "forest"};
    public static final String DEFAULT_SERVER = "wss://uphone-relay.web-clients.workers.dev/ws";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone.json");

    public int wallpaper = 0;
    /** A picture of the player's own from config/uphone/wallpapers; empty: the built-in wallpaper above. */
    public String customWallpaper = "";
    /** The same for the lock screen. -1: not chosen yet, it starts as a copy of the home screen's. */
    public int lockWallpaper = -1;
    public String lockCustomWallpaper = "";
    /** Which of the two screens Settings is choosing for, so that a dropped picture goes there too. Not saved. */
    public static boolean editingLock;
    /** The own chat picture was changed and the relay has not been told yet. */
    public boolean avatarUnsent;
    /** The same for the picture on the case. */
    public boolean caseUnsent;
    /** Silent mode: no clicks, chimes or ringtones. */
    public boolean silent;
    /** Players and chats that make no sound and show no notifications (lower-case nicks, or group chat ids). */
    public java.util.Set<String> muted = new java.util.HashSet<>();
    /** Players and chats that are blocked: nothing from them is shown, and their calls are declined. */
    public java.util.Set<String> blocked = new java.util.HashSet<>();
    /** A player saved in Contacts: the nick they are reached by and the name this phone shows for them. */
    public static final class Contact {
        public String nick = "", name = "";

        public String shown() {
            return name == null || name.isBlank() ? nick : name;
        }
    }

    public java.util.List<Contact> contacts = new java.util.ArrayList<>();
    /** An alarm of the Clock app: minutes from midnight, and the moment it is next due, 0 while it is off. */
    public static final class Alarm {
        public int minute;
        public long at;
    }

    public java.util.List<Alarm> alarms = new java.util.ArrayList<>();
    /** A spot where the player died: the server (or own world), the dimension, the block and the moment. */
    public static final class Death {
        public String server = "", dim = "";
        public int x, y, z;
        public long at;
    }

    /** The last few deaths, newest first, for the Maps and Places apps. */
    public java.util.List<Death> deaths = new java.util.ArrayList<>();
    public boolean clock24h = true;
    public boolean sounds = true;
    public boolean notifications = true;
    /** Whether notifications and ringing wait while the player is in a fight. */
    public boolean combatQuiet = true;
    /** Whether the phone warns that an item in a hand or a piece of armour is about to break. */
    public boolean breakWarning = true;
    /** The tones of calls and of messages, as {@code audio.Ringtones} names them; empty is the first built-in one. */
    public String callTone = "", messageTone = "";
    /** Whether the battery runs down; off, the phone is always full. */
    public boolean battery = true;
    /** The charge in percent, and whether it ran out and has not had enough since to switch on again. */
    public float charge = 100;
    public boolean flat;
    /** A smart watch on screen while the phone is put away. */
    public boolean watch = true;
    /** Make of the phone: an index into {@code PhoneModel.values()}. A new phone is a Slate. */
    public int model = 3;
    /** Body colour: an index into {@code PhoneModel.COLORS}. */
    public int color = 0;
    /** Case and keychain charm: indexes into {@code PhoneStyle.Case} and {@code PhoneStyle.Charm}; 0 is none. */
    public int phoneCase, charm;
    /** Seconds in the pocket after which the phone locks; 0 locks it at once. */
    public int autoLock = 60;
    /** Percent: voices in calls, own music, ringtone and notifications, other players' music; the microphone's gain. */
    public int callVolume = 100, musicVolume = 100, ringVolume = 100, othersVolume = 70, micGain = 100, webVolume = 100;
    public java.util.Map<String, Integer> best = new java.util.HashMap<>(); // the games' records, by app id
    /** Sound devices by the name Java gives them; empty is the system's own. */
    public String micDevice = "", speakerDevice = "";
    /** Whether music other players play from their phones is heard. */
    public boolean hearOthers = true;
    /** Cases and charms bought, as {@code net.Shop} names them; the relay has the last word. */
    public java.util.Set<String> owned = new java.util.HashSet<>();
    /** For the seller: money seen in chat that the relay has not taken note of yet. */
    public java.util.List<String> paid = new java.util.ArrayList<>();
    /** Friends who see where this player is, in the Maps app. Empty: nobody. */
    public java.util.List<String> shareWith = new java.util.ArrayList<>();
    /** Address of the UPhone relay. Empty means messages are off. */
    public String server = DEFAULT_SERVER;
    /** This phone's secret: the relay ties the nick to it on first login. Never shown or sent anywhere else. */
    private String token;

    private static PhoneConfig instance;

    public static PhoneConfig get() {
        if (instance == null) {
            instance = load();
            if (instance.lockWallpaper < 0) {
                instance.lockWallpaper = instance.wallpaper;
                instance.lockCustomWallpaper = instance.customWallpaper;
            }
            instance.lockWallpaper = Math.floorMod(instance.lockWallpaper, WALLPAPERS.length);
        }
        return instance;
    }

    public int wallpaper(boolean lock) {
        return lock ? lockWallpaper : wallpaper;
    }

    /** The own picture on that screen, or empty for a built-in one. */
    public String ownWallpaper(boolean lock) {
        return lock ? lockCustomWallpaper : customWallpaper;
    }

    public void setWallpaper(boolean lock, int builtin) {
        if (lock) lockWallpaper = builtin;
        else wallpaper = builtin;
        setOwnWallpaper(lock, "");
    }

    public void setOwnWallpaper(boolean lock, String file) {
        if (lock) lockCustomWallpaper = file;
        else customWallpaper = file;
    }

    private static PhoneConfig load() {
        try {
            if (Files.exists(FILE)) {
                PhoneConfig c = GSON.fromJson(Files.readString(FILE), PhoneConfig.class);
                if (c != null) {
                    c.wallpaper = Math.floorMod(c.wallpaper, WALLPAPERS.length);
                    if (!(c.charge >= 0 && c.charge <= 100)) c.charge = 100;
                    if (c.server == null || c.server.isBlank()) c.server = DEFAULT_SERVER;
                    if (c.shareWith == null) c.shareWith = new java.util.ArrayList<>();
                    if (c.customWallpaper == null) c.customWallpaper = "";
                    if (c.lockCustomWallpaper == null) c.lockCustomWallpaper = "";
                    if (c.callTone == null) c.callTone = "";
                    if (c.messageTone == null) c.messageTone = "";
                    if (c.muted == null) c.muted = new java.util.HashSet<>();
                    if (c.blocked == null) c.blocked = new java.util.HashSet<>();
                    if (c.contacts == null) c.contacts = new java.util.ArrayList<>();
                    c.contacts.removeIf(p -> p == null || p.nick == null || p.nick.isBlank());
                    if (c.alarms == null) c.alarms = new java.util.ArrayList<>();
                    if (c.deaths == null) c.deaths = new java.util.ArrayList<>();
                    c.deaths.removeIf(d -> d == null || d.server == null || d.dim == null);
                    if (c.best == null) c.best = new java.util.HashMap<>();
                    c.best.values().removeIf(java.util.Objects::isNull);
                    c.alarms.removeIf(a -> a == null || a.minute < 0 || a.minute >= 24 * 60);
                    return c;
                }
            }
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read {}, using defaults", FILE, e);
            UPhone.keepBroken(FILE); // it holds the contacts and this phone's key
        }
        return new PhoneConfig();
    }

    public Contact contact(String nick) {
        for (Contact c : contacts) if (c.nick.equalsIgnoreCase(nick)) return c;
        return null;
    }

    /** What the screen calls a player: the contact's name when there is one. Only for showing, never as an address. */
    public static String nameOf(String nick) {
        Contact c = get().contact(nick);
        return c == null ? nick : c.shown();
    }

    public String token() {
        if (token == null || token.length() < 32) {
            byte[] bytes = new byte[24];
            new java.security.SecureRandom().nextBytes(bytes);
            token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            save();
        }
        return token;
    }

    public void save() {
        try {
            UPhone.write(FILE, GSON.toJson(this));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }
}
