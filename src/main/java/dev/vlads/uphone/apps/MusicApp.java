package dev.vlads.uphone.apps;

import dev.vlads.uphone.audio.Levels;
import dev.vlads.uphone.audio.PhoneSound;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.FilePlayer;
import dev.vlads.uphone.video.Soundtrack;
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
 * ({@link Broadcast}); the switch on top is for hearing theirs. On the open Duo the discs are on the left and the
 * own files on the right.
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
    private static final float TOP = 76, ROW = 34, BAR_H = 64, HEAR_H = 40, OUT_H = 42;
    /** The choice of headphones or speaker on top, then the switch for hearing others. */
    private static final float HEAR_Y = TOP + OUT_H + 8;
    /** Where the discs start: under those two. */
    private static final float DISCS_Y = HEAR_Y + HEAR_H + 10;
    /** Where the own files start: under the discs and their heading. */
    private static final float OWN_Y = DISCS_Y + TRACKS.length * ROW + 24;
    /** Where the own files' rows start on the right half of the open Duo. */
    private static final float SIDE_Y = TOP + 14;

    /** The own disc, in the phone's music volume, which can change while it plays. */
    private static final class OwnDisc extends AbstractTickableSoundInstance implements PhoneSound {
        OwnDisc(SoundEvent event) {
            super(event, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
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
    /** What played last, for the play button of the clamshell's cover: a disc, or an own file. */
    private int lastDisc;
    private Path lastFile;
    private float scroll;
    /** The own files' own scroll on the open Duo. */
    private float ownScroll;
    private FilePlayer file;
    private Path playingFile;
    /** The name of an online track while one plays through {@link #playStream}; then no file or disc is the one playing. */
    private String streamTitle;
    /** Called to go on to the next (1) or back to the previous (-1) track when what played last was a stream. */
    private java.util.function.IntConsumer streamSkip;
    /** Where the online track that plays came from, so it can be opened again to go on after a stop. */
    private java.util.concurrent.Callable<java.io.InputStream> streamSource;
    /**
     * What the player stopped (not what ended by itself) and can go on with: its name, where it came from (an own file,
     * or an online source) and how far it had got. Kept until something else is played.
     */
    private String resumeTitle;
    private Path resumeFile;
    private java.util.concurrent.Callable<java.io.InputStream> resumeSource;
    private java.util.function.IntConsumer resumeSkip;
    private double resumeAt;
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

    /** The equaliser's menu, or null. */
    private Sheet sheet;

    private static int band(int db, int by) {
        return Math.max(-12, Math.min(12, db + by));
    }

    private void equalizer() {
        PhoneConfig cfg = PhoneConfig.get();
        Sheet s = new Sheet(() -> tr("uphone.music.eq_title", cfg.eqLow, cfg.eqMid, cfg.eqHigh));
        String[] names = {"low_up", "low_down", "mid_up", "mid_down", "high_up", "high_down"};
        for (int i = 0; i < names.length; i++) {
            int which = i / 2, by = i % 2 == 0 ? 3 : -3;
            s.step(tr("uphone.music.eq." + names[i]), () -> {
                if (which == 0) cfg.eqLow = band(cfg.eqLow, by);
                else if (which == 1) cfg.eqMid = band(cfg.eqMid, by);
                else cfg.eqHigh = band(cfg.eqHigh, by);
                cfg.save();
            });
        }
        s.step(tr("uphone.music.eq.reset"), () -> {
            cfg.eqLow = cfg.eqMid = cfg.eqHigh = 0;
            cfg.save();
        });
        sheet = s;
    }

    @Override
    public void hidden() {
        sheet = null;
    }

    @Override
    public boolean back() {
        if (sheet == null) return false;
        sheet = null;
        return true;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        scroll = ownScroll = 0;
        doomed = null;
    }

    private boolean active() {
        return file != null && !file.done() || playing != null && Minecraft.getInstance().getSoundManager().isActive(playing);
    }

    /** The name of what plays, or null while nothing does. */
    public String nowPlaying() {
        return active() ? playingName() : null;
    }

    /** Stops what plays, or starts the last one again (the first disc if there was none). */
    public void playPause() {
        if (active()) {
            if (file != null) file.pause(!file.paused());
            else stop();
        } else if (resumable()) resume();
        else if (streamSkip != null) streamSkip.accept(0);
        else if (lastFile != null && own().contains(lastFile)) play(lastFile);
        else play(lastDisc);
    }

    /** On to the next (1) or back to the previous (-1) disc or own file, round the list. */
    public void skip(int by) {
        if (streamSkip != null) {
            streamSkip.accept(by);
            return;
        }
        List<Path> files = own();
        int f = lastFile == null ? -1 : files.indexOf(lastFile);
        stop();
        if (f >= 0) play(files.get(Math.floorMod(f + by, files.size())));
        else play(Math.floorMod(lastDisc + by, TRACKS.length));
    }

    private void play(int disc) {
        streamSkip = null;
        streamSource = null;
        streamTitle = null;
        forget();
        Minecraft.getInstance().getMusicManager().stopPlaying(); // not both at once
        playing = new OwnDisc(TRACKS[disc].sound.value());
        Minecraft.getInstance().getSoundManager().play(playing);
        playingIndex = lastDisc = disc;
        lastFile = null;
    }

    /** The sound of a built-in disc by its place in the list, as others are told it; null for a number not known. */
    public static SoundEvent disc(int i) {
        return i >= 0 && i < TRACKS.length ? TRACKS[i].sound.value() : null;
    }

    /** The name of a built-in disc by its place in the list, or null for a number not known. */
    public static String discName(int i) {
        return i >= 0 && i < TRACKS.length ? TRACKS[i].name : null;
    }

    private static float musicVolume() {
        return Math.max(0, Math.min(100, PhoneConfig.get().musicVolume)) / 100f * Levels.phone();
    }

    @Override
    public void backgroundTick() {
        if (Minecraft.getInstance().level == null) {
            if (file != null || playing != null) stop();
        } else if (file != null) {
            file.volume(musicVolume());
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
        if (streamTitle != null) return streamTitle;
        if (playingFile == null) return TRACKS[playingIndex].name;
        return name(playingFile);
    }

    private static String name(Path f) {
        String n = f.getFileName().toString();
        return n.substring(0, n.lastIndexOf('.'));
    }

    private static void playMark(GuiGraphicsExtractor g, float cx, float cy, boolean now) {
        Draw.circle(g, cx, cy, 10, now ? 0xFFFF2D55 : Ui.GROUP_BG);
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
            streamTitle = null;
        }
        if (Ui.broad()) {
            int half = w / 2;
            float end = Phone.H - 14 - (on || resumable() ? BAR_H : 0);
            scroll = clamped(scroll, DISCS_Y + TRACKS.length * ROW - end);
            ownScroll = clamped(ownScroll, SIDE_Y + (own().size() + 1) * ROW - end);
            Ui.column(g, 0, half, () -> {
                Draw.clip(g, 0, (int) TOP, half, Phone.H - 14);
                drawDiscs(g);
                g.disableScissor();
            });
            Ui.column(g, half, half, () -> {
                Draw.clip(g, 0, (int) TOP, half, Phone.H - 14);
                drawOwn(g, SIDE_Y - ownScroll);
                g.disableScissor();
            });
        } else {
            Draw.clip(g, 0, (int) TOP, w, Phone.H - 14);
            drawDiscs(g);
            drawOwn(g, OWN_Y - scroll);
            g.disableScissor();
        }
        if (!on && resumable()) { // stopped by the player: one tap goes on from where it was
            float y = Phone.H - 14 - BAR_H;
            Draw.roundRect(g, 9, y - 1, w - 18, BAR_H - 5, 13, 0x30000000);
            Draw.roundRect(g, 10, y, w - 20, BAR_H - 8, 12, 0xFFFFFFFF);
            Draw.text(g, tr("uphone.music.stopped"), 20, y + 7, Ui.SECONDARY);
            if (resumeAt > 0) {
                String t = clock(resumeAt);
                Draw.text(g, t, w - 20 - Draw.font().width(t), y + 7, Ui.SECONDARY);
            }
            Draw.text(g, Draw.fit(resumeTitle, w - 40), 20, y + 19, Ui.LABEL);
            float px = buttonX(PAUSE, w), cy = y + 41;
            Draw.circle(g, px, cy, 12, 0xFFFF2D55);
            Draw.centered(g, "▶", px + 0.5f, cy - 4, 0xFFFFFFFF);
        }
        if (on) {
            float y = Phone.H - 14 - BAR_H;
            Draw.roundRect(g, 9, y - 1, w - 18, BAR_H - 5, 13, 0x30000000); // shadow: white on white otherwise
            Draw.roundRect(g, 10, y, w - 20, BAR_H - 8, 12, 0xFFFFFFFF);
            Draw.text(g, tr(paused() ? "uphone.music.paused" : "uphone.music.playing"), 20, y + 7, Ui.SECONDARY);
            if (file != null) {
                String t = clock(position());
                Draw.text(g, t, w - 20 - Draw.font().width(t), y + 7, Ui.SECONDARY);
            }
            Draw.text(g, Draw.fit(playingName(), w - 40), 20, y + 19, Ui.LABEL);
            drawButtons(g, w, y + 41, true);
        }
        Draw.roundRect(g, w - 44, Phone.STATUS + 4, 32, 16, 8, Ui.TINT);
        Draw.centered(g, "EQ", w - 28, Phone.STATUS + 8, 0xFFFF2D55);
        if (sheet != null) sheet.draw(g, mx, my);
    }

    /** The switch for hearing others and the game's discs. */
    private void drawDiscs(GuiGraphicsExtractor g) {
        int w = Phone.W;
        float oy = TOP - scroll;
        boolean buds = PhoneConfig.get().headphones;
        boolean online = Relay.status() == Relay.Status.ONLINE;
        Draw.roundRect(g, 12, oy, w - 24, OUT_H, Ui.RADIUS, Ui.CELL);
        float half = (w - 32) / 2f;
        Draw.roundRect(g, buds ? 16 + half : 16, oy + 4, half, 20, 7, 0xFFB9DBFF);
        Draw.centered(g, Draw.fit(tr("uphone.music.speaker"), half - 4), 16 + half / 2, oy + 10, Ui.LABEL);
        Draw.centered(g, Draw.fit(tr("uphone.music.headphones"), half - 4), 16 + half * 1.5f, oy + 10, Ui.LABEL);
        String who = buds ? "uphone.music.only_you" : online ? "uphone.music.shared" : "uphone.music.offline";
        Draw.centered(g, Draw.fit(tr(who), w - 32), w / 2f, oy + 29, Ui.SECONDARY);
        float hy = HEAR_Y - scroll;
        Draw.roundRect(g, 12, hy, w - 24, HEAR_H, Ui.RADIUS, Ui.CELL);
        shrunk(g, tr("uphone.music.hear"), 20, hy + 15, w - 78, Ui.LABEL);
        Ui.toggle(g, w - 52, hy + 9, PhoneConfig.get().hearOthers);
        Draw.roundRect(g, 12, DISCS_Y - scroll, w - 24, TRACKS.length * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < TRACKS.length; i++) {
            float y = DISCS_Y + i * ROW - scroll;
            boolean now = i == playingIndex;
            Draw.text(g, String.valueOf(i + 1), 22, y + 13, Ui.SECONDARY);
            Draw.text(g, TRACKS[i].name, 40, y + 13, now ? 0xFFFF2D55 : Ui.LABEL);
            playMark(g, w - 30, y + ROW / 2f, now);
            if (i > 0) Draw.rect(g, 40, y, w - 52, 0.5f, Ui.SEPARATOR);
        }
    }

    /** The player's own files, then the row that opens their folder; {@code oy} is where the rows start. */
    private void drawOwn(GuiGraphicsExtractor g, float oy) {
        int w = Phone.W;
        List<Path> files = own();
        Draw.text(g, tr("uphone.music.own").toUpperCase(Phone.locale()), 24, oy - 13, Ui.SECONDARY);
        Draw.roundRect(g, 12, oy, w - 24, (files.size() + 1) * ROW, Ui.RADIUS, Ui.CELL);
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
    }

    @Override
    public void removed() {
        stop();
    }

    /** Keeps what plays, and how far it is, so that it can be gone on with; nothing if it ended by itself or is a disc. */
    private void remember() {
        if (file == null || file.done() || streamTitle == null && playingFile == null) return;
        resumeTitle = playingName();
        resumeFile = streamTitle == null ? playingFile : null;
        resumeSource = streamTitle == null ? null : streamSource;
        resumeSkip = streamSkip;
        resumeAt = file.seekable() ? file.position() : 0;
    }

    private void forget() {
        resumeTitle = null;
        resumeFile = null;
        resumeSource = null;
        resumeSkip = null;
        resumeAt = 0;
    }

    /** Something was stopped by the player and can be gone on with (and nothing plays now). */
    public boolean resumable() {
        return resumeTitle != null && !active();
    }

    /** What stopped is an online track. */
    public boolean resumableStream() {
        return resumable() && resumeSource != null;
    }

    /** Seconds into the track at which what stopped will go on. */
    public double resumeAt() {
        return resumeAt;
    }

    /** Goes on with what was stopped, from where it was. */
    public void resume() {
        if (!resumable()) return;
        String title = resumeTitle;
        Path path = resumeFile;
        java.util.concurrent.Callable<java.io.InputStream> source = resumeSource;
        java.util.function.IntConsumer skip = resumeSkip;
        double at = resumeAt;
        if (source != null) startStream(title, source, skip, at);
        else if (path != null && java.nio.file.Files.isRegularFile(path)) startFile(path, at);
        else forget(); // the file is gone
    }

    private void stop() {
        remember();
        if (playing != null) Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
        playingIndex = -1;
        if (file != null) file.close();
        file = null;
        playingFile = null;
        streamTitle = null;
    }

    private void play(Path track) {
        startFile(track, 0);
    }

    private void startFile(Path track, double from) {
        streamSkip = null;
        streamSource = null;
        streamTitle = null;
        forget();
        Minecraft.getInstance().getMusicManager().stopPlaying(); // not both at once
        file = new FilePlayer(track, musicVolume(), from, block -> {
            Broadcast.audio(block);
            Soundtrack.music(block, musicVolume()); // a video being filmed keeps it too
        });
        file.equalize = true;
        playingFile = lastFile = track;
    }

    /**
     * Plays an online track as this player's: it shows in the shade and on the island, nearby players hear it, and
     * play and pause work as for a file. {@code source} opens the MP3 stream and runs off the game's thread;
     * {@code skip} is told 1 or -1 to go on or back, and 0 to start it again.
     */
    public void playStream(String title, java.util.concurrent.Callable<java.io.InputStream> source, java.util.function.IntConsumer skip) {
        startStream(title, source, skip, 0);
    }

    private void startStream(String title, java.util.concurrent.Callable<java.io.InputStream> source, java.util.function.IntConsumer skip, double from) {
        stop();
        forget();
        Minecraft.getInstance().getMusicManager().stopPlaying(); // not both at once
        file = new FilePlayer(source, musicVolume(), from, block -> {
            Broadcast.audio(block);
            Soundtrack.music(block, musicVolume());
        });
        file.equalize = true;
        streamTitle = title;
        streamSkip = skip;
        streamSource = source;
        lastFile = null;
    }

    /** The online track that was playing has run out by itself (not been stopped). */
    public boolean streamEnded() {
        return streamSkip != null && file != null && file.done() && !file.failed();
    }

    /** The online track could not be played. */
    public boolean streamFailed() {
        return streamSkip != null && file != null && file.failed();
    }

    /** A file or stream is playing, so it can be paused (a disc of the game cannot). */
    public boolean pausable() {
        return file != null && !file.done();
    }

    public boolean paused() {
        return file != null && file.paused();
    }

    /** Pauses what plays, or goes on. */
    public void togglePause() {
        if (pausable()) file.pause(!file.paused());
    }

    /** The track can be jumped about in. */
    public boolean seekable() {
        return pausable() && file.seekable();
    }

    /** Jumps by that many seconds, negative for back. */
    public void seek(double seconds) {
        if (pausable()) file.seekBy(seconds);
    }

    /** Jumps to that many seconds into the track. */
    public void seekTo(double seconds) {
        if (pausable()) file.seekAt(seconds);
        else if (resumableStream()) resumeAt = Math.max(0, seconds); // stopped: it will go on from there
    }

    /** Seconds into the track; 0 for a disc. */
    public double position() {
        return file == null ? 0 : file.position();
    }

    /** The controls of the bar of what plays, drawn at {@code y}: the same on the music page and in the Wave app. */
    public static final int BACK = 1, PAUSE = 2, FORWARD = 3, STOP = 4;

    /** Where the buttons of the bar are: x of the centre of each, by the number above. */
    public static float buttonX(int button, int w) {
        return switch (button) {
            case BACK -> w / 2f - 44;
            case PAUSE -> w / 2f;
            case FORWARD -> w / 2f + 44;
            default -> w - 30;
        };
    }

    /** What a tap at {@code x} on the row of buttons is: one of the numbers above, or 0. */
    public static int buttonAt(double x, int w) {
        for (int b = BACK; b <= STOP; b++) if (Math.abs(x - buttonX(b, w)) <= (b == PAUSE ? 14 : 13)) return b;
        return 0;
    }

    /** Draws the buttons of the bar with their centre line at {@code cy}. */
    public void drawButtons(GuiGraphicsExtractor g, int w, float cy, boolean stopButton) {
        boolean paused = paused();
        if (seekable()) {
            for (int b : new int[]{BACK, FORWARD}) {
                Draw.circle(g, buttonX(b, w), cy, 10, Ui.TINT);
                Draw.centered(g, b == BACK ? "-10" : "+10", buttonX(b, w), cy - 4, Ui.BLUE);
            }
        }
        if (pausable()) {
            Draw.circle(g, buttonX(PAUSE, w), cy, 12, 0xFFFF2D55);
            float px = buttonX(PAUSE, w);
            if (paused) {
                Draw.centered(g, "▶", px + 0.5f, cy - 4, 0xFFFFFFFF);
            } else {
                Draw.rect(g, px - 4, cy - 5, 3, 10, 0xFFFFFFFF);
                Draw.rect(g, px + 1, cy - 5, 3, 10, 0xFFFFFFFF);
            }
        }
        if (stopButton) {
            Draw.circle(g, buttonX(STOP, w), cy, 10, Ui.TINT);
            Draw.rect(g, buttonX(STOP, w) - 3.5f, cy - 3.5f, 7, 7, 0xFFFF2D55);
        }
    }

    /** {@code m:ss}. */
    public static String clock(double seconds) {
        int t = (int) Math.max(0, seconds);
        return t / 60 + ":" + (t % 60 < 10 ? "0" : "") + t % 60;
    }

    /** True while an online track is the one that plays. */
    public boolean streaming() {
        return streamTitle != null && active();
    }

    /** Stops whatever plays. */
    public void silence() {
        stop();
    }

    /** Not gone for good: it moves to the "deleted" folder beside the music. */
    private void delete(Path track) {
        if (track.equals(playingFile)) stop();
        if (track.equals(resumeFile)) forget();
        try {
            Library.delete(track);
        } catch (IOException e) {
            UPhone.LOG.warn("Could not delete {}", track, e);
        }
        listedAt = 0; // read the folder again
    }

    @Override
    public boolean click(double mx, double my) {
        if (sheet != null) {
            if (!sheet.click(mx, my)) sheet = null;
            phone.click();
            return true;
        }
        if (Draw.inside(mx, my, Phone.W - 46, Phone.STATUS + 2, 36, 20)) {
            equalizer();
            phone.click();
            return true;
        }
        if (resumable() && my > Phone.H - 14 - BAR_H) {
            resume();
            phone.click();
            return true;
        }
        if (active() && my > Phone.H - 14 - BAR_H) {
            // The buttons are on the lower row; a tap anywhere else on the bar of a disc stops it, as it always did.
            int b = my > Phone.H - 14 - BAR_H + 28 ? buttonAt(mx, Phone.W) : 0;
            if (b == PAUSE && pausable()) togglePause();
            else if (b == BACK && seekable()) seek(-10);
            else if (b == FORWARD && seekable()) seek(10);
            else if (b == STOP || !pausable()) stop();
            else return false;
            phone.click();
            return true;
        }
        Path sure = doomed;
        doomed = null; // any other tap takes the question back
        if (my < TOP) return false;
        // On the open Duo a tap on the right half is turned into one on the own files of the long page.
        boolean broad = Ui.broad(), right = broad && mx >= Phone.W / 2f;
        int w = broad ? Phone.W / 2 : Phone.W;
        double x = right ? mx - w : mx;
        float at = right ? (float) my + ownScroll - SIDE_Y + OWN_Y : (float) my + scroll;
        if (right ? at < OWN_Y : broad && at >= OWN_Y) return false;
        if (at < HEAR_Y) {
            if (!Draw.inside(x, at, 12, TOP, w - 24, 26)) return false;
            boolean buds = x >= w / 2f;
            if (buds == PhoneConfig.get().headphones) return false;
            dev.vlads.uphone.ui.Buds.wear(buds);
            phone.click();
            return true;
        }
        if (at < DISCS_Y) {
            if (!Draw.inside(x, at, 12, HEAR_Y, w - 24, HEAR_H)) return false;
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
            else if (x >= w - 66 && x < w - 42) {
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
        if (!same) play(i);
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        float end = Phone.H - 14 - (active() || resumable() ? BAR_H : 0), files = (own().size() + 1) * ROW;
        if (!Ui.broad()) {
            scroll = clamped(scroll - (float) amount * 20, OWN_Y + files - end);
        } else if (mx < Phone.W / 2f) {
            scroll = clamped(scroll - (float) amount * 20, DISCS_Y + TRACKS.length * ROW - end);
        } else {
            ownScroll = clamped(ownScroll - (float) amount * 20, SIDE_Y + files - end);
        }
        return true;
    }

    private static float clamped(float at, float max) {
        return Math.max(0, Math.min(Math.max(0, max), at));
    }
}
