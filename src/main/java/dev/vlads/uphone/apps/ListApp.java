package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * To-do lists shared with one or two friends. Every phone keeps its own whole copy; changes go over the relay's tables
 * ("list") while the friend is online, and the copies are merged ({@link ListData}) whenever both are online again. A
 * list from someone arrives as an invitation, and frames about a list are taken from its members only.
 */
public class ListApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-list.json");
    /** A full copy is offered again this often, so that a lost frame does not stay lost. */
    private static final long RESYNC_MS = 300_000, INVITE_MS = 60_000, RETRY_MS = 20_000, ANSWER_MS = 10_000;
    private static final int OUTBOX = 300, LEFT = 100;
    private static final float TOP = 62, INVITE_H = 68, ROW = 44, PEOPLE_Y = 118, PERSON = 34;
    private static final float ITEMS_Y = 86, BOTTOM_Y = Phone.H - 52;
    /** The button under the items that takes materials from a schematic. */
    private static final float TAKE_Y = BOTTOM_Y - 24, ITEMS_END = TAKE_Y - 4;

    private static final class Invite {
        String id = "", name = "", from = "";
        List<String> members = new ArrayList<>();
    }

    private static final class Saved {
        List<ListData.Shared> lists = new ArrayList<>();
        List<Invite> invites = new ArrayList<>();
        /** Lists deleted or declined here: whoever still has this phone on one is told it is gone. */
        List<String> left = new ArrayList<>();
    }

    private record Out(String to, String id, String data) {
    }

    private Saved saved;
    private boolean dirty;
    private final ArrayDeque<Out> outbox = new ArrayDeque<>();
    /** When each member of each list is due a full copy (or an invitation), and when they last asked for one. */
    private final Map<String, Long> next = new HashMap<>(), answered = new HashMap<>();
    private int ticks;

    private final TextField name = new TextField(ListData.MAX_NAME), input = new TextField(ListData.MAX_TEXT);
    private final List<String> chosen = new ArrayList<>();
    private ListData.Shared open;
    private boolean creating;
    /** The files to take materials from; null while the list itself is shown. */
    private List<Path> schematics;
    private String notice = "";
    private long noticeAt;
    private float scroll;
    private long askedAt;
    /** The height of a row, by the width and what it says. */
    private final Map<String, Float> heights = new HashMap<>();

    public ListApp() {
        super("list");
        Messenger.HANDLERS.merge("table", this::handle, Consumer::andThen);
    }

    // ---- keeping ----

    private Saved saved() {
        if (saved == null) {
            try {
                if (Files.exists(FILE)) saved = new Gson().fromJson(Files.readString(FILE), Saved.class);
                if (saved != null) {
                    saved.lists.removeIf(l -> l == null || l.id == null || l.name == null || l.members == null
                            || l.pending == null || l.items == null);
                    for (ListData.Shared l : saved.lists) {
                        l.items.values().removeIf(it -> it == null || it.i == null || it.x == null || it.b == null || it.e == null
                                || it.k == null || it.m == null);
                    }
                    saved.invites.removeIf(i -> i == null || i.id == null || i.name == null || i.from == null || i.members == null);
                    saved.left.removeIf(java.util.Objects::isNull);
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
                saved = null;
            }
            if (saved == null) saved = new Saved();
        }
        return saved;
    }

    private void save() {
        dirty = false;
        try {
            UPhone.write(FILE, new Gson().toJson(saved()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    private ListData.Shared find(String id) {
        for (ListData.Shared l : saved().lists) if (l.id.equals(id)) return l;
        return null;
    }

    private void forget(String id) {
        List<String> left = saved().left;
        if (!left.contains(id)) left.add(id);
        while (left.size() > LEFT) left.removeFirst();
    }

    // ---- the line ----

    private static String key(String id, String nick) {
        return id + "/" + nick.toLowerCase(Locale.ROOT);
    }

    private static List<String> others(ListData.Shared list) {
        String me = Pocket.me();
        return list.members.stream().filter(m -> !m.equalsIgnoreCase(me)).toList();
    }

    private void queue(String to, String id, String data) {
        if (outbox.size() < OUTBOX) outbox.add(new Out(to, id, data));
    }

    private void queue(String to, String id, JsonObject o) {
        queue(to, id, o.toString());
    }

    private static JsonObject message(String type) {
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        return o;
    }

    /** The whole copy, all of it or nothing: false when the outbox has no room for every frame. */
    private boolean queueAll(ListData.Shared list, String to, boolean ask) {
        List<String> frames = ListData.sync(list.items.values(), ask);
        if (outbox.size() + frames.size() > OUTBOX) return false;
        for (String data : frames) queue(to, list.id, data);
        return true;
    }

    /** A change made here goes at once to those who can hear it; the rest get it with the next full copy. */
    private void push(ListData.Shared list, ListData.Item item) {
        save();
        if (!Relay.tables()) return;
        for (String m : others(list)) {
            if (Pocket.has(list.pending, m) || !Messenger.online(m) || Messenger.blocked(m)) continue;
            for (String data : ListData.sync(List.of(item), false)) queue(m, list.id, data);
        }
    }

    @Override
    public void backgroundTick() {
        ticks++;
        if (!Relay.tables()) {
            // Off line: what waited is out of date, and everyone is due a full copy on return.
            outbox.clear();
            next.clear();
            if (dirty && ticks % 20 == 0) save();
            return;
        }
        if (ticks % 4 == 0 && !outbox.isEmpty()) { // spread out: the relay counts frames, and card games share them
            Out o = outbox.poll();
            if (!Messenger.blocked(o.to)) Relay.table(List.of(o.to), "list", o.id, o.data);
        }
        if (ticks % 20 != 0) return;
        if (dirty) save();
        long now = System.currentTimeMillis();
        for (ListData.Shared list : saved().lists) {
            for (String m : others(list)) {
                String key = key(list.id, m);
                if (!Messenger.online(m) || Messenger.blocked(m)) {
                    next.remove(key);
                    continue;
                }
                if (now < next.getOrDefault(key, 0L) || outbox.size() > 40) continue;
                if (Pocket.has(list.pending, m)) {
                    JsonObject o = message("invite");
                    o.addProperty("name", list.name);
                    JsonArray members = new JsonArray();
                    list.members.forEach(members::add);
                    o.add("members", members);
                    queue(m, list.id, o);
                    next.put(key, now + INVITE_MS);
                } else {
                    if (queueAll(list, m, true)) next.put(key, now + RESYNC_MS);
                }
            }
        }
    }

    /** A "table" frame from the relay, on screen or not. */
    private void handle(JsonObject m) {
        try {
            receive(m);
        } catch (RuntimeException | StackOverflowError e) {
            UPhone.LOG.warn("Bad shared list frame", e);
        }
    }

    private void receive(JsonObject m) {
        if (!"list".equals(m.get("app").getAsString())) return;
        String from = m.get("from").getAsString(), id = m.get("id").getAsString();
        if (!Pocket.nick(from) || !id.matches("[A-Za-z0-9-]{1,40}") || Messenger.blocked(from)) return;
        long now = System.currentTimeMillis();
        if (m.has("off")) { // gone, or did not want it
            next.put(key(id, from), now + RETRY_MS);
            return;
        }
        String data = m.get("data").getAsString();
        if (data.length() > 6000) return;
        JsonObject d = JsonParser.parseString(data).getAsJsonObject();
        ListData.Shared list = find(id);
        boolean member = list != null && Pocket.has(list.members, from);
        switch (d.get("t").getAsString()) {
            case "invite" -> invited(from, id, list, d);
            case "join" -> {
                if (member && list.pending.removeIf(from::equalsIgnoreCase)) {
                    next.remove(key(id, from));
                    dirty = true;
                }
            }
            case "sync" -> {
                if (list == null) {
                    if (saved().left.contains(id)) queue(from, id, message("left"));
                    return;
                }
                if (!member) return;
                if (list.pending.removeIf(from::equalsIgnoreCase)) dirty = true; // the "join" was lost
                JsonArray items = d.getAsJsonArray("items");
                for (int i = 0; i < Math.min(items.size(), ListData.MAX_ENTRIES); i++) {
                    ListData.Item in = ListData.read(items.get(i), list.members);
                    if (in != null && ListData.merge(list, in)) dirty = true;
                }
                String key = key(id, from);
                if (d.get("ask").getAsBoolean() && now - answered.getOrDefault(key, 0L) > ANSWER_MS) {
                    answered.put(key, now);
                    if (!queueAll(list, from, false)) next.remove(key); // due: it goes when there is room
                }
            }
            case "decline", "left" -> {
                if (saved().invites.removeIf(i -> i.id.equals(id) && i.from.equalsIgnoreCase(from))) dirty = true;
                if (!member) return;
                list.members.removeIf(from::equalsIgnoreCase);
                list.pending.removeIf(from::equalsIgnoreCase);
                dirty = true;
            }
            default -> {
            }
        }
    }

    private void invited(String from, String id, ListData.Shared list, JsonObject d) {
        List<String> members = new ArrayList<>();
        for (JsonElement e : d.getAsJsonArray("members")) {
            String nick = e.getAsString();
            if (members.size() == 3 || !Pocket.nick(nick) || Pocket.has(members, nick)) return;
            members.add(nick);
        }
        if (!Pocket.has(members, Pocket.me()) || !Pocket.has(members, from) || from.equalsIgnoreCase(Pocket.me())) return;
        if (list != null) { // already here: their record of the answer was lost
            if (Pocket.has(list.members, from)) {
                queue(from, id, message("join"));
                next.remove(key(id, from));
            }
            return;
        }
        if (saved().left.contains(id)) {
            queue(from, id, message("decline"));
            return;
        }
        List<Invite> invites = saved().invites;
        if (invites.size() >= ListData.MAX_INVITES || invites.stream().anyMatch(i -> i.id.equals(id))) return;
        Invite invite = new Invite();
        invite.id = id;
        invite.from = from;
        invite.members = members;
        invite.name = ListData.clean(d.get("name").getAsString(), ListData.MAX_NAME);
        invites.add(invite);
        dirty = true;
        if (Messenger.muted(from)) return;
        Banner.notify(this, title(), tr("uphone.list.invites", PhoneConfig.nameOf(from), invite.name));
        Phone.alert(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.6f, 0.6f);
    }

    // ---- what the player does ----

    private void accept(Invite invite) {
        if (saved().lists.size() >= ListData.MAX_LISTS) return;
        ListData.Shared list = new ListData.Shared();
        list.id = invite.id;
        list.name = invite.name;
        list.members = invite.members;
        saved().invites.remove(invite);
        saved().lists.add(list);
        save();
        for (String m : others(list)) {
            queue(m, list.id, message("join"));
            next.remove(key(list.id, m));
        }
    }

    private void decline(Invite invite) {
        saved().invites.remove(invite);
        forget(invite.id);
        save();
        queue(invite.from, invite.id, message("decline"));
    }

    private void create() {
        if (chosen.isEmpty() || chosen.size() > 2 || saved().lists.size() >= ListData.MAX_LISTS) return;
        ListData.Shared list = new ListData.Shared();
        list.id = UUID.randomUUID().toString().replace("-", "");
        String called = ListData.clean(name.value(), ListData.MAX_NAME);
        list.name = called.isEmpty() ? tr("uphone.list.unnamed") : called;
        list.members.add(Pocket.me());
        list.members.addAll(chosen);
        list.pending.addAll(chosen); // the invitations go from the background tick
        saved().lists.add(list);
        save();
        creating = false;
        show(list);
    }

    private void remove(ListData.Shared list) {
        for (String m : others(list)) if (Messenger.online(m)) queue(m, list.id, message("left"));
        saved().lists.remove(list);
        forget(list.id);
        save();
        open = null;
    }

    private void show(ListData.Shared list) {
        unfocus();
        open = list;
        input.set("");
        askedAt = 0;
        schematics = null;
        noticeAt = 0;
        scroll = 0;
    }

    private void addItem() {
        ListData.Item item = ListData.add(open, input.value(), Pocket.me(), System.currentTimeMillis());
        if (item == null) return;
        input.set("");
        push(open, item);
        scroll = Float.MAX_VALUE; // down to the new one; render keeps it in range
        phone.click();
    }

    /** Puts the materials of a schematic on the open list, each once; an unfinished row grows to the bigger number. */
    private void take(Path file) {
        schematics = null;
        scroll = 0;
        noticeAt = System.currentTimeMillis();
        Schematic.Materials found;
        try {
            found = Schematic.read(file);
        } catch (IOException | RuntimeException | OutOfMemoryError | StackOverflowError e) {
            UPhone.LOG.warn("Could not read {}", file, e);
            notice = tr("uphone.list.schematic_bad");
            return;
        }
        List<ListData.Item> have = open.live();
        int added = 0, raised = 0, missed = 0;
        for (Schematic.Count c : found.items()) {
            String id = BuiltInRegistries.ITEM.getKey(c.item()).toString();
            // The words are for a phone that does not know materials.
            String text = new ItemStack(c.item()).getHoverName().getString() + " ×" + c.n();
            ListData.Item row = have.stream().filter(it -> it.m.equals(id))
                    .min(Comparator.comparing((ListData.Item it) -> it.d)).orElse(null); // an unfinished one first
            if (row != null) {
                if (!row.d && c.n() > row.n) {
                    ListData.raise(open, row, text, c.n(), Pocket.me(), noticeAt);
                    raised++;
                }
                continue;
            }
            // Each a moment later, to keep the order.
            ListData.Item item = ListData.add(open, text, Pocket.me(), noticeAt + added);
            if (item == null) {
                missed++;
                continue;
            }
            item.m = id;
            item.n = c.n();
            added++;
        }
        notice = tr("uphone.list.schematic_added", added);
        if (raised > 0) notice += " " + tr("uphone.list.schematic_raised", raised);
        if (missed > 0) notice += " " + tr("uphone.list.schematic_missed", missed);
        if (found.unknown() > 0) notice += " " + tr("uphone.list.schematic_unknown", found.unknown());
        save();
        if (added + raised == 0 || !Relay.tables()) return;
        for (String m : others(open)) {
            if (Pocket.has(open.pending, m) || !Messenger.online(m) || Messenger.blocked(m)) continue;
            if (!queueAll(open, m, false)) next.remove(key(open.id, m));
        }
    }

    // ---- the screen ----

    @Override
    public void open(Phone phone) {
        super.open(phone);
        heights.clear(); // the language may have changed
        name.placeholder = tr("uphone.list.name");
        input.placeholder = tr("uphone.list.item");
    }

    @Override
    public void hidden() {
        unfocus();
        creating = false;
        open = null;
        schematics = null;
        scroll = 0;
        if (dirty) save();
    }

    @Override
    public boolean back() {
        if (!creating && open == null) return false;
        unfocus();
        if (schematics != null) schematics = null;
        else open = null;
        creating = false;
        scroll = 0;
        return true;
    }

    @Override
    public void unfocus() {
        name.focus(false);
        input.focus(false);
    }

    @Override
    public boolean typing() {
        return name.focused() || input.focused();
    }

    @Override
    public int badge() {
        return saved().invites.size();
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, creating ? this::renderNew : open == null ? this::renderHome
                : schematics != null ? this::renderFiles : this::renderList);
    }

    private float homeHeight() {
        return saved().invites.size() * INVITE_H + saved().lists.size() * ROW;
    }

    private void renderHome(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, Draw.fit(title(), (w - 24) / 2f), Ui.LABEL);
        if (saved().lists.isEmpty() && saved().invites.isEmpty()) {
            Pocket.wrap(g, tr("uphone.list.empty"), w / 2f, 170, w - 40, Ui.SECONDARY, true);
        }
        scroll = Math.max(0, Math.min(scroll, homeHeight() - (BOTTOM_Y - 14 - TOP)));
        Draw.clip(g, 0, (int) TOP, w, (int) BOTTOM_Y - 14);
        float y = TOP - scroll;
        for (Invite i : saved().invites) {
            Draw.roundRect(g, 12, y, w - 24, INVITE_H - 6, 11, 0xFFFFF3C4);
            Draw.text(g, Draw.fit(tr("uphone.list.invites", PhoneConfig.nameOf(i.from), i.name), w - 40), 20, y + 8, Ui.LABEL);
            Draw.text(g, Draw.fit(i.name, w - 40), 20, y + 20, Ui.SECONDARY);
            float bw = (w - 44) / 2f;
            Pocket.button(g, mx, my, 18, y + 34, bw, 22, tr("uphone.list.accept"), Ui.BLUE, 0xFFFFFFFF);
            Pocket.button(g, mx, my, 26 + bw, y + 34, bw, 22, tr("uphone.list.decline"), Ui.CELL, Ui.BLUE);
            y += INVITE_H;
        }
        for (ListData.Shared l : saved().lists) {
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, Ui.RADIUS, Ui.CELL);
            Draw.text(g, Draw.fit(l.name, w - 70), 22, y + 8, Ui.LABEL);
            Draw.text(g, Draw.fit(names(others(l)), w - 70), 22, y + 23, Ui.SECONDARY);
            Draw.right(g, String.valueOf(l.live().stream().filter(it -> !it.d).count()), w - 26, y + 15, Ui.BLUE);
            y += ROW;
        }
        g.disableScissor();
        if (!Relay.tables()) Draw.centered(g, Draw.fit(tr("uphone.list.offline"), w - 8), w / 2f, BOTTOM_Y - 11, Ui.SECONDARY);
        if (saved().lists.size() < ListData.MAX_LISTS) {
            Pocket.button(g, mx, my, 12, BOTTOM_Y, w - 24, 28, tr("uphone.list.new"), Ui.BLUE, 0xFFFFFFFF);
        } else {
            Draw.centered(g, Draw.fit(tr("uphone.list.full"), w - 8), w / 2f, BOTTOM_Y + 10, Ui.SECONDARY);
        }
    }

    private static String names(List<String> nicks) {
        return nicks.isEmpty() ? tr("uphone.list.alone") : String.join(", ", nicks.stream().map(PhoneConfig::nameOf).toList());
    }

    private void renderNew(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.list.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.roundRect(g, 12, 56, w - 24, 26, Ui.RADIUS, Ui.CELL);
        name.render(g, 20, 65, w - 40, Ui.LABEL, 0xFF9A9AA0);
        Draw.text(g, Draw.fit(tr("uphone.list.with"), w - 32), 16, 100, Ui.SECONDARY);
        List<String> friends = Pocket.friends();
        if (friends.isEmpty()) {
            Pocket.wrap(g, tr("uphone.list.no_friends"), w / 2f, 180, w - 40, Ui.SECONDARY, true);
        } else {
            scroll = Math.max(0, Math.min(scroll, friends.size() * PERSON - (BOTTOM_Y - 8 - PEOPLE_Y)));
            Draw.clip(g, 0, (int) PEOPLE_Y, w, (int) BOTTOM_Y - 8);
            Draw.roundRect(g, 12, PEOPLE_Y - scroll, w - 24, friends.size() * PERSON, Ui.RADIUS, Ui.CELL);
            for (int i = 0; i < friends.size(); i++) {
                float y = PEOPLE_Y + i * PERSON - scroll;
                if (y < PEOPLE_Y - PERSON || y > BOTTOM_Y) continue;
                String nick = friends.get(i);
                Avatar.player(g, nick, 20, y + 4, 26, Ui.CELL);
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), w - 112), 54, y + 13, Ui.LABEL);
                Ui.toggle(g, w - 56, y + 7, Pocket.has(chosen, nick));
                if (i > 0) Draw.rect(g, 54, y, w - 66, 0.5f, Ui.SEPARATOR);
            }
            g.disableScissor();
        }
        boolean ready = !chosen.isEmpty();
        Pocket.button(g, mx, my, 12, BOTTOM_Y, w - 24, 28, tr("uphone.list.create"),
                ready ? Ui.BLUE : 0xFFB4B4BA, 0xFFFFFFFF);
    }

    private static int lines(String text, float width) {
        return Math.max(1, Draw.font().split(FormattedText.of(text), Math.max(20, (int) width)).size());
    }

    /** The item a material row asks for, or empty for a row written by hand. */
    private static ItemStack material(ListData.Item it) {
        Identifier id = it.m.isEmpty() ? null : Identifier.tryParse(it.m);
        return id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getValue(id));
    }

    private static String label(ListData.Item it, ItemStack stack) {
        if (stack.isEmpty()) return it.x;
        int max = stack.getMaxStackSize();
        String many = max == 1 || it.n <= max ? "×" + it.n
                : it.n % max == 0 ? tr("uphone.list.stacks_even", it.n, it.n / max)
                : tr("uphone.list.stacks", it.n, it.n / max, it.n % max);
        return stack.getHoverName().getString() + " " + many;
    }

    private static float textX(ItemStack stack) {
        return stack.isEmpty() ? 38 : 57;
    }

    /** The text, and under it the line saying who took it or who did it. Measured once: there may be 400 rows. */
    private float height(ListData.Item it) {
        return heights.computeIfAbsent(Phone.W + " " + it.n + " " + it.m + " " + it.x, key -> {
            ItemStack stack = material(it);
            return Math.max(34f, lines(label(it, stack), Phone.W - textX(stack) - 42) * 10 + 29);
        });
    }

    private float height(List<ListData.Item> items) {
        float sum = 0;
        for (ListData.Item it : items) sum += height(it);
        return sum;
    }

    /** Who of the list is gathering it, or empty: a claim of someone who left no longer holds. */
    private String taker(ListData.Item it) {
        return Pocket.has(open.members, it.k) ? it.k : "";
    }

    private String claimText(ListData.Item it) {
        String who = taker(it);
        return who.isEmpty() ? tr("uphone.list.claim") : who.equalsIgnoreCase(Pocket.me()) ? tr("uphone.list.claim_mine")
                : tr("uphone.list.claim_by", PhoneConfig.nameOf(who));
    }

    private float noticeHeight() {
        return lines(notice, Phone.W - 40) * 10 + 8;
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.list.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        boolean sure = System.currentTimeMillis() - askedAt < 3000;
        Draw.right(g, tr(sure ? "uphone.list.delete_sure" : "uphone.list.delete"), w - 12, Phone.STATUS + 8, 0xFFFF3B30);
        Draw.text(g, Draw.fit(open.name, (w - 28) / 1.5f), 14, 50, 1.5f, Ui.LABEL);
        List<String> with = new ArrayList<>();
        for (String m : others(open)) {
            String state = Pocket.has(open.pending, m) ? " (" + tr("uphone.list.waiting") + ")"
                    : Messenger.online(m) ? " (" + tr("uphone.msg.online") + ")" : "";
            with.add(PhoneConfig.nameOf(m) + state);
        }
        Draw.text(g, Draw.fit(with.isEmpty() ? tr("uphone.list.alone") : String.join(", ", with), w - 28), 14, 68, Ui.SECONDARY);

        List<ListData.Item> items = open.live();
        float total = height(items);
        scroll = Math.max(0, Math.min(scroll, total - (ITEMS_END - ITEMS_Y)));
        if (items.isEmpty()) {
            Pocket.wrap(g, tr("uphone.list.no_items"), w / 2f, 180, w - 40, Ui.SECONDARY, true);
        } else {
            Draw.clip(g, 0, (int) ITEMS_Y, w, (int) ITEMS_END);
            Draw.roundRect(g, 12, ITEMS_Y - scroll, w - 24, total, Ui.RADIUS, Ui.CELL);
            float y = ITEMS_Y - scroll;
            for (ListData.Item it : items) {
                float h = height(it);
                if (y + h > ITEMS_Y && y < ITEMS_END) {
                    Draw.circle(g, 25, y + 13, 7, it.d ? 0xFF34C759 : 0xFFC7C7CC);
                    if (!it.d) Draw.circle(g, 25, y + 13, 5.5f, Ui.CELL);
                    else for (int i = 0; i < 6; i++) Draw.rect(g, 22 + i, y + (i < 2 ? 13 + i : 16 - i), 1.5f, 1.5f, 0xFFFFFFFF);
                    ItemStack stack = material(it);
                    if (!stack.isEmpty()) {
                        g.pose().pushMatrix();
                        g.pose().translate(37, y + 5);
                        g.fakeItem(stack, 0, 0);
                        g.pose().popMatrix();
                    }
                    float x = textX(stack);
                    float under = Pocket.wrap(g, label(it, stack), x, y + 9, w - x - 42, it.d ? Ui.SECONDARY : Ui.LABEL, false) + 1;
                    if (it.d) {
                        Draw.text(g, Draw.fit(tr("uphone.list.took", PhoneConfig.nameOf(it.b)), w - x - 16), x, under + 2, 0xFF248A3D);
                    } else {
                        String claim = Draw.fit(claimText(it), w - x - 24);
                        boolean mine = taker(it).equalsIgnoreCase(Pocket.me());
                        Draw.roundRect(g, x - 2, under, Draw.font().width(claim) + 10, 13, 6,
                                mine ? Ui.BLUE : Ui.TINT);
                        Draw.text(g, claim, x + 3, under + 2.5f, mine ? 0xFFFFFFFF : taker(it).isEmpty() ? Ui.BLUE : Ui.LABEL);
                    }
                    Draw.text(g, "x", w - 28, y + 9, Ui.SECONDARY);
                    Draw.rect(g, 38, y + h - 0.5f, w - 50, 0.5f, Ui.SEPARATOR);
                }
                y += h;
            }
            g.disableScissor();
        }
        if (System.currentTimeMillis() - noticeAt < 6000) {
            float high = noticeHeight();
            Draw.roundRect(g, 12, ITEMS_END - high, w - 24, high, 9, 0xF0303034);
            Pocket.wrap(g, notice, w / 2f, ITEMS_END - high + 4, w - 40, 0xFFFFFFFF, true);
        }
        Pocket.button(g, mx, my, 12, TAKE_Y, w - 24, 18, tr("uphone.list.schematic"), Ui.CELL, Ui.BLUE);
        Draw.roundRect(g, 12, BOTTOM_Y, w - 62, 28, Ui.RADIUS, Ui.CELL);
        input.render(g, 20, BOTTOM_Y + 10, w - 80, Ui.LABEL, 0xFF9A9AA0);
        Pocket.button(g, mx, my, w - 44, BOTTOM_Y, 32, 28, "+", Ui.BLUE, 0xFFFFFFFF);
    }

    private void renderFiles(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.list.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.text(g, Draw.fit(tr("uphone.list.schematics"), (w - 28) / 1.5f), 14, 50, 1.5f, Ui.LABEL);
        if (schematics.isEmpty()) {
            Pocket.wrap(g, tr("uphone.list.no_schematics"), w / 2f, 150, w - 40, Ui.SECONDARY, true);
            return;
        }
        scroll = Math.max(0, Math.min(scroll, schematics.size() * PERSON - (Phone.H - 20 - ITEMS_Y)));
        Draw.clip(g, 0, (int) ITEMS_Y, w, Phone.H - 20);
        for (int i = 0; i < schematics.size(); i++) {
            float y = ITEMS_Y + i * PERSON - scroll;
            if (y < ITEMS_Y - PERSON || y > Phone.H) continue;
            Draw.roundRect(g, 12, y, w - 24, PERSON - 4, Ui.RADIUS, Ui.CELL);
            String name = schematics.get(i).getFileName().toString();
            Draw.text(g, Draw.fit(name.substring(0, name.lastIndexOf('.')), w - 44), 22, y + 11, Ui.LABEL);
        }
        g.disableScissor();
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, creating ? this::clickNew : open == null ? this::clickHome
                : schematics != null ? this::clickFiles : this::clickList);
    }

    private boolean clickHome(double mx, double my) {
        int w = Phone.W;
        if (my >= BOTTOM_Y && my < BOTTOM_Y + 28 && saved().lists.size() < ListData.MAX_LISTS) {
            creating = true;
            chosen.clear();
            name.set("");
            name.focus(true);
            scroll = 0;
            phone.click();
            return true;
        }
        if (my < TOP || my >= BOTTOM_Y - 14) return false;
        float y = TOP - scroll;
        for (Invite i : saved().invites) {
            if (my >= y + 34 && my < y + 56) {
                float bw = (w - 44) / 2f;
                if (mx >= 18 && mx < 18 + bw) accept(i);
                else if (mx >= 26 + bw && mx < 26 + 2 * bw) decline(i);
                else return false;
                phone.click();
                return true;
            }
            y += INVITE_H;
        }
        for (ListData.Shared l : saved().lists) {
            if (my >= y && my < y + ROW - 4) {
                show(l);
                phone.click();
                return true;
            }
            y += ROW;
        }
        return false;
    }

    private boolean clickNew(double mx, double my) {
        int w = Phone.W;
        unfocus();
        if (my < Phone.STATUS + 24) {
            back();
        } else if (my >= 56 && my < 82) {
            name.focus(true);
        } else if (my >= BOTTOM_Y && my < BOTTOM_Y + 28) {
            create();
        } else if (my >= PEOPLE_Y && my < BOTTOM_Y - 8) {
            List<String> friends = Pocket.friends();
            int i = (int) ((my - PEOPLE_Y + scroll) / PERSON);
            if (i >= friends.size() || mx < 12 || mx >= w - 12) return false;
            String nick = friends.get(i);
            if (!chosen.removeIf(nick::equalsIgnoreCase) && chosen.size() < 2) chosen.add(nick);
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickList(double mx, double my) {
        int w = Phone.W;
        if (my < Phone.STATUS + 24) {
            if (mx > w - 80) {
                if (System.currentTimeMillis() - askedAt < 3000) remove(open);
                else askedAt = System.currentTimeMillis();
            } else if (mx < 80) {
                back();
            } else {
                return false;
            }
            phone.click();
            return true;
        }
        if (my >= BOTTOM_Y && my < BOTTOM_Y + 28) {
            if (mx >= w - 44) addItem();
            else input.focus(true);
            return true;
        }
        input.focus(false);
        // The notice lies over the rows: a tap on it must not reach them.
        if (System.currentTimeMillis() - noticeAt < 6000 && my >= ITEMS_END - noticeHeight() && my < ITEMS_END) return true;
        if (my >= TAKE_Y && my < TAKE_Y + 18) {
            schematics = Schematic.files();
            scroll = 0;
            phone.click();
            return true;
        }
        if (my < ITEMS_Y || my >= ITEMS_END) return false;
        float y = ITEMS_Y - scroll;
        for (ListData.Item it : open.live()) {
            float h = height(it);
            if (my >= y && my < y + h) {
                ItemStack stack = material(it);
                float x = textX(stack), under = y + 10 + lines(label(it, stack), w - x - 42) * 10;
                String who = taker(it);
                boolean chip = !it.d && my >= under - 1 && mx >= x - 2 && mx < x + 8 + Draw.font().width(claimText(it));
                if (mx >= w - 38) {
                    ListData.delete(open, it, Pocket.me(), System.currentTimeMillis());
                } else if (!chip) {
                    ListData.tick(open, it, Pocket.me(), System.currentTimeMillis());
                } else if (who.isEmpty() || who.equalsIgnoreCase(Pocket.me())) {
                    ListData.claim(open, it, Pocket.me(), System.currentTimeMillis());
                } else {
                    return true; // someone else's: theirs to drop, and not a tick
                }
                push(open, it);
                phone.click();
                return true;
            }
            y += h;
        }
        return false;
    }

    private boolean clickFiles(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            back();
        } else {
            int i = (int) ((my - ITEMS_Y + scroll) / PERSON);
            if (my < ITEMS_Y || my >= Phone.H - 20 || i >= schematics.size()) return false;
            take(schematics.get(i));
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, scroll - (float) amount * 22); // render keeps it within the list
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        boolean enter = event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER;
        if (name.focused()) {
            if (enter) name.focus(false);
            return enter || name.key(event);
        }
        if (enter && open != null) {
            addItem();
            return true;
        }
        return input.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return name.focused() ? name.chr(event) : input.chr(event);
    }
}
