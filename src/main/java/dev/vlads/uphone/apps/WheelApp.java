package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A wheel that picks who goes to the mine. The friends ticked on it see the same wheel stop on the same name: the
 * winner is drawn once, here, and sent with the wheel.
 */
public class WheelApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("wheel.json");
    private static final int MAX = 8, NAME = 20, R = 68;
    private static final long SPIN_MS = 4000;
    private static final float CY = Phone.STATUS + 118, FIELD_Y = CY + R + 34, LIST_Y = FIELD_Y + 30, ROW = 19,
            SPIN_Y = Phone.H - 46;
    private static final int[] COLOURS = {0xFFE74C3C, 0xFF3498DB, 0xFF2ECC71, 0xFFF1C40F, 0xFF9B59B6, 0xFFE67E22, 0xFF1ABC9C, 0xFFEC407A};

    /** A run of one sector's colour in one row of the wheel. */
    private record Span(int x, int y, int w, int sector) {
    }

    private List<String> items;
    private final TextField field = new TextField(NAME);
    private int winner = -1;
    private long spunAt;
    /** Who spun the wheel on screen, or empty for one's own. */
    private String by = "";
    private List<Span> spans = List.of();
    private int spanCount;

    public WheelApp() {
        super("wheel");
        Peer.on("wheel", this::hear);
    }

    private List<String> items() {
        if (items == null) {
            items = new ArrayList<>();
            try {
                if (Files.exists(FILE)) {
                    String[] read = new Gson().fromJson(Files.readString(FILE), String[].class);
                    if (read != null) for (String s : read) add(s);
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
        }
        return items;
    }

    private void add(String name) {
        String s = ListData.clean(name, NAME);
        if (!s.isEmpty() && items.size() < MAX) items.add(s);
    }

    private void save() {
        try {
            UPhone.write(FILE, new Gson().toJson(items()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    private boolean spinning() {
        return System.currentTimeMillis() - spunAt < SPIN_MS;
    }

    private void spin() {
        if (spinning()) return;
        own(); // a friend's wheel on screen is never spun, or saved, as ours
        List<String> on = items();
        if (on.size() < 2) return;
        winner = ThreadLocalRandom.current().nextInt(on.size());
        spunAt = System.currentTimeMillis();
        JsonArray names = new JsonArray();
        on.forEach(names::add);
        // Those on the wheel by their nick, and who is a friend and here, watch it too.
        Pocket.friends().stream().filter(f -> Pocket.has(on, f) && Messenger.online(f)).forEach(f -> {
            JsonObject o = new JsonObject();
            o.add("items", names);
            o.addProperty("win", winner);
            Peer.send(f, "wheel", o);
        });
    }

    private void hear(String from, JsonObject o) {
        if (!Pocket.has(Pocket.friends(), from) || spinning()) return;
        List<String> got = new ArrayList<>();
        for (var e : o.getAsJsonArray("items")) {
            String s = ListData.clean(e.getAsString(), NAME);
            if (!s.isEmpty() && got.size() < MAX) got.add(s);
        }
        int win = o.get("win").getAsInt();
        if (got.size() < 2 || win < 0 || win >= got.size()) return;
        items();
        items = got; // their wheel takes the place of ours on screen; ours stays in the file
        winner = win;
        spunAt = System.currentTimeMillis();
        by = from;
        if (!Messenger.muted(from)) {
            Banner.notify(this, title(), tr("uphone.wheel.spins", PhoneConfig.nameOf(from)));
            Phone.alert(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2f, 0.6f);
        }
    }

    // ---- the screen ----

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        // A friend's spin is shown from the start when the app is opened on its news.
        if (!by.isEmpty() && System.currentTimeMillis() - spunAt < 60_000) {
            spunAt = System.currentTimeMillis();
        } else if (!by.isEmpty()) {
            by = "";
            items = null;
            winner = -1;
        }
    }

    private static List<Span> spans(int sectors) {
        List<Span> out = new ArrayList<>();
        for (int y = -R; y < R; y++) {
            int start = 0, sector = -1;
            for (int x = -R; x <= R; x++) {
                double px = x + 0.5, py = y + 0.5;
                int now = px * px + py * py > R * R ? -1
                        : (int) (((Math.atan2(px, -py) + 2 * Math.PI) % (2 * Math.PI)) / (2 * Math.PI) * sectors) % sectors;
                if (now == sector) continue;
                if (sector >= 0) out.add(new Span(start, y, x - start, sector));
                start = x;
                sector = now;
            }
        }
        return out;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        List<String> on = items();
        int n = Math.max(1, on.size());
        if (spanCount != n) {
            spans = spans(n);
            spanCount = n;
        }
        // Five turns that slow to a stop with the winner's middle under the pointer.
        float t = Math.min(1, (System.currentTimeMillis() - spunAt) / (float) SPIN_MS), eased = 1 - (1 - t) * (1 - t) * (1 - t);
        double end = winner < 0 || winner >= n ? 0 : 5 * 2 * Math.PI + 2 * Math.PI - (winner + 0.5) * 2 * Math.PI / n;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(w / 2f, CY);
        pose.rotate((float) (end * eased));
        for (Span s : spans) Draw.rect(g, s.x, s.y, s.w, 1.2f, on.size() < 2 ? Ui.TINT : COLOURS[s.sector % COLOURS.length]);
        if (on.size() >= 2) {
            for (int i = 0; i < on.size(); i++) {
                pose.pushMatrix();
                pose.rotate((float) ((i + 0.5) * 2 * Math.PI / n - Math.PI / 2));
                Draw.text(g, Draw.fit(on.get(i), R - 22), 16, -4, 0xFFFFFFFF);
                pose.popMatrix();
            }
        }
        pose.popMatrix();
        Draw.circle(g, w / 2f, CY, 7, Ui.CELL);
        for (int i = 0; i < 7; i++) Draw.rect(g, w / 2f - 6 + i, CY - R - 7 + i, 12 - 2 * i, 1, Ui.LABEL);

        boolean done = winner >= 0 && winner < on.size() && !spinning();
        String under = done ? tr("uphone.wheel.won", on.get(winner)) : by.isEmpty() ? "" : tr("uphone.wheel.spins", PhoneConfig.nameOf(by));
        Draw.centered(g, Draw.fit(under, w - 20), w / 2f, CY + R + 14, done ? Ui.BLUE : Ui.SECONDARY);

        field.placeholder = tr("uphone.wheel.add");
        Draw.roundRect(g, 12, FIELD_Y, w - 62, 24, 9, Ui.CELL);
        field.render(g, 22, FIELD_Y + 8, w - 84, Ui.LABEL, 0xFFB0B0B5);
        Pocket.button(g, mx, my, w - 44, FIELD_Y, 32, 24, "+", Ui.BLUE, 0xFFFFFFFF);
        for (int i = 0; i < on.size(); i++) {
            float x = 12 + i % 2 * (w - 20) / 2f, y = LIST_Y + i / 2 * ROW;
            Draw.roundRect(g, x, y, (w - 28) / 2f, ROW - 3, 7, Ui.CELL);
            Draw.circle(g, x + 8, y + 8, 4, COLOURS[i % COLOURS.length]);
            Draw.text(g, Draw.fit(on.get(i), (w - 28) / 2f - 28), x + 15, y + 4, Ui.LABEL);
            Draw.right(g, "✕", x + (w - 28) / 2f - 5, y + 4, Ui.SECONDARY);
        }
        // Friends not on the wheel yet, one tap each.
        float x = 12, y = LIST_Y + 4 * ROW + 6;
        for (String f : offer()) {
            float wide = Draw.font().width("+ " + f) + 12;
            if (x + wide > w - 12) break;
            Pocket.button(g, mx, my, x, y, wide, 17, "+ " + f, Ui.TINT, Ui.BLUE);
            x += wide + 5;
        }
        Pocket.button(g, mx, my, 12, SPIN_Y, w - 24, 30, tr("uphone.wheel.spin"),
                on.size() < 2 || spinning() ? 0xFFB4B4BA : Ui.BLUE, 0xFFFFFFFF);
    }

    private List<String> offer() {
        return items().size() >= MAX ? List.of() : Pocket.friends().stream().filter(f -> !Pocket.has(items(), f)).toList();
    }

    /** A change by hand ends a friend's show and brings back one's own wheel. */
    private void own() {
        if (!by.isEmpty()) {
            by = "";
            items = null;
        }
        winner = -1;
        items();
    }

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, this::touch);
    }

    private boolean touch(double mx, double my) {
        int w = Phone.W;
        field.focus(Draw.inside(mx, my, 12, FIELD_Y, w - 62, 24));
        if (field.focused()) return true;
        if (my >= SPIN_Y && my < SPIN_Y + 30) {
            spin();
        } else if (spinning()) {
            return false;
        } else if (Draw.inside(mx, my, w - 44, FIELD_Y, 32, 24)) {
            typed();
        } else if (my >= LIST_Y && my < LIST_Y + 4 * ROW) {
            int i = (int) ((my - LIST_Y) / ROW) * 2 + (mx < w / 2.0 ? 0 : 1);
            float right = 12 + i % 2 * (w - 20) / 2f + (w - 28) / 2f;
            if (i >= items().size() || mx < right - 16 || mx > right) return false;
            String gone = items().get(i);
            boolean theirs = !by.isEmpty(); // on a friend's wheel this only brings ours back
            own();
            if (!theirs && items.remove(gone)) save();
        } else if (my >= LIST_Y + 4 * ROW + 6 && my < LIST_Y + 4 * ROW + 23) {
            float x = 12;
            for (String f : offer()) {
                float wide = Draw.font().width("+ " + f) + 12;
                if (x + wide > w - 12) return false;
                if (mx >= x && mx < x + wide) {
                    own();
                    add(f);
                    save();
                    phone.click();
                    return true;
                }
                x += wide + 5;
            }
            return false;
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private void typed() {
        if (field.value().isBlank()) return;
        own();
        add(field.value());
        save();
        field.set("");
    }

    @Override
    public void unfocus() {
        field.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return field.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!field.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) typed();
        else field.key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return field.chr(event);
    }
}
