package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector2f;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Swipe the neighbours: the mobs around and the players. A mob answers at once; a player's phone keeps a like to
 * itself until that player likes back, and only then are both told.
 */
public class MatchApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("match.json");
    private static final float TAB_Y = Phone.STATUS + 38, CARD_Y = TAB_Y + 28, CARD_H = 272, BUTTON_Y = CARD_Y + CARD_H + 10,
            LIST_Y = TAB_Y + 28, ROW = 34;
    private static final int BIOS = 12, NAMES = 16, KEEP = 100;
    private static final long AGAIN_MS = 300_000;

    private static final class Match {
        String key = "", name = "", kind = "", world = "";
        boolean player;
    }

    /** What this player says of themselves on their card; age 0 and no words is not said at all. */
    private static final class Profile {
        int age;
        String bio = "";

        boolean filled() {
            return age > 0 || !bio.isBlank();
        }
    }

    /** What another player said of themselves, as it came. */
    private record Said(int age, String bio, long at) {
    }

    private static final int MIN_AGE = 14, MAX_BIO = 80;
    private static final long ASK_MS = 60_000, TELL_MS = 20_000;

    private static final class Saved {
        Profile profile = new Profile();
        List<Match> matches = new ArrayList<>();
        /** Nicks in lower case: whom this player liked, and who liked this player. */
        Set<String> liked = new LinkedHashSet<>(), likedMe = new LinkedHashSet<>();
    }

    /** One card: a mob or a player near, or (no entity) a friend far off. */
    private record Card(String key, String name, String kind, LivingEntity who) {
    }

    private Saved saved;
    private final Set<String> passed = new HashSet<>();
    private boolean matches, editing;
    private final TextField ageField = new TextField(2), bioField = new TextField(MAX_BIO);
    /** What others said of themselves (lower-case nick), when each was last asked, and when each was last told. */
    private final java.util.Map<String, Said> cards = new java.util.HashMap<>();
    private final java.util.Map<String, Long> askedAt = new java.util.HashMap<>(), toldAt = new java.util.HashMap<>();
    private String flash = "";
    private long flashAt, sentAt, scannedAt;
    /** The card on screen, and where the next round of unheard likes starts. */
    private Card shown;
    private int turn;
    private float scroll, scrollMax;

    public MatchApp() {
        super("match");
        Peer.on("match", this::hear);
        Peer.on("matchcard", this::card);
    }

    private Saved saved() {
        if (saved == null) {
            try {
                if (Files.exists(FILE)) saved = new Gson().fromJson(Files.readString(FILE), Saved.class);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (saved == null || saved.matches == null || saved.liked == null || saved.likedMe == null) saved = new Saved();
            if (saved.profile == null || saved.profile.bio == null) saved.profile = new Profile();
            saved.matches.removeIf(m -> m == null || m.key == null || m.name == null || m.kind == null || m.world == null);
        }
        return saved;
    }

    private void save() {
        try {
            UPhone.write(FILE, new Gson().toJson(saved()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    private boolean matched(String key) {
        return saved().matches.stream().anyMatch(m -> m.key.equalsIgnoreCase(key));
    }

    private void match(String key, String name, String kind, boolean player) {
        if (matched(key)) return;
        Match m = new Match();
        m.key = key;
        m.name = name;
        m.kind = kind;
        m.player = player;
        m.world = player ? "" : Deaths.world();
        saved().matches.addFirst(m);
        while (saved().matches.size() > KEEP) saved().matches.removeLast();
        save();
        flash = tr("uphone.match.yes", name);
        flashAt = System.currentTimeMillis();
        Phone.alert(SoundEvents.PLAYER_LEVELUP, 1.4f, 0.5f);
    }

    // ---- between players ----

    /** Text from another phone: no control characters, no longer than it may be. */
    private static String clean(String v, int max) {
        String c = v.replaceAll("[\\p{Cntrl}\\u200B-\\u200F\\u202A-\\u202E]", " ").strip();
        return c.length() > max ? c.substring(0, max) : c;
    }

    /** Another player asks for the card, or gives theirs. Nothing is said unless this player has filled theirs in. */
    private void card(String from, JsonObject o) {
        String key = from.toLowerCase(java.util.Locale.ROOT);
        if (o.has("ask")) {
            long now = System.currentTimeMillis();
            Profile mine = saved().profile;
            if (!mine.filled() || now - toldAt.getOrDefault(key, 0L) < TELL_MS) return;
            toldAt.put(key, now);
            if (toldAt.size() > KEEP) toldAt.clear();
            JsonObject back = new JsonObject();
            back.addProperty("age", mine.age);
            back.addProperty("bio", mine.bio);
            Peer.send(from, "matchcard", back);
            return;
        }
        int age = o.has("age") && o.get("age").isJsonPrimitive() ? o.get("age").getAsInt() : 0;
        String bio = o.has("bio") && o.get("bio").isJsonPrimitive() ? clean(o.get("bio").getAsString(), MAX_BIO) : "";
        if (age != 0 && (age < MIN_AGE || age > 99)) age = 0;
        if (cards.size() >= KEEP && !cards.containsKey(key)) cards.clear();
        cards.put(key, new Said(age, bio, System.currentTimeMillis()));
    }

    /** Asks the player on the card for theirs, once a minute at most. */
    private void askCard(String nick) {
        String key = nick.toLowerCase(java.util.Locale.ROOT);
        long now = System.currentTimeMillis();
        if (now - askedAt.getOrDefault(key, 0L) < ASK_MS) return;
        askedAt.put(key, now);
        if (askedAt.size() > KEEP) askedAt.clear();
        JsonObject o = new JsonObject();
        o.addProperty("ask", 1);
        Peer.send(nick, "matchcard", o);
    }

    /** Keeps what was typed into the profile. */
    private void commit() {
        Profile p = saved().profile;
        int age = ageField.value().isEmpty() ? 0 : Integer.parseInt(ageField.value());
        p.age = age >= MIN_AGE && age <= 99 ? age : 0;
        p.bio = clean(bioField.value(), MAX_BIO);
    }

    private void keepProfile() {
        commit();
        save();
    }

    private boolean love(String nick, boolean back) {
        JsonObject o = new JsonObject();
        o.addProperty("back", back);
        return Peer.send(nick, "match", o);
    }

    private void hear(String from, JsonObject o) {
        String key = from.toLowerCase(java.util.Locale.ROOT);
        boolean back = o.has("back") && o.get("back").getAsBoolean();
        if (saved().likedMe.add(key)) {
            while (saved().likedMe.size() > KEEP) saved().likedMe.remove(saved().likedMe.iterator().next());
            save();
        }
        if (!saved().liked.contains(key)) return;
        boolean fresh = !matched(from);
        match(from, from, "player", true);
        if (fresh) Banner.notify(this, title(), tr("uphone.match.yes", PhoneConfig.nameOf(from)));
        if (!back) love(from, true); // they learn of it too; an answer is never answered
    }

    /** A like that was not heard is said again while both are on. */
    @Override
    public void backgroundTick() {
        long now = System.currentTimeMillis();
        if (now - sentAt < AGAIN_MS || !Relay.tables()) return;
        sentAt = now;
        List<String> due = saved().liked.stream().filter(k -> !matched(k) && Messenger.online(k)).toList();
        // A few at a time, going round, so that everyone's turn comes.
        for (int i = 0; i < Math.min(5, due.size()); i++) love(due.get(Math.floorMod(turn++, due.size())), false);
    }

    /** Forgets a match; with a player the likes go too, or the next word between the phones would bring it back. */
    private void unmatch(Match m) {
        saved().matches.remove(m);
        if (m.player) {
            String key = m.key.toLowerCase(java.util.Locale.ROOT);
            saved().liked.remove(key);
            saved().likedMe.remove(key);
        }
        save();
    }

    // ---- the deck ----

    private List<Card> deck() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return List.of();
        List<Entity> near = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof LivingEntity living && !(e instanceof ArmorStand) && e != mc.player && living.isAlive()
                    && !e.isInvisible() && e.distanceTo(mc.player) <= 32) near.add(e);
        }
        near.sort(Comparator.comparingDouble(e -> e.distanceTo(mc.player)));
        List<Card> out = new ArrayList<>();
        List<String> players = new ArrayList<>();
        for (Entity e : near) {
            if (e instanceof Player p) {
                String nick = p.getGameProfile().name();
                if (!Pocket.nick(nick) || Messenger.blocked(nick)) continue;
                players.add(nick);
                out.add(new Card(nick, nick, "player", p));
            } else {
                String kind = e.getType().getDescription().getString();
                out.add(new Card(e.getUUID().toString(), e.hasCustomName() ? e.getName().getString() : kind, kind, (LivingEntity) e));
            }
        }
        for (String f : Pocket.friends()) {
            if (!Pocket.has(players, f) && Messenger.online(f)) out.add(new Card(f, f, "player", null));
        }
        out.removeIf(c -> passed.contains(c.key) || matched(c.key)
                || c.kind.equals("player") && saved().liked.contains(c.key.toLowerCase(java.util.Locale.ROOT)));
        return out;
    }

    /**
     * Picks the card to show, a few times a second. The one on screen stays while it is in the deck, however the others
     * move, so a tap goes to whom it was aimed at.
     */
    private void look() {
        long now = System.currentTimeMillis();
        if (Minecraft.getInstance().player == null) {
            shown = null;
        } else if (now - scannedAt >= 250) {
            scannedAt = now;
            List<Card> deck = deck();
            String key = shown == null ? "" : shown.key;
            shown = deck.stream().filter(c -> c.key.equalsIgnoreCase(key)).findFirst()
                    .orElse(deck.isEmpty() ? null : deck.getFirst());
            if (shown != null && shown.kind.equals("player") && Relay.tables()) askCard(shown.key);
        }
    }

    private void answer(Card c, boolean like) {
        passed.add(c.key);
        if (!like) return;
        if (c.kind.equals("player")) {
            String key = c.key.toLowerCase(java.util.Locale.ROOT);
            saved().liked.add(key);
            save();
            boolean theirs = saved().likedMe.contains(key);
            love(c.key, false);
            if (theirs) {
                match(c.key, c.key, "player", true);
            } else {
                flash = tr("uphone.match.sent");
                flashAt = System.currentTimeMillis();
            }
        } else if (Math.floorMod(c.key.hashCode(), 3) != 0) { // two in three like you back, and always the same two
            match(c.key, c.who.hasCustomName() ? c.name : newName(c.key.hashCode()), c.kind, false);
        } else {
            flash = tr("uphone.match.no");
            flashAt = System.currentTimeMillis();
        }
    }

    /** A name by the mob's own number, or the next one no match bears yet. */
    private String newName(int hash) {
        String name = "";
        for (int i = 0; i < NAMES; i++) {
            String next = name = tr("uphone.match.name." + Math.floorMod(hash + i, NAMES));
            if (saved().matches.stream().noneMatch(m -> m.name.equals(next))) break;
        }
        return name;
    }

    // ---- the screen ----

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        matches = editing = false;
        ageField.set(saved().profile.age > 0 ? String.valueOf(saved().profile.age) : "");
        bioField.set(saved().profile.bio);
        scroll = 0;
        flashAt = 0;
        shown = null;
        scannedAt = 0;
    }

    /** The living thing itself, turning its eyes to the cursor; the game draws it in the window's own units. */
    private static void model(GuiGraphicsExtractor g, LivingEntity who, float x, float y, float w, float h, double mx, double my) {
        var pose = g.pose();
        Vector2f a = pose.transformPosition(x, y, new Vector2f()), b = pose.transformPosition(x + w, y + h, new Vector2f());
        Vector2f eye = pose.transformPosition((float) mx, (float) my, new Vector2f());
        float scale = (b.y - a.y) / h;
        // Tall and wide ones are drawn smaller, so that all of them fits.
        float size = Math.min(h * 0.75f / Math.max(0.6f, who.getBbHeight()), w * 0.6f / Math.max(0.6f, who.getBbWidth())) * scale;
        pose.pushMatrix();
        pose.identity();
        InventoryScreen.extractEntityInInventoryFollowsMouse(g, Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y),
                Math.max(1, Math.round(size)), 0.0625f, eye.x, eye.y, who);
        pose.popMatrix();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        float third = (w - 32) / 3f;
        int tab = editing ? 2 : matches ? 1 : 0;
        for (int i = 0; i < 3; i++) {
            String label = i == 0 ? tr("uphone.match.deck") : i == 1 ? tr("uphone.match.tab_mine", mine().size()) : tr("uphone.match.profile");
            Pocket.button(g, mx, my, 12 + i * (third + 4), TAB_Y, third, 20, Draw.fit(label, third - 4), tab == i ? 0xFFFF4F7B : Ui.CELL,
                    tab == i ? 0xFFFFFFFF : Ui.LABEL);
        }
        if (editing) renderProfile(g, mx, my);
        else if (matches) renderMatches(g);
        else renderDeck(g, mx, my);
        if (System.currentTimeMillis() - flashAt < 2500) {
            Draw.roundRect(g, 16, CARD_Y + 110, w - 32, 44, 14, 0xF2FF4F7B);
            Draw.centered(g, Draw.fit(flash, w - 44), w / 2f, CARD_Y + 128, 0xFFFFFFFF);
        }
    }

    private void renderDeck(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        look();
        Card c = shown;
        if (c == null) {
            Pocket.wrap(g, tr("uphone.match.empty"), w / 2f, 180, w - 40, Ui.SECONDARY, true);
            return;
        }
        Draw.roundRect(g, 12, CARD_Y, w - 24, CARD_H, 16, Ui.CELL);
        if (c.who != null) model(g, c.who, 20, CARD_Y + 8, w - 40, 180, mx, my);
        else Avatar.player(g, c.name, w / 2f - 40, CARD_Y + 60, 80, Ui.CELL);
        int hash = c.key.hashCode();
        Said said = c.kind.equals("player") ? cards.get(c.key.toLowerCase(java.util.Locale.ROOT)) : null;
        int age = said != null && said.age() > 0 ? said.age() : 18 + Math.floorMod(hash, 30);
        Draw.text(g, Draw.fit(c.name + ", " + age, (w - 40) / 1.4f), 20, CARD_Y + 196, 1.4f, Ui.LABEL);
        String where = c.who == null ? tr("uphone.match.far")
                : tr("uphone.places.distance", Math.round(c.who.distanceTo(Minecraft.getInstance().player)));
        Draw.text(g, Draw.fit((c.kind.equals("player") ? tr("uphone.match.player") : c.kind) + " · " + where, w - 40), 20,
                CARD_Y + 213, Ui.SECONDARY);
        String bio = said != null && !said.bio().isBlank() ? said.bio() : tr("uphone.match.bio." + Math.floorMod(hash / 31, BIOS));
        Pocket.wrap(g, bio, 20, CARD_Y + 229, w - 40, Ui.LABEL, false);
        float half = (w - 30) / 2f;
        Pocket.button(g, mx, my, 12, BUTTON_Y, half, 34, "✕", Ui.CELL, 0xFF8A8A8E);
        Pocket.button(g, mx, my, 18 + half, BUTTON_Y, half, 34, "❤", 0xFFFF4F7B, 0xFFFFFFFF);
    }

    private void renderProfile(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        String me = Minecraft.getInstance().getUser().getName();
        Avatar.player(g, me, w / 2f - 30, CARD_Y + 2, 60, Ui.GROUP_BG);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(me), w - 40), w / 2f, CARD_Y + 68, Ui.LABEL);
        Draw.text(g, tr("uphone.match.age"), 16, CARD_Y + 92, Ui.SECONDARY);
        Draw.roundRect(g, 12, CARD_Y + 104, w - 24, 22, 8, Ui.CELL);
        ageField.placeholder = "18–99";
        ageField.render(g, 20, CARD_Y + 111, w - 40, Ui.LABEL, 0xFF9A9AA0);
        Draw.text(g, tr("uphone.match.about"), 16, CARD_Y + 134, Ui.SECONDARY);
        Draw.roundRect(g, 12, CARD_Y + 146, w - 24, 22, 8, Ui.CELL);
        bioField.placeholder = tr("uphone.match.about_ph");
        bioField.render(g, 20, CARD_Y + 153, w - 40, Ui.LABEL, 0xFF9A9AA0);
        Pocket.wrap(g, tr(saved().profile.filled() ? "uphone.match.profile_on" : "uphone.match.profile_hint"), 20, CARD_Y + 180, w - 40,
                Ui.SECONDARY, false);
    }

    @Override
    public void unfocus() {
        ageField.focus(false);
        bioField.focus(false);
        if (editing) keepProfile();
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return ageField.focused() || bioField.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            unfocus();
            return true;
        }
        boolean used = ageField.focused() ? ageField.key(event) : bioField.key(event);
        commit();
        return used;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (!typing()) return false;
        if (ageField.focused()) {
            String c = event.codepointAsString();
            if (c.length() != 1 || c.charAt(0) < '0' || c.charAt(0) > '9') return true; // digits only
            boolean used = ageField.chr(event);
            commit();
            return used;
        }
        boolean used = bioField.chr(event);
        commit();
        return used;
    }

    private List<Match> mine() {
        String world = Deaths.world();
        return saved().matches.stream().filter(m -> m.player || m.world.equals(world)).toList();
    }

    private void renderMatches(GuiGraphicsExtractor g) {
        int w = Phone.W;
        List<Match> list = mine();
        if (list.isEmpty()) Pocket.wrap(g, tr("uphone.match.none"), w / 2f, 180, w - 40, Ui.SECONDARY, true);
        float bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Match m = list.get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
            Draw.text(g, Draw.fit(m.player ? PhoneConfig.nameOf(m.name) : m.name, w - 56), 22, y + 5, Ui.LABEL);
            Draw.text(g, Draw.fit(m.player ? tr("uphone.match.write") : m.kind, w - 56), 22, y + 17, m.player ? Ui.BLUE : Ui.SECONDARY);
            Draw.right(g, "✕", w - 20, y + 11, Ui.SECONDARY);
        }
        g.disableScissor();
        scrollMax = Math.max(0, list.size() * ROW - (bottom - LIST_Y));
        scroll = Math.max(0, Math.min(scroll, scrollMax));
    }

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, this::touch);
    }

    private boolean touch(double mx, double my) {
        int w = Phone.W;
        if (my >= TAB_Y && my < TAB_Y + 20) {
            if (editing) {
                unfocus();
            }
            int tab = (int) Math.max(0, Math.min(2, (mx - 12) / ((w - 32) / 3f + 4)));
            editing = tab == 2;
            matches = tab == 1;
            scroll = 0;
            flashAt = 0;
        } else if (editing) {
            ageField.focus(Draw.inside(mx, my, 12, CARD_Y + 104, w - 24, 22));
            bioField.focus(Draw.inside(mx, my, 12, CARD_Y + 146, w - 24, 22));
            if (!typing()) keepProfile();
        } else if (matches) {
            List<Match> list = mine();
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (my < LIST_Y || my >= Phone.H - 14 || i < 0 || i >= list.size()) return false;
            Match m = list.get(i);
            if (mx >= w - 34) {
                unmatch(m);
            } else if (m.player) {
                Messenger.openDmQuietly(m.key);
                phone.openApp(Apps.MESSAGES, null);
            } else {
                return false;
            }
        } else {
            if (shown == null || my < BUTTON_Y || my >= BUTTON_Y + 34) return false;
            answer(shown, mx >= w / 2.0);
            shown = null; // nothing is answered before it has been seen
            scannedAt = 0;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 22));
        return true;
    }
}
