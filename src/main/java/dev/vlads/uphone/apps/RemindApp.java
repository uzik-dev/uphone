package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneInputScreen;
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
import java.util.Comparator;
import java.util.List;

/**
 * Notes tied to places: coming near one, in the same world and dimension, shows it once, with a sound and a banner.
 * Kept on this computer only.
 */
public class RemindApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-remind.json");
    private static final int MAX = 100;
    private static final int[] RADII = {5, 10, 25, 50, 100};
    private static final String[] DIMS = {"overworld", "the_nether", "the_end"};
    private static final float ADD_Y = 68, LIST_Y = 102, ROW = 44;
    private static final float TEXT_Y = 54, XYZ_Y = 96, DIM_Y = 128, RADIUS_Y = 170, ON_Y = 204, DELETE_Y = 240;

    private final TextField text = new TextField(Reminder.MAX_TEXT);
    private final TextField[] at = {new TextField(9), new TextField(9), new TextField(9)};
    private List<Reminder> reminders;
    /** The one being written (a copy), or null for the list; {@code old} is what it replaces, null for a new one. */
    private Reminder draft, old;
    private String error = "";
    private float scroll;
    private long askedAt, firedAt;
    /** What has fired and has not been seen in the app yet; and, while it is open, which of those lead the list. */
    private final List<Reminder> unseen = new ArrayList<>(), fresh = new ArrayList<>();
    private int ticks;

    public RemindApp() {
        super("remind");
    }

    private List<Reminder> reminders() {
        if (reminders == null) {
            reminders = new ArrayList<>();
            try {
                if (Files.exists(FILE)) {
                    List<Reminder> read = new Gson().fromJson(Files.readString(FILE), new TypeToken<List<Reminder>>() {
                    }.getType());
                    if (read != null) {
                        for (Reminder r : read) {
                            if (r != null && r.text != null && r.world != null && r.dim != null) reminders.add(r);
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
        }
        return reminders;
    }

    private void save() {
        try {
            UPhone.write(FILE, new Gson().toJson(reminders()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    boolean hasData() {
        return !reminders().isEmpty();
    }

    // ---- watching ----

    @Override
    public void backgroundTick() {
        if (++ticks % 10 != 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isDeadOrDying()) return;
        // Behind another screen the banner would not be seen: the note waits for it to close.
        boolean seen = mc.gui.screen() == null || mc.gui.screen() instanceof PhoneInputScreen;
        String world = Deaths.world(), dim = Pocket.dimension();
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (Reminder r : reminders()) {
            if (!r.here(world, dim)) continue;
            boolean armed = r.armed;
            // One banner at a time: the next due one waits until this one has gone. With notifications off it stays
            // armed, or it would be used up without a sign.
            if (r.due(r.distance(mc.player.getX(), mc.player.getY(), mc.player.getZ())) && seen && now - firedAt > 5000
                    && PhoneConfig.get().notifications) {
                r.armed = false;
                firedAt = now;
                unseen.add(r);
                Banner.notify(this, title(), r.text);
                Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.7f, 0.8f);
            }
            changed |= armed != r.armed;
        }
        if (changed) save();
    }

    // ---- pages ----

    @Override
    public void open(Phone phone) {
        super.open(phone);
        text.placeholder = tr("uphone.remind.text");
        for (int i = 0; i < 3; i++) at[i].placeholder = i == 1 ? "-" : "0";
        // What fired since the last look: a single note is shown whole, several lead the list.
        unseen.retainAll(reminders());
        fresh.clear();
        fresh.addAll(unseen.stream().distinct().toList());
        unseen.clear();
        if (fresh.size() == 1) edit(fresh.getFirst());
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void hidden() {
        close();
        scroll = 0;
    }

    private void close() {
        unfocus();
        draft = old = null;
        error = "";
    }

    @Override
    public boolean back() {
        if (draft == null) return false;
        close();
        return true;
    }

    @Override
    public void unfocus() {
        text.focus(false);
        for (TextField f : at) f.focus(false);
    }

    @Override
    public boolean typing() {
        return text.focused() || at[0].focused() || at[1].focused() || at[2].focused();
    }

    private void edit(Reminder r) {
        old = r;
        draft = new Reminder();
        draft.text = r.text;
        draft.world = r.world;
        draft.dim = r.dim;
        draft.x = r.x;
        draft.y = r.y;
        draft.z = r.z;
        draft.radius = r.radius;
        draft.noY = r.noY;
        draft.on = r.on;
        fill(String.valueOf(r.x), r.noY ? "" : String.valueOf(r.y), String.valueOf(r.z));
    }

    /** A new one: where the player stands, or with the coordinates to be typed. */
    private void create(boolean here) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        old = null;
        draft = new Reminder();
        draft.world = Deaths.world();
        draft.dim = Pocket.dimension();
        draft.text = "";
        if (here) fill(String.valueOf(mc.player.getBlockX()), String.valueOf(mc.player.getBlockY()), String.valueOf(mc.player.getBlockZ()));
        else fill("", "", "");
        text.focus(true);
    }

    private void fill(String x, String y, String z) {
        text.set(draft.text);
        at[0].set(x);
        at[1].set(y);
        at[2].set(z);
        error = "";
        askedAt = 0;
        unfocus();
    }

    private static Integer number(String s) {
        try {
            int v = Integer.parseInt(s.strip());
            return Math.abs(v) <= Reminder.MAX_COORD ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void keep() {
        Integer x = number(at[0].value()), y = number(at[1].value()), z = number(at[2].value());
        boolean noY = at[1].value().isBlank();
        if (text.value().isBlank()) error = "uphone.remind.no_text";
        else if (x == null || z == null || y == null && !noY) error = "uphone.remind.bad_coords";
        else if (old == null && reminders().size() >= MAX) error = "uphone.remind.full";
        else {
            draft.text = text.value().strip();
            draft.x = x;
            draft.y = noY ? 0 : y;
            draft.z = z;
            draft.noY = noY;
            arm(draft);
            int i = old == null ? -1 : reminders().indexOf(old);
            if (i < 0) reminders().addFirst(draft);
            else reminders().set(i, draft);
            save();
            close();
        }
    }

    /** Standing on the spot already, it waits for the next visit. */
    private static void arm(Reminder r) {
        var player = Minecraft.getInstance().player;
        r.armed = player == null || !r.here(Deaths.world(), Pocket.dimension())
                || r.distance(player.getX(), player.getY(), player.getZ()) > r.radius;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, draft == null ? this::renderList : this::renderEdit);
    }

    /** Those that have just fired, then those of this world and dimension. */
    private List<Reminder> rows() {
        String world = Deaths.world(), dim = Pocket.dimension();
        return reminders().stream()
                .sorted(Comparator.comparingInt((Reminder r) -> fresh.contains(r) ? 0 : r.here(world, dim) ? 1 : 2)).toList();
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, Draw.fit(title(), (w - 24) / 2f), Ui.LABEL);
        float bw = (w - 32) / 2f;
        Pocket.button(g, mx, my, 12, ADD_Y, bw, 26, tr("uphone.remind.here"), Ui.BLUE, 0xFFFFFFFF);
        Pocket.button(g, mx, my, 20 + bw, ADD_Y, bw, 26, tr("uphone.remind.typed"), Ui.CELL, Ui.BLUE);
        List<Reminder> list = rows();
        if (list.isEmpty()) {
            Pocket.wrap(g, tr("uphone.remind.empty"), w / 2f, 170, w - 40, Ui.SECONDARY, true);
            return;
        }
        var player = Minecraft.getInstance().player;
        String world = Deaths.world(), dim = Pocket.dimension();
        Draw.clip(g, 0, (int) LIST_Y, w, Phone.H - 14);
        Draw.roundRect(g, 12, LIST_Y - scroll, w - 24, list.size() * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < list.size(); i++) {
            Reminder r = list.get(i);
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            Emoji.draw(g, Emoji.fit(r.text, w - 88), 22, y + 8, r.on ? Ui.LABEL : Ui.SECONDARY);
            String sub = r.here(world, dim) && player != null
                    ? tr("uphone.places.distance", Math.round(r.distance(player.getX(), player.getY(), player.getZ())))
                    : !r.world.equals(world) ? tr("uphone.remind.other_world") : Pocket.dimensionName(r.dim);
            Draw.text(g, Draw.fit(r.x + " " + (r.noY ? "~" : r.y) + " " + r.z + " · " + sub, w - 88), 22, y + 24, Ui.SECONDARY);
            Ui.toggle(g, w - 58, y + 12, r.on);
            if (fresh.contains(r)) Draw.circle(g, 17, y + 12, 2.5f, Ui.BLUE);
            if (i > 0) Draw.rect(g, 22, y, w - 34, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private void renderEdit(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.remind.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.right(g, tr("uphone.remind.save"), w - 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.roundRect(g, 12, TEXT_Y, w - 24, 26, Ui.RADIUS, Ui.CELL);
        text.render(g, 20, TEXT_Y + 9, w - 40, Ui.LABEL, 0xFF9A9AA0);
        float fw = (w - 36) / 3f;
        String[] names = {"X", "Y", "Z"};
        for (int i = 0; i < 3; i++) {
            float x = 12 + i * (fw + 6);
            Draw.text(g, names[i], x + 4, XYZ_Y - 11, Ui.SECONDARY);
            Draw.roundRect(g, x, XYZ_Y, fw, 22, 8, Ui.CELL);
            at[i].render(g, x + 6, XYZ_Y + 7, fw - 10, Ui.LABEL, 0xFFC7C7CC);
        }
        float dw = (w - 36) / 3f;
        for (int i = 0; i < 3; i++) {
            chip(g, 12 + i * (dw + 6), DIM_Y, dw, Pocket.dimensionName(DIMS[i]), draft.dim.equals(DIMS[i]));
        }
        Draw.text(g, tr("uphone.remind.radius"), 16, RADIUS_Y - 12, Ui.SECONDARY);
        float rw = (w - 24 - 4 * 4) / 5f;
        for (int i = 0; i < RADII.length; i++) {
            chip(g, 12 + i * (rw + 4), RADIUS_Y, rw, String.valueOf(RADII[i]), draft.radius == RADII[i]);
        }
        Draw.roundRect(g, 12, ON_Y, w - 24, 28, Ui.RADIUS, Ui.CELL);
        Draw.text(g, tr("uphone.remind.on"), 22, ON_Y + 10, Ui.LABEL);
        Ui.toggle(g, w - 54, ON_Y + 4, draft.on);
        if (old != null) {
            boolean sure = System.currentTimeMillis() - askedAt < 3000;
            Pocket.button(g, mx, my, 12, DELETE_Y, w - 24, 28,
                    tr(sure ? "uphone.remind.delete_sure" : "uphone.remind.delete"), Ui.CELL, 0xFFFF3B30);
        }
        float y = 278;
        if (!error.isEmpty()) y = Pocket.wrap(g, tr(error), w / 2f, y, w - 32, 0xFFD70015, true) + 6;
        // The field shows only the end of a long note: here is all of it.
        Pocket.wrap(g, text.value(), 16, y, w - 32, Ui.LABEL, false);
    }

    private static void chip(GuiGraphicsExtractor g, float x, float y, float w, String label, boolean on) {
        Draw.roundRect(g, x, y, w, 22, 8, on ? Ui.BLUE : Ui.CELL);
        Draw.centered(g, Draw.fit(label, w - 4), x + w / 2, y + 7, on ? 0xFFFFFFFF : Ui.LABEL);
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, draft == null ? this::clickList : this::clickEdit);
    }

    private boolean clickList(double mx, double my) {
        int w = Phone.W;
        if (my >= ADD_Y && my < ADD_Y + 26) {
            create(mx < w / 2f);
        } else if (my >= LIST_Y && my < Phone.H - 14) {
            List<Reminder> list = rows();
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (i >= list.size()) return false;
            Reminder r = list.get(i);
            if (mx >= w - 64) {
                r.on = !r.on;
                if (r.on) arm(r);
                save();
            } else {
                edit(r);
            }
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickEdit(double mx, double my) {
        int w = Phone.W;
        float fw = (w - 36) / 3f;
        unfocus();
        if (my < Phone.STATUS + 24) {
            if (mx > w / 2f) keep();
            else close();
        } else if (my >= TEXT_Y && my < TEXT_Y + 26) {
            text.focus(true);
        } else if (my >= XYZ_Y && my < XYZ_Y + 22) {
            at[Math.max(0, Math.min(2, (int) ((mx - 12) / (fw + 6))))].focus(true);
        } else if (my >= DIM_Y && my < DIM_Y + 22) {
            draft.dim = DIMS[Math.max(0, Math.min(2, (int) ((mx - 12) / (fw + 6))))];
        } else if (my >= RADIUS_Y && my < RADIUS_Y + 22) {
            draft.radius = RADII[Math.max(0, Math.min(RADII.length - 1, (int) ((mx - 12) / ((w - 40) / 5f + 4))))];
        } else if (my >= ON_Y && my < ON_Y + 28) {
            draft.on = !draft.on;
        } else if (old != null && my >= DELETE_Y && my < DELETE_Y + 28) {
            if (System.currentTimeMillis() - askedAt < 3000) {
                reminders().remove(old);
                save();
                close();
            } else {
                askedAt = System.currentTimeMillis();
            }
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (draft != null) return false;
        float max = Math.max(0, reminders().size() * ROW - (Phone.H - 14 - LIST_Y));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 22));
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        boolean enter = event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER;
        if (text.focused()) {
            if (enter) text.focus(false);
            return enter || text.key(event);
        }
        for (int i = 0; i < 3; i++) {
            if (!at[i].focused()) continue;
            if (!enter && event.key() != InputConstants.KEY_TAB) return at[i].key(event);
            at[i].focus(false);
            if (i < 2) at[i + 1].focus(true);
        }
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (text.focused()) return text.chr(event);
        for (TextField f : at) if (f.focused()) return f.chr(event);
        return false;
    }
}
