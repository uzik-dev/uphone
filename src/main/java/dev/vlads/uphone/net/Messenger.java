package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Chats as the phone knows them, kept in step with the relay or the game server ({@link Relay}). Game thread only. */
public final class Messenger {
    /** A photo or a voice message: its kind ("photo", "voice"), the id to fetch it by, and its size or length. */
    public record Media(String kind, String id, int w, int h, int ms) {
    }

    public static final class Msg {
        public final long id;
        public final String from, text, nonce;
        public final long ts;
        public boolean pending;
        public Media media; // null for plain text

        Msg(long id, String from, String text, long ts, String nonce, boolean pending) {
            this.id = id;
            this.from = from;
            this.text = text;
            this.ts = ts;
            this.nonce = nonce;
            this.pending = pending;
        }
    }

    public static final class Chat {
        public final String id;
        public String kind, name;
        /** Who made the group; empty in a chat between two and on an older relay. */
        public String owner = "";
        public List<String> members = List.of();
        public final List<Msg> msgs = new ArrayList<>();
        public Msg last;
        public int unread;
        /** How far each of the others has read, by nick in small letters; empty from a relay that does not tell. */
        private final java.util.Map<String, Long> reads = new java.util.HashMap<>();
        public boolean historyLoaded, moreHistory = true, loadingHistory;
        /** The line it came over: what still holds it after the phone has gone over to another cannot write there. */
        private final String line = Relay.scope();

        Chat(String id) {
            this.id = id;
        }

        /** The id of the last message that player has read; writing one says they read what came before it. */
        public long readBy(String nick) {
            long read = reads.getOrDefault(key(nick), 0L);
            for (Msg m : msgs) if (m.id > read && m.from.equalsIgnoreCase(nick)) read = m.id;
            return read;
        }

        public boolean group() {
            return "group".equals(kind);
        }

        /** Texts from a sender who goes by another name: it cannot be answered. */
        public boolean anon() {
            return "anon".equals(kind);
        }

        /** A chat between two people who know each other. */
        public boolean direct() {
            return !group() && !anon();
        }

        /** What a block or a mute of this chat goes under: never the name a masked sender borrowed. */
        public String about() {
            return direct() ? title() : id;
        }

        /** The other person in a DM, the group's name, or the name a masked sender goes by. */
        public String title() {
            if (group() || anon()) return name == null ? "?" : name;
            for (String m : members) if (!m.equalsIgnoreCase(me)) return m;
            return members.isEmpty() ? "?" : members.get(0);
        }

        /** The title for the screen: a DM goes by the contact's name when there is one. */
        public String shown() {
            return direct() ? dev.vlads.uphone.PhoneConfig.nameOf(title()) : title();
        }

        public long lastTs() {
            return last == null ? 0 : last.ts;
        }
    }

    private static final Map<String, Chat> CHATS = new LinkedHashMap<>();
    private static final Set<String> ONLINE = new HashSet<>();
    private static final List<String> ONLINE_NAMES = new ArrayList<>();
    /** When a player was last here, as the relay answered: {@code at} 0 while here or when only "recently" is told. */
    public record Seen(long at, boolean recent) {
    }

    private static final java.util.Map<String, Seen> SEEN = new java.util.HashMap<>();
    private static final java.util.Map<String, Long> ASKED = new java.util.HashMap<>();
    /** The relay knows read marks, hidden status and "last seen". */
    private static boolean presence;
    /** Chats a message came from before their name and members did. */
    private static final java.util.Set<String> UNNAMED = new java.util.HashSet<>();
    /** Nick (lower case) to Minecraft server; the relay sends it to the seller's phone only. */
    private static final Map<String, String> WHERE = new HashMap<>();
    private static final int MAX_FOLLOW = 300;
    /** Players who blocked this one (lower case): the relay never reports them online to this phone. */
    private static final Set<String> HIDDEN = new HashSet<>();
    private static final Map<String, Integer> PHONES = new HashMap<>();
    private static final Map<String, Integer> STYLES = new HashMap<>();
    /** What a player wears besides the phone itself: headphones now, the chosen charm and the stickers. */
    public record Kit(int buds, int charm, List<Integer> stickers, int spot, String pair, int cracked) {
    }

    private static final Kit NO_KIT = new Kit(0, 0, List.of(), 0, "", 0);
    private static final Map<String, Kit> KITS = new HashMap<>();
    private static String me = "";
    private static String sentPhone = "";
    private static long sentPhoneAt;
    /** Called when a message from someone else arrives: chat, message. */
    public static Consumer<Chat> onIncoming = c -> {
    };
    /** The same for a message in a group that names this player with an @: it comes through a muted group. */
    public static Consumer<Chat> onMention = c -> onIncoming.accept(c);
    /** Chat id the player is looking at right now, or null. Messages there count as read. */
    public static String viewing;
    /** Chat the relay just created or opened for us and the UI should switch to. */
    public static String openRequest;
    /** Players (lower case) whose chat was asked for by {@link #openDmQuietly} and has not come yet. */
    private static final Set<String> QUIET = new HashSet<>();
    public static String lastError;

    private Messenger() {
    }

    public static String me() {
        return me;
    }

    public static List<Chat> chats() {
        List<Chat> list = new ArrayList<>(CHATS.values());
        list.sort(Comparator.comparingLong(Chat::lastTs).reversed());
        return list;
    }

    public static Chat chat(String id) {
        return CHATS.get(id);
    }

    private static String key(String nickOrChat) {
        return nickOrChat.toLowerCase(java.util.Locale.ROOT);
    }

    /** Blocked: nothing from this player (or chat id) is shown or heard. */
    public static boolean blocked(String nickOrChat) {
        return dev.vlads.uphone.PhoneConfig.get().blocked.contains(key(nickOrChat));
    }

    /** Muted: no sounds or notifications from this player (or chat id). */
    public static boolean muted(String nickOrChat) {
        return dev.vlads.uphone.PhoneConfig.get().muted.contains(key(nickOrChat));
    }

    public static void block(String nickOrChat, boolean on) {
        var cfg = dev.vlads.uphone.PhoneConfig.get();
        if (on) cfg.blocked.add(key(nickOrChat));
        else cfg.blocked.remove(key(nickOrChat));
        cfg.save();
        if (on && Locations.sharedWith(nickOrChat)) Locations.toggle(nickOrChat);
        // Blocking someone in the middle of a call hangs up: their phone must not go on hearing this one.
        if (on && Calls.busy() && key(Calls.room.isEmpty() ? Calls.peer : Calls.room).equals(key(nickOrChat))) Calls.end();
        sendBlocks();
    }

    /** The relay hides this player from those they blocked, so it has to know who they are. */
    private static void sendBlocks() {
        JsonObject o = Relay.json("blocks");
        JsonArray nicks = new JsonArray();
        for (String b : dev.vlads.uphone.PhoneConfig.get().blocked) if (!b.startsWith("g:")) nicks.add(b);
        o.add("nicks", nicks);
        Relay.send(o);
    }

    /** That player blocked this one. */
    public static boolean hidFromMe(String nick) {
        return HIDDEN.contains(key(nick));
    }

    private static void readHidden(JsonArray arr) {
        HIDDEN.clear();
        if (arr == null) return; // an older relay
        for (JsonElement e : arr) HIDDEN.add(key(e.getAsString()));
    }

    /** Only the music from their speaker is switched off; they are not told, and all else comes as before. */
    public static boolean hushed(String nick) {
        return dev.vlads.uphone.PhoneConfig.get().hushed.contains(key(nick));
    }

    public static void hush(String nick, boolean on) {
        var cfg = dev.vlads.uphone.PhoneConfig.get();
        if (on) cfg.hushed.add(key(nick));
        else cfg.hushed.remove(key(nick));
        cfg.save();
    }

    public static void mute(String nickOrChat, boolean on) {
        var cfg = dev.vlads.uphone.PhoneConfig.get();
        if (on) cfg.muted.add(key(nickOrChat));
        else cfg.muted.remove(key(nickOrChat));
        cfg.save();
    }

    public static boolean online(String nick) {
        return ONLINE.contains(nick.toLowerCase());
    }

    /** Make * 10 + colour of that player's phone when it is out (and they use the mod), else -1; plus 100 while they are on a selfie or video call, plus 200 with it at the ear, plus 400 folded shut. */
    public static int phoneStyle(String nick) {
        return STYLES.getOrDefault(nick.toLowerCase(), 0);
    }

    public static Kit kit(String nick) {
        return KITS.getOrDefault(nick.toLowerCase(), NO_KIT);
    }

    public static int phoneLook(String nick) {
        return PHONES.getOrDefault(nick.toLowerCase(), -1);
    }

    /** Tell the relay whether our own phone is out and which one it is, and what is worn; only changes are sent. */
    public static void setPhoneOut(boolean on, int make, int color, boolean selfie, boolean ear,
                                   dev.vlads.uphone.ui.PhoneStyle worn, int buds, boolean shut) {
        int style = worn.code();
        int look = on ? 1 + make * 10 + color + (selfie ? 100 : 0) + (ear ? 200 : 0) : 0;
        String pair = dev.vlads.uphone.PhoneConfig.get().pairNick;
        int spot = worn.spot().ordinal();
        int cracked = dev.vlads.uphone.ui.Cracks.shared();
        boolean free = !Shop.sellsHere();
        String said = free + " " + look + " " + style + " " + buds + " " + worn.stickers() + " " + spot + " " + pair + " " + (on && shut) + " " + cracked;
        // A sticker being turned changes many times a second, and the relay takes only so many frames: the latest
        // look goes a little later.
        if (said.equals(sentPhone) || System.currentTimeMillis() - sentPhoneAt < 700) return;
        JsonObject o = Relay.json("phone");
        o.addProperty("on", on);
        o.addProperty("m", make);
        o.addProperty("c", color);
        o.addProperty("s", selfie);
        o.addProperty("e", ear);
        o.addProperty("k", style / 100);
        o.addProperty("h", style % 100);
        o.addProperty("b", buds);
        o.addProperty("a", spot);
        o.addProperty("pr", pair);
        o.addProperty("f", on && shut);
        o.addProperty("x", cracked);
        o.addProperty("free", free);
        JsonArray stickers = new JsonArray();
        worn.stickers().forEach(stickers::add);
        o.add("st", stickers);
        if (Relay.send(o)) {
            sentPhone = said;
            sentPhoneAt = System.currentTimeMillis();
        }
    }

    private static void readPhones(JsonObject o) {
        PHONES.clear();
        STYLES.clear();
        KITS.clear();
        if (o == null || !o.has("looks")) return;
        for (var e : o.getAsJsonObject("looks").entrySet()) PHONES.put(e.getKey().toLowerCase(), e.getValue().getAsInt());
        if (o.has("ears")) for (var e : o.getAsJsonArray("ears")) PHONES.computeIfPresent(e.getAsString(), (nick, look) -> look + 200);
        if (o.has("shuts")) for (var e : o.getAsJsonArray("shuts")) PHONES.computeIfPresent(e.getAsString(), (nick, look) -> look + 400);
        if (!o.has("styles")) return; // an older relay
        for (var e : o.getAsJsonObject("styles").entrySet()) STYLES.put(e.getKey().toLowerCase(), e.getValue().getAsInt());
        if (!o.has("kits")) return;
        for (var e : o.getAsJsonObject("kits").entrySet()) {
            JsonObject k = e.getValue().getAsJsonObject();
            List<Integer> stickers = new ArrayList<>();
            for (JsonElement sticker : k.getAsJsonArray("s")) stickers.add(sticker.getAsInt());
            KITS.put(e.getKey().toLowerCase(), new Kit(num(k, "b"), num(k, "h"), stickers,
                    k.has("a") ? num(k, "a") : 0, k.has("p") ? k.get("p").getAsString() : "",
                    num(k, "x")));
        }
    }

    public static int unreadTotal() {
        int n = 0;
        for (Chat c : CHATS.values()) if (!blocked(c)) n += c.unread;
        return n;
    }

    /** The chat itself, or the person on the other side of a DM, is blocked. */
    public static boolean blocked(Chat c) {
        return blocked(c.about());
    }

    public static boolean muted(Chat c) {
        return muted(c.about());
    }

    // ---- actions ----

    /** A photo or voice message: uploaded to the relay, which then posts it to the chat. */
    public static boolean sendMedia(Chat chat, String kind, byte[] data, int w, int h, int ms) {
        if (!chat.line.equals(Relay.scope())) return false;
        String nonce = UUID.randomUUID().toString();
        JsonObject o = Relay.json("upload");
        o.addProperty("chat", chat.id);
        o.addProperty("kind", kind);
        o.addProperty("data", java.util.Base64.getEncoder().encodeToString(data));
        o.addProperty("w", w);
        o.addProperty("h", h);
        o.addProperty("ms", ms);
        o.addProperty("nonce", nonce);
        if (!Relay.send(o)) return false;
        Msg m = new Msg(-1, me, "", System.currentTimeMillis(), nonce, true);
        m.media = new Media(kind, nonce, w, h, ms);
        Attachments.put(nonce, data);
        chat.msgs.add(m);
        chat.last = m;
        return true;
    }

    private static Msg msg(JsonObject o, boolean withNonce) {
        Msg m = new Msg(o.get("id").getAsLong(), str(o, "from"), str(o, "text"), o.get("ts").getAsLong(),
                withNonce && o.has("nonce") ? str(o, "nonce") : null, false);
        if (o.has("media") && o.get("media").isJsonObject()) {
            JsonObject x = o.getAsJsonObject("media");
            m.media = new Media(str(x, "kind"), str(x, "id"), num(x, "w"), num(x, "h"), num(x, "ms"));
        }
        return m;
    }

    private static int num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || !e.isJsonPrimitive() ? 0 : e.getAsInt();
    }

    public static void openDm(String nick) {
        QUIET.remove(key(nick));
        askDm(nick);
    }

    /** Opens that chat only to send something into it: the Messages app is not asked to show it. */
    public static void openDmQuietly(String nick) {
        QUIET.add(key(nick));
        askDm(nick);
    }

    private static void askDm(String nick) {
        JsonObject o = Relay.json("open_dm");
        o.addProperty("nick", nick);
        Relay.send(o);
    }

    public static void createGroup(String name, List<String> members) {
        JsonObject o = Relay.json("create_group");
        o.addProperty("name", name);
        JsonArray arr = new JsonArray();
        members.forEach(arr::add);
        o.add("members", arr);
        Relay.send(o);
    }

    /** Any member may name the group anew. */
    public static void rename(String chatId, String name) {
        JsonObject o = Relay.json("rename");
        o.addProperty("chat", chatId);
        o.addProperty("name", name);
        Relay.send(o);
    }

    /** Any member may add another; the group's own rules are the phones' business. */
    public static boolean addMember(String chatId, String nick) {
        JsonObject o = Relay.json("add_member");
        o.addProperty("chat", chatId);
        o.addProperty("nick", nick);
        return Relay.send(o);
    }

    public static void leave(String chatId) {
        JsonObject o = Relay.json("leave");
        o.addProperty("chat", chatId);
        Relay.send(o);
    }

    public static boolean send(Chat chat, String text) {
        return send(chat, text, "", null);
    }

    /** The same under another name: the relay delivers it elsewhere and the bubble here goes once it has. */
    static boolean sendMasked(Chat chat, String text, String as, JsonObject at) {
        return at != null && send(chat, text, as, at);
    }

    private static boolean send(Chat chat, String text, String as, JsonObject at) {
        if (!chat.line.equals(Relay.scope())) return false;
        String nonce = UUID.randomUUID().toString();
        JsonObject o = Relay.json("send");
        o.addProperty("chat", chat.id);
        o.addProperty("text", text);
        o.addProperty("nonce", nonce);
        if (!as.isEmpty()) {
            o.addProperty("as", as);
            o.add("at", at);
        }
        if (!Relay.send(o)) return false;
        Msg m = new Msg(-1, me, text, System.currentTimeMillis(), nonce, true);
        chat.msgs.add(m);
        chat.last = m;
        return true;
    }

    /** Takes away a message still on its way. */
    static void drop(String nonce) {
        for (Chat c : CHATS.values()) {
            if (!c.msgs.removeIf(m -> m.pending && nonce.equals(m.nonce))) continue;
            c.last = c.msgs.isEmpty() ? null : c.msgs.getLast();
        }
    }

    public static void loadHistory(Chat chat) {
        if (chat.loadingHistory || !chat.moreHistory) return;
        JsonObject o = Relay.json("history");
        o.addProperty("chat", chat.id);
        long oldest = chat.msgs.stream().filter(m -> m.id > 0).mapToLong(m -> m.id).min().orElse(-1);
        if (oldest > 0) o.addProperty("before", oldest);
        if (Relay.send(o)) chat.loadingHistory = true;
    }

    public static void markRead(Chat chat) {
        if (chat.unread == 0) return;
        chat.unread = 0;
        JsonObject o = Relay.json("read");
        o.addProperty("chat", chat.id);
        Relay.send(o);
    }

    // ---- frames from the relay ----

    /** The line is gone: what was on its way is lost, and nobody is known to be online. */
    static void onDisconnected() {
        for (Chat c : CHATS.values()) {
            c.loadingHistory = false;
            c.msgs.removeIf(m -> m.pending);
        }
        ONLINE.clear();
        ONLINE_NAMES.clear();
        WHERE.clear();
        HIDDEN.clear();
        QUIET.clear();
        PHONES.clear();
        STYLES.clear();
        KITS.clear();
        Calls.forgetRooms();
        Numbers.clear();
        Locations.clear();
        Attachments.forgetRequests();
    }

    /**
     * The phone goes over to another line, the relay or a game server: chats, people, calls and everything else
     * heard over the old one is forgotten, so that none of it shows or goes out on the new one.
     */
    static void reset() {
        Calls.reset();
        onDisconnected();
        CHATS.clear();
        UNNAMED.clear();
        SEEN.clear();
        ASKED.clear();
        presence = false;
        me = "";
        sentPhone = "";
        viewing = openRequest = lastError = null;
        Banned.forgetSession();
        Shop.forget();
        Dark.forget();
        Stashes.forget();
        Market.reload(false);
        Announce.forget();
        Avatars.forget();
        Attachments.forget();
        Versions.forget();
        Loud.forget();
        Drop.forget();
        Models.forget();
        SkinShop.forget();
        Radio.forget();
        dev.vlads.uphone.apps.Apps.lineChanged();
    }

    static void handle(JsonObject m) {
        switch (str(m, "t")) {
            case "welcome" -> {
                me = str(m, "nick");
                Banned.clear();
                Relay.onWelcome(m.has("games"));
                Relay.onFeed(m.has("feed"));
                Relay.onMarket(m.has("market"));
                Relay.onServices(m.has("services"));
                Relay.onTable(m.has("table"));
                Relay.onMore(m.has("more"));
                Relay.onExtras(m.has("plain"), m.has("gifts"), m.has("loops"), m.has("loops2"), m.has("loops3"), m.has("batch"));
                Relay.onBugs(m.has("bugs"));
                if (m.has("loopNews") && HANDLERS.containsKey("loop_news")) HANDLERS.get("loop_news").accept(m.getAsJsonObject("loopNews"));
                CHATS.clear();
                readChats(m.getAsJsonArray("chats"));
                readOnline(m.getAsJsonArray("online"));
                presence = m.has("seen");
                SEEN.clear();
                ASKED.clear();
                sendPresence();
                readWhere(m.getAsJsonObject("where"));
                readPhones(m.getAsJsonObject("phones"));
                readHidden(m.getAsJsonArray("hidden"));
                Calls.readRooms(m.getAsJsonObject("rooms"));
                sentPhone = "";
                sendBlocks();
                Avatars.CHAT.welcome(m);
                Avatars.CASE.welcome(m);
                Numbers.welcome(m);
                Broadcast.welcome(m);
                Shop.welcome(m);
                Dark.welcome(m);
            }
            case "phones" -> readPhones(m);
            case "chats" -> readChats(m.getAsJsonArray("chats"));
            case "chat" -> {
                Chat c = readChat(m.getAsJsonObject("chat"));
                if (m.has("open") && m.get("open").getAsBoolean() && (c.group() || !QUIET.remove(key(c.title())))) {
                    openRequest = c.id;
                }
            }
            case "left" -> {
                CHATS.remove(str(m, "chat"));
                if (Calls.room.equals(str(m, "chat"))) Calls.end();
                Calls.forgetRoom(str(m, "chat"));
            }
            case "online" -> {
                readOnline(m.getAsJsonArray("nicks"));
                readWhere(m.getAsJsonObject("where"));
                readHidden(m.getAsJsonArray("hidden"));
            }
            case "banned" -> Banned.set();
            case "msg" -> onMsg(m);
            case "reads" -> {
                Chat c = CHATS.get(str(m, "chat"));
                if (c != null) c.reads.merge(key(str(m, "nick")), m.get("id").getAsLong(), Math::max);
            }
            case "seen" -> SEEN.put(key(str(m, "nick")), new Seen(m.has("at") ? m.get("at").getAsLong() : 0, m.has("recent")));
            case "history" -> onHistory(m);
            case "error" -> {
                lastError = str(m, "code");
                String failed = str(m, "nonce");
                if (!failed.isEmpty()) for (Chat c : CHATS.values()) c.msgs.removeIf(x -> x.pending && failed.equals(x.nonce));
                if ("media_limit".equals(lastError)) {
                    dev.vlads.uphone.ui.Banner.notify(dev.vlads.uphone.apps.Apps.MESSAGES, "UPhone",
                            net.minecraft.client.resources.language.I18n.get("uphone.msg.media_limit"));
                }
                if ("nick_taken".equals(lastError)) Relay.onNickTaken();
                var h = HANDLERS.get("error");
                if (h != null) h.accept(m);
                UPhone.LOG.info("UPhone relay error: {}", lastError);
            }
            default -> {
                var h = HANDLERS.get(str(m, "t"));
                if (h != null) h.accept(m);
            }
        }
    }

    /** Handlers for relay messages that are not about chats (ideas, addon apps), by message type. */
    public static final Map<String, java.util.function.Consumer<JsonObject>> HANDLERS = new java.util.HashMap<>();

    private static void readChats(JsonArray arr) {
        if (arr == null) return;
        for (JsonElement e : arr) readChat(e.getAsJsonObject());
    }

    private static Chat readChat(JsonObject o) {
        String id = str(o, "id");
        Chat c = CHATS.computeIfAbsent(id, Chat::new);
        c.kind = str(o, "kind");
        c.name = o.has("name") && !o.get("name").isJsonNull() ? o.get("name").getAsString() : null;
        List<String> members = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("members")) members.add(e.getAsString());
        c.owner = str(o, "owner");
        c.members = members;
        if (o.has("reads")) o.getAsJsonObject("reads").entrySet().forEach(e -> c.reads.merge(key(e.getKey()), e.getValue().getAsLong(), Math::max));
        if (c.group()) Avatars.GROUP.version(id, o.has("pic") ? o.get("pic").getAsLong() : 0);
        c.unread = id.equals(viewing) ? 0 : o.get("unread").getAsInt();
        if (o.has("last") && o.get("last").isJsonObject()) c.last = msg(o.getAsJsonObject("last"), false);
        Msg m = c.last;
        if (UNNAMED.remove(id) && c.unread > 0 && m != null && !m.from.equalsIgnoreCase(me) && !blocked(c) && !blocked(m.from)) {
            boolean named = c.group() && mentions(dev.vlads.uphone.apps.ChatText.body(m.text), me);
            if (!muted(m.from) && (named || !muted(c))) (named ? onMention : onIncoming).accept(c);
        }
        return c;
    }

    private static void readOnline(JsonArray arr) {
        java.util.Set<String> before = new java.util.HashSet<>(ONLINE);
        ONLINE.clear();
        ONLINE_NAMES.clear();
        if (arr == null) return;
        for (JsonElement e : arr) {
            ONLINE.add(e.getAsString().toLowerCase());
            ONLINE_NAMES.add(e.getAsString());
        }
        // Who came, went or hid: what was known of when they were last here no longer holds.
        for (String nick : java.util.List.copyOf(ASKED.keySet())) {
            if (before.contains(nick) != ONLINE.contains(nick)) {
                ASKED.remove(nick);
                SEEN.remove(nick);
            }
        }
    }

    private static void readWhere(JsonObject o) {
        WHERE.clear();
        if (o == null) return;
        o.entrySet().forEach(e -> WHERE.put(e.getKey(), e.getValue().getAsString()));
    }

    /** This phone belongs to the author: the only one that lists everybody who is online with the mod. */
    public static boolean owner() {
        return me.equalsIgnoreCase(Shop.SELLER);
    }

    /** The Minecraft server of that player, known to the author's phone only; empty when not known. */
    public static String where(String nick) {
        return WHERE.getOrDefault(key(nick), "");
    }

    /** Online with the mod and this player is meant to know it: a saved contact, or the author is looking. */
    public static boolean listed(String nick) {
        return online(nick) && (owner() || dev.vlads.uphone.PhoneConfig.get().contact(nick) != null);
    }

    public static boolean presence() {
        return presence;
    }

    /** Tells the relay whether to hide this player's status, and from whom not. */
    public static void sendPresence() {
        if (!presence) return;
        var cfg = dev.vlads.uphone.PhoneConfig.get();
        JsonObject o = Relay.json("presence");
        o.addProperty("hide", cfg.hideOnline);
        JsonArray allow = new JsonArray();
        cfg.seenBy.forEach(allow::add);
        o.add("allow", allow);
        Relay.send(o);
    }

    /** What is known of when that player was last here, asked for again every half a minute while it is looked at. */
    public static Seen lastSeen(String nick) {
        String key = key(nick);
        long now = System.currentTimeMillis();
        if (presence && now - ASKED.getOrDefault(key, 0L) > 30_000) {
            JsonObject o = Relay.json("seen_get");
            o.addProperty("nick", nick);
            if (Relay.send(o)) ASKED.put(key, now);
        }
        return SEEN.get(key);
    }

    /** People who can be called or invited, as they spell their name: saved contacts; for the author, everyone online. */
    public static List<String> onlineNames() {
        if (owner()) return List.copyOf(ONLINE_NAMES);
        var cfg = dev.vlads.uphone.PhoneConfig.get();
        return ONLINE_NAMES.stream().filter(n -> cfg.contact(n) != null).toList();
    }

    /** Names the relay should tell this phone about: contacts first, then chats, then the players around. */
    static java.util.Collection<String> follow(boolean contacts) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (contacts) for (var c : dev.vlads.uphone.PhoneConfig.get().contacts) out.add(key(c.nick));
        for (Chat c : CHATS.values()) for (String n : c.members) out.add(key(n));
        if (Calls.busy() && !Calls.peer.isEmpty()) out.add(key(Calls.peer));
        var net = Minecraft.getInstance().getConnection();
        if (net != null) net.getListedOnlinePlayers().stream().map(p -> key(p.getProfile().name())).sorted().forEach(out::add);
        out.remove(key(me));
        out.removeIf(n -> !n.matches("[a-z0-9_]{1,16}"));
        List<String> list = new ArrayList<>(out);
        List<String> cut = new ArrayList<>(list.subList(0, Math.min(MAX_FOLLOW, list.size())));
        java.util.Collections.sort(cut); // the same people make the same frame, so it is not sent again
        return cut;
    }

    private static void onMsg(JsonObject o) {
        String chatId = str(o, "chat");
        Chat c = CHATS.get(chatId);
        if (c == null) {
            // A chat we did not know yet (someone wrote to us first): ask for the list, the message comes with it.
            Relay.send(Relay.json("chats"));
            c = new Chat(chatId);
            c.kind = chatId.startsWith("g:") ? "group" : "dm";
            CHATS.put(chatId, c);
            UNNAMED.add(chatId); // the banner waits for the list: until then the chat has no name
        }
        Msg m = msg(o, true);
        String nonce = m.nonce;
        if (nonce != null) {
            c.msgs.removeIf(x -> x.pending && nonce.equals(x.nonce));
            // Our own photo or voice message: keep the data under its real id, so it is not fetched again.
            if (m.media != null) Attachments.rename(nonce, m.media.id());
        }
        if (c.historyLoaded && c.msgs.stream().noneMatch(x -> x.id == m.id)) c.msgs.add(m);
        c.last = m;
        boolean mine = m.from.equalsIgnoreCase(me);
        if (!mine && !blocked(c) && !blocked(m.from)) {
            if (chatId.equals(viewing)) markReadNow(c);
            else c.unread++;
            boolean named = c.group() && mentions(dev.vlads.uphone.apps.ChatText.body(m.text), me);
            if (!UNNAMED.contains(chatId) && !muted(m.from) && (named || !muted(c))) (named ? onMention : onIncoming).accept(c);
        }
    }

    /** Whether the text names that player: "@Nick", and not the start of a longer nick. */
    public static boolean mentions(String text, String nick) {
        if (nick.isEmpty()) return false;
        String at = "@" + nick;
        for (int i = 0; i + at.length() <= text.length(); i++) {
            if (!text.regionMatches(true, i, at, 0, at.length())) continue;
            int after = i + at.length();
            if ((i == 0 || !nickLetter(text.charAt(i - 1))) && (after == text.length() || !nickLetter(text.charAt(after)))) return true;
        }
        return false;
    }

    private static boolean nickLetter(char c) {
        return c == '_' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9';
    }

    private static void markReadNow(Chat c) {
        c.unread = 1;
        markRead(c);
    }

    private static void onHistory(JsonObject o) {
        Chat c = CHATS.get(str(o, "chat"));
        if (c == null) return;
        List<Msg> older = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("msgs")) {
            JsonObject x = e.getAsJsonObject();
            long id = x.get("id").getAsLong();
            if (c.msgs.stream().anyMatch(m -> m.id == id)) continue;
            older.add(msg(x, false));
        }
        c.msgs.addAll(0, older);
        c.historyLoaded = true;
        c.loadingHistory = false;
        c.moreHistory = o.get("more").getAsBoolean();
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }
}
