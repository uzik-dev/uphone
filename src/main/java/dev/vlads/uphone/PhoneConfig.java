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
    /** The picture the photos widget shows, by file name; empty: the newest one. */
    public String widgetPhoto = "";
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
    /** The Wi-Fi tile of the control centre: off, the phone is off the network as in flight mode, but calls to nobody are the only thing lost. */
    public boolean wifi = true;
    /** The control centre's tiles for the mobile network and Bluetooth. Without Bluetooth wireless headphones are off. */
    public boolean mobile = true, bluetooth = true;
    /** Whether the first-launch "Hello" screen has been gone through; null in a config from before it was there. */
    public Boolean hello;
    /** The phone was switched off with its button (not flat): the screen is black until it is switched on. */
    public boolean off;
    /** A charger, a wireless stand or a Wi-Fi router the player put down (or a friend's router, cached): see {@code ui.Devices}. */
    public static final class Placed {
        /** "charger", "stand" or "router". */
        public String kind = "";
        /** Who owns it: empty for the player's own, else the friend's nick. */
        public String owner = "";
        /** Which of the three looks. */
        public int model;
        public String server = "", dim = "";
        public double x, y, z;
        /** Degrees round the upright axis, as {@code Axis.YP} turns it. */
        public float yaw;
        /** When a friend's was last heard of. */
        public long at;
    }

    public java.util.List<Placed> placed = new java.util.ArrayList<>();
    /** The routers of friends who share theirs: kept, so that one still catches Wi-Fi from them when offline. */
    public java.util.List<Placed> friendRouters = new java.util.ArrayList<>();
    /** The phone lies on the wireless stand and is not in the hand. */
    public boolean docked;
    /** The look chosen for each kind to put down next: charger, stand, router and power bank. */
    public int[] pick = new int[4];
    /** The power bank in the pocket: its look, or -1 for none, and what it holds in percent of a phone's charge. */
    public int bank = -1;
    public float bankCharge;
    /** Players and chats that make no sound and show no notifications (lower-case nicks, or group chat ids). */
    public java.util.Set<String> muted = new java.util.HashSet<>();
    /** Players whose music from their speaker is not heard; the rest of them still gets through. */
    public java.util.Set<String> hushed = new java.util.HashSet<>();
    /** Players and chats that are blocked: nothing from them is shown, and their calls are declined. */
    public java.util.Set<String> blocked = new java.util.HashSet<>();
    /** "Hide my status": others are told "last seen recently", all but those in {@link #seenBy} (nicks in small letters). */
    public boolean hideOnline;
    public java.util.Set<String> seenBy = new java.util.HashSet<>();
    /** A player saved in Contacts: the nick they are reached by and the name this phone shows for them. */
    public static final class Contact {
        public String nick = "", name = "";

        public String shown() {
            return name == null || name.isBlank() ? nick : name;
        }
    }

    public java.util.List<Contact> contacts = new java.util.ArrayList<>();
    /** A track kept in a playlist of the Wave app: what the catalog told about it, never the sound. */
    public static final class Song {
        public String id = "", title = "", artist = "";
        public int seconds;
    }

    public static final class Playlist {
        public String name = "";
        public java.util.List<Song> tracks = new java.util.ArrayList<>();
    }

    public java.util.List<Playlist> playlists = new java.util.ArrayList<>();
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
    /** The clicks of the keys in the phone's text fields ({@code audio/KeySounds}). */
    public boolean keySounds = true;
    public boolean notifications = true;
    /** The player does not want friends to call them in the Taxi app: calls are turned down without a notification. */
    public boolean taxiOff;
    /** The same for the Courier app: orders are turned down without a notification. */
    public boolean courierOff;
    /** How fast voice messages play, in percent: 100, 150 or 200. */
    public int voiceSpeed = 100;
    /** Whether notifications and ringing wait while the player is in a fight. */
    public boolean combatQuiet = true;
    /** Whether the phone warns that an item in a hand or a piece of armour is about to break. */
    public boolean breakWarning = true;
    /** In calls the microphone is heard only while its key is held. */
    public boolean pushToTalk;
    /** Whether a fall with the phone out can crack its screen. */
    public boolean cracks = true;
    /** How cracked the screen is: 0 whole, up to 4 (by the height of the fall). */
    public int cracked;
    /** When the free repair is done, 0 for none under way; since when a paid one is awaited. */
    public long repairAt, paidRepairSince;
    /** Blocks walked, blocks mined and deaths by day, for the Health app. */
    public java.util.Map<String, int[]> fitness = new java.util.HashMap<>();
    /** Whether friends see this week's numbers. */
    public boolean shareHealth;
    /** The voice goes into videos. */
    public boolean videoMic = true;
    /** Players of the same server see the home screen and wallpaper on the phone in the hand. */
    public boolean shareScreen = true;
    /** The tones of calls and of messages, as {@code audio.Ringtones} names them; empty is the first built-in one. */
    public String callTone = "", messageTone = "";
    /** Whether the battery runs down; off, the phone is always full. */
    public boolean battery = true;
    /** The charge in percent, and whether it ran out and has not had enough since to switch on again. */
    public float charge = 100;
    public boolean flat;
    /** A smart watch to look at while the phone is put away. */
    public boolean watch = true;
    /** The watch is on screen now: taken out with its key and put away with it. */
    public boolean watchOut;
    /** The headphones are on the head: music is for this player alone. Off, it plays from the phone's speaker. */
    public boolean headphones;
    /** Make of the phone: an index into {@code PhoneModel.values()}. A new phone is a Slate. */
    public int model = 3;
    /** Body colour: an index into {@code PhoneModel.COLORS}. */
    public int color = 0;
    /** Case and keychain charm: indexes into {@code PhoneStyle.Case} and {@code PhoneStyle.Charm}; 0 is none. */
    public int phoneCase, charm;
    /** Where the charm's ring is, as {@code ui.Dangle.Spot} numbers them. */
    public int charmSpot;
    /** The player a half of the heart is paired with; empty: nobody. */
    public String pairNick = "";
    /** The hidden mode: off the friends' maps, and the Stashes app is there. */
    public boolean darknet;
    /** Public stashes this player has put out of sight. */
    public java.util.Set<Integer> hiddenStashes = new java.util.HashSet<>();
    /** Headphones: an index into {@code ui.Buds}; 0 is none. Everyone has the first pair. */
    public int buds = 1;
    /** Stickers on the back, as {@code ui.Stickers} writes them. */
    public java.util.List<Integer> stickers = new java.util.ArrayList<>();
    /** Seconds in the pocket after which the phone locks; 0 locks it at once. */
    public int autoLock = 60;
    /** Percent: voices in calls, own music, ringtone and notifications, other players' music; the microphone's gain. */
    public int phoneVolume = 100, callVolume = 100, musicVolume = 100, ringVolume = 100, othersVolume = 70, micGain = 100, webVolume = 100;
    public java.util.Map<String, Integer> best = new java.util.HashMap<>(); // the games' records, by app id
    /** Emeralds picked up in Mine Rush, to pay for going on after a crash. Worth nothing anywhere else. */
    public int runnerEmeralds;
    /** Hoverboards in the runner's pocket: each saves from one crash. */
    public int runnerBoards = 3;
    /** The runner drawn with sunlight, shadows and glow; off is the plain picture, lighter for a weak computer. */
    public boolean runnerShaders = true;
    /** The map seen at a slant, with buildings standing up. */
    public boolean mapTilt = true;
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
    /** Apps downloaded from the store, by id. The ones every phone has are not listed. */
    public java.util.Set<String> installed = new java.util.HashSet<>();
    /** The apps with data from before the store have been installed, once. */
    public boolean dataAppsKept;
    /** A place on the home screen: an app, a folder of apps, or a widget. */
    public static final class Slot {
        public String app = "";
        public String name = "";
        public java.util.List<String> apps;
        /** The app a widget shows, and whether it takes a whole row; null for an icon or a folder. */
        public String widget;
        public boolean wide;
        /** Where it was put: the home page and the square on it, row by row; -1 until it has a place. */
        public int page = -1, at = -1;
    }

    public java.util.List<Slot> home = new java.util.ArrayList<>();
    /** Screen brightness in percent. */
    public int brightness = 100;
    /** Do not disturb: no banners and no sounds, alarms aside. */
    public boolean dnd;
    /** Flight mode: the phone is off the network. */
    public boolean airplane;
    /** The phone's own dark look, whatever the world's is. */
    public boolean darkTheme;
    /** The phone's size on screen and the size of text in chats and notes, in percent. */
    public int uiScale = 100, textScale = 100;
    /** Whether a notification shakes the phone. */
    public boolean vibration = true;
    /** Animations and the solid arm go while the game runs slowly. */
    public boolean lowFpsSaver = true;
    /** The light the torch gives, 1 to 15. */
    public int torchLevel = 13;
    /** A declined call is answered with "I'm in the game, I'll call back". */
    public boolean autoReply = true;
    /** The equaliser of the player's own music: the low, middle and high bands, -12 to 12 dB. */
    public int eqLow, eqMid, eqHigh;
    /** A video for the feed: how finely it is compressed and how large, 0 low or small to 2. */
    public int clipQuality = 1, clipSize = 1;
    /** Keep the solid phone while a shader pack runs. Off: shaders may draw it wrongly, or not at all. */
    public boolean shaderPhone;
    /** Screen effects by place: sand, frost, rain, petals and the rest. */
    public boolean screenEffects = true;
    /** The phone goes out under water and overheats in the Nether; one switch for both, in Settings → look and comfort. */
    public boolean hazards = true;
    /** The relay barred this player: the phone does not open (see net.Banned). */
    public boolean banned;
    /** The spot the arrow over the game leads to, or null. */
    public dev.vlads.uphone.ui.Waypoint.Target waypoint;
    /** Streamer mode: banned words are shown as stars on this screen (see {@code ui.Censor}). */
    public boolean streamer;
    /** Whether the mod's starting list counts, or only the streamer's own words. */
    public boolean censorBuiltin = true;
    public java.util.List<String> censorWords = new java.util.ArrayList<>();
    /** Address of the UPhone relay. Empty means messages are off. */
    public String server = DEFAULT_SERVER;
    /**
     * The key of a cashier for ore, as the seller gave it, and the relay it was entered for: it goes to no other.
     * See {@code net.Cashier}.
     */
    public String shopKey = "", shopKeyServer = "";
    /** The newest word of the author that was shown, so that it is shown once. */
    public long announceSeen;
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
                    if (c.stickers == null) c.stickers = new java.util.ArrayList<>();
                    if (c.pairNick == null) c.pairNick = "";
                    if (c.shopKey == null) c.shopKey = "";
                    if (c.shopKeyServer == null) c.shopKeyServer = "";
                    if (c.hiddenStashes == null) c.hiddenStashes = new java.util.HashSet<>();
                    if (c.shareWith == null) c.shareWith = new java.util.ArrayList<>();
                    if (c.installed == null) c.installed = new java.util.HashSet<>();
                    if (c.home == null) c.home = new java.util.ArrayList<>();
                    c.home.removeIf(h -> h == null || h.app == null || h.name == null);
                    c.brightness = Math.max(30, Math.min(100, c.brightness));
                    c.uiScale = Math.max(80, Math.min(150, c.uiScale));
                    c.textScale = Math.max(100, Math.min(150, c.textScale));
                    c.torchLevel = Math.max(1, Math.min(15, c.torchLevel));
                    if (c.hello == null) c.hello = true; // a phone that was in use before the first-launch screen needs none
                    if (c.placed == null) c.placed = new java.util.ArrayList<>();
                    c.placed.removeIf(d -> d == null || d.kind == null || d.server == null || d.dim == null);
                    if (c.friendRouters == null) c.friendRouters = new java.util.ArrayList<>();
                    c.friendRouters.removeIf(d -> d == null || d.owner == null || d.server == null || d.dim == null);
                    if (c.pick == null || c.pick.length != 4) c.pick = new int[4];
                    for (int i = 0; i < 4; i++) c.pick[i] = Math.max(0, Math.min(2, c.pick[i]));
                    c.bank = Math.max(-1, Math.min(2, c.bank));
                    if (!(c.bankCharge >= 0 && c.bankCharge <= 300)) c.bankCharge = 0;
                    c.eqLow = Math.max(-12, Math.min(12, c.eqLow));
                    c.eqMid = Math.max(-12, Math.min(12, c.eqMid));
                    c.eqHigh = Math.max(-12, Math.min(12, c.eqHigh));
                    c.clipQuality = Math.max(0, Math.min(2, c.clipQuality));
                    c.clipSize = Math.max(0, Math.min(2, c.clipSize));
                    if (c.waypoint != null && (c.waypoint.server == null || c.waypoint.dim == null || c.waypoint.name == null)) c.waypoint = null;
                    if (c.customWallpaper == null) c.customWallpaper = "";
                    if (c.widgetPhoto == null) c.widgetPhoto = "";
                    if (c.lockCustomWallpaper == null) c.lockCustomWallpaper = "";
                    if (c.callTone == null) c.callTone = "";
                    if (c.messageTone == null) c.messageTone = "";
                    if (c.muted == null) c.muted = new java.util.HashSet<>();
                    if (c.hushed == null) c.hushed = new java.util.HashSet<>();
                    if (c.blocked == null) c.blocked = new java.util.HashSet<>();
                    if (c.seenBy == null) c.seenBy = new java.util.HashSet<>();
                    if (c.contacts == null) c.contacts = new java.util.ArrayList<>();
                    c.contacts.removeIf(p -> p == null || p.nick == null || p.nick.isBlank());
                    if (c.playlists == null) c.playlists = new java.util.ArrayList<>();
                    c.playlists.removeIf(p -> p == null || p.name == null || p.tracks == null);
                    for (Playlist p : c.playlists) p.tracks.removeIf(s -> s == null || s.id == null || s.title == null || s.artist == null);
                    if (c.alarms == null) c.alarms = new java.util.ArrayList<>();
                    if (c.deaths == null) c.deaths = new java.util.ArrayList<>();
                    c.deaths.removeIf(d -> d == null || d.server == null || d.dim == null);
                    if (c.censorWords == null) c.censorWords = new java.util.ArrayList<>();
                    c.censorWords.removeIf(w -> w == null || w.isBlank());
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
        PhoneConfig fresh = new PhoneConfig();
        fresh.hello = false; // a new phone says hello first
        return fresh;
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
        // A key that is there is kept, however long: the relay knows the nick by it. A new one is 256 bits.
        if (token == null || token.length() < 32) {
            byte[] bytes = new byte[32];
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
