package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Stashes;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.util.Comparator;
import java.util.List;

/** The darknet's stashes: leave one where you stand, and see how far the others are and which way. */
public class StashApp extends App {
    private static final float NOTE_Y = 62, TO_Y = 92, BUTTON_Y = 122, LIST_Y = 172, ROW = 40;
    private static final int PURPLE = 0xFFB078FF, DIM = 0xFF8E8AA0, PANEL = 0xFF1C1828;
    private final TextField note = new TextField(80), to = new TextField(16);
    private float scroll;
    private long askedAt;
    /** The list as last drawn: a click means the row that was seen. */
    private List<Stashes.Stash> shown = List.of();

    public StashApp() {
        super("stash");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF0C0A12;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        scroll = 0;
        askedAt = 0;
    }

    private static double distance(Stashes.Stash s) {
        var p = Minecraft.getInstance().player;
        var level = Minecraft.getInstance().level;
        if (p == null || level == null || !level.dimension().identifier().getPath().equals(s.dim())) return Double.MAX_VALUE;
        return Math.sqrt(p.distanceToSqr(s.x() + 0.5, s.y(), s.z() + 0.5));
    }

    /** An arrow by where the player looks: up is straight ahead. */
    private static String arrow(Stashes.Stash s) {
        var p = Minecraft.getInstance().player;
        double to = Math.toDegrees(Math.atan2(-(s.x() + 0.5 - p.getX()), s.z() + 0.5 - p.getZ()));
        int eighth = Math.floorMod((int) Math.round((to - p.getYRot()) / 45), 8);
        return new String[]{"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"}[eighth];
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (System.currentTimeMillis() - askedAt > 15_000) {
            askedAt = System.currentTimeMillis();
            Stashes.refresh();
        }
        int w = Phone.W;
        Ui.largeTitle(g, title(), 0xFFFFFFFF);
        note.placeholder = tr("uphone.stash.note");
        to.placeholder = tr("uphone.stash.to");
        for (float y : new float[]{NOTE_Y, TO_Y}) Draw.roundRect(g, 12, y, w - 24, 24, 9, PANEL);
        note.render(g, 22, NOTE_Y + 8, w - 44, 0xFFFFFFFF, DIM);
        to.render(g, 22, TO_Y + 8, w - 44, 0xFFFFFFFF, DIM);
        Draw.roundRect(g, 12, BUTTON_Y, w - 24, 24, 9, Draw.inside(mx, my, 12, BUTTON_Y, w - 24, 24) ? 0xFF8C55E0 : 0xFF7440C8);
        Draw.centered(g, Draw.fit(tr("uphone.stash.leave"), w - 32), w / 2f, BUTTON_Y + 8, 0xFFFFFFFF);
        String state = Stashes.silent() ? "uphone.stash.silent" : Stashes.full() ? "uphone.stash.full" : "uphone.stash.anon";
        Draw.centered(g, Draw.fit(tr(state), w - 16), w / 2f, BUTTON_Y + 32, DIM);
        shown = Stashes.list().stream().sorted(Comparator.comparingDouble(StashApp::distance)).toList();
        if (shown.isEmpty()) {
            Draw.centered(g, tr("uphone.stash.none"), w / 2f, LIST_Y + 40, DIM);
            return;
        }
        scroll = Math.max(0, Math.min(scroll, shown.size() * ROW - (Phone.H - 14 - LIST_Y)));
        Draw.clip(g, 0, (int) LIST_Y, w, Phone.H - 14);
        for (int i = 0; i < shown.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            Stashes.Stash s = shown.get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, PANEL);
            String mark = s.mine() ? tr("uphone.stash.mine") + " · " : s.forMe() ? tr("uphone.stash.for_you") + " · " : "";
            Draw.text(g, Draw.fit(mark + (s.note().isEmpty() ? "—" : s.note()), w - 80), 20, y + 7,
                    s.forMe() ? PURPLE : 0xFFFFFFFF);
            double far = distance(s);
            String where = s.x() + " " + s.y() + " " + s.z()
                    + (far == Double.MAX_VALUE ? " · " + s.dim() : " · " + Math.round(far) + " m " + arrow(s));
            Draw.text(g, Draw.fit(where, w - 80), 20, y + 22, DIM);
            Draw.circle(g, w - 28, y + (ROW - 4) / 2f, 9, 0xFF2E2840);
            Draw.centered(g, s.mine() || s.forMe() ? "✓" : "×", w - 27.5f, y + (ROW - 4) / 2f - 4, 0xFFFFFFFF);
        }
        g.disableScissor();
    }

    private void leave() {
        if (note.value().isBlank() || !Stashes.leave(note.value().strip(), to.value().strip())) return;
        note.set("");
        unfocus();
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        unfocus();
        if (Draw.inside(mx, my, 12, NOTE_Y, w - 24, 24)) {
            note.focus(true);
        } else if (Draw.inside(mx, my, 12, TO_Y, w - 24, 24)) {
            to.focus(true);
        } else if (Draw.inside(mx, my, 12, BUTTON_Y, w - 24, 24)) {
            leave();
        } else {
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (my < LIST_Y || mx < w - 40 || i < 0 || i >= shown.size()) return false;
            Stashes.take(shown.get(i));
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll -= (float) amount * 20;
        return true;
    }

    @Override
    public void unfocus() {
        note.focus(false);
        to.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return note.focused() || to.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN) leave();
        else if (note.focused()) note.key(event);
        else to.key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return note.focused() ? note.chr(event) : to.chr(event);
    }
}
