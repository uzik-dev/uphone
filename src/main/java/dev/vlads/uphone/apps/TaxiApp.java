package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;

import java.util.List;

/**
 * "Come to me": one tap asks a friend over, and when they agree both see an arrow and the metres left, until they meet.
 * Places are told only while such a ride is on, and only to the one friend in it.
 */
public class TaxiApp extends App {
    private static final long ANSWER_MS = 60_000, SILENT_MS = 60_000;
    /** How near over the ground, and in height, counts as having met. */
    private static final int MET = 8, MET_UP = 4;
    private static final float SWITCH_Y = Phone.STATUS + 88, SWITCH_H = 28, LIST_Y = Phone.STATUS + 124, ROW = 34;

    private enum Stage {
        NONE, CALLING, RINGING, RIDING
    }

    private Stage stage = Stage.NONE;
    /** Who the ride is with, and whether it is this player who is waiting to be reached. */
    private String friend = "", note = "";
    private boolean waiting;
    /** The friend's last word of where they are. */
    private int x, z;
    /** Their height, or null while it is not known. */
    private Integer height;
    private String dim = "", server = "";
    private long heard;
    private int ticks;
    private float scroll, scrollMax;
    /** Too many calls in a hurry make the call button rest. */
    private final TaxiRules rules = new TaxiRules();

    public TaxiApp() {
        super("taxi");
        Peer.on("taxi", this::hear);
    }

    @Override
    public int badge() {
        return stage == Stage.RINGING ? 1 : 0;
    }

    // ---- the line ----

    private static JsonObject answer(String word) {
        JsonObject o = new JsonObject();
        o.addProperty("a", word);
        return o;
    }

    private boolean say(String word) {
        JsonObject o = answer(word);
        LocalPlayer me = Minecraft.getInstance().player;
        // Where one stands goes with a ride only: not with "no", not with "over".
        if (me != null && (word.equals("call") || word.equals("yes") || word.equals("at"))) {
            o.addProperty("x", me.getBlockX());
            o.addProperty("y", me.getBlockY());
            o.addProperty("z", me.getBlockZ());
            o.addProperty("d", Pocket.dimension());
            o.addProperty("s", Locations.server(Minecraft.getInstance()));
        }
        return Peer.send(friend, "taxi", o);
    }

    private void hear(String from, JsonObject o) {
        if (!Pocket.has(Pocket.friends(), from)) return;
        String word = o.get("a").getAsString();
        boolean with = from.equalsIgnoreCase(friend);
        if (word.equals("call")) {
            if (stage != Stage.NONE && !with) return;
            if (stage == Stage.NONE && (!Home.has(this) || PhoneConfig.get().taxiOff)) {
                // Not a taxi driver, or no taxi on this phone: no notification, and the caller is told at once.
                Peer.send(from, "taxi", answer("no"));
                return;
            }
            friend = from;
            stage = Stage.RINGING;
            waiting = false;
            place(o);
            if (!Messenger.muted(from)) {
                Banner.notify(this, title(), tr("uphone.taxi.calls", PhoneConfig.nameOf(from)));
                Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.7f, 0.8f);
            }
        } else if (!with || stage == Stage.NONE) {
            return;
        } else if (word.equals("yes") && stage == Stage.CALLING) {
            stage = Stage.RIDING;
            place(o);
            Banner.notify(this, title(), tr("uphone.taxi.coming", PhoneConfig.nameOf(from)));
        } else if (word.equals("at") && stage == Stage.RIDING) {
            place(o);
        } else if (word.equals("no")) {
            end(stage == Stage.CALLING ? "uphone.taxi.declined" : "uphone.taxi.cancelled");
        } else if (word.equals("over") && stage == Stage.RIDING) {
            end("uphone.taxi.arrived");
        }
    }

    private void place(JsonObject o) {
        x = o.get("x").getAsInt();
        z = o.get("z").getAsInt();
        height = o.has("y") ? o.get("y").getAsInt() : null;
        dim = ListData.clean(o.get("d").getAsString(), 64);
        server = ListData.clean(o.get("s").getAsString(), 128);
        heard = System.currentTimeMillis();
    }

    /** Where one stands is not for whoever has that name on the other line. */
    @Override
    public void lineChanged() {
        end("uphone.taxi.cancelled");
    }

    private void end(String why) {
        if (stage == Stage.NONE) return;
        stage = Stage.NONE;
        note = why;
        Banner.notify(this, title(), tr(why));
    }

    /** The friend is in the same world, so their numbers mean something here. */
    private boolean near() {
        String mine = Locations.server(Minecraft.getInstance());
        return dim.equals(Pocket.dimension()) && (Avatar.info(friend) != null || !mine.isEmpty() && mine.equals(server));
    }

    /** How far above the player the friend is (below is negative), when that is enough to matter. */
    private int above() {
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null || height == null) return 0;
        int up = height - me.getBlockY();
        return Math.abs(up) > MET_UP ? up : 0;
    }

    /** What the island shows while a ride is on: the metres to the friend, or dots while the call is not answered. Null when none. */
    public String live() {
        if (stage == Stage.NONE) return null;
        return stage == Stage.RIDING && near() ? tr("uphone.island.metres", Pocket.far(x, z)) : "...";
    }

    @Override
    public void backgroundTick() {
        if (stage == Stage.NONE) return;
        long now = System.currentTimeMillis();
        if (Minecraft.getInstance().player == null) {
            stage = Stage.NONE;
            return;
        }
        if (now - heard > (stage == Stage.RIDING ? SILENT_MS : ANSWER_MS)) {
            end("uphone.taxi.silent");
            return;
        }
        if (stage != Stage.RIDING || ++ticks % 60 != 0) return;
        say("at");
        if (near() && Pocket.far(x, z) <= MET && above() == 0) {
            say("over");
            end("uphone.taxi.arrived");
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
        scroll = 0;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null) return;
        if (stage == Stage.NONE) {
            Pocket.wrap(g, tr(note.isEmpty() ? "uphone.taxi.hint" : note), w / 2f, Phone.STATUS + 44, w - 32, Ui.SECONDARY, true);
            Draw.roundRect(g, 12, SWITCH_Y, w - 24, SWITCH_H, 9, Ui.CELL);
            Draw.text(g, Draw.fit(tr("uphone.taxi.not_driver"), w - 90), 22, SWITCH_Y + 10, Ui.LABEL);
            Ui.toggle(g, w - 58, SWITCH_Y + 4, PhoneConfig.get().taxiOff);
            List<String> friends = Pocket.friends();
            if (friends.isEmpty() || !Relay.tables()) {
                Pocket.wrap(g, tr(friends.isEmpty() ? "uphone.taxi.no_friends" : "uphone.settings.offline"), w / 2f, 180, w - 40,
                        Ui.SECONDARY, true);
                return;
            }
            float bottom = Phone.H - 14;
            int rest = rules.left(System.currentTimeMillis());
            Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
            for (int i = 0; i < friends.size(); i++) {
                float y = LIST_Y + i * ROW - scroll;
                if (y < LIST_Y - ROW || y > bottom) continue;
                String nick = friends.get(i);
                Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
                Avatar.player(g, nick, 18, y + 4, 22, Ui.CELL);
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), w - 120), 46, y + 11, Ui.LABEL);
                if (Messenger.online(nick)) {
                    if (rest > 0) Pocket.button(g, -1, -1, w - 68, y + 5, 50, 20, tr("uphone.taxi.rest", rest), Ui.SECONDARY, 0xFFFFFFFF);
                    else Pocket.button(g, mx, my, w - 68, y + 5, 50, 20, tr("uphone.taxi.call"), Ui.BLUE, 0xFFFFFFFF);
                } else {
                    Draw.right(g, tr("uphone.taxi.offline"), w - 20, y + 11, Ui.SECONDARY);
                }
            }
            g.disableScissor();
            scrollMax = Math.max(0, friends.size() * ROW - (bottom - LIST_Y));
            scroll = Math.max(0, Math.min(scroll, scrollMax));
            return;
        }
        Draw.roundRect(g, 12, Phone.STATUS + 44, w - 24, 210, 14, Ui.CELL);
        Avatar.player(g, friend, w / 2f - 24, Phone.STATUS + 58, 48, Ui.CELL);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(friend), w - 40), w / 2f, Phone.STATUS + 114, Ui.LABEL);
        String where = stage == Stage.CALLING ? "" : near() ? tr("uphone.places.distance", Pocket.far(x, z))
                : dim.equals(Pocket.dimension()) ? tr("uphone.taxi.elsewhere") : Pocket.dimensionName(dim);
        int up = near() && stage != Stage.CALLING ? above() : 0;
        if (up != 0) where += " · " + tr(up > 0 ? "uphone.taxi.above" : "uphone.taxi.below", Math.abs(up));
        Draw.centered(g, Draw.fit(where, w - 40), w / 2f, Phone.STATUS + 128, Ui.SECONDARY);
        String status = stage == Stage.CALLING ? "uphone.taxi.ringing" : stage == Stage.RINGING ? "uphone.taxi.asks"
                : waiting ? "uphone.taxi.on_way" : "uphone.taxi.go";
        Pocket.wrap(g, tr(status), w / 2f, Phone.STATUS + 146, w - 40, Ui.LABEL, true);
        // An arrow toward the other one, once the ride is on.
        if (stage == Stage.RIDING && near()) {
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(w / 2f, Phone.STATUS + 204);
            pose.rotate((float) Math.toRadians(Math.toDegrees(Math.atan2(-(x + 0.5 - me.getX()), z + 0.5 - me.getZ())) - me.getYRot()));
            pose.scale(2.4f, 2.4f);
            for (int i = 0; i < 6; i++) Draw.rect(g, -1 - i, -9 + i * 1.5f, 2 + 2 * i, 1.5f, 0xFF29B34A);
            Draw.rect(g, -2, 0, 4, 8, 0xFF29B34A);
            pose.popMatrix();
        }
        float y = Phone.STATUS + 268;
        if (stage == Stage.RINGING) {
            float half = (w - 30) / 2f;
            Pocket.button(g, mx, my, 12, y, half, 30, tr("uphone.taxi.go_button"), 0xFF34C759, 0xFFFFFFFF);
            Pocket.button(g, mx, my, 18 + half, y, half, 30, tr("uphone.taxi.no"), 0xFFFF3B30, 0xFFFFFFFF);
        } else {
            Pocket.button(g, mx, my, 12, y, w - 24, 30, tr("uphone.taxi.cancel"), 0xFFFF3B30, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, this::touch);
    }

    private boolean touch(double mx, double my) {
        int w = Phone.W;
        if (stage == Stage.NONE) {
            if (my >= SWITCH_Y && my < SWITCH_Y + SWITCH_H) {
                PhoneConfig cfg = PhoneConfig.get();
                cfg.taxiOff = !cfg.taxiOff;
                cfg.save();
                phone.click();
                return true;
            }
            if (my < LIST_Y || my >= Phone.H - 14 || !Relay.tables()) return false;
            List<String> friends = Pocket.friends();
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (i < 0 || i >= friends.size() || mx < w - 68 || !Messenger.online(friends.get(i))) return false;
            if (!rules.call(System.currentTimeMillis())) return false;
            friend = friends.get(i);
            if (!say("call")) return false;
            stage = Stage.CALLING;
            waiting = true;
            note = "";
            dim = Pocket.dimension();
            x = z = 0;
            height = null;
            server = "";
            heard = System.currentTimeMillis();
        } else {
            float y = Phone.STATUS + 268;
            if (my < y || my >= y + 30) return false;
            if (stage == Stage.RINGING && mx < w / 2.0) {
                if (!say("yes")) return false;
                stage = Stage.RIDING;
                heard = System.currentTimeMillis();
            } else {
                say("no");
                stage = Stage.NONE;
                note = "";
            }
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 22));
        return true;
    }
}
