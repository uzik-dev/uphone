package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What the player did with their legs and pickaxe: blocks walked, blocks mined and deaths, by day, and the week's
 * numbers of friends who share theirs.
 */
public class HealthApp extends App {
    private static final int WALKED = 0, MINED = 1, DIED = 2, DAYS = 14;
    private static final float CARD_Y = Phone.STATUS + 40, CHART_Y = CARD_Y + 58, SHARE_Y = CHART_Y + 74, LIST_Y = SHARE_Y + 46, ROW = 26;
    private static final long PUBLISH_MS = 600_000;

    private record Friend(String nick, long walked, long mined, long died) {
    }

    private List<Friend> friends = new ArrayList<>();
    private double x = Double.NaN, z, step;
    private boolean dead, dirty;
    private long savedAt, publishedAt;
    private float scroll, scrollMax;

    public HealthApp() {
        super("health");
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> add(MINED, 1));
        Messenger.HANDLERS.put("health_top", m -> {
            List<Friend> read = new ArrayList<>();
            for (JsonElement e : m.getAsJsonArray("list")) {
                JsonObject f = e.getAsJsonObject();
                read.add(new Friend(f.get("nick").getAsString(), f.get("steps").getAsLong(), f.get("mined").getAsLong(),
                        f.get("deaths").getAsLong()));
            }
            friends = read;
        });
    }

    private void add(int what, int n) {
        var days = PhoneConfig.get().fitness;
        String today = LocalDate.now().toString();
        int[] counts = days.computeIfAbsent(today, k -> new int[3]);
        counts[what] += n;
        String oldest = LocalDate.now().minusDays(DAYS).toString();
        days.keySet().removeIf(day -> day.compareTo(oldest) < 0);
        dirty = true;
    }

    private static int[] day(LocalDate date) {
        int[] counts = PhoneConfig.get().fitness.get(date.toString());
        return counts == null || counts.length < 3 ? new int[3] : counts;
    }

    private static long week(int what) {
        long sum = 0;
        for (int i = 0; i < 7; i++) sum += day(LocalDate.now().minusDays(i))[what];
        return sum;
    }

    @Override
    public void backgroundTick() {
        var p = Minecraft.getInstance().player;
        if (p == null) {
            x = Double.NaN;
            dead = false;
        } else {
            // Only walking counts: not riding, flying or being teleported.
            double moved = Double.isNaN(x) ? 0 : Math.hypot(p.getX() - x, p.getZ() - z);
            x = p.getX();
            z = p.getZ();
            if (moved < 3 && p.onGround() && !p.isPassenger() && !p.getAbilities().flying) step += moved;
            if (step >= 1) {
                add(WALKED, (int) step);
                step -= (int) step;
            }
            if (p.isDeadOrDying() && !dead) add(DIED, 1);
            dead = p.isDeadOrDying();
        }
        long now = System.currentTimeMillis();
        if (dirty && now - savedAt > 30_000) {
            savedAt = now;
            dirty = false;
            PhoneConfig.get().save();
        }
        // Said once on every new connection, also when sharing is off: it may have been turned off while offline.
        if (!Relay.more()) publishedAt = 0;
        else if (publishedAt == 0 || PhoneConfig.get().shareHealth && now - publishedAt > PUBLISH_MS) publish();
    }

    @Override
    public void lineChanged() {
        friends = new ArrayList<>();
        publishedAt = 0;
    }

    /**
     * Says this week's numbers to the friends in Contacts (or takes them back) and asks for theirs. With sharing off
     * no numbers and no names are sent.
     */
    private void publish() {
        if (!Relay.more()) return;
        PhoneConfig cfg = PhoneConfig.get();
        JsonObject o = Relay.json("health");
        o.addProperty("share", cfg.shareHealth);
        o.addProperty("steps", cfg.shareHealth ? week(WALKED) : 0);
        o.addProperty("mined", cfg.shareHealth ? week(MINED) : 0);
        o.addProperty("deaths", cfg.shareHealth ? week(DIED) : 0);
        JsonArray to = new JsonArray();
        // A game server is told only of those it sees anyway, not of everyone in Contacts.
        if (cfg.shareHealth) cfg.contacts.stream().filter(c -> !Relay.game() || Messenger.online(c.nick)).forEach(c -> to.add(c.nick));
        o.add("to", to);
        if (Relay.send(o)) publishedAt = System.currentTimeMillis();
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        scroll = 0;
        publish();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        LocalDate today = LocalDate.now();
        int[] now = day(today);
        String[] keys = {"uphone.health.walked", "uphone.health.mined", "uphone.health.deaths"};
        int[] colors = {0xFF34C759, 0xFFFF9500, 0xFFFF3B30};
        float third = (w - 36) / 3f;
        for (int i = 0; i < 3; i++) {
            float x = 12 + i * (third + 6);
            Draw.roundRect(g, x, CARD_Y, third, 50, Ui.RADIUS, Ui.CELL);
            Draw.centered(g, String.valueOf(now[i]), x + third / 2, CARD_Y + 10, colors[i]);
            Draw.centered(g, Draw.fit(tr(keys[i]), third - 4), x + third / 2, CARD_Y + 23, Ui.SECONDARY);
            Draw.centered(g, Draw.fit(tr("uphone.health.week", week(i)), third - 4), x + third / 2, CARD_Y + 37, Ui.SECONDARY);
        }
        // Blocks walked, the last seven days.
        Draw.roundRect(g, 12, CHART_Y, w - 24, 66, Ui.RADIUS, Ui.CELL);
        int most = 1;
        for (int i = 0; i < 7; i++) most = Math.max(most, day(today.minusDays(i))[WALKED]);
        float column = (w - 40) / 7f;
        for (int i = 0; i < 7; i++) {
            LocalDate date = today.minusDays(6 - i);
            float x = 20 + i * column, bar = Math.max(1.5f, 44f * day(date)[WALKED] / most);
            Draw.roundRect(g, x + column / 2 - 5, CHART_Y + 50 - bar, 10, bar, 3, i == 6 ? colors[0] : 0xFFA8E6B5);
            Draw.centered(g, date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Phone.locale()), x + column / 2, CHART_Y + 54, Ui.SECONDARY);
        }
        Draw.roundRect(g, 12, SHARE_Y, w - 24, 26, Ui.RADIUS, Ui.CELL);
        Draw.text(g, Draw.fit(tr("uphone.health.share"), w - 80), 22, SHARE_Y + 9, Ui.LABEL);
        Ui.toggle(g, w - 58, SHARE_Y + 3, PhoneConfig.get().shareHealth);
        Draw.text(g, tr("uphone.health.friends"), 16, LIST_Y - 13, Ui.SECONDARY);

        List<Friend> list = new ArrayList<>(friends);
        list.add(new Friend(Messenger.me(), week(WALKED), week(MINED), week(DIED)));
        list.sort(Comparator.comparingLong((Friend f) -> -f.walked));
        float bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Friend f = list.get(i);
            boolean me = f.nick.equalsIgnoreCase(Messenger.me());
            Draw.roundRect(g, 12, y, w - 24, ROW - 3, 8, me ? 0xFFD7E9FF : Ui.CELL);
            int text = me ? 0xFF000000 : Ui.LABEL;
            // Not logged in yet, one is still oneself by the game's name.
            String nick = f.nick.isEmpty() ? Minecraft.getInstance().getUser().getName() : f.nick;
            Draw.text(g, (i + 1) + ". " + Draw.fit(PhoneConfig.nameOf(nick), w - 140), 20, y + 8, text);
            Draw.right(g, f.walked + " · " + f.mined + " · " + f.died, w - 20, y + 8, me ? 0xFF555560 : Ui.SECONDARY);
        }
        g.disableScissor();
        scrollMax = Math.max(0, list.size() * ROW - (bottom - LIST_Y));
        scroll = Math.min(scroll, scrollMax);
    }

    @Override
    public boolean click(double mx, double my) {
        if (!Draw.inside(mx, my, 12, SHARE_Y, Phone.W - 24, 26)) return false;
        PhoneConfig cfg = PhoneConfig.get();
        cfg.shareHealth = !cfg.shareHealth;
        cfg.save();
        publish();
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 20));
        return true;
    }
}
