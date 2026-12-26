package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Models;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * The 3D models inside the skins app: the list of those published, drawn under the "3D models" filter, and the page of
 * one, turned by dragging or with the arrows. Those the server lets upload also see the files of their own folder,
 * {@code uphone-models} in the game's folder, look at one and publish it.
 */
final class ModelShelf {
    private static final int CARD = 0xFF232327, LINE = 0xFF34343A, TEXT = 0xFFF4F4F6, FAINT = 0xFF97979F;
    private static final int PINK = 0xFFFF8DB2, ORANGE = 0xFFFFB84D, DARK = 0xD91B1B1F;
    private static final float ROW = 34, FILE_ROW = 24, ART_Y = 64, ART_H = 230;
    private static final int MAX_FILES = 40;
    /** Blockbench's front is north, which the figure shows when turned half round. */
    private static final float REST_YAW = (float) Math.PI - 0.6f, REST_PITCH = 0.35f;

    private static int counter;

    private final SkinsApp app;
    private List<String> files = List.of();
    private long listedAt, askedAt, sentAt, confirmUntil, seenAt;

    // The page of one model: a published one by its id, else a file of the folder.
    private Models.Item item;
    private String file = "";
    private ModelData model;
    private ModelData.Mesh mesh;
    private Identifier[] textures;
    private boolean loading;
    private String problem = "";
    /** Grows with every page opened, so that work begun for an earlier one is dropped. */
    private int page;
    float yaw, pitch;
    private float zoom = 1;
    final TextField name = new TextField(40);

    ModelShelf(SkinsApp app) {
        this.app = app;
    }

    static Path folder() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("uphone-models");
    }

    private static String tr(String key, Object... args) {
        return SkinsApp.tr("uphone.skins.m3d." + key, args);
    }

    private void say(String text) {
        Banner.notify(app, app.title(), text);
    }

    // ---- the list ----

    /** The filter was chosen or the app opened on it: ask anew. */
    void refresh() {
        askedAt = System.currentTimeMillis();
        listedAt = 0;
        Models.list();
    }

    private void listFiles() {
        long now = System.currentTimeMillis();
        if (now - listedAt < 2000) return;
        listedAt = now;
        List<String> found = new ArrayList<>();
        Path folder = folder();
        if (Files.isDirectory(folder)) {
            try (var all = Files.newDirectoryStream(folder)) {
                for (Path p : all) {
                    String n = p.getFileName().toString();
                    if (ModelParser.plainName(n) && ModelParser.reads(n) && Files.isRegularFile(p)) found.add(n);
                    if (found.size() >= MAX_FILES) break;
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not list {}", folder, e);
            }
        }
        found.sort(String.CASE_INSENSITIVE_ORDER);
        files = found;
    }

    /** How tall {@link #section} is now. */
    float height() {
        float h = 0;
        if (Models.can()) {
            listFiles();
            h += 34 + (files.isEmpty() ? 34 : files.size() * (FILE_ROW + 4)) + 18;
        }
        return h + (Models.items().isEmpty() ? 34 : Models.items().size() * (ROW + 4)) + 4;
    }

    /** The published models, and above them the artist's own files; {@code bottom} is where the page ends. */
    void section(GuiGraphicsExtractor g, float y, float bottom) {
        int w = Phone.W;
        if (Models.can()) {
            listFiles();
            row(g, y, 28);
            Draw.centered(g, Draw.fit(tr("folder"), w - 36), w / 2f, y + 10, TEXT);
            app.hitScrolled(12, y, w - 24, 28, bottom, () -> {
                app.phone.click();
                listedAt = 0;
                Library.openFolder(folder());
            });
            y += 34;
            if (files.isEmpty()) {
                note(g, y, tr("folder.empty"));
                y += 34;
            }
            for (String f : files) {
                row(g, y, FILE_ROW);
                Draw.text(g, Draw.fit(f, w - 56), 20, y + 8, TEXT);
                Draw.text(g, ">", w - 24, y + 8, FAINT);
                app.hitScrolled(12, y, w - 24, FILE_ROW, bottom, () -> preview(f));
                y += FILE_ROW + 4;
            }
            Draw.text(g, Draw.fit(tr("published"), w - 28), 14, y + 4, FAINT);
            y += 18;
        }
        List<Models.Item> items = Models.items();
        if (items.isEmpty()) {
            boolean answered = Models.answeredAt() >= askedAt;
            note(g, y, tr(answered ? "none" : System.currentTimeMillis() - askedAt > 6000 ? "no_answer" : "loading"));
            return;
        }
        for (Models.Item it : items) {
            row(g, y, ROW);
            Draw.text(g, Draw.fit(it.name(), w - 56), 20, y + 6, TEXT);
            Draw.text(g, Draw.fit(it.by() + " · " + date(it.ts()), w - 56), 20, y + 19, FAINT);
            Draw.text(g, "3D", w - 30, y + 13, PINK);
            app.hitScrolled(12, y, w - 24, ROW, bottom, () -> show(it));
            y += ROW + 4;
        }
    }

    private static String date(long ts) {
        return DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(ts));
    }

    private static void row(GuiGraphicsExtractor g, float y, float h) {
        Draw.roundRect(g, 12, y, Phone.W - 24, h, 9, LINE);
        Draw.roundRect(g, 12.5f, y + 0.5f, Phone.W - 25, h - 1, 8.5f, CARD);
    }

    private static void note(GuiGraphicsExtractor g, float y, String text) {
        int line = 0;
        for (String s : ModsText.lines(text, Phone.W - 28)) {
            if (line == 3) break;
            Draw.centered(g, s, Phone.W / 2f, y + 4 + line++ * 10, FAINT);
        }
    }

    // ---- one model ----

    private void start() {
        close();
        yaw = REST_YAW;
        pitch = REST_PITCH;
        zoom = 1;
        confirmUntil = 0;
        sentAt = 0;
        name.set("");
        app.showModel();
        app.phone.click();
    }

    private void show(Models.Item it) {
        start();
        item = it;
        if (Models.data(it.id()) == null && !Models.get(it.id())) problem = tr("err.offline");
    }

    private void preview(String f) {
        start();
        file = f;
        name.set(f.substring(0, Math.min(40, f.lastIndexOf('.'))));
    }

    private void readFile() {
        String f = file;
        loading = true;
        int at = page;
        Path folder = folder();
        Frames.WORKER.execute(() -> {
            try {
                ModelData read = ModelParser.parse(folder, f);
                load(read, at);
            } catch (ModelData.Bad e) {
                Minecraft.getInstance().execute(() -> {
                    if (at != page) return;
                    loading = false;
                    problem = tr("err." + e.key, e.args);
                });
            } catch (RuntimeException e) {
                UPhone.LOG.warn("Could not read the model {}", f, e);
                Minecraft.getInstance().execute(() -> {
                    if (at != page) return;
                    loading = false;
                    problem = tr("err.bad_file");
                });
            }
        });
    }

    /** Decodes the textures off the game thread; they are registered if the page is still the same by then. */
    private void load(ModelData read, int at) {
        List<NativeImage> images = new ArrayList<>();
        try {
            for (ModelData.Texture t : read.textures) {
                // The size was checked from the PNG's first chunk when the model was read.
                images.add(Frames.decodeIcon(t.png(), ModelData.MAX_SIDE));
            }
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.debug("Bad model texture", e);
            images.forEach(NativeImage::close);
            Minecraft.getInstance().execute(() -> {
                if (at != page) return;
                loading = false;
                problem = tr("err.bad_model");
            });
            return;
        }
        ModelData.Mesh shape = read.mesh();
        Minecraft.getInstance().execute(() -> {
            if (at != page) {
                images.forEach(NativeImage::close);
                return;
            }
            Identifier[] ids = new Identifier[images.size()];
            for (int i = 0; i < ids.length; i++) {
                NativeImage img = images.get(i);
                ids[i] = UPhone.id("model3d/" + (counter++));
                Minecraft.getInstance().getTextureManager().register(ids[i], new DynamicTexture(() -> "UPhone model", img));
            }
            textures = ids;
            model = read;
            mesh = shape;
            loading = false;
        });
    }

    /** Lets go of the page's textures. */
    void close() {
        page++;
        if (textures != null) for (Identifier id : textures) Minecraft.getInstance().getTextureManager().release(id);
        textures = null;
        model = null;
        mesh = null;
        loading = false;
        problem = "";
        item = null;
        file = "";
        name.focus(false);
    }

    /** Textures are not held for a page nobody has looked at for a while; it loads again when drawn. */
    void idle() {
        if (textures == null || System.currentTimeMillis() - seenAt < 3000) return;
        for (Identifier id : textures) Minecraft.getInstance().getTextureManager().release(id);
        textures = null;
        model = null; // read again when the page is drawn
        mesh = null;
    }

    String title() {
        return item != null ? item.name() : file;
    }

    String under() {
        return item != null ? item.by() + " · " + date(item.ts()) : tr("preview");
    }

    /** What the server answered since the last frame. */
    void listen() {
        String[] error = Models.takeError();
        if (error != null) {
            sentAt = 0;
            String key = switch (error[0]) {
                case "not_artist", "bad_model", "too_big", "full", "slow_down", "gone" -> error[0];
                default -> "refused";
            };
            if (item != null && "get".equals(error[1])) problem = tr("err." + key);
            else say(tr("err." + key));
            if ("gone".equals(error[0])) Models.list();
        }
        if (!Models.takeAdded().isEmpty() && sentAt != 0) {
            sentAt = 0;
            say(tr("uploaded"));
            if (!file.isEmpty()) app.back(); // still on the page it was sent from
        }
    }

    /** The model's page under its header. */
    void render(GuiGraphicsExtractor g) {
        int w = Phone.W;
        seenAt = System.currentTimeMillis();
        if (item == null && model == null && !loading && problem.isEmpty()) readFile();
        if (item != null) {
            // Gone from the list: deleted, by us or by another.
            if (Models.items().stream().noneMatch(i -> i.id().equals(item.id()))) {
                app.back();
                return;
            }
            byte[] data = Models.data(item.id());
            if (model == null && !loading && problem.isEmpty() && data != null) {
                loading = true;
                int at = page;
                Frames.WORKER.execute(() -> {
                    try {
                        load(ModelData.read(data), at);
                    } catch (ModelData.Bad e) {
                        Minecraft.getInstance().execute(() -> {
                            if (at != page) return;
                            loading = false;
                            problem = tr("err.bad_model");
                        });
                    }
                });
            }
        }

        SkinsApp.picture(g, "view", 12, ART_Y, w - 24, ART_H, 528, 576);
        if (!problem.isEmpty()) {
            int line = 0;
            for (String s : ModsText.lines(problem, w - 44)) {
                if (line == 16) break;
                Draw.text(g, s, 22, ART_Y + 14 + line++ * 11, ORANGE);
            }
        } else if (model == null) {
            Draw.centered(g, tr("loading"), w / 2f, ART_Y + ART_H / 2, FAINT);
        } else {
            Draw.clip(g, 12, ART_Y, w - 12, ART_Y + ART_H);
            SkinFigure.draw(g, mesh, textures, model.textures, yaw, pitch, w / 2f, ART_Y + ART_H / 2,
                    (Math.min(w - 24, ART_H) / 2f - 8) * zoom);
            g.disableScissor();
            String hint = Draw.fit(SkinsApp.tr("uphone.skins.turn"), w - 50);
            Draw.roundRect(g, 20, ART_Y + 8, Draw.font().width(hint) + 14, 14, 7, DARK);
            Draw.text(g, hint, 27, ART_Y + 11, TEXT);
        }

        float y = ART_Y + ART_H + 10;
        if (item == null) {
            if (model == null) return;
            row(g, y, 32);
            Draw.text(g, tr("name"), 20, y + 6, FAINT);
            name.render(g, 20, y + 18, w - 40, TEXT, FAINT);
            app.hit(12, y, w - 24, 32, () -> name.focus(true));
            y += 38;
            boolean waiting = System.currentTimeMillis() - sentAt < 8000;
            row(g, y, 28);
            Draw.centered(g, Draw.fit(tr(waiting ? "uploading" : "upload"), w - 36), w / 2f, y + 10, waiting ? FAINT : PINK);
            if (!waiting) app.hit(12, y, w - 24, 28, this::upload);
        } else if (Models.can()) {
            boolean sure = System.currentTimeMillis() < confirmUntil;
            row(g, y, 28);
            Draw.centered(g, Draw.fit(tr(sure ? "delete.sure" : "delete"), w - 36), w / 2f, y + 10, sure ? ORANGE : TEXT);
            String id = item.id();
            app.hit(12, y, w - 24, 28, () -> {
                app.phone.click();
                if (System.currentTimeMillis() < confirmUntil) {
                    confirmUntil = 0;
                    if (!Models.delete(id)) say(tr("err.offline"));
                } else {
                    confirmUntil = System.currentTimeMillis() + 3000;
                }
            });
        }
    }

    private void upload() {
        app.phone.click();
        name.focus(false);
        String called = name.value().strip();
        if (called.isEmpty()) {
            say(tr("name.empty"));
            return;
        }
        if (model == null) return;
        if (Models.put(called, model.write())) sentAt = System.currentTimeMillis();
        else say(tr("err.offline"));
    }

    void wheel(double amount) {
        zoom = Math.max(0.5f, Math.min(2.5f, zoom * (float) Math.pow(1.12, amount)));
    }

    /** True where the point is on the picture, which is turned by dragging. */
    static boolean onArt(double mx, double my) {
        return Draw.inside(mx, my, 12, ART_Y, Phone.W - 24, ART_H);
    }

    boolean key(KeyEvent event) {
        if (name.focused()) {
            if (event.key() == InputConstants.KEY_RETURN) name.focus(false);
            else name.key(event);
            return true;
        }
        if (event.key() == InputConstants.KEY_LEFT) yaw -= 0.26f;
        else if (event.key() == InputConstants.KEY_RIGHT) yaw += 0.26f;
        else if (event.key() == InputConstants.KEY_UP) pitch = Math.min(1.4f, pitch + 0.17f);
        else if (event.key() == InputConstants.KEY_DOWN) pitch = Math.max(-1.4f, pitch - 0.17f);
        else return false;
        return true;
    }
}
