package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * A button that tells chosen friends where the player is, as an ordinary message in the chat with each. Nothing is
 * ever sent by itself: it takes a tap on the button and another on the question that follows, and then no more for
 * half a minute. Only the friends ticked here get it.
 */
public class SosApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-sos.json");
    private static final int MAX = 10, RED = 0xFFFF3B30;
    /** How many lines of names the first page has room for. */
    private static final int NAME_LINES = 3;
    /** Between two sends; and how soon, and how late, the question can be answered. */
    private static final long PAUSE_MS = 30_000, EARLY_MS = 600, ASK_MS = 15_000;
    /** How long a first message to a friend waits for the relay to open the chat. */
    private static final long CHAT_MS = 10_000;
    private static final float BIG_Y = 140, BIG_R = 56, PICK_Y = 374, YES_Y = 322, NO_Y = 366, LIST_Y = 102, ROW = 36;

    private static final class Saved {
        List<String> ticked = new ArrayList<>();
        long sentAt;
    }

    private record Waiting(String nick, String text, long at) {
    }

    private Saved saved;
    private boolean picking;
    /** The rows of the picker, as they stood when it was opened: a tick does not move a row under the finger. */
    private List<String> listed = List.of();
    private long askedAt;
    /** Who the question on screen named: nobody else gets the answer. */
    private List<String> named = List.of();
    private final List<Waiting> waiting = new ArrayList<>();
    private final List<String> sent = new ArrayList<>(), failed = new ArrayList<>();
    private String note = "";
    private float scroll;

    public SosApp() {
        super("sos");
    }

    private Saved saved() {
        if (saved == null) {
            try {
                if (Files.exists(FILE)) saved = new Gson().fromJson(Files.readString(FILE), Saved.class);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (saved == null) saved = new Saved();
            if (saved.ticked == null) saved.ticked = new ArrayList<>();
            saved.ticked.removeIf(n -> !Pocket.nick(n));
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

    /** The ticked friends who can get it: never the blocked, nor those who blocked this phone. */
    private List<String> recipients() {
        return saved().ticked.stream()
                .filter(n -> !n.equalsIgnoreCase(Pocket.me()) && !Messenger.blocked(n) && !Messenger.hidFromMe(n))
                .limit(MAX).toList();
    }

    private long pause(long now) {
        long left = saved().sentAt + PAUSE_MS - now;
        return left > PAUSE_MS ? 0 : Math.max(0, left); // a clock set back does not lock the button
    }

    private void send() {
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        if (mc.player == null || pause(now) > 0) return;
        if (Relay.status() != Relay.Status.ONLINE) {
            note = "uphone.sos.offline";
            return;
        }
        List<String> to = recipients().stream().filter(n -> Pocket.has(named, n)).toList();
        if (to.isEmpty()) return;
        String text = tr("uphone.sos.message", mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ(),
                Pocket.dimensionName(Pocket.dimension()));
        sent.clear();
        failed.clear();
        waiting.clear();
        note = "";
        saved().sentAt = now;
        save();
        for (String nick : to) {
            Messenger.Chat chat = Pocket.dm(nick);
            if (chat != null) {
                deliver(chat, nick, text);
            } else {
                Messenger.openDmQuietly(nick); // the first message between the two: the chat comes first
                waiting.add(new Waiting(nick, text, now));
            }
        }
        Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 1f, 0.7f);
    }

    private void deliver(Messenger.Chat chat, String nick, String text) {
        (Messenger.send(chat, text) ? sent : failed).add(nick);
    }

    /** Only finishes what the player has confirmed: the messages still waiting for their chat. */
    @Override
    public void backgroundTick() {
        if (waiting.isEmpty()) return;
        long now = System.currentTimeMillis();
        boolean online = Relay.status() == Relay.Status.ONLINE && Minecraft.getInstance().player != null;
        for (Waiting w : List.copyOf(waiting)) {
            Messenger.Chat chat = online ? Pocket.dm(w.nick) : null;
            if (chat != null) {
                waiting.remove(w);
                if (Pocket.has(recipients(), w.nick)) deliver(chat, w.nick, w.text);
            } else if (!online || now - w.at > CHAT_MS) {
                waiting.remove(w);
                failed.add(w.nick);
            }
        }
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        picking = false;
        askedAt = 0;
        scroll = 0;
        note = "";
    }

    @Override
    public void hidden() {
        askedAt = 0; // the question does not stay open behind the player's back
    }

    @Override
    public boolean back() {
        if (picking) picking = false;
        else if (asking()) askedAt = 0;
        else return false;
        return true;
    }

    private boolean asking() {
        return System.currentTimeMillis() - askedAt < ASK_MS;
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    private static String names(List<String> nicks) {
        return String.join(", ", nicks.stream().map(PhoneConfig::nameOf).toList());
    }

    /** As many of the names as fit in a few lines, with an ellipsis for the rest. */
    private static String some(List<String> nicks, int width) {
        String s = names(nicks);
        for (int n = nicks.size() - 1; n > 0 && Draw.font().split(FormattedText.of(s), width).size() > NAME_LINES; n--) {
            s = names(nicks.subList(0, n)) + "…";
        }
        return s;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, picking ? this::renderPick : asking() ? this::renderAsk : this::renderMain);
    }

    private void renderMain(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        float cx = w / 2f;
        Ui.largeTitle(g, title(), Ui.LABEL);
        List<String> to = recipients();
        long left = pause(System.currentTimeMillis());
        boolean ready = !to.isEmpty() && left == 0;
        Draw.circle(g, cx, BIG_Y, BIG_R + 6, ready ? 0x40FF3B30 : 0x30808080);
        boolean over = ready && Math.hypot(mx - cx, my - BIG_Y) < BIG_R;
        Draw.circle(g, cx, BIG_Y, BIG_R, !ready ? 0xFFB4B4BA : over ? 0xFFD9261C : RED);
        Draw.centered(g, "SOS", cx, BIG_Y - 12, 3, 0xFFFFFFFF);
        if (left > 0) Draw.centered(g, tr("uphone.sos.pause", (left + 999) / 1000), cx, BIG_Y + 18, 0xFFFFFFFF);

        float y = 216;
        if (to.isEmpty()) {
            y = Pocket.wrap(g, tr("uphone.sos.nobody"), cx, y, w - 32, Ui.LABEL, true);
        } else {
            Draw.centered(g, tr("uphone.sos.will_get", to.size()), cx, y, Ui.SECONDARY);
            y = Pocket.wrap(g, some(to, w - 32), cx, y + 14, w - 32, Ui.LABEL, true);
        }
        y += 8;
        if (!note.isEmpty()) y = Pocket.wrap(g, tr(note), cx, y, w - 32, RED, true);
        if (!sent.isEmpty()) y = Pocket.wrap(g, tr("uphone.sos.sent", sent.size()), cx, y, w - 32, 0xFF248A3D, true);
        if (!failed.isEmpty()) y = Pocket.wrap(g, tr("uphone.sos.failed", failed.size()), cx, y, w - 32, RED, true);
        if (!waiting.isEmpty()) Draw.centered(g, tr("uphone.sos.sending"), cx, y, Ui.SECONDARY);
        Pocket.button(g, mx, my, 20, PICK_Y, w - 40, 28, tr("uphone.sos.who"), Ui.CELL, Ui.BLUE);
    }

    private void renderAsk(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        float cx = w / 2f;
        Draw.centered(g, tr("uphone.sos.ask"), cx, 52, Draw.shrink(tr("uphone.sos.ask"), 2, w - 12), Ui.LABEL);
        var player = Minecraft.getInstance().player;
        float y = 90;
        if (player != null) {
            Draw.centered(g, "X " + player.getBlockX() + "  Y " + player.getBlockY() + "  Z " + player.getBlockZ(), cx, y, Ui.LABEL);
            Draw.centered(g, Pocket.dimensionName(Pocket.dimension()), cx, y + 13, Ui.SECONDARY);
        }
        List<String> to = recipients().stream().filter(n -> Pocket.has(named, n)).toList();
        Draw.centered(g, tr("uphone.sos.will_get", to.size()), cx, y + 36, Ui.SECONDARY);
        Pocket.wrap(g, names(to), cx, y + 50, w - 32, Ui.LABEL, true);
        Pocket.button(g, mx, my, 20, YES_Y, w - 40, 34, tr("uphone.sos.yes"), RED, 0xFFFFFFFF);
        Pocket.button(g, mx, my, 20, NO_Y, w - 40, 28, tr("uphone.sos.no"), Ui.CELL, Ui.BLUE);
    }

    /** Friends, and anyone ticked before who is no longer among them, so they can be unticked. */
    private List<String> people() {
        var out = new LinkedHashSet<String>();
        for (String n : saved().ticked) if (!Messenger.blocked(n)) out.add(n);
        for (String n : Pocket.friends()) if (!Pocket.has(saved().ticked, n)) out.add(n);
        return new ArrayList<>(out);
    }

    private void renderPick(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.text(g, tr("uphone.sos.who"), 16, Phone.STATUS + 24, Draw.shrink(tr("uphone.sos.who"), 2, w - 32), Ui.LABEL);
        Pocket.wrap(g, tr("uphone.sos.privacy"), 16, Phone.STATUS + 46, w - 32, Ui.SECONDARY, false);
        List<String> people = listed;
        if (people.isEmpty()) {
            Pocket.wrap(g, tr("uphone.sos.no_friends"), w / 2f, 180, w - 40, Ui.SECONDARY, true);
            return;
        }
        Draw.clip(g, 0, (int) LIST_Y, w, Phone.H - 14);
        Draw.roundRect(g, 12, LIST_Y - scroll, w - 24, people.size() * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < people.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            String nick = people.get(i);
            Avatar.player(g, nick, 20, y + 5, 26, Ui.CELL);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), w - 112), 54, y + 14, Ui.LABEL);
            Ui.toggle(g, w - 56, y + 8, Pocket.has(saved().ticked, nick));
            if (i > 0) Draw.rect(g, 54, y, w - 66, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, picking ? this::clickPick : asking() ? this::clickAsk : this::clickMain);
    }

    private boolean clickMain(double mx, double my) {
        long now = System.currentTimeMillis();
        if (Draw.inside(mx, my, 20, PICK_Y, Phone.W - 40, 28)) {
            picking = true;
            listed = people();
            scroll = 0;
        } else if (Math.hypot(mx - Phone.W / 2f, my - BIG_Y) < BIG_R) {
            List<String> to = recipients();
            if (to.isEmpty() || pause(now) > 0) return true;
            named = to;
            askedAt = now;
            note = "";
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickAsk(double mx, double my) {
        if (Draw.inside(mx, my, 20, YES_Y, Phone.W - 40, 34)) {
            if (System.currentTimeMillis() - askedAt < EARLY_MS) return true; // a double click is not an answer
            askedAt = 0;
            send();
        } else if (Draw.inside(mx, my, 20, NO_Y, Phone.W - 40, 28)) {
            askedAt = 0;
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickPick(double mx, double my) {
        if (my < Phone.STATUS + 22) {
            picking = false;
            phone.click();
            return true;
        }
        if (my < LIST_Y || my >= Phone.H - 14) return false;
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i >= listed.size()) return false;
        String nick = listed.get(i);
        if (!saved().ticked.removeIf(nick::equalsIgnoreCase) && saved().ticked.size() < MAX) saved().ticked.add(nick);
        save();
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (!picking) return false;
        float max = Math.max(0, listed.size() * ROW - (Phone.H - 14 - LIST_Y));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 22));
        return true;
    }
}
