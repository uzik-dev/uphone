package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Every app on the phone and where it sits. Addons add theirs through {@link dev.vlads.uphone.UPhoneApi}. */
public final class Apps {
    public static final App MESSAGES = new MessagesApp();
    public static final App PHONE = new CallApp("phone", false);
    public static final App VIDEO = new CallApp("video", true);
    public static final App CONTACTS = new ContactsApp();
    public static final App WEATHER = new WeatherApp();
    public static final App COMPASS = new CompassApp();
    public static final App CALCULATOR = new CalculatorApp();
    public static final App TUBE = new PhotosApp("tube", true);
    public static final App SETTINGS = new SettingsApp();
    public static final App CAMERA = new CameraApp();
    public static final App PHOTOS = new PhotosApp();
    public static final App NOTES = new NotesApp();
    public static final App CLOCK = new ClockApp();
    public static final App IDEAS = new IdeasApp();
    public static final App MUSIC = new MusicApp();
    public static final App PLACES = new PlacesApp();
    public static final App STATUS = new StatusApp();
    public static final App MAPS = new MapsApp();
    public static final App BLOCKS = new BlocksApp();
    public static final App CRAFT = new CraftApp();
    public static final App YOUTUBE = new BrowserApp("youtube", "https://m.youtube.com");
    public static final App MERGE = new MergeApp();
    public static final App SNAKE = new SnakeApp();
    public static final App MINES = new MinesApp();
    public static final App BIRD = new BirdApp();
    public static final App BRICKS = new BricksApp();
    public static final App STACK = new StackApp();
    public static final App SEABATTLE = new BattleApp();
    public static final App SLING = new SlingApp();
    public static final App CHESS = new ChessApp();
    public static final App TICTACTOE = new TicTacToeApp();
    public static final App WALLET = new WalletApp();
    public static final App FEED = new FeedApp();
    public static final App DURAK = new DurakApp();
    public static final App UNO = new UnoApp();
    public static final App PET = new PetApp();
    public static final App MARKET = new MarketApp();
    public static final App REMIND = new RemindApp();
    public static final App SOS = new SosApp();
    public static final App LIST = new ListApp();
    public static final App DICE = new DiceApp();
    public static final FolderApp GAMES = new FolderApp("games", List.of(BLOCKS, MERGE, SNAKE, MINES, BIRD, BRICKS, STACK, SEABATTLE, SLING, CHESS, TICTACTOE,
            DURAK, UNO, PET));

    /** The seller's shop controls; not on the home screen, opened from Settings. */
    public static final App SHOP = new ShopApp();

    private static final List<App> GRID = new ArrayList<>(List.of(MAPS, GAMES, CAMERA, PHOTOS, CLOCK, WEATHER, NOTES, COMPASS, CALCULATOR, TUBE, IDEAS, MUSIC, PLACES, STATUS, CRAFT,
            YOUTUBE, FEED, WALLET,
            MARKET, SOS, LIST, REMIND, DICE, SETTINGS));
    private static final List<App> DOCK = List.of(PHONE, MESSAGES, VIDEO, CONTACTS);
    private static List<App> all;

    private Apps() {
    }

    public static List<App> grid() {
        return Collections.unmodifiableList(GRID);
    }

    public static List<App> dock() {
        return DOCK;
    }

    /** Every app, the dock first. */
    public static List<App> all() {
        if (all == null) {
            List<App> list = new ArrayList<>(DOCK);
            list.addAll(GRID);
            list.addAll(GAMES.apps());
            all = List.copyOf(list);
        }
        return all;
    }

    /** Adds an app to the home screen, before Settings. */
    public static void add(App app) {
        for (App a : all()) if (a.id.equals(app.id)) throw new IllegalArgumentException("App id already used: " + app.id);
        GRID.add(GRID.indexOf(SETTINGS), app);
        all = null;
    }

    /** Runs every tick for every app, open or not: timers, downloads. */
    public static void tickAll() {
        for (App a : all()) {
            try {
                a.backgroundTick();
            } catch (RuntimeException e) {
                dev.vlads.uphone.UPhone.LOG.error("App {} failed in background", a.id, e);
            }
        }
    }
}
