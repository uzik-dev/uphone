package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Voice;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Records up to half a minute (the relay's limit for a voice message), plays it back, and sends it to a chat as a voice
 * message. It uses the same microphone and speaker as the Messages ({@link Voice}), so only one of them records at a
 * time: starting there ends a recording here. The sound is kept as the ADPCM block the relay takes, one file for each
 * recording, in {@code config/uphone-dictaphone/}. The recording goes on when the phone is put away: the island shows it.
 */
public class DictaphoneApp extends App {
    private static final Path BOOK = FabricLoader.getInstance().getConfigDir().resolve("uphone-dictaphone.json");
    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("uphone-dictaphone");
    private static final int MAX = 40, MIN_MS = 500;
    private static final float BUTTON_Y = Phone.STATUS + 70, LIST_Y = Phone.STATUS + 140, ROW = 40, ACTIONS = 30;
    private static final Random RANDOM = new Random();

    /** One recording: its file is {@code id + ".adpcm"}. */
    static final class Rec {
        String id = "", name = "";
        int ms;
        long at;
    }

    private List<Rec> recs;
    /** This app started the recording that is on. */
    private boolean recording;
    private long started;
    private Rec selected, sending;
    private long askedAt;
    private String note = "";
    private float scroll;

    public DictaphoneApp() {
        super("dictaphone");
    }

    // ---- what is kept ----

    private List<Rec> recs() {
        if (recs == null) {
            recs = new ArrayList<>();
            try {
                if (Files.exists(BOOK)) {
                    List<Rec> read = new Gson().fromJson(Files.readString(BOOK), new TypeToken<List<Rec>>() {
                    }.getType());
                    if (read != null) {
                        for (Rec r : read) {
                            if (r != null && r.id != null && r.id.matches("[a-z0-9]{8,12}") && r.name != null
                                    && Files.isRegularFile(DIR.resolve(r.id + ".adpcm"))) recs.add(r);
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", BOOK, e);
                UPhone.keepBroken(BOOK);
            }
        }
        return recs;
    }

    private void save() {
        try {
            UPhone.write(BOOK, new Gson().toJson(recs()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", BOOK, e);
        }
    }

    boolean hasData() {
        return !recs().isEmpty();
    }

    private static byte[] sound(Rec r) {
        try {
            return Files.readAllBytes(DIR.resolve(r.id + ".adpcm"));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not read recording {}", r.id, e);
            return null;
        }
    }

    private static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    // ---- recording ----

    /** Milliseconds recorded so far, or -1 when this app is not recording: for the island. */
    public int recordingMs() {
        return recording && Voice.recording() ? Voice.recordedMs() : -1;
    }

    private void start() {
        if (recs().size() >= MAX) {
            note = "uphone.dictaphone.full";
            return;
        }
        Voice.stop();
        if (!Voice.record()) {
            note = "uphone.msg.no_mic";
            return;
        }
        recording = true;
        started = System.currentTimeMillis();
        note = "";
        selected = null;
    }

    /** Ends the recording and keeps it, unless it was only a slip of the finger. */
    private void stop() {
        if (!recording) return;
        recording = false;
        int ms = Voice.recordedMs();
        byte[] data = Voice.finish();
        if (data == null || ms < MIN_MS) {
            note = "uphone.dictaphone.short";
            return;
        }
        Rec r = new Rec();
        r.id = CalendarRules.newId(RANDOM);
        r.ms = Math.min(ms, Voice.MAX_MS);
        r.at = System.currentTimeMillis();
        r.name = DateTimeFormatter.ofPattern("dd.MM HH:mm").format(LocalDateTime.now());
        try {
            Files.createDirectories(DIR);
            Files.write(DIR.resolve(r.id + ".adpcm"), data);
        } catch (IOException e) {
            UPhone.LOG.warn("Could not keep the recording", e);
            note = "uphone.dictaphone.failed";
            return;
        }
        recs().addFirst(r);
        selected = r;
        save();
        if (!isOpen()) Banner.notify(this, title(), tr("uphone.dictaphone.saved", clock(r.ms)));
    }

    private boolean isOpen() {
        return phone != null && phone.app() == this;
    }

    @Override
    public void backgroundTick() {
        if (!recording) return;
        // Another app took the microphone, or the player left the world: what was heard is let go.
        if (!Voice.recording() || Minecraft.getInstance().player == null) {
            recording = false;
            Voice.cancel();
            return;
        }
        if (Voice.recordedMs() >= Voice.MAX_MS) stop();
    }

    // ---- pages ----

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        note = "";
        scroll = 0;
        if (!recording) selected = null;
    }

    @Override
    public void hidden() {
        sending = null;
        // Playing stops with the app; a recording goes on, as on a phone, and the island shows it.
        if (!recording) Voice.stop();
    }

    @Override
    public void removed() {
        if (recording) {
            recording = false;
            Voice.cancel();
        }
        Voice.stop();
    }

    @Override
    public boolean back() {
        if (sending == null) return false;
        sending = null;
        return true;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, sending != null ? this::renderSend : this::renderMain);
    }

    private void renderMain(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        float cx = w / 2f;
        boolean on = recordingMs() >= 0;
        // The round button: red to start, a red square in a ring while it records.
        Draw.circle(g, cx, BUTTON_Y, 25, Ui.TINT);
        Draw.circle(g, cx, BUTTON_Y, 22, Ui.CELL);
        if (on) Draw.roundRect(g, cx - 10, BUTTON_Y - 10, 20, 20, 5, 0xFFFF3B30);
        else Draw.circle(g, cx, BUTTON_Y, 18, 0xFFFF3B30);
        String time = on ? clock(recordingMs()) + " / " + clock(Voice.MAX_MS) : tr("uphone.dictaphone.hint");
        float ty = BUTTON_Y + 32;
        for (String line : time.lines().flatMap(part -> ModsText.lines(part, w - 24).stream()).toList()) {
            Draw.centered(g, line, cx, ty, on ? 0xFFFF3B30 : Ui.SECONDARY);
            ty += 11;
        }
        if (on) {
            Draw.roundRect(g, 24, BUTTON_Y + 48, w - 48, 4, 2, Ui.TINT);
            Draw.roundRect(g, 24, BUTTON_Y + 48, (w - 48) * Math.min(1f, recordingMs() / (float) Voice.MAX_MS), 4, 2, 0xFFFF3B30);
        } else if (!note.isEmpty()) {
            Draw.centered(g, Draw.fit(tr(note), w - 24), cx, BUTTON_Y + 55, 0xFFD70015);
        }
        List<Rec> list = recs();
        if (list.isEmpty()) return;
        float bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        float y = LIST_Y - scroll;
        for (Rec r : list) {
            boolean open = r == selected;
            float h = ROW + (open ? ACTIONS : 0);
            if (y + h > LIST_Y - 4 && y < bottom) {
                Draw.roundRect(g, 12, y, w - 24, h - 4, Ui.RADIUS, Ui.CELL);
                String id = "dictaphone-" + r.id;
                boolean playing = Voice.playing(id);
                Draw.text(g, Draw.fit(r.name, w - 100), 22, y + 8, Ui.LABEL);
                Draw.text(g, clock(r.ms), 22, y + 21, Ui.SECONDARY);
                Draw.right(g, tr(playing ? "uphone.dictaphone.stop" : "uphone.dictaphone.play"), w - 20, y + 14, Ui.BLUE);
                if (playing) {
                    Draw.roundRect(g, 22, y + ROW - 10, w - 44, 2, 1, Ui.TINT);
                    Draw.roundRect(g, 22, y + ROW - 10, (w - 44) * Voice.progress(), 2, 1, Ui.BLUE);
                }
                if (open) {
                    float bw = (w - 44) / 2f;
                    Pocket.button(g, mx, my, 18, y + ROW - 4, bw, 22, tr("uphone.dictaphone.send"), Ui.TINT, Ui.BLUE);
                    boolean sure = System.currentTimeMillis() - askedAt < 3000;
                    Pocket.button(g, mx, my, 26 + bw, y + ROW - 4, bw, 22,
                            tr(sure ? "uphone.dictaphone.delete_sure" : "uphone.dictaphone.delete"), Ui.TINT, 0xFFFF3B30);
                }
            }
            y += h;
        }
        g.disableScissor();
    }

    private void renderSend(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(tr("uphone.dictaphone.send_to"), w - 100), w / 2f, Phone.STATUS + 8, Ui.LABEL);
        List<Messenger.Chat> chats = chats();
        if (chats.isEmpty() || Relay.status() != Relay.Status.ONLINE) {
            Pocket.wrap(g, tr(chats.isEmpty() ? "uphone.dictaphone.no_chats" : "uphone.settings.offline"), w / 2f, Phone.STATUS + 50, w - 40,
                    Ui.SECONDARY, true);
            return;
        }
        float top = Phone.STATUS + 28, bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) top, w, (int) bottom);
        for (int i = 0; i < chats.size(); i++) {
            float y = top + i * 30 - scroll;
            if (y < top - 30 || y > bottom) continue;
            Draw.roundRect(g, 12, y + 2, w - 24, 26, 9, Ui.CELL);
            Draw.text(g, Draw.fit(chats.get(i).title(), w - 60), 22, y + 11, Ui.LABEL);
        }
        g.disableScissor();
    }

    private static List<Messenger.Chat> chats() {
        return Messenger.chats().stream().filter(c -> !Messenger.blocked(c)).toList();
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, sending != null ? this::clickSend : this::clickMain);
    }

    private boolean clickMain(double mx, double my) {
        int w = Phone.W;
        note = "";
        if (Math.hypot(mx - w / 2.0, my - BUTTON_Y) <= 25) {
            if (recordingMs() >= 0) stop();
            else start();
        } else if (my >= LIST_Y && my < Phone.H - 14 && recordingMs() < 0) {
            float y = LIST_Y - scroll;
            for (Rec r : recs()) {
                float h = ROW + (r == selected ? ACTIONS : 0);
                if (my >= y && my < y + h) {
                    float bw = (w - 44) / 2f;
                    if (r == selected && my >= y + ROW - 4) {
                        if (mx < 22 + bw) {
                            sending = r;
                            scroll = 0;
                        } else if (System.currentTimeMillis() - askedAt < 3000) {
                            remove(r);
                        } else {
                            askedAt = System.currentTimeMillis();
                        }
                    } else if (mx >= w - 60) {
                        toggle(r);
                    } else {
                        selected = r == selected ? null : r;
                        askedAt = 0;
                    }
                    phone.click();
                    return true;
                }
                y += h;
            }
            return false;
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private void toggle(Rec r) {
        String id = "dictaphone-" + r.id;
        if (Voice.playing(id)) {
            Voice.stop();
            return;
        }
        byte[] data = sound(r);
        if (data != null) Voice.play(id, data);
    }

    private void remove(Rec r) {
        Voice.stop();
        recs().remove(r);
        selected = null;
        try {
            Files.deleteIfExists(DIR.resolve(r.id + ".adpcm"));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not delete recording {}", r.id, e);
        }
        save();
    }

    private boolean clickSend(double mx, double my) {
        if (my < Phone.STATUS + 28) {
            sending = null;
        } else {
            List<Messenger.Chat> chats = chats();
            int i = (int) ((my - Phone.STATUS - 28 + scroll) / 30);
            if (i < 0 || i >= chats.size() || Relay.status() != Relay.Status.ONLINE) return false;
            byte[] data = sound(sending);
            if (data != null && Messenger.sendMedia(chats.get(i), "voice", data, 0, 0, sending.ms)) {
                Banner.notify(this, title(), tr("uphone.dictaphone.sent", chats.get(i).title()));
                sending = null;
            } else {
                note = "uphone.dictaphone.failed";
                sending = null;
            }
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        float rows = sending != null ? chats().size() * 30f - (Phone.H - 14 - Phone.STATUS - 28)
                : recs().size() * ROW + (selected != null ? ACTIONS : 0) - (Phone.H - 14 - LIST_Y);
        scroll = Math.max(0, Math.min(Math.max(0, rows), scroll - (float) amount * 22));
        return true;
    }
}
