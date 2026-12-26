package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.List;

/** Every app on the phone and where it sits. Addons add theirs through {@link dev.vlads.uphone.UPhoneApi}. */
public final class Apps {
    public static final App MESSAGES = new MessagesApp();
    /** Opened by a swipe down on the home screen; on no list. */
    public static final App SEARCH = new SearchApp();
    public static final App PHONE = new CallApp();
    public static final App CONTACTS = new ContactsApp();
    public static final App WEATHER = new WeatherApp();
    public static final App COMPASS = new CompassApp();
    public static final App CALCULATOR = new CalculatorApp();
    public static final App SETTINGS = new SettingsApp();
    public static final App CAMERA = new CameraApp();
    public static final App PHOTOS = new PhotosApp();
    public static final App NOTES = new NotesApp();
    public static final App CLOCK = new ClockApp();
    public static final App IDEAS = new IdeasApp();
    public static final App BUGS = new BugsApp();
    public static final App MUSIC = new MusicApp();
    /** Music from the internet, played by {@link #MUSIC}'s player. */
    public static final App WAVE = new WaveApp();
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
    /** A part of {@link #MONEY}. */
    public static final App WALLET = new WalletApp();
    public static final App FEED = new FeedApp();
    /** Short videos; in the store only where the relay keeps them. */
    public static final App LOOPS = new LoopsApp();
    public static final App DURAK = new DurakApp();
    public static final App UNO = new UnoApp();
    public static final App PET = new PetApp();
    /** Slots and blackjack on the server balance; the relay draws everything. */
    public static final App CASINO = new CasinoApp();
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
    /** A part of {@link #LUCK}. */
    public static final App DICE = new DiceApp();
    public static final App STORE = new StoreApp();
    public static final App MODS = new ModsApp();
    public static final App GUIDE = new GuideApp();
    /** A part of {@link #CARGO}. */
    public static final App STORAGE = new StorageApp();
    /** A part of {@link #MONEY}. */
    public static final App DEBTS = new DebtsApp();
    public static final App RADIO = new RadioApp();
    public static final App HEALTH = new HealthApp();
    /** A part of {@link #CARGO}. */
    public static final App ENDER = new EnderApp();
    public static final App RENAME = new RenameApp();
    public static final App VILLAGERS = new VillagersApp();
    public static final App PORTAL = new PortalApp();
    public static final App ELYTRA = new ElytraApp();
    public static final App POTIONS = new PotionsApp();
    /** A part of {@link #RIDES}. */
    public static final App TAXI = new TaxiApp();
    /** A part of {@link #RIDES}. */
    public static final App COURIER = new CourierApp();
    /** A part of {@link #LUCK}. */
    public static final App WHEEL = new WheelApp();
    public static final App MATCH = new MatchApp();
    /** There only in the darknet. */
    public static final App STASH = new StashApp();
    public static final App DARK = new DarkApp();
    /** The endless runner along the rails. */
    public static final App RUNNER = new RunnerApp();
    /** There only on the owner's phone. */
    public static final App BOUTIQUE = new BoutiqueApp();
    /** The works of a skin artist and an order form: nothing online, the works come with the mod. */
    public static final App SKINS = new SkinsApp();

    // Apps that belong together are one icon with tabs; each is on the phone under the id of its first part.
    private static final TabsApp MONEY = new TabsApp(WALLET, DEBTS);
    private static final TabsApp CARGO = new TabsApp(STORAGE, ENDER);
    private static final TabsApp LUCK = new TabsApp(DICE, WHEEL);
    private static final TabsApp RIDES = new TabsApp(TAXI, COURIER);
    private static final TabsApp PLAN = new TabsApp(CALENDAR, REMIND);
    private static final List<TabsApp> TABS = List.of(MONEY, CARGO, LUCK, RIDES, PLAN);
    /** Apps that were on their own once, and the one they are part of now: what an old phone kept still finds them. */
    private static final java.util.Map<String, String> MERGED = java.util.Map.of("video", "phone", "tube", "photos",
            "debts", "wallet", "ender", "storage", "wheel", "dice", "courier", "taxi", "remind", "calendar");

    /** The seller's shop controls; not on the home screen, opened from Settings. */
    public static final App SHOP = new ShopApp();

    /** The software update screen: opened from Settings, on no list. */
    public static final App UPDATE = new UpdateApp();

    private static final List<App> GAME_LIST = List.of(BLOCKS, MERGE, SNAKE, MINES, BIRD, BRICKS, STACK, SEABATTLE, SLING,
            CHESS, TICTACTOE, DURAK, UNO, PET, RUNNER,
            SOLITAIRE, NIM, SUDOKU, NONOGRAM, BRACKET);
    private static final List<App> SYSTEM = List.of(STORE, MODS, PHOTOS, CLOCK, SETTINGS, MAPS, WEATHER, NOTES, COMPASS,
            CALCULATOR, IDEAS, BUGS, MUSIC, WAVE, PLACES, STATUS, CRAFT, YOUTUBE, BROWSER, FEED, LOOPS, MONEY, MARKET, SOS, LIST, PLAN, DICTAPHONE, LUCK, CARGO,
            RADIO, HEALTH, RENAME, VILLAGERS, PORTAL, ELYTRA, POTIONS, RIDES, MATCH, STASH, DARK, BOUTIQUE, CASINO, GUIDE); // SKINS (JuliaJins) is hidden until the artist is in
    private static final List<App> DOCK = List.of(PHONE, MESSAGES, CAMERA, CONTACTS);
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
        String now = canonical(id);
        for (App a : all()) if (a.id.equals(now)) return a;
        return null;
    }

    /** The id an app goes by now: one that was merged into another is that other. */
    public static String canonical(String id) {
        return MERGED.getOrDefault(id, id);
    }

    /** The combined app that has this one as a part, or the app itself. */
    static App hostOf(App app) {
        for (TabsApp t : TABS) if (t.has(app)) return t;
        return app;
    }

    /** The same, and the part is brought to the front: what opens an app that is a part of another. */
    public static App host(App app) {
        for (TabsApp t : TABS) {
            if (!t.has(app)) continue;
            t.select(app);
            return t;
        }
        return app;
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

    /** The phone went over to another line: nothing of the old one shows or goes out on the new one. */
    public static void lineChanged() {
        ChatSync.forget();
        ChatPictures.forget();
        ColorOffers.forget();
        DeviceShare.forget();
        Heard.forget();
        HomeShare.forget();
        PopShare.reset();
        for (App a : all()) {
            try {
                a.lineChanged();
            } catch (RuntimeException e) {
                dev.vlads.uphone.UPhone.LOG.error("App {} failed to change lines", a.id, e);
            }
        }
    }

    /** Runs every tick for every app, open or not: timers, downloads. */
    public static void tickAll() {
        for (App a : all()) {
            // A removed app is quiet: it neither works nor asks the relay. Calls, invites and SOS of friends still have
            // to get through, so only the apps that nobody else's phone waits for are stopped.
            if ((a == PET || a == PLAN || a == DEBTS || a == HEALTH && !dev.vlads.uphone.PhoneConfig.get().shareHealth)
                    && !Home.has(a)) continue;
            try {
                a.backgroundTick();
            } catch (RuntimeException e) {
                dev.vlads.uphone.UPhone.LOG.error("App {} failed in background", a.id, e);
            }
        }
    }
}
