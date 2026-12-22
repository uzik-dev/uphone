package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;

/**
 * Nim: three heaps of stones, a turn takes any number from one of them, whoever takes the last stone wins. Against a
 * friend's phone, or two at one phone. The moves travel as short words between the two ({@link Peer}).
 */
public final class NimApp extends App {
    private static final int[] START = {3, 5, 7};
    private static final float LIST_Y = 96, ROW = 26, HEAP_Y = 116, HEAP_GAP = 56, STONE = 22;

    private int[] heaps = START.clone();
    /** The other player; "" for two at this phone; null while there is no game. */
    private String rival;
    private long game;
    private int moves;
    /** Whether it is this phone's turn; {@code waiting} while the friend has not answered the invitation. */
    private boolean mine, waiting;
    private String invitedBy = "", note = "";
    private long invitedGame;
    private int heap = -1, take;

    NimApp() {
        super("nim");
    }

    public static void init() {
        Peer.on("nim", (from, o) -> {
            if (Apps.NIM instanceof NimApp nim) nim.hear(from, o);
        });
    }

    private void hear(String from, JsonObject o) {
        String a = o.get("a").getAsString();
        long g = o.get("g").getAsLong();
        if (a.equals("invite")) {
            invitedBy = from;
            invitedGame = g;
            Banner.notify(this, title(), tr("uphone.nim.invited", from));
            return;
        }
        if (a.equals("leave") && from.equalsIgnoreCase(invitedBy) && g == invitedGame) invitedBy = "";
        if (rival == null || !from.equalsIgnoreCase(rival) || g != game) return;
        switch (a) {
            case "accept" -> {
                if (!waiting) return;
                waiting = false;
                mine = true;
                Banner.notify(this, title(), tr("uphone.nim.accepted", from));
            }
            case "leave" -> {
                rival = null;
                note = tr("uphone.nim.left", from);
            }
            case "move" -> {
                int h = o.get("h").getAsInt(), k = o.get("k").getAsInt();
                if (waiting || mine || o.get("n").getAsInt() != moves || h < 0 || h >= 3 || k < 1 || k > heaps[h]) return;
                apply(h, k);
                Banner.notify(this, title(), tr(over() ? "uphone.nim.lost" : "uphone.nim.your_turn", from));
            }
            default -> {
            }
        }
    }

    private boolean over() {
        return heaps[0] + heaps[1] + heaps[2] == 0;
    }

    private void apply(int h, int k) {
        heaps[h] -= k;
        moves++;
        mine = !mine;
        heap = -1;
    }

    private void start(String with, long id) {
        heaps = START.clone();
        rival = with;
        game = id;
        moves = 0;
        heap = -1;
        mine = true;
        waiting = false;
        note = "";
    }

    private static boolean say(String to, String what, long id) {
        JsonObject o = new JsonObject();
        o.addProperty("a", what);
        o.addProperty("g", id);
        return Peer.send(to, "nim", o);
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.centered(g, title(), w / 2f, Phone.STATUS + 8, Ui.LABEL);
        if (rival == null) {
            lobby(g);
            return;
        }
        Draw.text(g, "< " + tr("uphone.nim.leave"), 10, Phone.STATUS + 8, Ui.BLUE);
        String status;
        if (waiting) status = tr("uphone.nim.waiting", rival);
        else if (rival.isEmpty()) status = over() ? tr("uphone.nim.wins", mine ? 2 : 1) : tr("uphone.nim.turn", mine ? 1 : 2);
        else if (over()) status = tr(mine ? "uphone.nim.lost" : "uphone.nim.won", rival);
        else status = tr(mine ? "uphone.nim.your_turn" : "uphone.nim.their_turn", rival);
        Draw.centered(g, Draw.fit(status, w - 16), w / 2f, 72, Ui.LABEL);
        for (int h = 0; h < 3; h++) {
            float y = HEAP_Y + h * HEAP_GAP;
            Draw.roundRect(g, 12, y - 10, w - 24, 42, 12, Ui.CELL);
            for (int i = 0; i < heaps[h]; i++) {
                boolean picked = h == heap && i >= heaps[h] - take;
                Draw.circle(g, stoneX(i) + STONE / 2, y + STONE / 2, 9, picked ? 0xFFFF9500 : 0xFF8A6A4A);
                Draw.circle(g, stoneX(i) + STONE / 2 - 3, y + STONE / 2 - 3, 2.5f, picked ? 0xFFFFD08A : 0xFFC8A078);
            }
        }
        boolean can = !waiting && !over() && (rival.isEmpty() || mine) && heap >= 0;
        String label = over() ? tr("uphone.nim.again") : can ? tr("uphone.nim.take", take) : tr("uphone.nim.pick");
        Draw.roundRect(g, 30, 300, w - 60, 28, 14, can || over() ? Ui.BLUE : Ui.TINT);
        Draw.centered(g, Draw.fit(label, w - 68), w / 2f, 310, can || over() ? 0xFFFFFFFF : Ui.SECONDARY);
    }

    private static float stoneX(int i) {
        return Phone.W / 2f - 3.5f * STONE + i * STONE;
    }

    private void lobby(GuiGraphicsExtractor g) {
        int w = Phone.W;
        float ry = 56;
        for (String line : ModsText.lines(tr("uphone.nim.rules"), w - 16)) {
            Draw.centered(g, line, w / 2f, ry, Ui.SECONDARY);
            ry += 11;
        }
        if (!note.isEmpty()) Draw.centered(g, Draw.fit(note, w - 12), w / 2f, 80, Ui.SECONDARY);
        List<String> names = names();
        Ui.group(g, LIST_Y, names.size(), ROW);
        for (int i = 0; i < names.size(); i++) {
            float y = LIST_Y + i * ROW + 9;
            String n = names.get(i);
            boolean invite = !n.isEmpty() && n.equalsIgnoreCase(invitedBy);
            String text = n.isEmpty() ? tr("uphone.nim.one_phone") : invite ? tr("uphone.nim.accept", n) : n;
            Draw.text(g, Draw.fit(text, w - 60), 24, y, invite ? 0xFF34C759 : Ui.LABEL);
            Ui.chevron(g, w - 28, y);
        }
        if (names.size() == 1) {
            Draw.centered(g, Draw.fit(tr("uphone.nim.no_friends"), w - 12), w / 2f, LIST_Y + ROW + 10, Ui.SECONDARY);
        }
    }

    /** Whoever invited, then two at one phone, then friends. */
    private List<String> names() {
        List<String> out = new ArrayList<>();
        if (!invitedBy.isEmpty()) out.add(invitedBy);
        out.add("");
        for (String n : Pocket.friends()) if (out.size() < 10 && !n.equalsIgnoreCase(invitedBy)) out.add(n);
        return out;
    }

    @Override
    public boolean click(double mx, double my) {
        if (rival == null) {
            int i = (int) Math.floor((my - LIST_Y) / ROW);
            List<String> names = names();
            if (i < 0 || i >= names.size() || mx < 12 || mx >= Phone.W - 12) return false;
            String n = names.get(i);
            if (n.isEmpty()) {
                start("", 0);
            } else if (n.equalsIgnoreCase(invitedBy)) {
                invitedBy = "";
                if (say(n, "accept", invitedGame)) {
                    start(n, invitedGame);
                    mine = false; // whoever invited moves first
                } else {
                    note = tr("uphone.nim.offline");
                }
            } else {
                long id = System.currentTimeMillis();
                if (Relay.tables() && say(n, "invite", id)) {
                    start(n, id);
                    waiting = true;
                } else {
                    note = tr("uphone.nim.offline");
                }
            }
            phone.click();
            return true;
        }
        if (my < 62 && mx < 90) {
            if (!rival.isEmpty()) say(rival, "leave", game);
            rival = null;
            phone.click();
            return true;
        }
        if (over()) {
            if (my < 300 || my >= 328) return false;
            rival = null; // the friend is asked again from the list
            phone.click();
            return true;
        }
        if (waiting || !rival.isEmpty() && !mine) return false;
        for (int h = 0; h < 3; h++) {
            float y = HEAP_Y + h * HEAP_GAP;
            int i = (int) Math.floor((mx - stoneX(0)) / STONE);
            if (my >= y - 10 && my < y + 32 && i >= 0 && i < heaps[h]) {
                heap = h;
                take = heaps[h] - i; // the tapped stone and those after it
                phone.click();
                return true;
            }
        }
        if (heap >= 0 && my >= 300 && my < 328) {
            if (!rival.isEmpty()) {
                JsonObject o = new JsonObject();
                o.addProperty("a", "move");
                o.addProperty("g", game);
                o.addProperty("n", moves);
                o.addProperty("h", heap);
                o.addProperty("k", take);
                if (!Peer.send(rival, "nim", o)) return true; // no line: the turn stays
            }
            apply(heap, take);
            Phone.sound(SoundEvents.STONE_BREAK, 1.3f, 0.5f);
            return true;
        }
        return false;
    }
}
