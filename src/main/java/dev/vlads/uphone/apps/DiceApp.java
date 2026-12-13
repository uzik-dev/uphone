package dev.vlads.uphone.apps;

import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** One or two dice, or a coin; the result can be sent into a chat, marked as coming from the phone. */
public class DiceApp extends App {
    private static final long ROLL_MS = 900, FACE_MS = 80;
    private static final int ONE = 0, TWO = 1, COIN = 2;
    private static final float CHIP_Y = 70, AREA_Y = 106, ROLL_Y = 322, SEND_Y = 362, LIST_Y = 70, ROW = 38;
    /** Which of the nine places on a die have a pip, for 1 to 6. */
    private static final int[] PIPS = {0b000010000, 0b100000001, 0b100010001, 0b101000101, 0b101010101, 0b101101101};

    private final Random random = new Random();
    private int mode = ONE, a = 1, b = 6;
    private boolean heads = true, rolled, picking;
    private long rolledAt, face;
    /** Chats this result has gone to already. */
    private final List<String> sentTo = new ArrayList<>();
    private String note = "";
    private float scroll;

    public DiceApp() {
        super("dice");
    }

    private boolean rolling() {
        return System.currentTimeMillis() - rolledAt < ROLL_MS;
    }

    private void roll() {
        if (rolling()) return;
        a = 1 + random.nextInt(6);
        b = 1 + random.nextInt(6);
        heads = random.nextBoolean();
        rolled = true;
        rolledAt = System.currentTimeMillis();
        face = 0;
        sentTo.clear();
        note = "";
    }

    @Override
    public void tick() {
        if (rolledAt == 0) return;
        long step = (System.currentTimeMillis() - rolledAt) / FACE_MS;
        if (rolling()) {
            if (step != face) Phone.sound(mode == COIN ? SoundEvents.NOTE_BLOCK_CHIME.value() : SoundEvents.WOOD_PLACE,
                    mode == COIN ? 1.8f : 1.4f + random.nextFloat() * 0.4f, 0.35f);
            face = step;
        } else {
            Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.4f, 0.5f);
            rolledAt = 0;
        }
    }

    /** The line that goes into a chat. */
    private String message() {
        if (mode == COIN) return tr("uphone.dice.msg_coin", tr(heads ? "uphone.dice.heads" : "uphone.dice.tails"));
        return mode == ONE ? tr("uphone.dice.msg_one", a) : tr("uphone.dice.msg_two", a, b, a + b);
    }

    private static List<Messenger.Chat> chats() {
        return Messenger.chats().stream().filter(c -> !Messenger.blocked(c)).toList();
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        picking = false;
        note = "";
        rolledAt = 0; // a roll left unfinished has landed by now
    }

    @Override
    public boolean back() {
        if (!picking) return false;
        picking = false;
        return true;
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, picking ? this::renderPick : this::renderMain);
    }

    private static float chipW() {
        return (Phone.W - 32) / 3f;
    }

    private void renderMain(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        float cx = w / 2f;
        Ui.largeTitle(g, Draw.fit(title(), (w - 24) / 2f), Ui.LABEL);
        String[] modes = {"one", "two", "coin"};
        for (int i = 0; i < 3; i++) {
            float x = 12 + i * (chipW() + 4);
            Draw.roundRect(g, x, CHIP_Y, chipW(), 22, 8, mode == i ? Ui.BLUE : Ui.CELL);
            Draw.centered(g, Draw.fit(tr("uphone.dice." + modes[i]), chipW() - 4), x + chipW() / 2, CHIP_Y + 7,
                    mode == i ? 0xFFFFFFFF : Ui.LABEL);
        }
        Draw.roundRect(g, 12, AREA_Y, w - 24, 170, 16, 0xFF1F6F4A);
        boolean rolling = rolling();
        float t = rolling ? (System.currentTimeMillis() - rolledAt) / (float) ROLL_MS : 1;
        if (mode == COIN) {
            coin(g, cx, AREA_Y + 85, t);
        } else if (mode == ONE) {
            die(g, cx, AREA_Y + 85, 72, rolling ? shown(0) : a, t);
        } else {
            die(g, cx - 40, AREA_Y + 85, 60, rolling ? shown(0) : a, t);
            die(g, cx + 40, AREA_Y + 85, 60, rolling ? shown(1) : b, t);
        }
        if (rolled && !rolling) {
            String result = mode == COIN ? tr(heads ? "uphone.dice.heads" : "uphone.dice.tails")
                    : mode == ONE ? String.valueOf(a) : a + " + " + b + " = " + (a + b);
            Draw.centered(g, result, cx, 290, 2, Ui.LABEL);
        }
        Pocket.button(g, mx, my, 20, ROLL_Y, w - 40, 32, tr(mode == COIN ? "uphone.dice.flip" : "uphone.dice.roll"),
                Ui.BLUE, 0xFFFFFFFF);
        if (rolled && !rolling) Pocket.button(g, mx, my, 20, SEND_Y, w - 40, 26, tr("uphone.dice.send"), Ui.CELL, Ui.BLUE);
        if (!note.isEmpty()) Draw.centered(g, Draw.fit(note, w - 12), cx, SEND_Y + 34, Ui.SECONDARY);
    }

    /** A face that keeps changing while the die rolls. */
    private int shown(int die) {
        long step = (System.currentTimeMillis() - rolledAt) / FACE_MS;
        return 1 + (int) Math.floorMod((step + 1) * (die == 0 ? 7919 : 104_729) + rolledAt, 6L);
    }

    private static void die(GuiGraphicsExtractor g, float cx, float cy, float size, int value, float t) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy - (float) Math.abs(Math.sin(t * Math.PI * 3)) * 30 * (1 - t));
        pose.rotate((float) ((1 - t) * (1 - t) * Math.PI * 4));
        float h = size / 2;
        Draw.roundRect(g, -h, -h, size, size, size * 0.18f, 0xFFF8F8F6);
        for (int i = 0; i < 9; i++) {
            if ((PIPS[value - 1] & 1 << i) == 0) continue;
            Draw.circle(g, (i % 3 - 1) * size * 0.28f, (i / 3 - 1) * size * 0.28f, size * 0.085f, 0xFF1C1C1E);
        }
        pose.popMatrix();
    }

    /** The coin turns over and over on its way up and down. */
    private void coin(GuiGraphicsExtractor g, float cx, float cy, float t) {
        double turn = t < 1 ? t * Math.PI * 8 : 0;
        boolean side = Math.cos(turn) >= 0 ? heads : !heads;
        float flat = (float) Math.max(0.08, Math.abs(Math.cos(turn)));
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy - (float) Math.sin(t * Math.PI) * 45);
        pose.scale(1, flat);
        Draw.circle(g, 0, 0, 46, 0xFFB98A16);
        Draw.circle(g, 0, 0, 42, 0xFFF2C744);
        Draw.circle(g, 0, 0, 34, 0xFFE0AE2A);
        Draw.circle(g, 0, 0, 32, 0xFFF2C744);
        if (side) { // a crown for heads, a one for tails
            Draw.rect(g, -17, 4, 34, 8, 0xFF8A6208);
            for (int i = -1; i <= 1; i++) {
                Draw.rect(g, i * 14 - 3, -10, 6, 16, 0xFF8A6208);
                Draw.circle(g, i * 14, -12, 4, 0xFF8A6208);
            }
        } else {
            Draw.centered(g, "1", 0, -14, 4, 0xFF8A6208);
        }
        pose.popMatrix();
    }

    private void renderPick(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.dice.back"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(message(), w - 16), w / 2f, 52, Ui.SECONDARY);
        List<Messenger.Chat> chats = chats();
        if (Relay.status() != Relay.Status.ONLINE || chats.isEmpty()) {
            Pocket.wrap(g, tr(Relay.status() != Relay.Status.ONLINE ? "uphone.settings.offline" : "uphone.dice.no_chats"),
                    w / 2f, 180, w - 40, Ui.SECONDARY, true);
            return;
        }
        scroll = Math.max(0, Math.min(scroll, chats.size() * ROW - (Phone.H - 14 - LIST_Y)));
        Draw.clip(g, 0, (int) LIST_Y, w, Phone.H - 14);
        Draw.roundRect(g, 12, LIST_Y - scroll, w - 24, chats.size() * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < chats.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            Messenger.Chat c = chats.get(i);
            Draw.text(g, Draw.fit(c.shown(), w - 90), 22, y + 15, Ui.LABEL);
            boolean done = sentTo.contains(c.id);
            Draw.right(g, tr(done ? "uphone.dice.sent" : "uphone.dice.to"), w - 22, y + 15, done ? Ui.SECONDARY : Ui.BLUE);
            if (i > 0) Draw.rect(g, 22, y, w - 34, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, picking ? this::clickPick : this::clickMain);
    }

    private boolean clickMain(double mx, double my) {
        int w = Phone.W;
        if (my >= CHIP_Y && my < CHIP_Y + 22) {
            if (rolling()) return true;
            mode = Math.max(0, Math.min(2, (int) ((mx - 12) / (chipW() + 4))));
            rolled = false;
            note = "";
        } else if (Draw.inside(mx, my, 12, AREA_Y, w - 24, 170) || Draw.inside(mx, my, 20, ROLL_Y, w - 40, 32)) {
            roll();
            return true;
        } else if (rolled && !rolling() && Draw.inside(mx, my, 20, SEND_Y, w - 40, 26)) {
            picking = true;
            scroll = 0;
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
        if (Relay.status() != Relay.Status.ONLINE || my < LIST_Y || my >= Phone.H - 14) return false;
        List<Messenger.Chat> chats = chats();
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i >= chats.size()) return false;
        Messenger.Chat c = chats.get(i);
        if (!sentTo.contains(c.id) && Messenger.send(c, message())) {
            sentTo.add(c.id);
            note = tr("uphone.dice.sent_to", c.shown());
            picking = false;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (!picking) return false;
        scroll = Math.max(0, scroll - (float) amount * 22); // render keeps it within the list
        return true;
    }
}
