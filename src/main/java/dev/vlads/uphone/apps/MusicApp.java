package dev.vlads.uphone.apps;

import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.FilePlayer;
import dev.vlads.uphone.net.Broadcast;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * The game's music discs and the player's own files as a player: tap a track to play it, tap it again (or the bar)
 * to stop. Plays on after the phone goes away. Own files come from config/uphone/music. Players nearby hear it too
 * ({@link Broadcast}); the switch on top is for hearing theirs.
 */
public class MusicApp extends App {
    private record Track(String name, Holder<SoundEvent> sound) {
    }

    private static final Track[] TRACKS = {
            new Track("13", SoundEvents.MUSIC_DISC_13), new Track("cat", SoundEvents.MUSIC_DISC_CAT),
            new Track("blocks", SoundEvents.MUSIC_DISC_BLOCKS), new Track("wait", SoundEvents.MUSIC_DISC_WAIT),
            new Track("11", SoundEvents.MUSIC_DISC_11), new Track("5", SoundEvents.MUSIC_DISC_5),
            new Track("Pigstep", SoundEvents.MUSIC_DISC_PIGSTEP), new Track("Otherside", SoundEvents.MUSIC_DISC_OTHERSIDE),
            new Track("Relic", SoundEvents.MUSIC_DISC_RELIC), new Track("Creator", SoundEvents.MUSIC_DISC_CREATOR)};
    private static final float TOP = 76, ROW = 34, BAR_H = 46, HEAR_H = 40;
    /** Where the discs start: under the switch for hearing others. */
    private static final float DISCS_Y = TOP + HEAR_H + 10;
    /** Where the own files start: under the discs and their heading. */
    private static final float OWN_Y = DISCS_Y + TRACKS.length * ROW + 24;

    /** The own disc, in the phone's music volume, which can change while it plays. */
    private static final class OwnDisc extends AbstractTickableSoundInstance {
        OwnDisc(SoundEvent event) {
            super(event, SoundSource.UI, SoundInstance.createUnseededRandom());
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = musicVolume();
        }

        /** Turned all the way down it still plays: the others hear it. */
        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            volume = musicVolume();
        }
    }

    private OwnDisc playing;
    private int playingIndex = -1;
    private float scroll;
    private FilePlayer file;
    private Path playingFile;
    private List<Path> own = List.of();
    private long listedAt;
    /** The own file whose ✕ was tapped once: a second tap deletes it. */
    private Path doomed;

    public MusicApp() {
        super("music");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        scroll = 0;
        doomed = null;
    }

    private boolean active() {
        return file != null && !file.done() || playing != null && Minecraft.getInstance().getSoundManager().isActive(playing);
    }

    /** The sound of a built-in disc by its place in the list, as others are told it; null for a number not known. */
    public static SoundEvent disc(int i) {
        return i >= 0 && i < TRACKS.length ? TRACKS[i].sound.value() : null;
    }

    private static float musicVolume() {
        return Math.max(0, Math.min(100, PhoneConfig.get().musicVolume)) / 100f;
    }

    /** For an own file: the game's records volume and the phone's. */
    private static float volume() {
        return Minecraft.getInstance().options.getFinalSoundSourceVolume(SoundSource.RECORDS) * musicVolume();
    }

    @Override
    public void backgroundTick() {
        if (Minecraft.getInstance().level == null) {
            if (file != null || playing != null) stop();
        } else if (file != null) {
            file.volume(volume());
        }
        Broadcast.playing(!active() ? Broadcast.NOTHING : file != null ? Broadcast.FILE : playingIndex);
    }

    /** A line shrunk, if need be, to the width. */
    private static void shrunk(GuiGraphicsExtractor g, String s, float x, float y, float width, int color) {
        Draw.text(g, s, x, y, Math.min(1, width / Draw.font().width(s)), color);
    }

    /** The folder is read again once a second, so a file dropped into it shows up. */
    private List<Path> own() {
        long now = System.currentTimeMillis();
        if (now - listedAt > 1000) {
            listedAt = now;
            own = Library.musicFiles();
        }
        return own;
    }

    private String playingName() {
        if (playingFile == null) return TRACKS[playingIndex].name;
        return name(playingFile);
    }

    private static String name(Path f) {
        String n = f.getFileName().toString();
        return n.substring(0, n.lastIndexOf('.'));
    }

    private static void playMark(GuiGraphicsExtractor g, float cx, float cy, boolean now) {
        Draw.circle(g, cx, cy, 10, now ? 0xFFFF2D55 : 0xFFF2F2F7);
        if (now) Draw.rect(g, cx - 3.5f, cy - 3.5f, 7, 7, 0xFFFFFFFF);
        else {
            Draw.rect(g, cx - 2.5f, cy - 4, 2, 8, 0xFFFF2D55);
            Draw.rect(g, cx - 0.5f, cy - 3, 2, 6, 0xFFFF2D55);
            Draw.rect(g, cx + 1.5f, cy - 1.5f, 2, 3, 0xFFFF2D55);
        }
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        boolean on = active();
        if (!on) {
            playingIndex = -1;
            playingFile = null;
        }
        g.enableScissor(0, (int) TOP, w, Phone.H - 14);
        float hy = TOP - scroll;
        Draw.roundRect(g, 12, hy, w - 24, HEAR_H, 11, Ui.CELL);
        shrunk(g, tr("uphone.music.hear"), 20, hy + 10, w - 78, Ui.LABEL);
        Ui.toggle(g, w - 52, hy + 4, PhoneConfig.get().hearOthers);
        boolean online = Relay.status() == Relay.Status.ONLINE;
        shrunk(g, tr(online ? "uphone.music.shared" : "uphone.music.offline"), 20, hy + 27, w - 40, Ui.SECONDARY);
        Draw.roundRect(g, 12, DISCS_Y - scroll, w - 24, TRACKS.length * ROW, 11, Ui.CELL);
        for (int i = 0; i < TRACKS.length; i++) {
            float y = DISCS_Y + i * ROW - scroll;
            boolean now = i == playingIndex;
            Draw.text(g, String.valueOf(i + 1), 22, y + 13, Ui.SECONDARY);
            Draw.text(g, TRACKS[i].name, 40, y + 13, now ? 0xFFFF2D55 : Ui.LABEL);
            playMark(g, w - 30, y + ROW / 2f, now);
            if (i > 0) Draw.rect(g, 40, y, w - 52, 0.5f, Ui.SEPARATOR);
        }
        // the player's own files, then the row that opens their folder
        List<Path> files = own();
        float oy = OWN_Y - scroll;
        Draw.text(g, tr("uphone.music.own").toUpperCase(Phone.locale()), 24, oy - 13, Ui.SECONDARY);
        Draw.roundRect(g, 12, oy, w - 24, (files.size() + 1) * ROW, 11, Ui.CELL);
        for (int i = 0; i < files.size(); i++) {
            float y = oy + i * ROW;
            boolean now = files.get(i).equals(playingFile);
            boolean sure = files.get(i).equals(doomed);
            String label = sure ? tr("uphone.music.delete_sure") : name(files.get(i));
            Draw.text(g, Draw.fit(label, w - 96), 24, y + 13, sure ? 0xFFFF3B30 : now ? 0xFFFF2D55 : Ui.LABEL);
            if (sure) Draw.circle(g, w - 54, y + ROW / 2f, 9, 0xFFFF3B30);
            Draw.centered(g, "✕", w - 54, y + 13, sure ? 0xFFFFFFFF : Ui.SECONDARY);
            playMark(g, w - 30, y + ROW / 2f, now);
            Draw.rect(g, 24, y + ROW - 0.5f, w - 36, 0.5f, Ui.SEPARATOR);
        }
        Draw.centered(g, tr("uphone.music.add"), w / 2f, oy + files.size() * ROW + 13, Ui.BLUE);
        g.disableScissor();
        if (on) {
            Draw.roundRect(g, 9, Phone.H - 15 - BAR_H, w - 18, BAR_H - 5, 13, 0x30000000); // shadow: white on white otherwise
            Draw.roundRect(g, 10, Phone.H - 14 - BAR_H, w - 20, BAR_H - 8, 12, 0xFFFFFFFF);
            Draw.text(g, tr("uphone.music.playing"), 20, Phone.H - 14 - BAR_H + 7, Ui.SECONDARY);
            Draw.text(g, Draw.fit(playingName(), w - 70), 20, Phone.H - 14 - BAR_H + 19, Ui.LABEL);
            Draw.circle(g, w - 30, Phone.H - 14 - BAR_H + 19, 11, 0xFFFF2D55);
            Draw.rect(g, w - 34, Phone.H - 14 - BAR_H + 15, 8, 8, 0xFFFFFFFF);
        }
    }

    private void stop() {
        if (playing != null) Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
        playingIndex = -1;
        if (file != null) file.close();
        file = null;
        playingFile = null;
    }

    private void play(Path track) {
        Minecraft.getInstance().getMusicManager().stopPlaying(); // not both at once
        file = new FilePlayer(track, volume(), Broadcast::audio);
        playingFile = track;
    }

    /** Not gone for good: it moves to the "deleted" folder beside the music. */
    private void delete(Path track) {
        if (track.equals(playingFile)) stop();
        try {
            Library.delete(track);
        } catch (IOException e) {
            UPhone.LOG.warn("Could not delete {}", track, e);
        }
        listedAt = 0; // read the folder again
    }

    @Override
    public boolean click(double mx, double my) {
        if (active() && my > Phone.H - 14 - BAR_H) {
            stop();
            phone.click();
            return true;
        }
        Path sure = doomed;
        doomed = null; // any other tap takes the question back
        if (my < TOP) return false;
        float at = (float) my + scroll;
        if (at < DISCS_Y) {
            if (!Draw.inside(mx, at, 12, TOP, Phone.W - 24, HEAR_H)) return false;
            PhoneConfig cfg = PhoneConfig.get();
            cfg.hearOthers = !cfg.hearOthers;
            cfg.save();
            phone.click();
            return true;
        }
        if (at >= OWN_Y) {
            List<Path> files = own();
            int f = (int) ((at - OWN_Y) / ROW);
            if (f > files.size()) return false;
            if (f == files.size()) Library.openFolder(Library.music());
            else if (mx >= Phone.W - 66 && mx < Phone.W - 42) {
                if (files.get(f).equals(sure)) delete(sure);
                else doomed = files.get(f);
            } else {
                boolean same = files.get(f).equals(playingFile);
                stop();
                if (!same) play(files.get(f));
            }
            phone.click();
            return true;
        }
        int i = (int) ((at - DISCS_Y) / ROW);
        if (i < 0 || i >= TRACKS.length) return false;
        boolean same = i == playingIndex;
        stop();
        if (!same) {
            playing = new OwnDisc(TRACKS[i].sound.value());
            Minecraft.getInstance().getSoundManager().play(playing);
            playingIndex = i;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        float max = Math.max(0, OWN_Y + (own().size() + 1) * ROW - (Phone.H - 14 - (active() ? BAR_H : 0)));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        return true;
    }
}
