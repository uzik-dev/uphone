package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/** What was complained about in Tik-Tak, for the seller: each thing is deleted or kept. */
final class LoopsReports {
    private static final float TOP = Phone.STATUS + 26, ROW = 56;

    private record Report(boolean comment, long id, String from, String text, int count) {
    }

    private final List<Report> list = new ArrayList<>();
    private boolean loaded;
    private float scroll, scrollMax;

    LoopsReports() {
        Messenger.HANDLERS.put("loop_reports", m -> {
            list.clear();
            read(m, "clips", false);
            read(m, "comments", true);
            loaded = true;
        });
    }

    private void read(JsonObject m, String key, boolean comment) {
        for (JsonElement e : m.getAsJsonArray(key)) {
            JsonObject r = e.getAsJsonObject();
            list.add(new Report(comment, r.get("id").getAsLong(), r.get("from").getAsString(), r.get("text").getAsString(),
                    r.get("reports").getAsInt()));
        }
    }

    void open() {
        list.clear();
        loaded = false;
        scroll = 0;
        Relay.send(Relay.json("loop_reports"));
    }

    void render(GuiGraphicsExtractor g) {
        int w = Phone.W, h = Phone.H;
        Draw.rect(g, 0, 0, w, h, 0xFF000000);
        float y = TOP - scroll;
        Draw.clip(g, 0, (int) TOP, w, h);
        for (Report r : list) {
            Draw.roundRect(g, 10, y, w - 20, ROW - 4, 6, 0xFF1C1C1E);
            String head = I18n.get(r.comment ? "uphone.loops.report_comment" : "uphone.loops.report_video",
                    PhoneConfig.nameOf(r.from), r.count);
            Draw.text(g, Draw.fit(head, w - 40), 18, y + 5, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(r.text.isEmpty() ? I18n.get("uphone.loops.no_caption") : r.text, w - 40), 18, y + 17, 0xFFB4B4BC);
            Draw.text(g, I18n.get("uphone.loops.keep"), 18, y + 34, 0xFF0A84FF);
            Draw.right(g, I18n.get("uphone.loops.delete"), w - 18, y + 34, 0xFFFF3B30);
            y += ROW;
        }
        g.disableScissor();
        scrollMax = Math.max(0, list.size() * ROW - (h - TOP - 8));
        scroll = Math.min(scroll, scrollMax);
        Draw.text(g, "<", 12, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.centered(g, I18n.get("uphone.loops.reports"), w / 2f, Phone.STATUS + 8, 0xFFFFFFFF);
        if (list.isEmpty()) Draw.centered(g, I18n.get(loaded ? "uphone.loops.no_reports" : "uphone.loops.loading"), w / 2f, 180, 0xFFB4B4BC);
    }

    /** False for a tap on the back arrow's place. */
    boolean click(double mx, double my) {
        if (my >= Phone.STATUS && my < TOP && mx < 40) return false;
        if (my < TOP) return true;
        int i = (int) ((my - TOP + scroll) / ROW);
        if (i < 0 || i >= list.size() || (my - TOP + scroll) % ROW < 28) return true;
        Report r = list.get(i);
        if (mx < Phone.W / 2f) {
            JsonObject o = Relay.json("loop_dismiss");
            o.addProperty(r.comment ? "comment" : "id", r.id);
            Relay.send(o); // answered with the list as it is now
        } else {
            JsonObject o = Relay.json(r.comment ? "loop_comment_delete" : "loop_delete");
            o.addProperty("id", r.id);
            if (Relay.send(o)) Relay.send(Relay.json("loop_reports"));
        }
        return true;
    }

    void scroll(float by) {
        scroll = Math.max(0, Math.min(scrollMax, scroll + by));
    }
}
