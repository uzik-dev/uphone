package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Events on real dates with a reminder at the time. An event can be shared: friends are asked in a frame between
 * phones ({@link Peer}, kind "cal": "inv" an invitation, "yes" and "no" the answers, "del" a cancellation), so the
 * relay needs no change. Nothing in a frame is trusted: only friends are heard, the id and the title are cleaned, and
 * the date must lie within a year. Kept on this computer only, in {@code uphone-calendar.json}.
 */
public class CalendarApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-calendar.json");
    private static final ZoneId ZONE = ZoneId.systemDefault();
    /** The room the tabs of the combined app take above the month. */
    private static final float TABS_H = 30;
    private static final float GRID_Y = Phone.STATUS + 46 + TABS_H, CELL_H = 21, ADD_Y = GRID_Y + 6 * CELL_H + 6, LIST_Y = ADD_Y + 32, ROW = 32;
    private static final float TITLE_Y = Phone.STATUS + 30, DATE_Y = TITLE_Y + 38, TIME_Y = DATE_Y + 36, REMIND_Y = TIME_Y + 36,
            GUEST_Y = REMIND_Y + 52, GUEST_ROW = 26, DELETE_Y = Phone.H - 44;
    private static final int GUEST_ROWS = 4;
    private static final Random RANDOM = new Random();

    /** One event. {@code owner} is empty for the player's own; otherwise the friend who asked, and {@code state} is "invited" or "yes". */
    static final class Event {
        String id = "", title = "", owner = "", state = "own";
        long at;
        int remind = 15;
        boolean fired;
        List<String> guests = new ArrayList<>();
        /** Own events: what each guest answered, "yes" or "no". */
        Map<String, String> answers = new LinkedHashMap<>();

        boolean mine() {
            return owner.isEmpty();
        }

        /** Own, or accepted: it counts for a reminder. */
        boolean active() {
            return mine() || state.equals("yes");
        }

        Event copy() {
            Event e = new Event();
            e.id = id;
            e.title = title;
            e.owner = owner;
            e.state = state;
            e.at = at;
            e.remind = remind;
            e.fired = fired;
            e.guests = new ArrayList<>(guests);
            e.answers = new LinkedHashMap<>(answers);
            return e;
        }
    }

    private final TextField title = new TextField(CalendarRules.MAX_TITLE);
    private List<Event> events;
    private YearMonth month = YearMonth.now(ZONE);
    private LocalDate selected = LocalDate.now(ZONE);
    /** The own event being written (a copy), what it replaces (null for a new one), and a friend's event being looked at. */
    private Event draft, old, viewing;
    private LocalDateTime when;
    private final Set<String> picked = new LinkedHashSet<>();
    private String error = "";
    private long askedAt;
    private float guestScroll, listScroll;
    private int ticks;

    public CalendarApp() {
        super("calendar");
        Peer.on("cal", this::hear);
    }

    // ---- what is kept ----

    private List<Event> events() {
        if (events == null) {
            events = new ArrayList<>();
            try {
                if (Files.exists(FILE)) {
                    List<Event> read = new Gson().fromJson(Files.readString(FILE), new TypeToken<List<Event>>() {
                    }.getType());
                    if (read != null) {
                        for (Event e : read) {
                            if (e == null || !CalendarRules.id(e.id) || e.title == null || e.owner == null || e.state == null) continue;
                            if (e.guests == null) e.guests = new ArrayList<>();
                            if (e.answers == null) e.answers = new LinkedHashMap<>();
                            e.title = CalendarRules.title(e.title);
                            e.remind = CalendarRules.remind(e.remind);
                            events.add(e);
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
        }
        return events;
    }

    private void save() {
        try {
            UPhone.write(FILE, new Gson().toJson(events()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    boolean hasData() {
        return !events().isEmpty();
    }

    private Event find(String owner, String id) {
        for (Event e : events()) if (e.id.equals(id) && e.owner.equalsIgnoreCase(owner)) return e;
        return null;
    }

    private static String clock(LocalTime t) {
        if (PhoneConfig.get().clock24h) return String.format(Locale.ROOT, "%02d:%02d", t.getHour(), t.getMinute());
        int h = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
        return String.format(Locale.ROOT, "%d:%02d %s", h, t.getMinute(), t.getHour() < 12 ? "am" : "pm");
    }

    private static String monthName(int month, boolean of) {
        String[] names = tr(of ? "uphone.calendar.months_of" : "uphone.calendar.months").split(",");
        return month >= 1 && month <= names.length ? names[month - 1] : "";
    }

    private static String dateName(LocalDate d) {
        return d.getDayOfMonth() + " " + monthName(d.getMonthValue(), true) + " " + d.getYear();
    }

    // ---- the line between phones ----

    private static JsonObject frame(String word, String id) {
        JsonObject o = new JsonObject();
        o.addProperty("a", word);
        o.addProperty("id", id);
        return o;
    }

    private static JsonObject invitation(Event e) {
        JsonObject o = frame("inv", e.id);
        o.addProperty("t", e.title);
        o.addProperty("at", e.at);
        return o;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private void hear(String from, JsonObject o) {
        if (!Pocket.has(Pocket.friends(), from)) return;
        String word = str(o, "a"), id = str(o, "id");
        if (!CalendarRules.id(id)) return;
        long now = System.currentTimeMillis();
        switch (word) {
            case "inv" -> {
                String text = CalendarRules.title(str(o, "t"));
                long at = o.has("at") && o.get("at").isJsonPrimitive() ? o.get("at").getAsLong() : 0;
                if (text.isEmpty() || !CalendarRules.fits(at, now)) return;
                Event known = find(from, id);
                if (known == null && (!Home.has(this) || events().size() >= CalendarRules.MAX_EVENTS)) {
                    Peer.send(from, "cal", frame("no", id)); // not asked again: the sender sees a refusal
                    return;
                }
                if (known != null) { // the same event changed by its owner
                    boolean later = known.at != at;
                    known.title = text;
                    known.at = at;
                    if (later) known.fired = false;
                    save();
                    return;
                }
                Event e = new Event();
                e.id = id;
                e.title = text;
                e.at = at;
                e.owner = from;
                e.state = "invited";
                events().addFirst(e);
                save();
                if (!Messenger.muted(from)) {
                    Banner.notify(this, title(), tr("uphone.calendar.invited", PhoneConfig.nameOf(from), text));
                    Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.7f, 0.8f);
                }
            }
            case "yes", "no" -> {
                Event e = find("", id);
                String guest = e == null ? null : e.guests.stream().filter(from::equalsIgnoreCase).findFirst().orElse(null);
                if (guest == null) return;
                e.answers.put(guest, word);
                save();
                if (!Messenger.muted(from)) {
                    Banner.notify(this, title(), tr(word.equals("yes") ? "uphone.calendar.answer_yes" : "uphone.calendar.answer_no",
                            PhoneConfig.nameOf(from), e.title));
                }
            }
            case "del" -> {
                Event e = find(from, id);
                if (e == null) return;
                events().remove(e);
                if (viewing == e) close();
                save();
                Banner.notify(this, title(), tr("uphone.calendar.cancelled", PhoneConfig.nameOf(from), e.title));
            }
            default -> {
            }
        }
    }

    // ---- reminders ----

    @Override
    public int badge() {
        int n = 0;
        for (Event e : events()) if (e.state.equals("invited")) n++;
        return n;
    }

    @Override
    public void backgroundTick() {
        if (++ticks % 20 != 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || events == null && !Files.exists(FILE)) return;
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (Event e : events()) {
            if (!e.active()) continue;
            if (CalendarRules.missed(e.at, e.remind, e.fired, now)) {
                e.fired = true;
                changed = true;
            } else if (CalendarRules.due(e.at, e.remind, e.fired, now) && PhoneConfig.get().notifications) {
                e.fired = true;
                changed = true;
                String when = clock(CalendarRules.time(e.at, ZONE).toLocalTime());
                Banner.notify(this, title(), e.remind == 0 ? tr("uphone.calendar.now", e.title) : tr("uphone.calendar.soon", e.title, when));
                Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.6f, 0.9f);
            }
        }
        if (changed) save();
    }

    /** Milliseconds to the nearest own or accepted event if it is within a quarter of an hour, else -1: for the island. */
    public long soonIn() {
        if (events == null && !Files.exists(FILE)) return -1;
        long now = System.currentTimeMillis(), best = -1;
        for (Event e : events()) {
            long left = e.at - now;
            if (e.active() && left > 0 && left <= 15 * CalendarRules.MINUTE && (best < 0 || left < best)) best = left;
        }
        return best;
    }

    // ---- pages ----

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        title.placeholder = tr("uphone.calendar.title_hint");
        selected = LocalDate.now(ZONE);
        month = YearMonth.from(selected);
        listScroll = 0;
    }

    @Override
    public void hidden() {
        close();
    }

    private void close() {
        unfocus();
        draft = old = viewing = null;
        error = "";
        guestScroll = 0;
    }

    @Override
    public boolean back() {
        if (draft == null && viewing == null) return false;
        close();
        return true;
    }

    @Override
    public void unfocus() {
        title.focus(false);
    }

    @Override
    public boolean typing() {
        return title.focused();
    }

    private void create() {
        if (events().size() >= CalendarRules.MAX_EVENTS) {
            error = "uphone.calendar.full";
            return;
        }
        old = null;
        draft = new Event();
        draft.id = CalendarRules.newId(RANDOM);
        LocalTime now = LocalTime.now(ZONE);
        when = selected.equals(LocalDate.now(ZONE)) ? selected.atTime(Math.min(23, now.getHour() + 1), 0) : selected.atTime(12, 0);
        picked.clear();
        title.set("");
        error = "";
        guestScroll = 0;
        askedAt = 0;
        title.focus(true);
    }

    private void edit(Event e) {
        if (!e.mine()) {
            viewing = e;
            error = "";
            return;
        }
        old = e;
        draft = e.copy();
        when = CalendarRules.time(e.at, ZONE);
        picked.clear();
        picked.addAll(e.guests);
        title.set(e.title);
        error = "";
        guestScroll = 0;
        askedAt = 0;
        unfocus();
    }

    private void keep() {
        String text = CalendarRules.title(title.value());
        long at = CalendarRules.epoch(when, ZONE), now = System.currentTimeMillis();
        if (text.isEmpty()) {
            error = "uphone.calendar.no_title";
            return;
        }
        if (!CalendarRules.fits(at, now)) {
            error = "uphone.calendar.bad_date";
            return;
        }
        boolean moved = old == null || old.at != at;
        draft.title = text;
        draft.at = at;
        draft.fired = !moved && old.remind == draft.remind && old.fired;
        List<String> removed = old == null ? List.of() : old.guests.stream().filter(g -> !Pocket.has(List.copyOf(picked), g)).toList();
        draft.guests = new ArrayList<>(picked);
        draft.answers.keySet().removeIf(g -> moved || !Pocket.has(draft.guests, g));
        int i = old == null ? -1 : events().indexOf(old);
        if (i < 0) events().addFirst(draft);
        else events().set(i, draft);
        save();
        if (!removed.isEmpty()) Peer.sendAll(removed, "cal", frame("del", draft.id));
        if (!draft.guests.isEmpty()) Peer.sendAll(draft.guests, "cal", invitation(draft));
        close();
    }

    private void answer(boolean yes) {
        Event e = viewing;
        if (e == null) return;
        Peer.send(e.owner, "cal", frame(yes ? "yes" : "no", e.id));
        if (yes) {
            e.state = "yes";
        } else {
            events().remove(e);
        }
        save();
        close();
    }

    private void remove() {
        Event e = old;
        if (e == null) return;
        if (!e.guests.isEmpty()) Peer.sendAll(e.guests, "cal", frame("del", e.id));
        events().remove(e);
        save();
        close();
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, draft != null ? this::renderEdit : viewing != null ? this::renderView : this::renderMonth);
    }

    private List<Event> on(LocalDate day) {
        return events().stream().filter(e -> CalendarRules.time(e.at, ZONE).toLocalDate().equals(day))
                .filter(e -> !e.mine() || e.state.equals("own"))
                .sorted(Comparator.comparingLong((Event e) -> e.at)).toList();
    }

    private boolean busy(LocalDate day) {
        for (Event e : events()) if (CalendarRules.time(e.at, ZONE).toLocalDate().equals(day)) return true;
        return false;
    }

    private void renderMonth(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL); // the tabs of the combined app
        float hy = Phone.STATUS + 12 + TABS_H;
        Draw.text(g, "<", 18, hy, Ui.BLUE);
        Draw.right(g, ">", w - 18, hy, Ui.BLUE);
        Draw.centered(g, Draw.fit(monthName(month.getMonthValue(), false) + " " + month.getYear(), w - 80), w / 2f, hy, Ui.LABEL);
        String[] names = tr("uphone.calendar.days").split(",");
        float cw = (w - 24) / 7f;
        LocalDate today = LocalDate.now(ZONE);
        for (int i = 0; i < 7 && i < names.length; i++) Draw.centered(g, names[i], 12 + cw * (i + 0.5f), GRID_Y - 12, Ui.SECONDARY);
        int first = CalendarRules.firstColumn(month.getYear(), month.getMonthValue());
        for (int d = 1; d <= month.lengthOfMonth(); d++) {
            int at = first + d - 1;
            float cx = 12 + cw * (at % 7 + 0.5f), cy = GRID_Y + (at / 7) * CELL_H + CELL_H / 2f;
            LocalDate day = month.atDay(d);
            boolean isToday = day.equals(today);
            if (isToday) Draw.circle(g, cx, cy, 9, Ui.BLUE);
            else if (day.equals(selected)) Draw.circle(g, cx, cy, 9, Ui.TINT);
            Draw.centered(g, String.valueOf(d), cx, cy - 4, isToday ? 0xFFFFFFFF : at % 7 >= 5 ? Ui.SECONDARY : Ui.LABEL);
            if (busy(day)) Draw.circle(g, cx, cy + 8, 1.5f, isToday ? 0xFFFFFFFF : Ui.BLUE);
        }
        Pocket.button(g, mx, my, 12, ADD_Y, w - 24, 26, tr("uphone.calendar.new") + " · " + selected.getDayOfMonth() + " "
                + monthName(selected.getMonthValue(), true), Ui.BLUE, 0xFFFFFFFF);
        if (!error.isEmpty()) Draw.centered(g, Draw.fit(tr(error), w - 24), w / 2f, ADD_Y + 28, 0xFFD70015);
        List<Event> list = on(selected);
        if (list.isEmpty()) {
            Pocket.wrap(g, tr("uphone.calendar.empty"), w / 2f, LIST_Y + 14, w - 40, Ui.SECONDARY, true);
            return;
        }
        Draw.clip(g, 0, (int) LIST_Y, w, Phone.H - 14);
        Draw.roundRect(g, 12, LIST_Y - listScroll, w - 24, list.size() * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < list.size(); i++) {
            Event e = list.get(i);
            float y = LIST_Y + i * ROW - listScroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            String when = clock(CalendarRules.time(e.at, ZONE).toLocalTime());
            Draw.text(g, when, 22, y + 6, e.active() ? Ui.BLUE : 0xFFFF9500);
            Draw.text(g, Draw.fit(e.title, w - 100), 22, y + 18, Ui.LABEL);
            String note = e.state.equals("invited") ? tr("uphone.calendar.pending") : !e.mine() ? PhoneConfig.nameOf(e.owner)
                    : e.guests.isEmpty() ? "" : tr("uphone.calendar.n_guests", e.guests.size());
            if (!note.isEmpty()) Draw.right(g, Draw.fit(note, 70), w - 20, y + 6, e.state.equals("invited") ? 0xFFFF9500 : Ui.SECONDARY);
            if (i > 0) Draw.rect(g, 22, y, w - 34, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private void stepper(GuiGraphicsExtractor g, double mx, double my, float x, float y, float width, String text) {
        Pocket.button(g, mx, my, x, y, 24, 24, "-", Ui.TINT, Ui.LABEL);
        Draw.centered(g, Draw.fit(text, width - 56), x + width / 2, y + 8, Ui.LABEL);
        Pocket.button(g, mx, my, x + width - 24, y, 24, 24, "+", Ui.TINT, Ui.LABEL);
    }

    private void renderEdit(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.calendar.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.right(g, tr("uphone.calendar.save"), w - 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.roundRect(g, 12, TITLE_Y, w - 24, 26, Ui.RADIUS, Ui.CELL);
        title.render(g, 20, TITLE_Y + 9, w - 40, Ui.LABEL, 0xFF9A9AA0);
        stepper(g, mx, my, 12, DATE_Y, w - 24, dateName(when.toLocalDate()));
        float half = (w - 36) / 2f;
        stepper(g, mx, my, 12, TIME_Y, half, String.format(Locale.ROOT, "%02d", when.getHour()));
        stepper(g, mx, my, 24 + half, TIME_Y, half, String.format(Locale.ROOT, "%02d", when.getMinute()));
        Draw.text(g, tr("uphone.calendar.remind"), 16, REMIND_Y - 1, Ui.SECONDARY);
        Pocket.button(g, mx, my, 12, REMIND_Y + 12, w - 24, 26, tr("uphone.calendar.remind." + CalendarRules.remind(draft.remind)),
                Ui.CELL, Ui.BLUE);
        Draw.text(g, tr("uphone.calendar.invite"), 16, GUEST_Y - 12, Ui.SECONDARY);
        List<String> friends = Pocket.friends();
        if (friends.isEmpty() || !Relay.tables()) {
            Pocket.wrap(g, tr(friends.isEmpty() ? "uphone.calendar.no_friends" : "uphone.settings.offline"), w / 2f, GUEST_Y + 8, w - 40,
                    Ui.SECONDARY, true);
        } else {
            Draw.clip(g, 0, (int) GUEST_Y, w, (int) (GUEST_Y + GUEST_ROWS * GUEST_ROW));
            Draw.roundRect(g, 12, GUEST_Y, w - 24, GUEST_ROWS * GUEST_ROW, Ui.RADIUS, Ui.CELL);
            for (int i = 0; i < friends.size(); i++) {
                float y = GUEST_Y + i * GUEST_ROW - guestScroll;
                if (y < GUEST_Y - GUEST_ROW || y > GUEST_Y + GUEST_ROWS * GUEST_ROW) continue;
                String nick = friends.get(i);
                boolean on = Pocket.has(List.copyOf(picked), nick);
                Draw.circle(g, 26, y + 13, 6, on ? Ui.BLUE : Ui.TINT);
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), w - 110), 38, y + 9, Ui.LABEL);
                String said = old == null ? null : old.answers.get(nick);
                if (on && said != null) Draw.right(g, tr(said.equals("yes") ? "uphone.calendar.yes" : "uphone.calendar.no"), w - 20, y + 9,
                        said.equals("yes") ? 0xFF34C759 : 0xFFFF3B30);
                else if (on && old != null && Pocket.has(old.guests, nick)) Draw.right(g, tr("uphone.calendar.wait"), w - 20, y + 9, Ui.SECONDARY);
                if (i > 0) Draw.rect(g, 22, y, w - 34, 0.5f, Ui.SEPARATOR);
            }
            g.disableScissor();
        }
        if (!error.isEmpty()) Pocket.wrap(g, tr(error), w / 2f, GUEST_Y + GUEST_ROWS * GUEST_ROW + 8, w - 32, 0xFFD70015, true);
        if (old != null) {
            boolean sure = System.currentTimeMillis() - askedAt < 3000;
            Pocket.button(g, mx, my, 12, DELETE_Y, w - 24, 28, tr(sure ? "uphone.calendar.delete_sure" : "uphone.calendar.delete"), Ui.CELL,
                    0xFFFF3B30);
        }
    }

    private void renderView(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Event e = viewing;
        Draw.text(g, "< " + tr("uphone.calendar.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.roundRect(g, 12, TITLE_Y, w - 24, 96, 14, Ui.CELL);
        float y = Pocket.wrap(g, e.title, w / 2f, TITLE_Y + 12, w - 44, Ui.LABEL, true) + 6;
        LocalDateTime at = CalendarRules.time(e.at, ZONE);
        Draw.centered(g, Draw.fit(dateName(at.toLocalDate()) + " · " + clock(at.toLocalTime()), w - 40), w / 2f, y, Ui.SECONDARY);
        Draw.centered(g, Draw.fit(tr("uphone.calendar.from", PhoneConfig.nameOf(e.owner)), w - 40), w / 2f, y + 14, Ui.SECONDARY);
        Draw.text(g, tr("uphone.calendar.remind"), 16, REMIND_Y + 40, Ui.SECONDARY);
        Pocket.button(g, mx, my, 12, REMIND_Y + 52, w - 24, 26, tr("uphone.calendar.remind." + CalendarRules.remind(e.remind)), Ui.CELL, Ui.BLUE);
        float by = REMIND_Y + 92;
        if (e.state.equals("invited")) {
            float half = (w - 30) / 2f;
            Pocket.button(g, mx, my, 12, by, half, 30, tr("uphone.calendar.accept"), 0xFF34C759, 0xFFFFFFFF);
            Pocket.button(g, mx, my, 18 + half, by, half, 30, tr("uphone.calendar.decline"), 0xFFFF3B30, 0xFFFFFFFF);
        } else {
            Pocket.button(g, mx, my, 12, by, w - 24, 30, tr("uphone.calendar.leave"), 0xFFFF3B30, 0xFFFFFFFF);
        }
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, draft != null ? this::clickEdit : viewing != null ? this::clickView : this::clickMonth);
    }

    private boolean clickMonth(double mx, double my) {
        int w = Phone.W;
        error = "";
        if (my >= Phone.STATUS + TABS_H + 6 && my < Phone.STATUS + TABS_H + 34) {
            if (mx < w / 3.0) month = month.minusMonths(1);
            else if (mx > w * 2 / 3.0) month = month.plusMonths(1);
            else month = YearMonth.now(ZONE);
            listScroll = 0;
        } else if (my >= GRID_Y && my < GRID_Y + 6 * CELL_H && mx >= 12 && mx < w - 12) {
            int at = (int) ((my - GRID_Y) / CELL_H) * 7 + (int) ((mx - 12) / ((w - 24) / 7f)) - CalendarRules.firstColumn(month.getYear(),
                    month.getMonthValue()) + 1;
            if (at < 1 || at > month.lengthOfMonth()) return false;
            selected = month.atDay(at);
            listScroll = 0;
        } else if (my >= ADD_Y && my < ADD_Y + 26) {
            create();
        } else if (my >= LIST_Y && my < Phone.H - 14) {
            List<Event> list = on(selected);
            int i = (int) ((my - LIST_Y + listScroll) / ROW);
            if (i < 0 || i >= list.size()) return false;
            edit(list.get(i));
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickEdit(double mx, double my) {
        int w = Phone.W;
        unfocus();
        float half = (w - 36) / 2f;
        if (my < Phone.STATUS + 24) {
            if (mx > w / 2f) keep();
            else close();
        } else if (my >= TITLE_Y && my < TITLE_Y + 26) {
            title.focus(true);
        } else if (my >= DATE_Y && my < DATE_Y + 24) {
            if (mx < 36) when = when.minusDays(1);
            else if (mx >= w - 36) when = when.plusDays(1);
            else return false;
        } else if (my >= TIME_Y && my < TIME_Y + 24) {
            if (mx < 36) when = when.minusHours(1);
            else if (mx >= 12 + half - 24 && mx < 12 + half) when = when.plusHours(1);
            else if (mx >= 24 + half && mx < 24 + half + 24) when = when.minusMinutes(5);
            else if (mx >= w - 36) when = when.plusMinutes(5);
            else return false;
        } else if (my >= REMIND_Y + 12 && my < REMIND_Y + 38) {
            draft.remind = CalendarRules.nextRemind(draft.remind);
        } else if (my >= GUEST_Y && my < GUEST_Y + GUEST_ROWS * GUEST_ROW && Relay.tables()) {
            List<String> friends = Pocket.friends();
            int i = (int) ((my - GUEST_Y + guestScroll) / GUEST_ROW);
            if (i < 0 || i >= friends.size()) return false;
            String nick = friends.get(i);
            if (Pocket.has(List.copyOf(picked), nick)) picked.removeIf(nick::equalsIgnoreCase);
            else if (picked.size() < CalendarRules.MAX_GUESTS) picked.add(nick);
        } else if (old != null && my >= DELETE_Y && my < DELETE_Y + 28) {
            if (System.currentTimeMillis() - askedAt < 3000) remove();
            else askedAt = System.currentTimeMillis();
        } else {
            return false;
        }
        error = "";
        phone.click();
        return true;
    }

    private boolean clickView(double mx, double my) {
        int w = Phone.W;
        float by = REMIND_Y + 92;
        if (my < Phone.STATUS + 24) {
            close();
        } else if (my >= REMIND_Y + 52 && my < REMIND_Y + 78) {
            viewing.remind = CalendarRules.nextRemind(viewing.remind);
            viewing.fired = false;
            save();
        } else if (my >= by && my < by + 30) {
            // Asked: the left button goes, the right one does not. Already going: the one button leaves.
            answer(viewing.state.equals("invited") && mx < w / 2.0);
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (draft != null) {
            float max = Math.max(0, Pocket.friends().size() * GUEST_ROW - GUEST_ROWS * GUEST_ROW);
            guestScroll = Math.max(0, Math.min(max, guestScroll - (float) amount * 22));
            return true;
        }
        if (viewing != null) return false;
        float max = Math.max(0, on(selected).size() * ROW - (Phone.H - 14 - LIST_Y));
        listScroll = Math.max(0, Math.min(max, listScroll - (float) amount * 22));
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!title.focused()) return false;
        boolean enter = event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER;
        if (enter) title.focus(false);
        return enter || title.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return title.focused() && title.chr(event);
    }
}
