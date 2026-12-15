package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextArea;
import dev.vlads.uphone.ui.TextField;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Notes kept on this computer, laid out like a phone's: a list with titles, and a page per note with its title and
 * text. The last changed note is on top. On the open Duo the list stands on the left and a note on the right.
 */
public class NotesApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-notes.json");
    private static final int YELLOW = 0xFFE0A100;
    private static final float LIST_Y = 72, ROW = 40, BAR_Y = Phone.H - 40;

    private static final class Note {
        String title = "", text = "";
        long time;
    }

    private final TextField title = new TextField(60);
    private final TextArea body = new TextArea(4000);
    private List<Note> notes;
    /** The note on screen, or null for the list. */
    private Note open;
    private float scroll;
    private long askedAt;

    public NotesApp() {
        super("notes");
    }

    /** The titles of the saved notes, for the search. */
    List<String> titles() {
        List<String> list = new ArrayList<>();
        for (Note n : notes()) list.add(n.title.isBlank() ? n.text.split("\n", 2)[0] : n.title);
        return list;
    }

    private List<Note> notes() {
        if (notes == null) {
            notes = new ArrayList<>();
            try {
                if (Files.exists(FILE)) {
                    for (JsonElement e : JsonParser.parseString(Files.readString(FILE)).getAsJsonArray()) {
                        Note n;
                        if (e.isJsonPrimitive()) { // written by an older version: only the text
                            String[] parts = e.getAsString().split("\n", 2);
                            n = new Note();
                            boolean cut = parts[0].length() > 60;
                            int end = cut && Character.isHighSurrogate(parts[0].charAt(59)) ? 59 : 60;
                            n.title = cut ? parts[0].substring(0, end) : parts[0];
                            n.text = cut ? e.getAsString() : parts.length > 1 ? parts[1] : "";
                            n.time = Files.getLastModifiedTime(FILE).toMillis(); // the old file kept no dates
                        } else {
                            n = new Gson().fromJson(e, Note.class);
                        }
                        if (n == null) continue;
                        if (n.title == null) n.title = "";
                        if (n.text == null) n.text = "";
                        notes.add(n);
                    }
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
        }
        return notes;
    }

    /** The note changed last as {title, text}, or null while there are none: for the home screen's widget. */
    public String[] latest() {
        for (Note n : notes()) {
            if (!n.title.isBlank() || !n.text.isBlank()) return new String[]{n.title, n.text};
        }
        return null;
    }

    private void save() {
        try {
            UPhone.write(FILE, new Gson().toJson(notes()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    /** Takes what was typed into the open note and writes it out when something changed. */
    private void keep() {
        if (open == null || (open.title.equals(title.value()) && open.text.equals(body.value()))) return;
        open.title = title.value();
        open.text = body.value();
        open.time = System.currentTimeMillis();
        notes().remove(open);
        notes().addFirst(open);
        save();
    }

    private void show(Note n) {
        open = n;
        title.set(n.title);
        body.set(n.text);
        askedAt = 0;
    }

    private void close() {
        if (open == null) return;
        keep();
        unfocus();
        // A note left empty is not kept.
        if (open.title.isBlank() && open.text.isBlank()) {
            notes().remove(open);
            save();
        }
        open = null;
    }

    private void compose() {
        close();
        Note n = new Note();
        n.time = System.currentTimeMillis();
        notes().addFirst(n);
        show(n);
        title.focus(true);
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        title.placeholder = tr("uphone.notes.title");
        body.placeholder = tr("uphone.notes.new");
    }

    @Override
    public int background() {
        return open == null || Ui.broad() ? Ui.GROUP_BG : 0xFFFFFFFF;
    }

    @Override
    public void tick() {
        keep();
    }

    @Override
    public void hidden() {
        close();
        scroll = 0;
    }

    @Override
    public void unfocus() {
        title.focus(false);
        body.focus(false);
    }

    @Override
    public boolean typing() {
        return title.focused() || body.focused();
    }

    @Override
    public boolean back() {
        if (open == null || Ui.broad()) return false; // the list is already in sight
        close();
        return true;
    }

    private static String when(long time) {
        ZonedDateTime t = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault());
        return DateTimeFormatter.ofPattern(t.toLocalDate().equals(LocalDate.now()) ? "HH:mm" : "dd.MM", Phone.locale()).format(t);
    }

    /** A square with a pencil over its corner: write a new note. */
    private static void composeMark(GuiGraphicsExtractor g, float x, float y) {
        Draw.roundRect(g, x, y + 2, 13, 13, 3, YELLOW);
        Draw.roundRect(g, x + 1.5f, y + 3.5f, 10, 10, 2, 0xFFFFFFFF);
        for (int i = 0; i < 9; i++) Draw.rect(g, x + 5 + i, y + 9 - i, 2.5f, 2.5f, YELLOW);
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (Ui.broad()) {
            int half = Phone.W / 2;
            if (open == null && !notes().isEmpty()) show(notes().getFirst()); // the right half is not left empty
            Note chosen = open;
            Ui.column(g, 0, half, () -> renderList(g, mx, my, chosen));
            Draw.rect(g, half, 0, half, Phone.H, 0xFFFFFFFF);
            Draw.rect(g, half - 0.5f, Phone.STATUS, 0.5f, Phone.H - Phone.STATUS, Ui.SEPARATOR);
            if (open != null) Ui.column(g, half, half, () -> renderNote(g, false));
        } else if (open != null) {
            renderNote(g, true);
        } else {
            renderList(g, mx, my, null);
        }
        if (!Style.android()) composeMark(g, Phone.W - 28, BAR_Y + 4);
        else if (open == null) Style.fab(g, Style.fabX(), Style.fabY());
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my, Note chosen) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        List<Note> list = notes();
        Draw.centered(g, tr("uphone.notes.count", list.size()), w / 2f, BAR_Y + 10, Ui.SECONDARY);
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.notes.empty"), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        Draw.clip(g, 0, (int) LIST_Y, w, (int) BAR_Y);
        Draw.roundRect(g, 12, LIST_Y - scroll, w - 24, list.size() * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < list.size(); i++) {
            Note n = list.get(i);
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > BAR_Y) continue;
            if (n == chosen) Draw.roundRect(g, 12, y, w - 24, ROW, 11, 0xFFFFE9A8);
            else if (Draw.inside(mx, my, 12, y, w - 24, ROW) && my < BAR_Y) Draw.roundRect(g, 12, y, w - 24, ROW, 11, Ui.TINT);
            String head = n.title.isBlank() ? tr("uphone.notes.untitled") : n.title;
            Emoji.draw(g, Emoji.fit(head, w - 48), 24, y + 8, Ui.LABEL);
            String preview = n.text.strip().replace('\n', ' ');
            String time = when(n.time == 0 ? System.currentTimeMillis() : n.time) + "  ";
            Draw.text(g, time, 24, y + 23, Ui.LABEL);
            float used = Draw.font().width(time);
            Emoji.draw(g, Emoji.fit(preview, w - 48 - used), 24 + used, y + 23, Ui.SECONDARY);
            if (i > 0) Draw.rect(g, 24, y, w - 36, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private void renderNote(GuiGraphicsExtractor g, boolean back) {
        int w = Phone.W;
        float hy = Phone.STATUS + 10;
        if (back) Draw.text(g, "< " + title(), 12, hy, YELLOW);
        if (typing()) Draw.right(g, tr("uphone.notes.done"), w - 12, hy, YELLOW);
        title.render(g, 16, 58, w - 32, Ui.LABEL, 0xFFC7C7CC);
        Draw.rect(g, 16, 72, w - 32, 0.5f, Ui.SEPARATOR);
        body.scale = dev.vlads.uphone.PhoneConfig.get().textScale / 100f;
        body.render(g, 16, 82, w - 34, BAR_Y - 90, Ui.LABEL, 0xFFC7C7CC);
        boolean sure = System.currentTimeMillis() - askedAt < 3000;
        Draw.text(g, tr(sure ? "uphone.notes.delete_sure" : "uphone.notes.delete"), 14, BAR_Y + 10, 0xFFFF3B30);
    }

    @Override
    public boolean click(double mx, double my) {
        if (Style.android() ? open == null && Style.onFab(mx, my) : Draw.inside(mx, my, Phone.W - 34, BAR_Y, 30, 26)) {
            compose();
            phone.click();
            return true;
        }
        if (Ui.broad()) {
            int half = Phone.W / 2;
            boolean[] hit = new boolean[1];
            Ui.column(half, () -> hit[0] = mx < half ? clickList(mx, my) : open != null && clickNote(mx - half, my, false));
            return hit[0];
        }
        return open != null ? clickNote(mx, my, true) : clickList(mx, my);
    }

    private boolean clickNote(double mx, double my, boolean back) {
        int w = Phone.W;
        if (my < Phone.STATUS + 26) {
            if (typing() && mx > w / 2f) unfocus(); // "Done"
            else if (back) close();
            else return false;
        } else if (Draw.inside(mx, my, 12, 52, w - 24, 20)) {
            body.focus(false);
            title.focus(true);
        } else if (body.click(mx, my)) {
            title.focus(false);
        } else if (Draw.inside(mx, my, 10, BAR_Y, 90, 28)) {
            if (System.currentTimeMillis() - askedAt < 3000) {
                unfocus();
                notes().remove(open);
                open = null;
                save();
            } else {
                askedAt = System.currentTimeMillis();
            }
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickList(double mx, double my) {
        if (my < LIST_Y || my >= BAR_Y) return false;
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i < 0 || i >= notes().size()) return false;
        Note n = notes().get(i);
        if (n != open) { // on the open Duo another note may be on the right
            close();
            show(n);
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (Ui.broad() ? mx >= Phone.W / 2f : open != null) {
            body.scroll(amount);
        } else {
            float max = Math.max(0, notes().size() * ROW - (BAR_Y - LIST_Y));
            scroll = Math.max(0, Math.min(max, scroll - (float) amount * 24));
        }
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (title.focused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            title.focus(false);
            body.focus(true);
            return true;
        }
        return title.focused() ? title.key(event) : body.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return title.focused() ? title.chr(event) : body.chr(event);
    }
}
