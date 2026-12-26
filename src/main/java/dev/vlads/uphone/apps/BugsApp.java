package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.video.Avi;
import dev.vlads.uphone.video.Clip;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bug reports: what broke in words, a screenshot or a short recording of the screen, and the end of the game's log
 * with names and addresses blotted out, which the player can read before it goes. The author of UPhone gets them all,
 * answers, and saves the files to the computer.
 */
public class BugsApp extends App {
    private static final int MIN_TEXT = 10, MAX_TEXT = 500, MAX_PHOTO = 250_000;
    private static final float LINE = 10, PAD = 8;
    private static final String[] VERDICTS = {"accepted", "done", "declined"};

    private enum Page {MAIN, PICK, LOG, VIEW}

    record Bug(long id, String nick, String text, String meta, String status, String reply, int parts, boolean photo, boolean log) {
    }

    /** A place that takes a tap, as it was drawn in the last frame. */
    private record Hit(float x, float y, float w, float h, Runnable work) {
    }

    private final TextField field = new TextField(MAX_TEXT);
    private final TextField answer = new TextField(MAX_TEXT);
    private final List<Bug> bugs = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private Page page = Page.MAIN;
    private boolean author, withLog = true;
    private Gallery.Photo attached;
    private float scroll, end, mainScroll;
    private String note;
    private long noteAt, sentAt, askedAt;
    /** The nonce of the report on its way, or null. */
    private String sending;
    /** The log that would go with a report of my own, and the one of the report being looked at. */
    private String logText, viewedLog;
    private boolean logAsked;
    private List<String> logLines;
    private int logWidth;
    /** The report being looked at and its files as they arrive. */
    private Bug viewed;
    private byte[][] videoParts;
    private byte[] photo;
    private Clip clip;
    private int shown = -1;
    private final LiveTexture screen = new LiveTexture(UPhone.id("bug_view"));
    private boolean pictured, saveAfterLog;

    public BugsApp() {
        super("bugs");
        Messenger.HANDLERS.put("bugs", m -> {
            bugs.clear();
            author = m.has("all");
            for (JsonElement e : m.getAsJsonArray("bugs")) bugs.add(read(e.getAsJsonObject()));
            if (viewed != null) {
                viewed = bugs.stream().filter(b -> b.id == viewed.id).findFirst().orElse(null);
                if (viewed == null && page != Page.MAIN && page != Page.PICK) main();
            }
        });
        Messenger.HANDLERS.put("bug_new", m -> {
            Bug bug = read(m.getAsJsonObject("bug"));
            author = true;
            bugs.addFirst(bug);
            Banner.notify(this, tr("uphone.bugs.from", bug.nick), bug.text);
        });
        Messenger.HANDLERS.put("bugs_waiting", m -> Banner.notify(this, title(), tr("uphone.bugs.waiting", m.get("n").getAsInt())));
        Messenger.HANDLERS.put("bug_ok", m -> {
            if (!str(m, "nonce").equals(sending)) return;
            sending = null;
            bugs.addFirst(read(m.getAsJsonObject("bug")));
            field.set("");
            attached = null;
            logText = null;
            say(tr("uphone.bugs.sent"));
        });
        Messenger.HANDLERS.put("bug_error", m -> {
            if (!str(m, "nonce").equals(sending)) return;
            sending = null;
            say(tr("uphone.bugs.error." + str(m, "code")));
        });
        Messenger.HANDLERS.put("bug_update", m -> {
            Bug bug = read(m.getAsJsonObject("bug"));
            bugs.replaceAll(b -> b.id == bug.id ? bug : b);
            if (viewed != null && viewed.id == bug.id) viewed = bug;
            Banner.notify(this, title(), tr("uphone.bugs.answered"));
        });
        Messenger.HANDLERS.put("bug_file", this::arrived);
    }

    private static Bug read(JsonObject o) {
        return new Bug(o.get("id").getAsLong(), str(o, "nick"), str(o, "text"), str(o, "meta"), str(o, "status"), str(o, "reply"),
                o.has("parts") ? o.get("parts").getAsInt() : 0,
                o.has("photo") && o.get("photo").getAsBoolean(), o.has("log") && o.get("log").getAsBoolean());
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private void say(String text) {
        note = text;
        noteAt = System.currentTimeMillis();
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        logText = null; // the game has written more since
        logLines = null;
        field.placeholder = tr("uphone.bugs.placeholder");
        answer.placeholder = tr("uphone.bugs.reply");
        if (Relay.bugs()) Relay.send(Relay.json("my_bugs"));
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public void lineChanged() {
        bugs.clear();
        author = false;
        sending = null;
        main();
    }

    @Override
    public void unfocus() {
        field.focus(false);
        answer.focus(false);
    }

    @Override
    public boolean typing() {
        return field.focused() || answer.focused();
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    private void main() {
        page = Page.MAIN;
        viewed = null;
        logLines = null;
        scroll = mainScroll;
        forget();
    }

    private void forget() {
        videoParts = null;
        photo = null;
        clip = null;
        shown = -1;
        pictured = false;
        saveAfterLog = false;
        screen.clear();
    }

    private void go(Page next) {
        if (page == Page.MAIN) mainScroll = scroll;
        page = next;
        scroll = 0;
        unfocus();
    }

    @Override
    public boolean back() {
        if (page == Page.MAIN) return false;
        if (page == Page.LOG && viewed != null) {
            page = Page.VIEW;
            scroll = 0;
        } else {
            main();
        }
        return true;
    }

    // ---- drawing ----

    private static float left() {
        return Phone.W > 260 ? (Phone.W - 240) / 2f : 12;
    }

    private static float width() {
        return Phone.W - 2 * left();
    }

    private void hit(float x, float y, float w, float h, Runnable work) {
        hits.add(new Hit(x, y, w, h, work));
    }

    private static List<FormattedCharSequence> wrap(String s, float w) {
        return Draw.font().split(FormattedText.of(s), (int) w);
    }

    /** Lines of text from y down; returns the y under them. */
    private static float paragraph(GuiGraphicsExtractor g, String s, float x, float y, float w, int color) {
        for (FormattedCharSequence line : wrap(s, w)) {
            g.text(Draw.font(), line, Math.round(x), Math.round(y), Draw.ink(color), false);
            y += LINE;
        }
        return y;
    }

    private float button(GuiGraphicsExtractor g, float x, float y, float w, String text, int fill, int ink, Runnable work) {
        Draw.roundRect(g, x, y, w, 20, 10, fill);
        Draw.centered(g, Draw.fit(text, w - 10), x + w / 2, y + 6, ink);
        hit(x, y, w, 20, work);
        return y + 24;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        hits.clear();
        float top = page == Page.MAIN ? Phone.STATUS + 34 : Phone.STATUS + 24;
        if (page == Page.MAIN) {
            Ui.largeTitle(g, title(), Ui.LABEL);
        } else {
            Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
            hit(0, Phone.STATUS, 90, 22, this::back);
        }
        scroll = Math.max(0, Math.min(Math.max(0, end - (Phone.H - 14)), scroll));
        int before = hits.size();
        Draw.clip(g, 0, (int) top, Phone.W, Phone.H - 12);
        float y = switch (page) {
            case MAIN -> drawMain(g, top - scroll);
            case PICK -> drawPick(g, top - scroll);
            case LOG -> drawLog(g, top - scroll);
            case VIEW -> drawView(g, top - scroll);
        };
        g.disableScissor();
        end = y + scroll;
        // What is scrolled out of sight takes no taps.
        for (int i = hits.size() - 1; i >= before; i--) {
            Hit h = hits.get(i);
            if (h.y + h.h <= top || h.y >= Phone.H - 12) hits.remove(i);
        }
    }

    private float drawMain(GuiGraphicsExtractor g, float y) {
        float x = left(), w = width();
        y = paragraph(g, tr("uphone.bugs.about"), x + 4, y, w - 8, Ui.SECONDARY) + 4;
        Draw.roundRect(g, x, y, w, 24, 12, 0xFFFFFFFF);
        field.render(g, x + 10, y + 8, w - 20, Ui.LABEL, 0xFFB0B0B5);
        hit(x, y, w, 24, () -> field.focus(true));
        y += 28;
        // A long description is shown whole under its line.
        if (Draw.font().width(field.value()) > w - 20) y = paragraph(g, field.value(), x + 4, y, w - 8, Ui.LABEL) + 4;

        if (BugRecorder.busy()) {
            String text = BugRecorder.recording() ? tr("uphone.bugs.stop", BugRecorder.left()) : tr("uphone.bugs.saving");
            y = button(g, x, y, w, text, 0xFFFF3B30, 0xFFFFFFFF, BugRecorder::stop);
        } else if (attached != null) {
            Gallery.want(attached);
            Draw.roundRect(g, x, y, w, 56, 10, 0xFFFFFFFF);
            if (attached.tex != null) {
                float k = Math.min(48f / attached.w, 48f / attached.h);
                Draw.image(g, attached.tex, x + 4 + (48 - attached.w * k) / 2, y + 4 + (48 - attached.h * k) / 2,
                        attached.w * k, attached.h * k, attached.w, attached.h);
            }
            Draw.text(g, Draw.fit(tr(attached.video ? "uphone.bugs.video" : "uphone.bugs.photo"), w - 80), x + 58, y + 24, Ui.LABEL);
            Draw.right(g, "✕", x + w - 8, y + 8, Ui.SECONDARY);
            hit(x + w - 24, y, 24, 24, () -> attached = null);
            y += 60;
        } else {
            y = button(g, x, y, w, tr("uphone.bugs.pick"), 0xFFFFFFFF, Ui.BLUE, () -> {
                Gallery.refresh();
                go(Page.PICK);
            });
            y = button(g, x, y, w, tr("uphone.bugs.record_phone"), 0xFFFFFFFF, Ui.BLUE, () -> record(true));
            y = button(g, x, y, w, tr("uphone.bugs.record_screen"), 0xFFFFFFFF, Ui.BLUE, () -> record(false));
        }

        Draw.roundRect(g, x, y, w, 40, 10, 0xFFFFFFFF);
        Draw.text(g, Draw.fit(tr("uphone.bugs.log"), w - 50), x + 10, y + 7, Ui.LABEL);
        Ui.toggle(g, x + w - 40, y + 4, withLog);
        hit(x + w - 48, y, 48, 22, () -> withLog = !withLog);
        Draw.text(g, Draw.fit(tr("uphone.bugs.log_see"), w - 20), x + 10, y + 26, Ui.BLUE);
        hit(x, y + 22, w, 18, () -> {
            collectLog();
            go(Page.LOG);
        });
        y += 46;

        boolean online = Relay.bugs();
        boolean ready = online && sending == null && !BugRecorder.busy() && field.value().strip().length() >= MIN_TEXT;
        y = button(g, x, y, w, tr(sending != null ? "uphone.bugs.sending" : "uphone.bugs.send"), ready ? Ui.BLUE : 0xFFC7C7CC, 0xFFFFFFFF, this::send);
        if (sending != null && System.currentTimeMillis() - sentAt > 30_000) {
            sending = null;
            say(tr("uphone.bugs.error.lost"));
        }
        String status = !online ? tr(Relay.status() != Relay.Status.ONLINE ? "uphone.bugs.offline" : "uphone.bugs.old_server")
                : note != null && System.currentTimeMillis() - noteAt < 5000 ? note : null;
        if (status != null) y = paragraph(g, status, x + 4, y, w - 8, online ? 0xFF248A3D : 0xFFFF9500);

        y += 10;
        Draw.text(g, tr(author ? "uphone.bugs.all" : "uphone.bugs.mine"), x + 4, y, Ui.SECONDARY);
        y += 13;
        if (bugs.isEmpty()) y = paragraph(g, tr("uphone.bugs.none"), x + 4, y, w - 8, Ui.SECONDARY);
        for (Bug b : bugs) {
            List<FormattedCharSequence> lines = wrap(b.text, w - 2 * PAD);
            int n = Math.min(3, lines.size());
            float h = 2 * PAD + 11 + n * LINE + (b.reply.isEmpty() ? 0 : LINE + 3);
            Draw.roundRect(g, x, y, w, h, 10, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(head(b), w - 2 * PAD - 22), x + PAD, y + PAD, color(b.status));
            Draw.right(g, b.parts > 0 ? "▶" : b.photo ? "▣" : "", x + w - PAD, y + PAD, Ui.SECONDARY);
            for (int i = 0; i < n; i++) g.text(Draw.font(), lines.get(i), Math.round(x + PAD), Math.round(y + PAD + 11 + i * LINE), Draw.ink(Ui.LABEL), false);
            if (!b.reply.isEmpty()) Draw.text(g, Draw.fit("↳ " + b.reply, w - 2 * PAD), x + PAD, y + h - PAD - 8, color(b.status));
            hit(x, y, w, h, () -> view(b));
            y += h + 6;
        }
        return y;
    }

    private String head(Bug b) {
        String status = tr("uphone.ideas.status." + (b.status.isEmpty() ? "new" : b.status));
        return author ? b.nick + " · " + status : "#" + b.id + " · " + status;
    }

    private static int color(String status) {
        return switch (status) {
            case "accepted" -> Ui.BLUE;
            case "done" -> 0xFF34C759;
            case "declined" -> 0xFFFF3B30;
            default -> Ui.SECONDARY;
        };
    }

    private float drawPick(GuiGraphicsExtractor g, float y) {
        List<Gallery.Photo> list = Gallery.photos().stream().filter(p -> !p.gif).toList();
        if (list.isEmpty()) return paragraph(g, tr("uphone.bugs.no_photos"), 16, y + 30, Phone.W - 32, Ui.SECONDARY);
        int cols = Math.max(3, Phone.W / 70);
        float cw = (Phone.W - 4f * (cols + 1)) / cols, ch = cw * 1.3f;
        for (int i = 0; i < list.size(); i++) {
            float x = 4 + i % cols * (cw + 4), cy = y + i / cols * (ch + 4);
            if (cy > Phone.H || cy + ch < 0) continue;
            Gallery.Photo p = list.get(i);
            Gallery.want(p);
            Draw.rect(g, x, cy, cw, ch, Ui.TINT);
            if (p.tex != null) {
                float k = Math.min(cw / p.w, ch / p.h);
                Draw.image(g, p.tex, x + (cw - p.w * k) / 2, cy + (ch - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
            }
            if (p.video) Draw.centered(g, "▶", x + cw / 2, cy + ch / 2 - 4, 0xFFFFFFFF);
            hit(x, cy, cw, ch, () -> {
                attached = p;
                main();
            });
        }
        return y + (list.size() + cols - 1) / cols * (ch + 4);
    }

    private float drawLog(GuiGraphicsExtractor g, float y) {
        float x = left(), w = width();
        String log = viewed != null ? viewedLog : logText;
        if (log == null) return paragraph(g, tr("uphone.bugs.loading"), x, y + 20, w, Ui.SECONDARY);
        if (logLines == null || logWidth != (int) w) {
            logWidth = (int) w;
            logLines = new ArrayList<>();
            for (String line : log.split("\n")) {
                String rest = line;
                while (!rest.isEmpty()) {
                    String piece = Draw.font().plainSubstrByWidth(rest, (int) w);
                    if (piece.isEmpty()) break;
                    logLines.add(piece);
                    rest = rest.substring(piece.length());
                }
            }
        }
        // Only what is in sight is drawn: the log is long.
        int from = Math.max(0, (int) ((Phone.STATUS - y) / LINE)), to = Math.min(logLines.size(), (int) ((Phone.H - y) / LINE) + 1);
        for (int i = from; i < to; i++) Draw.text(g, logLines.get(i), x, y + i * LINE, Ui.LABEL);
        return y + logLines.size() * LINE;
    }

    private float drawView(GuiGraphicsExtractor g, float y) {
        Bug b = viewed;
        if (b == null) return y;
        float x = left(), w = width();
        Draw.text(g, Draw.fit(head(b), w), x, y, color(b.status));
        y += 12;
        if (!b.meta.isEmpty()) y = paragraph(g, b.meta, x, y, w, Ui.SECONDARY);
        y = paragraph(g, b.text, x, y + 3, w, Ui.LABEL) + 6;
        if (!b.reply.isEmpty()) y = paragraph(g, "↳ " + b.reply, x, y, w, color(b.status)) + 6;

        if (b.photo || b.parts > 0) {
            play();
            if (pictured && screen.ready()) {
                float k = Math.min(w / screen.width(), 260f / screen.height());
                Draw.image(g, screen.id, x + (w - screen.width() * k) / 2, y, screen.width() * k, screen.height() * k, screen.width(), screen.height());
                y += screen.height() * k + 6;
            } else {
                y = paragraph(g, tr("uphone.bugs.loading"), x, y + 4, w, Ui.SECONDARY) + 6;
            }
        }
        if (b.log) {
            y = button(g, x, y, w, tr("uphone.bugs.log_see"), 0xFFFFFFFF, Ui.BLUE, () -> {
                askLog();
                go(Page.LOG);
            });
        }
        if (author) {
            y = button(g, x, y, w, tr("uphone.bugs.save"), 0xFFFFFFFF, Ui.BLUE, this::save);
            Draw.roundRect(g, x, y, w, 24, 12, 0xFFFFFFFF);
            answer.render(g, x + 10, y + 8, w - 20, Ui.LABEL, 0xFFB0B0B5);
            hit(x, y, w, 24, () -> answer.focus(true));
            y += 28;
            float third = (w - 8) / 3;
            for (int n = 0; n < VERDICTS.length; n++) {
                String verdict = VERDICTS[n];
                button(g, x + n * (third + 4), y, third, tr("uphone.ideas.verdict." + verdict), color(verdict), 0xFFFFFFFF, () -> reply(verdict));
            }
            y += 24;
        }
        if (note != null && System.currentTimeMillis() - noteAt < 5000) y = paragraph(g, note, x, y, w, 0xFF248A3D) + 4;
        boolean sure = askedAt != 0 && System.currentTimeMillis() - askedAt < 3000;
        return button(g, x, y + 6, w, tr(sure ? "uphone.ideas.delete_sure" : "uphone.bugs.delete"), 0xFFFFFFFF, 0xFFFF3B30, this::delete);
    }

    // ---- writing a report ----

    private void record(boolean phoneOnly) {
        unfocus();
        logText = null;
        BugRecorder.start(phoneOnly, done -> {
            if (done != null) attached = done;
            Banner.notify(this, title(), tr(done != null ? "uphone.bugs.recorded" : "uphone.bugs.record_failed"));
        });
        Banner.notify(this, title(), tr("uphone.bugs.recording", BugRecorder.SECONDS));
    }

    /** The last app failures and the versions, then the end of the log, all cleaned of who the player is. */
    private void collectLog() {
        logText = null;
        logLines = null;
        Supplier<String> source = logSource();
        Frames.WORKER.execute(() -> {
            String text = source.get();
            Minecraft.getInstance().execute(() -> {
                logText = text;
                logLines = null;
            });
        });
    }

    /** What is only known on the game's thread is taken now; the file is read and cleaned where it is asked for. */
    private static Supplier<String> logSource() {
        String head = Report.text(), nick = Messenger.me(), user = System.getProperty("user.name");
        String session = Minecraft.getInstance().getUser().getName();
        var server = Minecraft.getInstance().getCurrentServer();
        String host = server == null ? "" : server.ip.replaceFirst(":\\d+$", "");
        Path file = Minecraft.getInstance().gameDirectory.toPath().resolve("logs").resolve("latest.log");
        return () -> scrubbed(head, file, nick, user, session, host);
    }

    private static String scrubbed(String head, Path file, String... names) {
        List<String> lines = new ArrayList<>();
        // Decoded leniently: a byte that is not UTF-8 must not lose the whole log.
        try (BufferedReader in = new BufferedReader(new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                lines.add(line);
                if (lines.size() > 8000) lines.subList(0, 4000).clear();
            }
        } catch (IOException e) {
            UPhone.LOG.warn("Could not read the log", e);
            lines.add("(latest.log could not be read)");
        }
        lines.addAll(0, List.of((head + "\n--- latest.log ---").split("\n")));
        // The head is short and kept: the tail of the log gives way instead.
        int headLines = head.split("\n").length + 1;
        String first = LogScrub.scrub(lines.subList(0, headLines), names);
        String tail = LogScrub.scrubLog(lines.subList(headLines, lines.size()), names);
        int room = LogScrub.CHARS - first.length() - 1;
        if (tail.length() > room) tail = tail.substring(tail.indexOf('\n', tail.length() - Math.max(0, room)) + 1);
        return first + "\n" + tail;
    }

    private static String meta() {
        String mod = FabricLoader.getInstance().getModContainer(UPhone.MOD_ID).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
        String game = FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
        return "UPhone " + mod + " · Minecraft " + game;
    }

    private void send() {
        String text = field.value().strip();
        if (sending != null || BugRecorder.busy() || !Relay.bugs() || text.length() < MIN_TEXT) return;
        String nonce = sending = UUID.randomUUID().toString();
        sentAt = System.currentTimeMillis();
        phone.click();
        unfocus();
        Gallery.Photo file = attached;
        // What was looked at goes as it was; otherwise the log is read along with the file. Nothing done meanwhile changes it.
        String seen = withLog ? logText : null;
        Supplier<String> source = withLog && seen == null ? logSource() : null;
        String meta = meta();
        Frames.WORKER.execute(() -> {
            try {
                Clip.Packed video = file != null && file.video ? Clip.pack(Gallery.aviOf(file.file), 1, 2, Clip.LOOP_PART, null, BugRecorder.SECONDS) : null;
                byte[] jpeg = null;
                if (file != null && !file.video) {
                    try (NativeImage img = Frames.decode(Files.readAllBytes(file.file), 1280)) {
                        float quality = 0.85f;
                        jpeg = Frames.jpeg(img, quality);
                        while (jpeg.length > MAX_PHOTO && quality > 0.3f) jpeg = Frames.jpeg(img, quality -= 0.15f);
                    }
                    if (jpeg.length > MAX_PHOTO) throw new IOException("still too large");
                }
                byte[] data = jpeg;
                String log = source != null ? source.get() : seen;
                Minecraft.getInstance().execute(() -> post(nonce, text, meta, log, video, data));
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not pack the file of a bug report", e);
                Minecraft.getInstance().execute(() -> {
                    if (!nonce.equals(sending)) return;
                    sending = null;
                    say(tr("uphone.bugs.error.file"));
                });
            }
        });
    }

    private void post(String nonce, String text, String meta, String log, Clip.Packed video, byte[] jpeg) {
        if (!nonce.equals(sending)) return;
        boolean sent = true;
        if (video != null) {
            for (int i = 0; i < video.parts().length; i++) {
                JsonObject o = Relay.json("feed_part");
                o.addProperty("nonce", nonce.substring(0, 36));
                o.addProperty("i", i);
                o.addProperty("data", Base64.getEncoder().encodeToString(video.parts()[i]));
                sent &= Relay.send(o);
            }
        }
        JsonObject o = Relay.json("bug");
        o.addProperty("nonce", nonce);
        o.addProperty("text", text);
        o.addProperty("meta", meta);
        if (log != null) o.addProperty("log", log);
        if (jpeg != null) o.addProperty("photo", Base64.getEncoder().encodeToString(jpeg));
        if (video != null) o.addProperty("parts", video.parts().length);
        if (!sent || !Relay.send(o)) {
            sending = null;
            say(tr("uphone.bugs.error.lost"));
        }
    }

    // ---- looking at a report ----

    private void view(Bug b) {
        forget();
        viewedLog = null;
        logLines = null;
        go(Page.VIEW);
        viewed = b;
        answer.set(b.reply);
        askedAt = 0;
        if (b.photo) ask(b, "photo", 0);
        if (b.parts > 0) {
            videoParts = new byte[b.parts][];
            for (int i = 0; i < b.parts; i++) ask(b, "video", i);
        }
    }

    private static void ask(Bug b, String what, int i) {
        JsonObject o = Relay.json("bug_get");
        o.addProperty("id", b.id);
        o.addProperty("what", what);
        o.addProperty("i", i);
        Relay.send(o);
    }

    private void askLog() {
        logLines = null;
        if (viewedLog == null && viewed != null) ask(viewed, "log", 0);
    }

    private void arrived(JsonObject m) {
        if (viewed == null || m.get("id").getAsLong() != viewed.id) return;
        String what = str(m, "what");
        int i = m.has("i") ? m.get("i").getAsInt() : 0;
        try {
            if (what.equals("log")) {
                viewedLog = str(m, "text");
                logLines = null;
                if (saveAfterLog) {
                    saveAfterLog = false;
                    save();
                }
                return;
            }
            if (!m.has("data")) return;
            byte[] data = Base64.getDecoder().decode(str(m, "data"));
            if (what.equals("photo")) {
                photo = data;
                screen.offer(Frames.decodeRemote(data, 960));
                pictured = true;
            } else if (videoParts != null && i >= 0 && i < videoParts.length) {
                videoParts[i] = data;
                if (java.util.Arrays.stream(videoParts).allMatch(p -> p != null)) clip = Clip.read(videoParts);
            }
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read the {} of a bug report", what, e);
        }
    }

    /** The frame of the recording that is due now. */
    private void play() {
        if (clip == null) return;
        int frame = (int) (System.currentTimeMillis() * clip.fps / 1000 % clip.frames.size());
        if (frame == shown) return;
        shown = frame;
        try {
            screen.offer(Frames.decodeRemote(clip.frames.get(frame), 960));
            pictured = true;
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.debug("Could not show a frame of a bug report", e);
        }
    }

    /** The author keeps a report on the computer: uphone_bugs/<number>/ in the game's folder. */
    private void save() {
        Bug b = viewed;
        if (b == null) return;
        if (b.log && viewedLog == null) {
            saveAfterLog = true;
            askLog();
            return;
        }
        if (b.photo && photo == null || b.parts > 0 && clip == null) {
            say(tr("uphone.bugs.loading"));
            return;
        }
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("uphone_bugs").resolve(Long.toString(b.id));
        byte[] picture = photo;
        Clip film = clip;
        String log = b.log ? viewedLog : null;
        String report = head(b) + "\n" + b.meta + "\n\n" + b.text + "\n";
        Frames.WORKER.execute(() -> {
            boolean done = true;
            try {
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("report.txt"), report);
                if (log != null) Files.writeString(dir.resolve("log.txt"), log);
                if (picture != null) Files.write(dir.resolve("screenshot.jpg"), picture);
                if (film != null) {
                    try (NativeImage first = Frames.decodeRemote(film.frames.getFirst(), 960);
                         Avi.Writer out = new Avi.Writer(dir.resolve("video.avi"), first.getWidth(), first.getHeight(), film.fps)) {
                        for (byte[] frame : film.frames) out.frame(frame);
                    }
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not save a bug report", e);
                done = false;
            }
            boolean ok = done;
            Minecraft.getInstance().execute(() -> say(ok ? tr("uphone.bugs.saved", "uphone_bugs/" + b.id) : tr("uphone.bugs.error.file")));
        });
    }

    private void reply(String verdict) {
        if (viewed == null) return; // gone since the button was drawn
        JsonObject o = Relay.json("bug_reply");
        o.addProperty("id", viewed.id);
        o.addProperty("status", verdict);
        o.addProperty("reply", answer.value().strip());
        if (Relay.send(o)) {
            unfocus();
            phone.click();
        }
    }

    private void delete() {
        if (viewed == null) return;
        if (askedAt == 0 || System.currentTimeMillis() - askedAt >= 3000) {
            askedAt = System.currentTimeMillis();
            return;
        }
        JsonObject o = Relay.json("bug_delete");
        o.addProperty("id", viewed.id);
        if (Relay.send(o)) {
            long gone = viewed.id;
            bugs.removeIf(b -> b.id == gone);
            main();
        }
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        unfocus();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (Draw.inside(mx, my, h.x, h.y, h.w, h.h)) {
                h.work.run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, scroll - (float) amount * 24);
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        TextField in = field.focused() ? field : answer.focused() ? answer : null;
        if (in == null || event.key() == InputConstants.KEY_ESCAPE) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            in.focus(false);
            return true;
        }
        return in.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return field.focused() ? field.chr(event) : answer.focused() && answer.chr(event);
    }
}
