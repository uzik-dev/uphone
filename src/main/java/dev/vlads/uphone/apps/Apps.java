package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.List;

/** Every app on the phone and where it sits. Addons add theirs through {@link dev.vlads.uphone.UPhoneApi}. */
public final class Apps {
    public static final App MESSAGES = new MessagesApp();
    /** Opened by a swipe down on the home screen; on no list. */
    public static final App SEARCH = new SearchApp();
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
    public static final App BROWSER = new WebApp();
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
    /** Short videos; in the store only where the relay keeps them. */
    public static final App LOOPS = new LoopsApp();
    public static final App DURAK = new DurakApp();
    public static final App UNO = new UnoApp();
    public static final App PET = new PetApp();
    public static final App SOLITAIRE = new SolitaireApp();
    public static final App NIM = new NimApp();
    public static final App SUDOKU = new SudokuApp();
    public static final App NONOGRAM = new NonogramApp();
    public static final App BRACKET = new BracketApp();
    public static final App MARKET = new MarketApp();
    public static final App REMIND = new RemindApp();
    public static final App CALENDAR = new CalendarApp();
    public static final App DICTAPHONE = new DictaphoneApp();
    public static final App SOS = new SosApp();
    public static final App LIST = new ListApp();
    public static final App DICE = new DiceApp();
    public static final App STORE = new StoreApp();
    public static final App MODS = new ModsApp();
    public static final App GUIDE = new GuideApp();
    public static final App STORAGE = new StorageApp();
    public static final App DEBTS = new DebtsApp();
    public static final App RADIO = new RadioApp();
    public static final App HEALTH = new HealthApp();
    public static final App ENDER = new EnderApp();
    public static final App RENAME = new RenameApp();
    public static final App VILLAGERS = new VillagersApp();
    public static final App PORTAL = new PortalApp();
    public static final App ELYTRA = new ElytraApp();
    public static final App POTIONS = new PotionsApp();
    public static final App TAXI = new TaxiApp();
    public static final App COURIER = new CourierApp();
    public static final App WHEEL = new WheelApp();
    public static final App MATCH = new MatchApp();
    /** There only in the darknet. */
    public static final App STASH = new StashApp();
    public static final App DARK = new DarkApp();
    public static final App RUNNER = new RunnerApp();
    /** There only on the owner's phone. */
    public static final App BOUTIQUE = new BoutiqueApp();

    /** The seller's shop controls; not on the home screen, opened from Settings. */
    public static final App SHOP = new ShopApp();

    /** The software update screen: opened from Settings, on no list. */
    public static final App UPDATE = new UpdateApp();

    private static final List<App> GAME_LIST = List.of(BLOCKS, MERGE, SNAKE, MINES, BIRD, BRICKS, STACK, SEABATTLE, SLING,
            CHESS, TICTACTOE, DURAK, UNO, PET,
            SOLITAIRE, NIM, SUDOKU, NONOGRAM, BRACKET, RUNNER);
    private static final List<App> SYSTEM = List.of(STORE, MODS, CAMERA, PHOTOS, CLOCK, SETTINGS, MAPS, WEATHER, NOTES, COMPASS,
            CALCULATOR, TUBE, IDEAS, MUSIC, PLACES, STATUS, CRAFT, YOUTUBE, BROWSER, FEED, LOOPS, WALLET, MARKET, SOS, LIST, REMIND, CALENDAR, DICTAPHONE, DICE, STORAGE,
            DEBTS, RADIO, HEALTH, ENDER, RENAME, VILLAGERS, PORTAL, ELYTRA, POTIONS, TAXI, COURIER, WHEEL, MATCH, STASH, DARK, BOUTIQUE, GUIDE);
    private static final List<App> DOCK = List.of(PHONE, MESSAGES, VIDEO, CONTACTS);
    private static final List<App> ADDONS = new ArrayList<>();
    private static List<App> all;

    private Apps() {
    }

    /** The home screen's places: apps and folders, as the player arranged them. */
    public static List<App> grid() {
        return Home.grid();
    }

    public static List<App> dock() {
        return DOCK;
    }

    public static boolean game(App app) {
        return GAME_LIST.contains(app);
    }

    /** Brought by another mod. */
    static boolean addon(App app) {
        return ADDONS.contains(app);
    }

    /** Every app there is, installed or not, the dock first. */
    public static List<App> all() {
        if (all == null) {
            List<App> list = new ArrayList<>(DOCK);
            list.addAll(SYSTEM);
            list.addAll(ADDONS);
            list.addAll(GAME_LIST);
            all = List.copyOf(list);
        }
        return all;
    }

    public static App byId(String id) {
        for (App a : all()) if (a.id.equals(id)) return a;
        return null;
    }

    /** Adds another mod's app. */
    public static void add(App app) {
        for (App a : all()) if (a.id.equals(app.id)) throw new IllegalArgumentException("App id already used: " + app.id);
        ADDONS.add(app);
        all = null;
        Home.changed();
    }

    /** The phone lets go of an app that is being removed. */
    static void forget(App app) {
        dev.vlads.uphone.ui.Phone.INSTANCE.forget(app);
    }

    /** Runs every tick for every app, open or not: timers, downloads. */
    public static void tickAll() {
        for (App a : all()) {
            // A removed app is quiet; calls, invites and SOS of friends still have to get through, so only these two.
            if ((a == PET || a == REMIND || a == CALENDAR) && !Home.has(a)) continue;
            try {
                a.backgroundTick();
            } catch (RuntimeException e) {
                dev.vlads.uphone.UPhone.LOG.error("App {} failed in background", a.id, e);
            }
        }
    }
}
