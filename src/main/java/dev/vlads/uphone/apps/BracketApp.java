package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A knock-out table for eight. The organiser names the players and taps the winner of each match; the table can be
 * sent to the players' phones, where it is only looked at. Kept in config/uphone/bracket.json.
 */
public final class BracketApp extends App {
    /** 0..7 the players, 8..11 the winners of the quarter-finals, 12 and 13 of the semi-finals, 14 the champion. */
    private static final int SLOTS = 15;
    private static final float ROW = 21;
    private static final Gson GSON = new Gson();

    private static final class Table {
        String[] slots = new String[SLOTS];
        /** Who sent it; "" for this phone's own. */
        String by = "";
    }

    private Table table;
    private boolean loaded;
    private final List<String> entered = new ArrayList<>();
    private final TextField name = new TextField(16);
    private String note = "";

    BracketApp() {
        super("bracket");
    }

    public static void init() {
        Peer.on("bracket", (from, o) -> {
            if (Apps.BRACKET instanceof BracketApp b) b.receive(from, o);
        });
    }

    private void receive(String from, JsonObject o) {
        JsonArray a = o.getAsJsonArray("s");
        if (a.size() != SLOTS) return;
        Table t = new Table();
        t.by = from;
        for (int i = 0; i < SLOTS; i++) {
            String s = a.get(i).getAsString();
            if (!s.isEmpty() && !Pocket.nick(s)) return;
            t.slots[i] = s.isEmpty() ? null : s;
        }
        load();
        // One's own tournament in progress is not to be lost to somebody else's.
        if (table != null && table.by.isEmpty() && table.slots[SLOTS - 1] == null) return;
        table = t;
        save();
        Banner.notify(this, title(), tr("uphone.bracket.received", from));
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("bracket.json");
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(file())) return;
        try {
            Table t = GSON.fromJson(Files.readString(file()), Table.class);
            if (t != null && t.slots != null && t.slots.length == SLOTS && t.by != null && t.slots[0] != null) table = t;
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read {}", file(), e);
            UPhone.keepBroken(file());
        }
    }

    private void save() {
        try {
            UPhone.write(file(), table == null ? "{}" : GSON.toJson(table));
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not save {}", file(), e);
        }
    }

    @Override
    public void hidden() {
        name.focus(false);
    }

    @Override
    public void unfocus() {
        name.focus(false);
    }

    @Override
    public boolean typing() {
        return name.focused();
    }

    private List<String> offered() {
        List<String> out = new ArrayList<>();
        out.add(Minecraft.getInstance().getUser().getName());
        for (String n : Pocket.friends()) if (out.size() < 8 && !out.contains(n)) out.add(n);
        out.removeAll(entered);
        return out;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        load();
        int w = Phone.W;
        Draw.centered(g, title(), w / 2f, Phone.STATUS + 8, Ui.LABEL);
        if (table == null) {
            setup(g);
            return;
        }
        boolean own = table.by.isEmpty();
        if (!own) Draw.centered(g, tr("uphone.bracket.from", table.by), w / 2f, 44, Ui.SECONDARY);
        String[] rounds = {"uphone.bracket.quarter", "uphone.bracket.semi", "uphone.bracket.final"};
        float y = 56;
        int match = 0;
        for (int round = 0; round < 3; round++) {
            Draw.text(g, tr(rounds[round]), 14, y + 1, Ui.SECONDARY);
            y += 11;
            for (int i = 0; i < 4 >> round; i++, match++) {
                for (int side = 0; side < 2; side++) {
                    String who = table.slots[match * 2 + side];
                    boolean through = who != null && who.equals(table.slots[8 + match]);
                    float x = 10 + side * (w - 20) / 2f, width = (w - 24) / 2f;
                    Draw.roundRect(g, x, y, width, ROW - 4, 7, through ? 0xFF34C759 : Ui.CELL);
                    Draw.centered(g, Draw.fit(who == null ? "—" : who, width - 6), x + width / 2, y + 5,
                            through ? 0xFFFFFFFF : who == null ? Ui.SECONDARY : Ui.LABEL);
                }
                y += ROW - 1;
            }
            y += 3;
        }
        String champion = table.slots[SLOTS - 1];
        if (champion != null) {
            Draw.centered(g, Draw.fit(tr("uphone.bracket.champion", champion), w - 12), w / 2f, y + 2, 0xFFFF9500);
        }
        if (!note.isEmpty()) Draw.centered(g, Draw.fit(note, w - 12), w / 2f, Phone.H - 66, Ui.SECONDARY);
        for (int i = own ? 0 : 1; i < 2; i++) {
            float x = own ? 10 + i * (w - 20) / 2f : w / 4f;
            Draw.roundRect(g, x, Phone.H - 52, (w - 24) / 2f, 24, 12, Ui.TINT);
            Draw.centered(g, Draw.fit(tr(i == 0 ? "uphone.bracket.send" : "uphone.bracket.new"), (w - 30) / 2f),
                    x + (w - 24) / 4f, Phone.H - 44, i == 0 ? Ui.BLUE : 0xFFFF3B30);
        }
    }

    private void setup(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.centered(g, tr("uphone.bracket.players", entered.size()), w / 2f, 46, Ui.SECONDARY);
        for (int i = 0; i < 8; i++) {
            float x = 10 + i % 2 * (w - 20) / 2f, y = 58 + i / 2 * ROW, width = (w - 24) / 2f;
            Draw.roundRect(g, x, y, width, ROW - 4, 7, Ui.CELL);
            Draw.centered(g, Draw.fit(i < entered.size() ? entered.get(i) : "—", width - 6), x + width / 2, y + 5,
                    i < entered.size() ? Ui.LABEL : Ui.SECONDARY);
        }
        Draw.roundRect(g, 10, 148, w - 20, 22, 11, Ui.CELL);
        name.placeholder = tr("uphone.bracket.type");
        name.render(g, 18, 155, w - 36, Ui.LABEL, Ui.SECONDARY);
        List<String> offered = offered();
        for (int i = 0; i < offered.size(); i++) {
            float x = 10 + i % 2 * (w - 20) / 2f, y = 178 + i / 2 * ROW, width = (w - 24) / 2f;
            Draw.roundRect(g, x, y, width, ROW - 4, 7, Ui.TINT);
            Draw.centered(g, Draw.fit("+ " + offered.get(i), width - 6), x + width / 2, y + 5, Ui.BLUE);
        }
        boolean ready = entered.size() == 8;
        Draw.roundRect(g, 30, Phone.H - 56, w - 60, 28, 14, ready ? Ui.BLUE : Ui.TINT);
        Draw.centered(g, tr("uphone.bracket.draw"), w / 2f, Phone.H - 46, ready ? 0xFFFFFFFF : Ui.SECONDARY);
    }

    private void add(String n) {
        if (entered.size() < 8 && Pocket.nick(n) && !entered.contains(n)) entered.add(n);
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        note = "";
        if (table == null) {
            boolean field = Draw.inside(mx, my, 10, 148, w - 20, 22);
            name.focus(field);
            if (field) return true;
            int column = mx < w / 2f ? 0 : 1;
            if (my >= 58 && my < 58 + 4 * ROW) {
                int i = (int) ((my - 58) / ROW) * 2 + column;
                if (i < entered.size()) entered.remove(i);
            } else if (my >= 178 && my < 178 + 4 * ROW) {
                int i = (int) ((my - 178) / ROW) * 2 + column;
                List<String> offered = offered();
                if (i < offered.size()) add(offered.get(i));
            } else if (my >= Phone.H - 56 && my < Phone.H - 28 && entered.size() == 8) {
                Table t = new Table();
                List<String> mixed = new ArrayList<>(entered);
                Collections.shuffle(mixed);
                for (int i = 0; i < 8; i++) t.slots[i] = mixed.get(i);
                table = t;
                save();
            }
            phone.click();
            return true;
        }
        boolean own = table.by.isEmpty();
        if (my >= Phone.H - 52 && my < Phone.H - 28) {
            if (own && mx < w / 2f) {
                send();
            } else {
                table = null;
                entered.clear();
                save();
            }
            phone.click();
            return true;
        }
        if (!own) return false;
        float y = 56;
        int match = 0;
        for (int round = 0; round < 3; round++) {
            y += 11;
            for (int i = 0; i < 4 >> round; i++, match++) {
                if (my >= y && my < y + ROW - 4) {
                    win(match, mx < w / 2f ? 0 : 1);
                    return true;
                }
                y += ROW - 1;
            }
            y += 3;
        }
        return false;
    }

    private void win(int match, int side) {
        String who = table.slots[match * 2 + side];
        if (who == null || table.slots[match * 2 + 1 - side] == null) return;
        String old = table.slots[8 + match];
        table.slots[8 + match] = who;
        // A changed result takes back everything that was built on the old one.
        if (old != null && !old.equals(who)) {
            for (int m = match; m < 6; ) {
                m = 4 + m / 2;
                table.slots[8 + m] = null;
            }
        }
        save();
        Phone.sound(match == 6 ? SoundEvents.PLAYER_LEVELUP : SoundEvents.NOTE_BLOCK_PLING.value(), 1.2f, 0.4f);
    }

    private void send() {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (String s : table.slots) a.add(s == null ? "" : s);
        o.add("s", a);
        String me = Minecraft.getInstance().getUser().getName();
        List<String> to = new ArrayList<>();
        for (int i = 0; i < 8; i++) if (!table.slots[i].equalsIgnoreCase(me)) to.add(table.slots[i]);
        Peer.sendAll(to, "bracket", o);
        note = tr("uphone.bracket.sent");
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            add(name.value().strip());
            name.set("");
            return true;
        }
        return name.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return name.chr(event);
    }
}
