package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/**
 * A pet to look after, drawn in code: it eats, plays, gets dirty and sleeps, grows up, and tells when it needs care.
 * What happens to it is in {@link PetState}; here are the screen, the file and the banners.
 */
public class PetApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-pet.json");
    private static final long TELL_MS = 3 * PetState.HOUR, SAVE_MS = 60_000, SHOW_MS = 1200, SAY_MS = 3000;
    private static final int[] BODIES = {0xFF7FD1AE, 0xFFFFB38A, 0xFFB9A4F0, 0xFF8EC5F5};
    private static final int INK = 0xFF2B2B33, LEAF = 0xFF4CAF50;
    private static final float ACT_Y = 342, ACT_H = 30, HEAL_Y = 292, START_Y = 330;

    private final Random random = new Random();
    private PetState pet;
    private long savedAt, checkedAt, saidAt, doneAt;
    private String said = "", doing = "";

    public PetApp() {
        super("tamagotchi");
    }

    private PetState pet() {
        if (pet == null) {
            try {
                if (Files.exists(FILE)) pet = new Gson().fromJson(Files.readString(FILE), PetState.class);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (pet == null) pet = new PetState(); // none yet
        }
        return pet;
    }

    private void save() {
        savedAt = System.currentTimeMillis();
        try {
            UPhone.write(FILE, new Gson().toJson(pet()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    /** A pet was adopted on this computer. */
    boolean hasData() {
        return pet().born > 0;
    }

    @Override
    public void backgroundTick() {
        long now = System.currentTimeMillis();
        if (now - checkedAt < 1000) return;
        checkedAt = now;
        PetState p = pet();
        if (p.born == 0) return;
        boolean was = p.gone;
        p.advance(now);
        if (p.gone != was) save();
        String need = p.gone ? "gone" : p.need();
        // A running away is told once, a need at most every few hours, and neither while the pet is in sight.
        boolean due = p.gone ? p.told >= 0 : need != null && now - p.told >= TELL_MS;
        if (due && Minecraft.getInstance().player != null && !(phone != null && phone.isOut() && phone.app() == this)) {
            Banner.notify(this, title(), tr("uphone.pet.banner." + need));
            Phone.alert(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2f, 0.3f);
            p.told = p.gone ? -1 : now;
            save();
        } else if (now - savedAt >= SAVE_MS && p.alive()) {
            save();
        }
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        said = "";
        doing = "";
        if (pet().born > 0) pet().advance(System.currentTimeMillis());
    }

    @Override
    public void hidden() {
        if (pet != null && pet.born > 0) save();
    }

    @Override
    public int badge() {
        PetState p = pet();
        return p.alive() && (p.sick || p.stage() > 0 && p.food < 15) ? 1 : 0;
    }

    @Override
    public int background() {
        return 0xFFEAF4FF;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::renderPage);
    }

    private void renderPage(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        float cx = w / 2f;
        Ui.largeTitle(g, title(), Ui.LABEL);
        PetState p = pet();
        long t = System.currentTimeMillis();
        if (!p.alive()) {
            egg(g, cx, 190, t);
            Pocket.wrap(g, tr(p.born == 0 ? "uphone.pet.welcome" : "uphone.pet.gone"), cx, 240, w - 40, Ui.LABEL, true);
            Pocket.button(g, mx, my, 30, START_Y, w - 60, 32, tr(p.born == 0 ? "uphone.pet.adopt" : "uphone.pet.restart"),
                    Ui.BLUE, 0xFFFFFFFF);
            return;
        }
        bar(g, 66, "food", p.food, 0xFFFF9F0A);
        bar(g, 82, "joy", p.joy, 0xFFFF5B8A);
        bar(g, 98, "energy", p.energy, 0xFF7A6CF0);
        bar(g, 114, "clean", p.clean, 0xFF0AB4D8);
        int stage = p.stage();
        long days = (p.updated - p.born) / (24 * PetState.HOUR);
        Draw.centered(g, tr("uphone.pet.stage" + stage) + " · " + tr("uphone.pet.age", days), cx, 134, Ui.SECONDARY);

        Draw.roundRect(g, 12, 148, w - 24, 172, 14, p.asleep ? 0xFF2C3454 : 0xFFFFFFFF);
        Draw.roundRect(g, 24, 276, w - 48, 14, 7, p.asleep ? 0xFF222944 : 0xFFE4EEDC); // the floor
        if (stage == 0) egg(g, cx, 244, t);
        else creature(g, p, cx, 280, t);
        if (p.sick) Pocket.button(g, mx, my, cx - 50, HEAL_Y, 100, 24, tr("uphone.pet.heal"), 0xFFFF3B30, 0xFFFFFFFF);

        String need = p.need();
        String line = t - saidAt < SAY_MS && !said.isEmpty() ? said
                : stage == 0 ? tr("uphone.pet.hatching") : need != null ? tr("uphone.pet.banner." + need)
                : p.asleep ? tr("uphone.pet.sleeping") : tr("uphone.pet.fine");
        Draw.centered(g, Draw.fit(line, w - 12), cx, 326, need != null ? 0xFFD70015 : Ui.SECONDARY);

        String[] acts = {"feed", "play", "wash", p.asleep ? "wake" : "sleep"};
        for (int i = 0; i < 4; i++) {
            Pocket.button(g, mx, my, actX(i), actY(i), actW(), ACT_H, tr("uphone.pet." + acts[i]), Ui.CELL, Ui.BLUE);
        }
    }

    private static float actW() {
        return (Phone.W - 32) / 2f;
    }

    private static float actX(int i) {
        return 12 + (i % 2) * (actW() + 8);
    }

    private static float actY(int i) {
        return ACT_Y + (i / 2) * (ACT_H + 6);
    }

    private static void bar(GuiGraphicsExtractor g, float y, String name, double value, int color) {
        int w = Phone.W;
        Draw.text(g, Draw.fit(tr("uphone.pet." + name), 56), 16, y, Ui.LABEL);
        Draw.roundRect(g, 76, y + 1, w - 92, 7, 3.5f, 0xFFD5DEE8);
        float filled = (float) ((w - 92) * value / 100);
        if (filled >= 1) Draw.roundRect(g, 76, y + 1, filled, 7, 3.5f, value < 25 ? 0xFFFF3B30 : color);
    }

    private static void egg(GuiGraphicsExtractor g, float cx, float cy, long t) {
        float wobble = (float) Math.sin(t / 160.0) * ((t / 1200) % 3 == 0 ? 2 : 0);
        float x = cx + wobble;
        Draw.roundRect(g, x - 22, cy - 30, 44, 58, 22, 0xFFF6E7C8);
        Draw.circle(g, x - 8, cy - 8, 5, 0xFFB9D98C);
        Draw.circle(g, x + 9, cy + 7, 6, 0xFFE9B98A);
        Draw.circle(g, x + 6, cy - 17, 3, 0xFFA9C8EE);
        Draw.circle(g, x - 10, cy + 14, 3, 0xFFA9C8EE);
    }

    /** A round creature with a sprout on its head; the sprout grows up with it. */
    private void creature(GuiGraphicsExtractor g, PetState p, float cx, float floor, long t) {
        int stage = p.stage();
        float r = 18 + stage * 7;
        boolean active = t - doneAt < SHOW_MS;
        float hop = p.asleep ? 0 : active && doing.equals("play")
                ? (float) Math.abs(Math.sin((t - doneAt) / 130.0)) * 14 : (float) Math.abs(Math.sin(t / 450.0)) * 3;
        float breathe = p.asleep ? (float) Math.sin(t / 900.0) * 1.5f : 0;
        float top = floor - r * 1.8f - hop - breathe, mid = top + r * 0.8f;
        int body = BODIES[Math.floorMod(p.look, BODIES.length)];
        if (p.sick) body = Draw.mix(body, 0xFF9BAE62, 0.6f);

        // feet
        Draw.roundRect(g, cx - r * 0.7f, floor - 6 - hop, r * 0.5f, 8, 4, Draw.mix(body, 0xFF000000, 0.2f));
        Draw.roundRect(g, cx + r * 0.2f, floor - 6 - hop, r * 0.5f, 8, 4, Draw.mix(body, 0xFF000000, 0.2f));
        // sprout
        Draw.rect(g, cx - 1, top - 8, 2, 10, LEAF);
        Draw.roundRect(g, cx, top - 12, 11, 6, 3, LEAF);
        if (stage >= 2) Draw.roundRect(g, cx - 11, top - 9, 11, 6, 3, LEAF);
        if (stage >= 3) {
            Draw.circle(g, cx - 4, top - 14, 4, 0xFFFF7FB0);
            Draw.circle(g, cx + 4, top - 14, 4, 0xFFFF7FB0);
            Draw.circle(g, cx, top - 17, 4, 0xFFFF7FB0);
            Draw.circle(g, cx, top - 13, 3, 0xFFFFD23F);
        }
        Draw.roundRect(g, cx - r, top, r * 2, r * 1.75f + breathe, r * 0.85f, body);

        float eye = r * 0.38f;
        if (p.asleep) {
            Draw.rect(g, cx - eye - 4, mid, 8, 2, INK);
            Draw.rect(g, cx + eye - 4, mid, 8, 2, INK);
            Draw.circle(g, cx, mid + r * 0.4f, 2, INK);
            float z = (t % 2000) / 2000f;
            Draw.text(g, "z", cx + r + 2, top - z * 16, 0xFFFFFFFF);
            Draw.text(g, "Z", cx + r + 9, top - 10 - z * 16, 1.3f, 0xFFB9C4FF);
        } else {
            boolean blink = t % 3700 < 140;
            for (int side = -1; side <= 1; side += 2) {
                float x = cx + side * eye;
                if (blink) {
                    Draw.rect(g, x - 4, mid, 8, 2, INK);
                    continue;
                }
                Draw.circle(g, x, mid, r * 0.13f + 2, 0xFFFFFFFF);
                Draw.circle(g, x, mid + 0.5f, r * 0.09f + 1.5f, INK);
                Draw.circle(g, x + 1, mid - 1, 1, 0xFFFFFFFF);
            }
            float my = mid + r * 0.42f;
            if (p.need() != null) { // a sad mouth turns its ends down
                Draw.rect(g, cx - 5, my, 10, 2, INK);
                Draw.rect(g, cx - 7, my + 2, 2, 2, INK);
                Draw.rect(g, cx + 5, my + 2, 2, 2, INK);
            } else {
                Draw.rect(g, cx - 5, my + 2, 10, 2, INK);
                Draw.rect(g, cx - 7, my, 2, 2, INK);
                Draw.rect(g, cx + 5, my, 2, 2, INK);
            }
        }
        if (p.joy > 60 && !p.sick) {
            Draw.circle(g, cx - r * 0.65f, mid + r * 0.3f, r * 0.11f, 0x90FF6F91);
            Draw.circle(g, cx + r * 0.65f, mid + r * 0.3f, r * 0.11f, 0x90FF6F91);
        }
        if (p.clean < 40) {
            Draw.circle(g, cx - r * 0.45f, top + r * 0.35f, 3, 0xC07A5A38);
            Draw.circle(g, cx + r * 0.55f, mid + r * 0.55f, 4, 0xC07A5A38);
            if (p.clean < 20) Draw.circle(g, cx - r * 0.2f, mid + r * 0.7f, 3.5f, 0xC07A5A38);
        }
        if (p.sick) { // a thermometer in its mouth
            Draw.roundRect(g, cx + 3, mid + r * 0.45f, 18, 4, 2, 0xFFFFFFFF);
            Draw.circle(g, cx + 21, mid + r * 0.45f + 2, 3, 0xFFFF3B30);
        }
        if (!active) return;
        float k = (t - doneAt) / (float) SHOW_MS;
        if (doing.equals("feed")) { // an apple, eaten bite by bite
            Draw.circle(g, cx + r * (1.3f - k * 0.8f), mid + r * 0.45f, 8 * (1 - k), 0xFFE5484D);
        } else if (doing.equals("play")) {
            Draw.circle(g, cx + r + 14, floor - 6 - (float) Math.abs(Math.cos((t - doneAt) / 130.0)) * 30, 6, 0xFFFF9F0A);
        } else if (doing.equals("wash")) {
            for (int i = 0; i < 9; i++) {
                float x = cx - r + (i * 37 % 100) / 100f * r * 2, y = floor - (i * 53 % 100) / 100f * r * 1.5f - k * 20;
                Draw.circle(g, x, y, 3 + i % 4, 0xB0BDE9FF);
                Draw.circle(g, x - 1, y - 1, 1, 0xFFFFFFFF);
            }
        }
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, this::clickPage);
    }

    private boolean clickPage(double mx, double my) {
        PetState p = pet();
        long now = System.currentTimeMillis();
        if (!p.alive()) {
            if (!Draw.inside(mx, my, 30, START_Y, Phone.W - 60, 32)) return false;
            pet = PetState.adopt(now, random.nextInt(BODIES.length));
            said = "";
            save();
            phone.click();
            return true;
        }
        p.advance(now);
        if (p.sick && Draw.inside(mx, my, Phone.W / 2f - 50, HEAL_Y, 100, 24)) {
            p.heal();
            did("heal", null);
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (!Draw.inside(mx, my, actX(i), actY(i), actW(), ACT_H)) continue;
            switch (i) {
                case 0 -> did("feed", p.feed());
                case 1 -> did("play", p.play());
                case 2 -> did("wash", p.wash());
                default -> did("sleep", p.sleep());
            }
            return true;
        }
        return false;
    }

    /** Shows how an action went: its little animation, or why not. */
    private void did(String what, String why) {
        long now = System.currentTimeMillis();
        if (why != null) {
            said = tr("uphone.pet.no." + why);
            saidAt = now;
            phone.click();
            return;
        }
        said = "";
        doing = what;
        doneAt = now;
        Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), what.equals("sleep") ? 0.8f : 1.5f, 0.4f);
        save();
    }
}
