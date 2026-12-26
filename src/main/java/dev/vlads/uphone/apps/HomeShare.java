package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Wallpapers;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The home screen as others see it on the phone in one's hand: the first page, the dock and the wallpaper, nothing else.
 * A game that draws another's phone asks for it; the answer travels from phone to phone as {@link Peer} frames, an own
 * wallpaper as a small JPEG in pieces, and the picture is put together by the viewer from the viewer's own icons.
 * Nothing received is trusted.
 */
public final class HomeShare {
    private static final String KIND = "home";
    private static final int MAX_PLACES = 20, MAX_DOCK = 4, MAX_INSIDE = 9;
    /** An own wallpaper on the way: the size of its JPEG, and the pieces it goes in. */
    private static final int WALL_W = 150, WALL_H = 325, MAX_JPEG = 40_000, PIECE = 1800, MAX_PIECES = 32;
    private static final long ASK_MS = 30_000, ANSWER_MS = 20_000, MINE_MS = 2_000;
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]{1,40}");
    private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/=]{1," + PIECE + "}");

    /** A place of the page; kind 0 an app, 1 a folder with the apps inside, 2 a widget. */
    private record Place(String app, int column, int row, int span, int kind, List<String> inside) {
    }

    private record Screen(String hash, int wallpaper, boolean round, List<Place> places, List<String> dock, byte[] own) {
    }

    /** The texture made of a screen. */
    private static final class Picture {
        Screen of;
        Identifier texture;
    }

    /** What is known of one player's screen. */
    private static final class Seen {
        long asked;
        Screen screen;
        JsonObject coming; // a description whose wallpaper is still arriving
        String[] pieces;
        final Map<Integer, Picture> pictures = new HashMap<>(); // by the width of the screen

        void clear() {
            for (Picture p : pictures.values()) {
                if (p.texture != null) Minecraft.getInstance().getTextureManager().release(p.texture);
            }
            pictures.clear();
            screen = null;
            coming = null;
            pieces = null;
        }
    }

    private static final Map<String, Seen> SEEN = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Seen> eldest) {
            if (size() <= 32) return false;
            eldest.getValue().clear();
            return true;
        }
    };
    private static final Seen MINE = new Seen();
    /** Whom this phone answered lately, and the frames still to go out. */
    private static final Map<String, Long> ANSWERED = new HashMap<>();
    private static final Deque<Map.Entry<String, JsonObject>> QUEUE = new ArrayDeque<>();
    private static long lastAsk, mineAt;
    private static int ticks, textures;
    private static String jpegOf;
    private static byte[] jpeg;

    private HomeShare() {
    }

    public static void init() {
        Peer.on(KIND, HomeShare::hear);
    }

    static void forget() {
        QUEUE.clear();
        ANSWERED.clear();
        SEEN.values().forEach(Seen::clear);
        SEEN.clear();
    }

    /** One frame at a time: the relay drops a burst, and the games travel the same way. */
    public static void tick() {
        if (++ticks % 3 != 0 || QUEUE.isEmpty()) return;
        if (!PhoneConfig.get().shareScreen) {
            QUEUE.clear();
            return;
        }
        var next = QUEUE.poll();
        Peer.send(next.getKey(), KIND, next.getValue());
    }

    /**
     * The home screen for that player's phone, {@code width} display units wide; null while there is none to show.
     * Called as the phone is drawn, which is what asks for it.
     */
    public static Identifier screen(String nick, int width) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !Pocket.nick(nick)) return null;
        long now = System.currentTimeMillis();
        if (nick.equalsIgnoreCase(mc.player.getGameProfile().name())) {
            if (now - mineAt > MINE_MS) {
                mineAt = now;
                readMine();
            }
            return picture(MINE, width);
        }
        if (Messenger.blocked(nick)) return null;
        Seen s = SEEN.computeIfAbsent(nick.toLowerCase(Locale.ROOT), k -> new Seen());
        if (now - s.asked > ASK_MS && now - lastAsk > 500) {
            JsonObject q = new JsonObject();
            q.addProperty("q", 1);
            q.addProperty("h", s.screen == null ? "" : s.screen.hash);
            if (Peer.send(nick, KIND, q)) s.asked = lastAsk = now;
        }
        return picture(s, width);
    }

    // ---- telling ----

    private static void readMine() {
        wallpaper(own -> {
            JsonObject o = describe(false, own);
            String hash = hash(o, own);
            if (MINE.screen == null || !MINE.screen.hash.equals(hash)) MINE.screen = read(hash, o, own);
        });
    }

    private static void asked(String from, String known) {
        long now = System.currentTimeMillis();
        String key = from.toLowerCase(Locale.ROOT);
        ANSWERED.values().removeIf(at -> now - at >= ANSWER_MS);
        if (ANSWERED.containsKey(key) || !here(from) || QUEUE.size() > 200
                || QUEUE.stream().anyMatch(f -> f.getKey().equalsIgnoreCase(from))) return;
        ANSWERED.put(key, now);
        if (!PhoneConfig.get().shareScreen) {
            JsonObject off = new JsonObject();
            off.addProperty("off", 1);
            Peer.send(from, KIND, off);
            return;
        }
        String line = Relay.scope();
        wallpaper(own -> {
            if (line.equals(Relay.scope())) tell(from, known, own);
        });
    }

    /** Only those on the same server are told anything. */
    private static boolean here(String nick) {
        var net = Minecraft.getInstance().getConnection();
        return net != null && net.getOnlinePlayers().stream().anyMatch(p -> p.getProfile().name().equalsIgnoreCase(nick));
    }

    private static void tell(String to, String known, byte[] own) {
        JsonObject o = describe(true, own);
        String hash = hash(o, own);
        if (hash.equals(known)) return;
        o.addProperty("h", hash);
        QUEUE.add(Map.entry(to, o));
        if (own == null) return;
        String data = Base64.getEncoder().encodeToString(own);
        for (int i = 0; i * PIECE < data.length(); i++) {
            JsonObject piece = new JsonObject();
            piece.addProperty("h", hash);
            piece.addProperty("i", i);
            piece.addProperty("b", data.substring(i * PIECE, Math.min(data.length(), (i + 1) * PIECE)));
            QUEUE.add(Map.entry(to, piece));
        }
    }

    /**
     * The player's own first page and dock as they are told; {@code own} is the own wallpaper's JPEG or null. What is
     * {@code shared} with others leaves out the stashes: nobody is to learn of the hidden mode.
     */
    private static JsonObject describe(boolean shared, byte[] own) {
        JsonObject o = new JsonObject();
        o.addProperty("w", PhoneConfig.get().wallpaper(false));
        o.addProperty("a", Phone.INSTANCE.model().android());
        o.addProperty("n", own == null ? 0 : ((own.length + 2) / 3 * 4 + PIECE - 1) / PIECE);
        JsonArray places = new JsonArray();
        List<App> grid = Home.grid();
        List<int[]> cells = Home.cells();
        for (int i = 0; i < grid.size() && places.size() < MAX_PLACES; i++) {
            int[] c = cells.get(i);
            if (c[0] != 0) continue;
            App app = grid.get(i);
            int kind = app instanceof FolderApp ? 1 : app instanceof HomeWidget ? 2 : 0;
            String id = app instanceof HomeWidget widget ? widget.app().id : kind == 1 ? "" : app.id;
            if (shared && id.equals(Apps.STASH.id)) continue;
            JsonArray place = new JsonArray();
            place.add(id);
            place.add(c[1]);
            place.add(c[2]);
            place.add(c[3]);
            place.add(kind);
            if (app instanceof FolderApp folder) {
                JsonArray inside = new JsonArray();
                folder.apps().stream().filter(a -> !shared || a != Apps.STASH).limit(MAX_INSIDE)
                        .forEach(a -> inside.add(a.id));
                place.add(inside);
            }
            places.add(place);
        }
        o.add("p", places);
        JsonArray dock = new JsonArray();
        Apps.dock().forEach(a -> dock.add(a.id));
        o.add("k", dock);
        while (o.toString().length() > 1900 && !places.isEmpty()) places.remove(places.size() - 1); // it is one frame
        return o;
    }

    private static String hash(JsonObject description, byte[] own) {
        return Integer.toHexString(description.toString().hashCode() * 31 + Arrays.hashCode(own));
    }

    /** Hands {@code then} the own wallpaper of the home screen as a small JPEG, or null with a built-in one. */
    private static void wallpaper(Consumer<byte[]> then) {
        String name = PhoneConfig.get().ownWallpaper(false);
        if (name.isEmpty()) {
            then.accept(null);
            return;
        }
        Path file = Library.wallpapers().resolve(name);
        String key = name + "|" + file.toFile().lastModified();
        if (key.equals(jpegOf)) {
            then.accept(jpeg);
            return;
        }
        Util.ioPool().execute(() -> {
            byte[] made = small(file);
            Minecraft.getInstance().execute(() -> {
                jpegOf = key;
                jpeg = made;
                then.accept(made);
            });
        });
    }

    private static byte[] small(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > 32L << 20) return null;
            BufferedImage source = ImageIO.read(file.toFile());
            if (source == null) return null;
            BufferedImage cut = new BufferedImage(WALL_W, WALL_H, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = graphics(cut);
            cover(g, source, WALL_W, WALL_H);
            g.dispose();
            try (NativeImage img = Frames.toNative(cut, WALL_H)) {
                for (float quality : new float[]{0.8f, 0.4f}) {
                    byte[] out = Frames.jpeg(img, quality);
                    if (out.length <= MAX_JPEG) return out;
                }
            }
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read the wallpaper {}", file, e);
        }
        return null;
    }

    // ---- hearing ----

    private static void hear(String from, JsonObject o) {
        if (o.has("q")) {
            asked(from, o.get("h").getAsString());
            return;
        }
        Seen s = SEEN.get(from.toLowerCase(Locale.ROOT));
        if (s == null || s.asked == 0) return; // never asked for
        if (o.has("off")) {
            s.clear();
            return;
        }
        String hash = o.get("h").getAsString();
        if (hash.length() > 8) return;
        if (o.has("p")) {
            s.coming = o;
            s.pieces = new String[Math.max(0, Math.min(MAX_PIECES, o.get("n").getAsInt()))];
        } else {
            if (s.coming == null || !s.coming.get("h").getAsString().equals(hash)) return;
            int i = o.get("i").getAsInt();
            String data = o.get("b").getAsString();
            if (i < 0 || i >= s.pieces.length || !BASE64.matcher(data).matches()) return;
            s.pieces[i] = data;
        }
        if (!Arrays.stream(s.pieces).allMatch(Objects::nonNull)) return;
        JsonObject description = s.coming;
        byte[] own = s.pieces.length == 0 ? null : Base64.getDecoder().decode(String.join("", s.pieces));
        s.coming = null;
        s.pieces = null;
        if (own == null || own.length <= MAX_JPEG) s.screen = read(hash, description, own);
    }

    /** A described screen, every number clamped and every list cut. */
    private static Screen read(String hash, JsonObject o, byte[] own) {
        List<Place> places = new ArrayList<>();
        JsonArray all = o.getAsJsonArray("p");
        for (int i = 0; i < Math.min(MAX_PLACES, all.size()); i++) {
            JsonArray a = all.get(i).getAsJsonArray();
            String app = a.get(0).getAsString();
            int column = Math.max(0, Math.min(Home.COLS - 1, a.get(1).getAsInt()));
            int row = Math.max(0, Math.min(Home.ROWS - 1, a.get(2).getAsInt()));
            int span = Math.max(1, Math.min(Home.COLS - column, a.get(3).getAsInt()));
            int kind = Math.max(0, Math.min(2, a.get(4).getAsInt()));
            List<String> inside = kind == 1 ? ids(a.get(5).getAsJsonArray(), MAX_INSIDE) : List.of();
            if (kind == 1 || ID.matcher(app).matches()) places.add(new Place(app, column, row, span, kind, inside));
        }
        return new Screen(hash, Math.floorMod(o.get("w").getAsInt(), PhoneConfig.WALLPAPERS.length),
                o.get("a").getAsBoolean(), places, ids(o.getAsJsonArray("k"), MAX_DOCK), own);
    }

    private static List<String> ids(JsonArray a, int most) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < Math.min(most, a.size()); i++) {
            String id = a.get(i).getAsString();
            if (ID.matcher(id).matches()) ids.add(id);
        }
        return ids;
    }

    // ---- drawing ----

    /** The texture of what is known, made anew when that changes; the old one is shown meanwhile. */
    private static Identifier picture(Seen s, int width) {
        Screen screen = s.screen;
        if (screen == null) return null;
        Picture p = s.pictures.computeIfAbsent(width, k -> new Picture());
        if (p.of == screen) return p.texture;
        p.of = screen;
        // The apps this game knows, with their icons; the others are left out.
        Map<String, Identifier> icons = new HashMap<>();
        List<String> ids = new ArrayList<>(screen.dock);
        for (Place place : screen.places) {
            ids.add(place.app);
            ids.addAll(place.inside);
        }
        for (String id : ids) {
            App app = Apps.byId(id);
            if (app != null) icons.put(id, app.icon());
        }
        Util.ioPool().execute(() -> {
            try {
                NativeImage img = Frames.toNative(compose(screen, width, icons), Math.max(width, Phone.H));
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (p.of != screen || s.pictures.get(width) != p) { // newer, or dropped meanwhile
                        img.close();
                        return;
                    }
                    if (p.texture != null) mc.getTextureManager().release(p.texture);
                    p.texture = UPhone.id("home/" + (textures++));
                    mc.getTextureManager().register(p.texture, new DynamicTexture(() -> "UPhone home screen", img));
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not draw a home screen", e);
            }
        });
        return p.texture;
    }

    private static BufferedImage compose(Screen screen, int width, Map<String, Identifier> icons) throws IOException {
        BufferedImage out = new BufferedImage(width, Phone.H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(out);
        BufferedImage wall = screen.own == null ? null : Frames.readRemote(screen.own, 200, 440);
        if (wall == null) wall = resource(Wallpapers.builtin(screen.wallpaper));
        if (wall != null) cover(g, wall, width, Phone.H);
        // The open Duo is wider than a home page: the page stands in its middle.
        int page = Math.min(width, 300);
        float left = (width - page) / 2f, cell = page / (float) Home.COLS;
        for (Place p : screen.places) {
            int y = Phone.GRID_TOP + p.row * Phone.ROW;
            if (p.kind == 2) { // a widget: its card, with nothing of what it shows
                int x = Math.round(left + p.column * cell) + 4;
                fill(g, 0x66101018, x, y - 3, Math.round(p.span * cell) - 8, 60, 28);
                icon(g, p.app, screen.round, icons, x + 8, y + 5, 20);
                continue;
            }
            float x = left + p.column * cell + (cell - Phone.ICON) / 2;
            if (p.kind == 0) {
                icon(g, p.app, screen.round, icons, x, y, Phone.ICON);
                continue;
            }
            fill(g, 0x66FFFFFF, Math.round(x), y, Phone.ICON, Phone.ICON,
                    Math.round(Phone.ICON * (screen.round ? 1f : 0.48f)));
            float small = Phone.ICON * (screen.round ? 0.23f : 0.27f), gap = Phone.ICON * 0.045f;
            float edge = (Phone.ICON - 3 * small - 2 * gap) / 2;
            for (int i = 0; i < p.inside.size(); i++) {
                icon(g, p.inside.get(i), screen.round, icons, x + edge + i % 3 * (small + gap),
                        y + edge + i / 3 * (small + gap), Math.round(small));
            }
        }
        if (!screen.round) fill(g, 0x59FFFFFF, Math.round(left) + 5, Phone.DOCK_Y, page - 10, Phone.DOCK_H, 50);
        float gap = (page - 10 - MAX_DOCK * Phone.ICON) / (MAX_DOCK + 1f);
        for (int i = 0; i < screen.dock.size(); i++) {
            icon(g, screen.dock.get(i), screen.round, icons, left + 5 + gap + i * (Phone.ICON + gap),
                    Phone.DOCK_Y + (Phone.DOCK_H - Phone.ICON) / 2f, Phone.ICON);
        }
        g.dispose();
        return out;
    }

    /** An app's icon in the owner's shape: Android cuts it to a circle. */
    private static void icon(Graphics2D g, String id, boolean round, Map<String, Identifier> icons, float x, float y,
                             int size) throws IOException {
        Identifier known = icons.get(id);
        if (known == null) return;
        BufferedImage source = round ? resource(UPhone.id("textures/gui/icons/android/" + id + ".png")) : null;
        if (source == null) source = resource(UPhone.id("textures/gui/icons/" + id + ".png"));
        if (source == null) source = resource(known); // another mod's app keeps its icon elsewhere
        if (source == null) return;
        while (source.getWidth() >= size * 2) source = scaled(source, source.getWidth() / 2, source.getHeight() / 2);
        BufferedImage shaped = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D s = graphics(shaped);
        if (round) {
            s.fill(new Ellipse2D.Float(0, 0, size, size));
            s.setComposite(AlphaComposite.SrcIn);
        }
        s.drawImage(source, 0, 0, size, size, null);
        s.dispose();
        g.drawImage(shaped, Math.round(x), Math.round(y), null);
    }

    private static BufferedImage resource(Identifier id) throws IOException {
        var found = Minecraft.getInstance().getResourceManager().getResource(id);
        if (found.isEmpty()) return null;
        try (InputStream in = found.get().open()) {
            return ImageIO.read(in);
        }
    }

    private static Graphics2D graphics(BufferedImage picture) {
        Graphics2D g = picture.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g;
    }

    private static BufferedImage scaled(BufferedImage source, int w, int h) {
        BufferedImage out = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = graphics(out);
        g.drawImage(source, 0, 0, out.getWidth(), out.getHeight(), null);
        g.dispose();
        return out;
    }

    /** Fills the area, the middle of the picture kept; a large one is halved on the way, so that it is not ragged. */
    private static void cover(Graphics2D g, BufferedImage source, int width, int height) {
        while (source.getWidth() >= width * 2 && source.getHeight() >= height * 2) {
            source = scaled(source, source.getWidth() / 2, source.getHeight() / 2);
        }
        float s = Math.max((float) width / source.getWidth(), (float) height / source.getHeight());
        int w = Math.round(source.getWidth() * s), h = Math.round(source.getHeight() * s);
        g.drawImage(source, (width - w) / 2, (height - h) / 2, w, h, null);
    }

    private static void fill(Graphics2D g, int argb, int x, int y, int w, int h, int arc) {
        g.setColor(new Color(argb, true));
        g.fillRoundRect(x, y, w, h, arc, arc);
    }
}
