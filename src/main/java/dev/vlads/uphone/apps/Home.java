package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What is installed and how the home screen is laid out. Every phone has the basic apps; the rest come from the
 * store. The layout is kept in the config as places, each an app or a folder; an app that lost its place (a new
 * install, another mod's app) is put at the end, and games go into the games folder.
 */
public final class Home {
    /** The name that stands for the games folder, shown in the player's language. */
    static final String GAMES = "@games";
    /** As many apps as a folder has room for: five pages of nine. */
    public static final int FOLDER_ROOM = 45;
    /** These are on every phone and cannot be removed. */
    private static final Set<String> BASIC = Set.of("phone", "messages", "contacts", "camera", "photos",
            "settings", "clock", "store", "stash", "boutique", "bugs");

    private static final Map<PhoneConfig.Slot, FolderApp> FOLDERS = new IdentityHashMap<>();
    private static List<App> grid;
    private static List<int[]> cells;
    /** Columns and rows of a home page. */
    public static final int COLS = 4, ROWS = 5;

    private Home() {
    }

    public static boolean basic(App app) {
        return BASIC.contains(app.id) || Apps.addon(app);
    }

    public static boolean has(App app) {
        app = Apps.hostOf(app);
        if (app == Apps.STASH || app == Apps.DARK) return PhoneConfig.get().darknet;
        if (app == Apps.BOUTIQUE) return dev.vlads.uphone.net.Shop.seller();
        return app == Apps.SEARCH || app instanceof FolderApp || app instanceof HomeWidget || app == Apps.SHOP || app == Apps.UPDATE || basic(app)
                || PhoneConfig.get().installed.contains(app.id);
    }

    /** The places of the home screen, in order: apps and folders. */
    public static List<App> grid() {
        if (grid == null) grid = build();
        return grid;
    }

    /** The config changed: lay the screen out again. */
    public static void changed() {
        grid = null;
        cells = null;
    }

    /**
     * Where each place of {@link #grid} lies: page, column, row, columns taken. A place stays where it was put, with
     * room left empty around it; one without a place yet (a new app) goes to the first room free, and stays there.
     */
    public static List<int[]> cells() {
        if (cells != null) return cells;
        grid();
        List<PhoneConfig.Slot> home = PhoneConfig.get().home;
        List<boolean[]> pages = new ArrayList<>();
        int[][] found = new int[home.size()][];
        for (int i = 0; i < home.size(); i++) { // the ones that have a place keep it
            PhoneConfig.Slot s = home.get(i);
            if (s.page >= 0 && s.page < MAX_PAGES && take(pages, s.page, s.at, span(s))) {
                found[i] = new int[]{s.page, s.at % COLS, s.at / COLS, span(s)};
            }
        }
        boolean placed = false;
        for (int i = 0; i < home.size(); i++) {
            if (found[i] != null) continue;
            PhoneConfig.Slot s = home.get(i);
            int span = span(s);
            for (int p = 0; found[i] == null; p++) {
                for (int at = 0; at < COLS * ROWS; at++) {
                    if (!take(pages, p, at, span)) continue;
                    found[i] = new int[]{p, at % COLS, at / COLS, span};
                    s.page = p;
                    s.at = at;
                    placed = true;
                    break;
                }
            }
        }
        cells = List.of(found);
        if (placed) PhoneConfig.get().save();
        return cells;
    }

    private static final int MAX_PAGES = 30;

    private static int span(PhoneConfig.Slot s) {
        return s.widget == null ? 1 : s.wide ? COLS : COLS / 2;
    }

    /** Marks {@code span} squares of a page from {@code at} as taken, if they are all free and in one row. */
    private static boolean take(List<boolean[]> pages, int page, int at, int span) {
        if (at < 0 || at >= COLS * ROWS || at % COLS + span > COLS) return false;
        while (pages.size() <= page) pages.add(new boolean[COLS * ROWS]);
        boolean[] taken = pages.get(page);
        for (int i = 0; i < span; i++) if (taken[at + i]) return false;
        for (int i = 0; i < span; i++) taken[at + i] = true;
        return true;
    }

    /**
     * Puts the place at {@code index} on that square. What lay there moves to the square left empty, if it fits;
     * otherwise it finds the first room free.
     */
    public static void put(int index, int page, int column, int row) {
        List<PhoneConfig.Slot> home = PhoneConfig.get().home;
        if (index < 0 || index >= home.size() || page < 0 || page >= MAX_PAGES) return;
        cells(); // every place is written down
        PhoneConfig.Slot moved = home.get(index);
        int span = span(moved), oldPage = moved.page, oldAt = moved.at;
        column = Math.max(0, Math.min(COLS - span, column));
        int at = Math.max(0, Math.min(ROWS - 1, row)) * COLS + column;
        if (page == oldPage && at == oldAt) return;
        List<PhoneConfig.Slot> under = new ArrayList<>();
        for (PhoneConfig.Slot s : home) {
            if (s != moved && s.page == page && s.at < at + span && at < s.at + span(s)) under.add(s);
        }
        moved.page = page;
        moved.at = at;
        for (PhoneConfig.Slot s : under) {
            boolean swapped = under.size() == 1 && span(s) <= span && oldPage >= 0;
            s.page = swapped ? oldPage : -1;
            s.at = swapped ? oldAt : -1;
        }
        changed();
        cells();
        PhoneConfig.get().save();
    }

    public static int pages() {
        int n = 1;
        for (int[] c : cells()) n = Math.max(n, c[0] + 1);
        return n;
    }

    public static boolean hasWidget(String app) {
        return PhoneConfig.get().home.stream().anyMatch(s -> app.equals(s.widget));
    }

    /** Puts a widget of that app on that page, in the first room free there or after. */
    public static void addWidget(String app, boolean wide, int page) {
        List<PhoneConfig.Slot> home = PhoneConfig.get().home;
        cells();
        PhoneConfig.Slot s = new PhoneConfig.Slot();
        s.widget = app;
        s.wide = wide;
        List<boolean[]> pages = new ArrayList<>();
        for (PhoneConfig.Slot other : home) if (other.page >= 0) take(pages, other.page, other.at, span(other));
        for (int p = Math.max(0, page); p < MAX_PAGES && s.page < 0; p++) {
            for (int at = 0; at < COLS * ROWS; at++) {
                if (!take(pages, p, at, span(s))) continue;
                s.page = p;
                s.at = at;
                break;
            }
        }
        home.add(s);
        changed();
        PhoneConfig.get().save();
    }

    public static void removeWidget(HomeWidget widget) {
        PhoneConfig.get().home.remove(widget.slot);
        changed();
        PhoneConfig.get().save();
    }

    /**
     * Once, on the first start with the store: the reminders and the pet of a player from before it must go on
     * working, so their apps are installed. Removed later, they stay removed.
     */
    public static void keepDataApps() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.dataAppsKept) return;
        cfg.dataAppsKept = true;
        if (((RemindApp) Apps.REMIND).hasData()) cfg.installed.add(Apps.canonical(Apps.REMIND.id));
        if (((PetApp) Apps.PET).hasData()) cfg.installed.add(Apps.PET.id);
        changed();
        cfg.save();
    }

    public static void install(App app) {
        PhoneConfig.get().installed.add(app.id);
        changed();
        grid();
        PhoneConfig.get().save();
    }

    /** Takes the app off the phone; its records, notes and the like stay for when it comes back. */
    public static void uninstall(App app) {
        if (basic(app)) return;
        app.removed();
        Apps.forget(app);
        PhoneConfig.get().installed.remove(app.id);
        changed();
        grid();
        PhoneConfig.get().save();
    }

    /** Drops the app at {@code from} onto the one at {@code onto}: they make a folder, or it joins the one there. */
    public static boolean merge(int from, int onto) {
        List<PhoneConfig.Slot> home = PhoneConfig.get().home;
        if (from < 0 || onto < 0 || from >= home.size() || onto >= home.size() || from == onto) return false;
        PhoneConfig.Slot moved = home.get(from), target = home.get(onto);
        if (moved.apps != null || moved.widget != null || target.widget != null) return false; // only apps go into folders
        if (target.apps == null) {
            PhoneConfig.Slot folder = new PhoneConfig.Slot();
            folder.apps = new ArrayList<>(List.of(target.app, moved.app));
            folder.page = target.page;
            folder.at = target.at;
            home.set(onto, folder);
        } else {
            if (target.apps.size() >= FOLDER_ROOM) return false;
            target.apps.add(moved.app);
        }
        home.remove(from);
        changed();
        PhoneConfig.get().save();
        return true;
    }

    /** Takes an app out of a folder and gives it a place of its own right after. */
    static void takeOut(FolderApp folder, App app) {
        takeOutTo(folder, app, -1, 0, 0);
    }

    /**
     * Takes an app out of a folder and puts it on that square of that home page (what stood there moves to a free place);
     * with no page it takes the first room free.
     */
    static void takeOutTo(FolderApp folder, App app, int page, int column, int row) {
        List<PhoneConfig.Slot> home = PhoneConfig.get().home;
        int at = home.indexOf(folder.slot);
        if (at < 0 || !folder.slot.apps.remove(app.id)) return;
        cells(); // every place is written down before one is added
        PhoneConfig.Slot alone = new PhoneConfig.Slot();
        alone.app = app.id;
        home.add(at + 1, alone);
        if (folder.slot.apps.isEmpty()) home.remove(folder.slot);
        changed();
        if (page >= 0) put(home.indexOf(alone), page, column, row);
        PhoneConfig.get().save();
    }

    /** Puts an app of the folder next to another one of it: it takes that one's place, the rest shift by one. */
    static void moveInFolder(PhoneConfig.Slot folder, String id, String beside) {
        int from = folder.apps.indexOf(id), to = folder.apps.indexOf(beside);
        if (from < 0 || to < 0 || from == to) return;
        folder.apps.remove(from);
        folder.apps.add(to, id);
        changed();
        PhoneConfig.get().save();
    }

    /** Every app of the folder gets a place of its own; the first takes the folder's. */
    static void disband(FolderApp folder) {
        List<PhoneConfig.Slot> home = PhoneConfig.get().home;
        int at = home.indexOf(folder.slot);
        if (at < 0) return;
        cells(); // the folder's place is written down
        List<PhoneConfig.Slot> alone = new ArrayList<>();
        for (String id : folder.slot.apps) alone.add(slot(id));
        if (!alone.isEmpty()) {
            alone.getFirst().page = folder.slot.page;
            alone.getFirst().at = folder.slot.at;
        }
        home.remove(at);
        home.addAll(at, alone);
        changed();
        PhoneConfig.get().save();
    }

    /**
     * Apps that were merged into others: what a phone kept for the old id (installed, a place on the screen, a widget,
     * a place in a folder) stands for the app they are part of now. Two places of one app are cleared by {@link #build}.
     */
    private static void migrate(PhoneConfig cfg) {
        boolean changed = false;
        for (String id : List.copyOf(cfg.installed)) {
            String now = Apps.canonical(id);
            if (now.equals(id)) continue;
            cfg.installed.remove(id);
            cfg.installed.add(now);
            changed = true;
        }
        for (PhoneConfig.Slot s : cfg.home) {
            if (s.app != null && !Apps.canonical(s.app).equals(s.app)) {
                s.app = Apps.canonical(s.app);
                changed = true;
            }
            if (s.widget != null && !Apps.canonical(s.widget).equals(s.widget)) {
                s.widget = Apps.canonical(s.widget);
                changed = true;
            }
            if (s.apps == null) continue;
            for (int i = 0; i < s.apps.size(); i++) {
                String now = Apps.canonical(s.apps.get(i));
                if (now.equals(s.apps.get(i))) continue;
                s.apps.set(i, now);
                changed = true;
            }
        }
        if (changed) cfg.save();
    }

    private static List<App> build() {
        PhoneConfig cfg = PhoneConfig.get();
        migrate(cfg);
        List<PhoneConfig.Slot> home = cfg.home;
        if (home.isEmpty()) {
            for (String id : new String[]{"store", "camera", "photos", "clock", "settings"}) home.add(slot(id));
        }
        Set<String> placed = new HashSet<>();
        for (App a : Apps.dock()) placed.add(a.id);
        // Out go the apps that are no longer there, and second places of one app.
        home.removeIf(s -> {
            if (s.widget != null) return Apps.byId(s.widget) == null || !has(Apps.byId(s.widget));
            if (s.apps == null) return !stays(s.app, placed);
            s.apps.removeIf(id -> !stays(id, placed));
            return s.apps.isEmpty();
        });
        for (App a : Apps.all()) {
            if (!has(a) || !placed.add(a.id)) continue;
            if (Apps.game(a)) games(home).apps.add(a.id);
            else home.add(slot(a.id));
        }
        List<App> list = new ArrayList<>(home.size());
        for (PhoneConfig.Slot s : home) {
            list.add(s.widget != null ? new HomeWidget(s) : s.apps == null ? Apps.byId(s.app)
                    : FOLDERS.computeIfAbsent(s, FolderApp::new));
        }
        FOLDERS.keySet().removeIf(s -> !home.contains(s));
        return List.copyOf(list);
    }

    private static boolean stays(String id, Set<String> placed) {
        App a = Apps.byId(id);
        return a != null && has(a) && placed.add(id);
    }

    private static PhoneConfig.Slot slot(String app) {
        PhoneConfig.Slot s = new PhoneConfig.Slot();
        s.app = app;
        return s;
    }

    private static PhoneConfig.Slot games(List<PhoneConfig.Slot> home) {
        for (PhoneConfig.Slot s : home) {
            if (s.apps != null && s.name.equals(GAMES) && s.apps.size() < FOLDER_ROOM) return s;
        }
        PhoneConfig.Slot s = new PhoneConfig.Slot();
        s.name = GAMES;
        s.apps = new ArrayList<>();
        home.add(s);
        return s;
    }
}
