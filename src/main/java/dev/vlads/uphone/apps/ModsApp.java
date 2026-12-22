package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Modrinth;
import dev.vlads.uphone.net.ModrinthRules;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.video.Frames;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mods and resource packs from Modrinth, found, fetched and switched on from the phone. Resource packs work at once;
 * a mod waits in the folder for the next start. Fetching and checking is {@link Modrinth}; this is the screen: a search
 * line, a row of categories that slides sideways, two buttons that go through the orders and the sides (or the
 * resolutions of a pack), and the list.
 */
public class ModsApp extends App {
    private static final float HEAD = 62, SEARCH_H = 26, CHIPS_Y = HEAD + SEARCH_H + 6, CHIP_H = 18, PILLS_Y = CHIPS_Y + CHIP_H + 4,
            LIST_Y = PILLS_Y + CHIP_H + 8, ROW = 46, TABS_Y = Phone.H - 52, BUTTON_W = 52, BUTTON_H = 20;
    /** The two small buttons of a pack in "Mine": a step up and a step down in priority, one over the other. */
    private static final float ARROW = 20, CAPTION = 12;
    private static final String[] TABS = {"uphone.mods.mods", "uphone.mods.packs", "uphone.mods.mine"};
    private static final long IDLE_MS = 700, CONFIRM_MS = 4000;

    private final TextField search = new TextField(40);
    private final List<Modrinth.Hit>[] hits = newLists();
    private final boolean[] loading = new boolean[2];
    private final String[] error = new String[2];
    private final String[] asked = {null, null};
    /** What each list is narrowed by: the category, the order, and the side of a mod or the resolution of a pack. */
    private final int[] chip = new int[2], sort = new int[2], extra = new int[2];
    private final float[] chipScroll = new float[2];
    private final Map<String, Modrinth.Job> jobs = new HashMap<>();
    private final Map<String, Identifier> icons = new HashMap<>();
    private final Set<String> iconAsked = new HashSet<>();
    private int tab;
    private int seq;
    private long editedAt;
    private String lastText = "";
    private float scroll, fromScroll;
    private double pressX, pressY;
    private boolean pressed, dragged, pressedChips;
    private float fromChips;
    private Modrinth.Hit page;
    private String confirm = "";
    private long confirmAt;

    @SuppressWarnings("unchecked")
    private static List<Modrinth.Hit>[] newLists() {
        return new List[]{new ArrayList<Modrinth.Hit>(), new ArrayList<Modrinth.Hit>()};
    }

    ModsApp() {
        super("mods");
    }

    @Override
    public int background() {
        return Style.page();
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        refresh(false);
    }

    private boolean mods() {
        return tab == 0;
    }

    // ---- searching ----

    private static List<String> categories(int which) {
        return which == 0 ? ModrinthRules.MOD_CATEGORIES : ModrinthRules.PACK_CATEGORIES;
    }

    private Modrinth.Filter filter(int which) {
        return new Modrinth.Filter(categories(which).get(chip[which]), which == 0 ? ModrinthRules.SIDES.get(extra[which]) : "any",
                which == 1 ? ModrinthRules.RESOLUTIONS.get(extra[which]) : "", sort[which]);
    }

    /** Asks Modrinth again when the question changed since the last time. */
    private void refresh(boolean force) {
        if (tab > 1 || dev.vlads.uphone.net.Link.down()) return;
        String key = search.value().strip() + "|" + chip[tab] + "|" + sort[tab] + "|" + extra[tab];
        if (!force && key.equals(asked[tab])) return;
        asked[tab] = key;
        int mine = ++seq, which = tab;
        loading[which] = true;
        error[which] = null;
        Modrinth.search(search.value(), which == 0, filter(which), list -> Minecraft.getInstance().execute(() -> {
            if (mine != seq && which == tab) return; // a newer question is on its way
            hits[which].clear();
            hits[which].addAll(list);
            loading[which] = false;
        }), code -> Minecraft.getInstance().execute(() -> {
            loading[which] = false;
            error[which] = code;
            asked[which] = null;
        }));
        scroll = 0;
    }

    @Override
    public void tick() {
        String now = search.value();
        if (!now.equals(lastText)) {
            lastText = now;
            editedAt = System.currentTimeMillis();
        } else if (editedAt != 0 && System.currentTimeMillis() - editedAt > IDLE_MS) {
            editedAt = 0;
            refresh(false);
        }
    }

    @Override
    public void backgroundTick() {
        for (Map.Entry<String, Modrinth.Job> e : jobs.entrySet()) {
            Modrinth.Job job = e.getValue();
            if (!job.done || job.cancelled || job.notified) continue;
            job.notified = true;
            finished(e.getKey(), job);
        }
    }

    /** An install ended: tell the player, and switch a pack on. */
    private void finished(String id, Modrinth.Job job) {
        if (job.failed) {
            Banner.notify(this, job.text, tr("uphone.mods.error." + job.code));
            return;
        }
        if (!job.packFile.isEmpty()) {
            PackControl.rescan();
            PackControl.set("file/" + job.packFile, true);
        }
        Banner.notify(this, job.text, tr(job.restart ? "uphone.mods.restart" : "uphone.mods.packon"));
    }

    // ---- pictures ----

    private Identifier icon(Modrinth.Hit h) {
        Identifier have = icons.get(h.id());
        if (have != null || h.iconUrl().isEmpty() || !iconAsked.add(h.id())) return have;
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            byte[] data = Modrinth.picture(h.iconUrl());
            if (data == null) return;
            try {
                NativeImage img = Frames.decodeIcon(data, 64);
                Minecraft.getInstance().execute(() -> {
                    Identifier id = UPhone.id("mods/" + h.id().toLowerCase());
                    Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone mod icon", img));
                    icons.put(h.id(), id);
                });
            } catch (java.io.IOException | RuntimeException e) {
                UPhone.LOG.debug("Bad mod picture", e);
            }
        });
        return null;
    }

    private void freePictures() {
        for (Identifier id : icons.values()) Minecraft.getInstance().getTextureManager().release(id);
        icons.clear();
        iconAsked.clear();
    }

    @Override
    public void hidden() {
        search.focus(false);
        pressed = false;
        if (icons.size() > 60) freePictures();
    }

    @Override
    public void removed() {
        freePictures();
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        if (page != null) {
            drawPage(g, page);
            return;
        }
        Style.header(g, tr("app.uphone.mods"));
        if (tab < 2) {
            Style.field(g, 12, HEAD, w - 24, SEARCH_H);
            search.placeholder = tr(mods() ? "uphone.mods.search.mods" : "uphone.mods.search.packs");
            search.render(g, 24, HEAD + 9, w - 48, Style.text(), Style.faint());
            drawChips(g, w);
            drawResults(g, w);
        } else {
            drawMine(g, w);
        }
        String[] names = new String[TABS.length];
        for (int i = 0; i < TABS.length; i++) names[i] = tr(TABS[i]);
        Style.tabs(g, TABS_Y, names, tab);
    }

    private String chipLabel(String id) {
        return tr("uphone.mods.chip." + (id.isEmpty() ? "all" : id));
    }

    /** Where the categories of the open list stand across the row, with the row slid by {@code chipScroll}: x and width. */
    private float[][] chipBoxes() {
        List<String> ids = categories(tab);
        float[][] boxes = new float[ids.size()][];
        float x = 10;
        for (int i = 0; i < boxes.length; i++) {
            float cw = Draw.font().width(chipLabel(ids.get(i))) + 12;
            boxes[i] = new float[]{x, cw};
            x += cw + 4;
        }
        return boxes;
    }

    private float chipsMax(float[][] boxes, int w) {
        float[] last = boxes[boxes.length - 1];
        return Math.max(0, last[0] + last[1] + 6 - w);
    }

    private void drawChips(GuiGraphicsExtractor g, int w) {
        List<String> ids = categories(tab);
        float[][] boxes = chipBoxes();
        chipScroll[tab] = Math.max(0, Math.min(chipsMax(boxes, w), chipScroll[tab]));
        Draw.clip(g, 0, CHIPS_Y, w, CHIPS_Y + CHIP_H);
        for (int i = 0; i < boxes.length; i++) {
            float x = boxes[i][0] - chipScroll[tab];
            if (x > w || x + boxes[i][1] < 0) continue;
            boolean on = chip[tab] == i;
            Draw.roundRect(g, x, CHIPS_Y, boxes[i][1], CHIP_H, CHIP_H / 2f, on ? Style.accent() : Style.tint());
            Draw.centered(g, chipLabel(ids.get(i)), x + boxes[i][1] / 2, CHIPS_Y + 5, on ? 0xFFFFFFFF : Style.text());
        }
        g.disableScissor();
        drawPills(g, w);
    }

    /** The text of the two buttons under the categories: the order, and the side (mods) or the resolution (packs). */
    private String[] pillTexts() {
        String sortText = tr("uphone.mods.sortby", tr("uphone.mods.sort." + ModrinthRules.SORTS.get(sort[tab])));
        String second = mods() ? tr("uphone.mods.sideby", tr("uphone.mods.side." + ModrinthRules.SIDES.get(extra[tab])))
                : tr("uphone.mods.resby", chipLabel(ModrinthRules.RESOLUTIONS.get(extra[tab])));
        return new String[]{sortText, second};
    }

    /** Where the two buttons stand: x and width of each, side by side from the left margin to the right one. */
    private float[][] pillBoxes(int w) {
        String[] texts = pillTexts();
        float room = w - 24 - 4, first = Math.min(room * 0.58f, Draw.font().width(texts[0]) + 14);
        return new float[][]{{12, first}, {12 + first + 4, room - first}};
    }

    private void drawPills(GuiGraphicsExtractor g, int w) {
        String[] texts = pillTexts();
        float[][] boxes = pillBoxes(w);
        for (int i = 0; i < 2; i++) {
            Draw.roundRect(g, boxes[i][0], PILLS_Y, boxes[i][1], CHIP_H, CHIP_H / 2f, Style.tint());
            Draw.centered(g, Draw.fit(texts[i], boxes[i][1] - 8), boxes[i][0] + boxes[i][1] / 2, PILLS_Y + 5, Style.text());
        }
    }

    private void drawResults(GuiGraphicsExtractor g, int w) {
        List<Modrinth.Hit> list = hits[tab];
        float max = Math.max(0, list.size() * ROW - (TABS_Y - LIST_Y - 6));
        scroll = Math.max(0, Math.min(max, scroll));
        Draw.clip(g, 0, LIST_Y, w, TABS_Y);
        if (!list.isEmpty()) Style.card(g, 8, LIST_Y - scroll, w - 16, list.size() * ROW);
        for (int i = 0; i < list.size(); i++) {
            Modrinth.Hit h = list.get(i);
            float y = LIST_Y + i * ROW - scroll;
            if (y > TABS_Y || y + ROW < LIST_Y) continue;
            drawIcon(g, h, 16, y + 6, 34);
            float room = w - 58 - BUTTON_W - 18;
            Draw.text(g, Draw.fit(h.title(), room), 58, y + 11, Style.text());
            Draw.text(g, Draw.fit(h.author() + " · " + count(h.downloads()), room), 58, y + 26, Style.faint());
            button(g, h, w - 16 - BUTTON_W, y + (ROW - BUTTON_H) / 2, BUTTON_W);
        }
        if (list.isEmpty()) {
            String text = dev.vlads.uphone.net.Link.down() ? offline() : loading[tab] ? tr("uphone.mods.loading")
                    : error[tab] != null ? tr("uphone.mods.error.net") : tr("uphone.mods.nothing");
            Draw.centered(g, Draw.fit(text, w - 24), w / 2f, LIST_Y + 40, Style.faint());
        }
        g.disableScissor();
    }

    /** Why the phone has no network: flight mode, too deep, or just no signal. */
    private static String offline() {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (dev.vlads.uphone.PhoneConfig.get().airplane) return tr("uphone.mods.offline");
        return tr(player != null && player.getY() < 0 ? "uphone.mods.underground" : "uphone.status.no_signal");
    }

    private void drawMine(GuiGraphicsExtractor g, int w) {
        List<String> packs = PackControl.ordered();
        List<Modrinth.Entry> mine = new ArrayList<>(Modrinth.installed());
        mine.removeIf(e -> !e.mod());
        float y0 = HEAD - 4, total = (packs.size() + mine.size()) * ROW + 40 + (packs.isEmpty() ? 0 : CAPTION);
        float max = Math.max(0, total - (TABS_Y - y0 - 6));
        scroll = Math.max(0, Math.min(max, scroll));
        Draw.clip(g, 0, y0, w, TABS_Y);
        float y = y0 - scroll;
        Draw.text(g, tr("uphone.mods.mine.packs"), 16, y + 4, Style.faint());
        y += 18;
        if (packs.isEmpty()) {
            Draw.text(g, tr("uphone.mods.mine.nopacks"), 16, y + 8, Style.faint());
            y += 30;
        } else {
            // What the arrows are for, in words: the pack higher in the list wins where two give the same texture.
            Draw.text(g, Draw.fit(tr("uphone.mods.priority.hint"), w - 32), 16, y - 3, Style.faint());
            y += CAPTION;
            Style.card(g, 8, y, w - 16, packs.size() * ROW);
        }
        int rank = 0;
        for (String id : packs) {
            boolean on = PackControl.on(id);
            if (on) rank++;
            float arrowX = w - 16 - 34 - 6 - ARROW;
            Draw.text(g, Draw.fit(PackControl.name(id), on ? arrowX - 22 : w - 16 - 34 - 22), 16, y + 9, Style.text());
            Draw.text(g, on ? tr("uphone.mods.priority", rank) : tr("uphone.mods.off"), 16, y + 25, on ? Style.accent() : Style.faint());
            if (on) {
                arrow(g, arrowX, y + 3, true, PackControl.canMove(id, true));
                arrow(g, arrowX, y + ROW - 3 - ARROW, false, PackControl.canMove(id, false));
            }
            Style.toggle(g, w - 16 - 34, y + 13, on);
            y += ROW;
        }
        y += 8;
        Draw.text(g, tr("uphone.mods.mine.mods"), 16, y + 4, Style.faint());
        y += 18;
        if (mine.isEmpty()) {
            Draw.text(g, tr("uphone.mods.mine.nomods"), 16, y + 8, Style.faint());
        } else {
            Style.card(g, 8, y, w - 16, mine.size() * ROW);
        }
        for (Modrinth.Entry e : mine) {
            Draw.text(g, Draw.fit(e.title(), w - 40), 16, y + 9, Style.text());
            Draw.text(g, Draw.fit(e.file(), w - 40), 16, y + 25, Style.faint());
            y += ROW;
        }
        g.disableScissor();
    }

    /** A small round button with a filled triangle pointing up or down; dim when the pack cannot go that way. */
    private static void arrow(GuiGraphicsExtractor g, float x, float y, boolean up, boolean can) {
        Draw.roundRect(g, x, y, ARROW, ARROW, ARROW / 2, can ? Draw.withAlpha(Style.accent(), 0.2f) : Style.tint());
        int color = can ? Style.accent() : Style.faint();
        for (int i = 0; i < 4; i++) {
            float half = up ? i + 0.5f : 3.5f - i; // a row of the triangle: narrow at the point
            Draw.rect(g, x + ARROW / 2 - half - 0.5f, y + ARROW / 2 - 3 + i * 1.5f, half * 2 + 1, 1.5f, color);
        }
    }

    private void drawIcon(GuiGraphicsExtractor g, Modrinth.Hit h, float x, float y, float size) {
        Identifier tex = icon(h);
        if (tex != null) {
            Draw.image(g, tex, x, y, size, size, 64, 64);
        } else {
            Draw.roundRect(g, x, y, size, size, 8, Style.tint());
            Draw.centered(g, h.title().isEmpty() ? "?" : h.title().substring(0, 1).toUpperCase(), x + size / 2, y + size / 2 - 4, Style.faint());
        }
    }

    private static String count(long n) {
        if (n >= 1_000_000) return String.format("%.1fM", n / 1e6);
        if (n >= 1_000) return String.format("%.1fK", n / 1e3);
        return Long.toString(n);
    }

    private void drawPage(GuiGraphicsExtractor g, Modrinth.Hit h) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.mods.back"), 12, Phone.STATUS + 12, Style.accent());
        drawIcon(g, h, 16, 62, 64);
        Draw.text(g, Draw.fit(h.title(), w - 102), 90, 70, Style.text());
        Draw.text(g, Draw.fit(h.author(), w - 102), 90, 90, Style.accent());
        Draw.text(g, Draw.fit(tr("uphone.mods.downloads", count(h.downloads())), w - 102), 90, 106, Style.faint());
        button(g, h, 16, 140, w - 32);
        float y = 176;
        for (String line : ModsText.lines(h.description(), w - 32)) {
            if (y > TABS_Y - 70) break;
            Draw.text(g, line, 16, y, Style.faint());
            y += 12;
        }
        y = Math.max(y + 8, 260);
        if (h.mod()) {
            for (String line : ModsText.lines(tr("uphone.mods.warning"), w - 32)) {
                Draw.text(g, line, 16, y, Style.danger());
                y += 12;
            }
        }
        if (dev.vlads.uphone.net.Link.down()) Draw.centered(g, offline(), w / 2f, 170, Style.danger());
    }

    /** "Get", how far it is, "Installed", or the question that asks twice before a mod goes in. */
    private void button(GuiGraphicsExtractor g, Modrinth.Hit h, float x, float y, float w) {
        Modrinth.Job job = jobs.get(h.id());
        if (job != null && !job.done) {
            Draw.roundRect(g, x, y, w, BUTTON_H, BUTTON_H / 2f, Style.tint());
            Draw.roundRect(g, x, y, Math.max(BUTTON_H, w * job.progress), BUTTON_H, BUTTON_H / 2f, Draw.withAlpha(Style.accent(), 0.45f));
            Draw.centered(g, Math.round(job.progress * 100) + "%", x + w / 2, y + 6, Style.text());
        } else if (Modrinth.has(h.id()) || job != null && job.done && !job.failed) {
            Style.button(g, x, y, w, BUTTON_H, tr("uphone.mods.installed"), Style.faint(), false);
        } else if (h.id().equals(confirm) && System.currentTimeMillis() - confirmAt < CONFIRM_MS) {
            Style.button(g, x, y, w, BUTTON_H, tr("uphone.mods.sure"), Style.danger(), true);
        } else {
            Style.button(g, x, y, w, BUTTON_H, tr("uphone.mods.get"), Style.accent(), Phone.INSTANCE.model().android());
        }
    }

    // ---- touch ----

    private void press(Modrinth.Hit h) {
        Modrinth.Job job = jobs.get(h.id());
        if (job != null && !job.done) {
            job.cancelled = true;
            jobs.remove(h.id());
        } else if (Modrinth.has(h.id()) || dev.vlads.uphone.net.Link.down()) {
            return;
        } else if (h.mod() && !(h.id().equals(confirm) && System.currentTimeMillis() - confirmAt < CONFIRM_MS)) {
            confirm = h.id();
            confirmAt = System.currentTimeMillis();
        } else {
            confirm = "";
            jobs.put(h.id(), Modrinth.install(h));
        }
        phone.click();
    }

    @Override
    public boolean click(double mx, double my) {
        pressed = true;
        dragged = false;
        pressX = mx;
        pressY = my;
        fromScroll = scroll;
        fromChips = tab < 2 ? chipScroll[tab] : 0;
        pressedChips = page == null && tab < 2 && my >= CHIPS_Y && my < CHIPS_Y + CHIP_H;
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (!pressed || page != null) return;
        if (pressedChips) { // the row of categories slides sideways
            if (Math.abs(mx - pressX) > 4) dragged = true;
            if (dragged) chipScroll[tab] = Math.max(0, Math.min(chipsMax(chipBoxes(), Phone.W), fromChips - (float) (mx - pressX)));
            return;
        }
        if (Math.abs(my - pressY) > 4) dragged = true;
        if (dragged) scroll = fromScroll - (float) (my - pressY);
    }

    @Override
    public void release(double mx, double my) {
        if (!pressed) return;
        pressed = false;
        if (!dragged) tap(mx, my);
    }

    private void tap(double mx, double my) {
        int w = Phone.W;
        if (page != null) {
            if (my < 56) page = null;
            else if (Draw.inside(mx, my, 16, 140, w - 32, BUTTON_H)) press(page);
            return;
        }
        if (my >= TABS_Y) {
            int at = Math.max(0, Math.min(TABS.length - 1, (int) (mx * TABS.length / w)));
            if (at != tab) {
                tab = at;
                scroll = 0;
                search.focus(false);
                refresh(false);
            }
            phone.click();
            return;
        }
        if (tab == 2) {
            tapMine(mx, my, w);
            return;
        }
        search.focus(Draw.inside(mx, my, 12, HEAD, w - 24, SEARCH_H));
        if (my >= CHIPS_Y && my < CHIPS_Y + CHIP_H) {
            float[][] boxes = chipBoxes();
            for (int i = 0; i < boxes.length; i++) {
                float x = boxes[i][0] - chipScroll[tab];
                if (mx >= x && mx < x + boxes[i][1]) {
                    chip[tab] = i;
                    refresh(false);
                    phone.click();
                    return;
                }
            }
            return;
        }
        if (my >= PILLS_Y && my < PILLS_Y + CHIP_H) {
            float[][] boxes = pillBoxes(w);
            if (mx >= boxes[0][0] && mx < boxes[0][0] + boxes[0][1]) {
                sort[tab] = (sort[tab] + 1) % ModrinthRules.SORTS.size();
            } else if (mx >= boxes[1][0] && mx < boxes[1][0] + boxes[1][1]) {
                extra[tab] = (extra[tab] + 1) % (mods() ? ModrinthRules.SIDES.size() : ModrinthRules.RESOLUTIONS.size());
            } else {
                return;
            }
            refresh(false);
            phone.click();
            return;
        }
        if (my < LIST_Y) return;
        List<Modrinth.Hit> list = hits[tab];
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i < 0 || i >= list.size()) return;
        if (mx >= w - 20 - BUTTON_W) press(list.get(i));
        else page = list.get(i);
    }

    private void tapMine(double mx, double my, int w) {
        List<String> packs = PackControl.ordered();
        float y = HEAD - 4 - scroll + 18; // under the header; the same sums as drawMine
        if (packs.isEmpty()) y += 30;
        else y += CAPTION;
        float arrowX = w - 16 - 34 - 6 - ARROW;
        for (String id : packs) {
            if (my >= y && my < y + ROW) {
                if (mx >= w - 16 - 34) {
                    PackControl.set(id, !PackControl.on(id));
                } else if (PackControl.on(id) && mx >= arrowX && mx < arrowX + ARROW && my < y + 3 + ARROW) {
                    PackControl.raise(id);
                } else if (PackControl.on(id) && mx >= arrowX && mx < arrowX + ARROW && my >= y + ROW - 3 - ARROW) {
                    PackControl.lower(id);
                } else {
                    return;
                }
                phone.click();
                return;
            }
            y += ROW;
        }
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (page == null) scroll -= (float) amount * 30;
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!search.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) {
            search.focus(false);
            editedAt = 0;
            refresh(false);
        } else {
            search.key(event);
        }
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return search.focused() && search.chr(event);
    }

    @Override
    public boolean typing() {
        return search.focused();
    }

    @Override
    public void unfocus() {
        search.focus(false);
    }

    @Override
    public boolean back() {
        if (page == null) return false;
        page = null;
        return true;
    }
}
