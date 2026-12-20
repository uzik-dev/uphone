package dev.vlads.uphone.audio;

import dev.vlads.uphone.UPhone;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import net.minecraft.client.sounds.JOrbisAudioStream;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Plays a music file of the player's own (MP3, OGG Vorbis or WAV), reading it as it goes. What has been played is
 * also handed on as 16 kHz mono blocks, for the players nearby.
 */
public final class FilePlayer implements AutoCloseable {
    private static final int FRAME = 2048; // samples per channel in one piece

    private volatile Speaker speaker;
    private volatile boolean closed, failed;
    private volatile float volume;
    private short[] piece;
    private int filled;
    // The rest belongs to the reading thread.
    private final Consumer<short[]> heard;
    private int rate, channels;
    /** Blocks made but not yet reached by the sound card. */
    private final ArrayDeque<short[]> ahead = new ArrayDeque<>();
    private short[] block = new short[Mic.FRAME];
    private int blockFilled, weight;
    private long sum, shared;
    /** Set for the music the player listens to; ringtones stay as they are. */
    public volatile boolean equalize;
    private final Equalizer equalizer = new Equalizer();
    /** The connection of a stream while it is read, so {@link #close} can cut a read that waits for data. */
    private volatile InputStream open;
    private volatile boolean paused, seekable;
    /** A jump asked for, in seconds into the track; negative for none. Taken up by the reading thread. */
    private volatile double seekTo = -1;
    /** Where an MP3 begins, in seconds. */
    private final double startAt;
    /** Where in the track the sound card was when {@code baseSamples} had been played: the clock for {@link #position()}. */
    private volatile double base;
    private volatile long baseSamples;
    /** Reading thread: where in the track the next frame lies. */
    private double clock;

    /** {@code heard} gets the blocks on the player's own thread, each when its time has come. */
    public FilePlayer(Path file, float volume, Consumer<short[]> heard) {
        this(file, volume, 0, heard);
    }

    /** As above, but an MP3 begins {@code from} seconds in (other formats cannot be jumped about in and begin at the start). */
    public FilePlayer(Path file, float volume, double from, Consumer<short[]> heard) {
        this.volume = volume;
        this.heard = heard;
        this.startAt = from;
        Thread t = new Thread(() -> read(file), "UPhone music");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Plays an MP3 stream, such as one from the internet. {@code source} is called on the reading thread, never on the
     * caller's, because opening a connection can take a while. What is read is dropped once played: nothing is saved.
     */
    public FilePlayer(Callable<InputStream> source, float volume, Consumer<short[]> heard) {
        this(source, volume, 0, heard);
    }

    /** As above, beginning {@code from} seconds in. */
    public FilePlayer(Callable<InputStream> source, float volume, double from, Consumer<short[]> heard) {
        this.volume = volume;
        this.heard = heard;
        this.startAt = from;
        Thread t = new Thread(() -> read(source), "UPhone stream");
        t.setDaemon(true);
        t.start();
    }

    private void read(Callable<InputStream> source) {
        read("stream", () -> mp3(() -> new BufferedInputStream(source.call(), 64 * 1024)));
    }

    private void read(Path file) {
        read(file.toString(), () -> {
            String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.endsWith(".mp3")) mp3(() -> new BufferedInputStream(Files.newInputStream(file)));
            else if (name.endsWith(".ogg")) ogg(file);
            else wav(file);
        });
    }

    private interface Reading {
        void run() throws Exception;
    }

    private void read(String what, Reading reading) {
        try {
            reading.run();
            if (!closed && speaker != null) {
                if (filled > 0) {
                    short[] rest = java.util.Arrays.copyOf(piece, filled);
                    resample(rest);
                    speaker.play(rest);
                }
                speaker.finish();
                while (!speaker.done()) {
                    share();
                    Thread.sleep(20);
                }
            }
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            failed = true;
            if (closed) return; // a read that was cut by close() is not a failure
            UPhone.LOG.warn("Could not play {}", what, e);
        } finally {
            // Nothing could be read: let done() say so.
            if (speaker == null) failed = true;
        }
    }

    private void ogg(Path file) throws IOException, InterruptedException {
        try (InputStream in = Files.newInputStream(file); JOrbisAudioStream stream = new JOrbisAudioStream(in)) {
            AudioFormat f = stream.getFormat();
            start((int) f.getSampleRate(), f.getChannels());
            InterruptedException[] stopped = {null};
            boolean more = true;
            while (more && !closed && stopped[0] == null) {
                more = stream.readChunk(sample -> {
                    try {
                        add((short) Math.max(-32768, Math.min(32767, Math.round(sample * 32767))));
                    } catch (InterruptedException e) {
                        stopped[0] = e;
                    }
                });
            }
            if (stopped[0] != null) throw stopped[0];
        }
    }

    /**
     * Reads MP3 from a source that can be opened again, so a jump back begins anew and skips to the place. A jump
     * forward only reads on without playing, which is quick.
     */
    private void mp3(Callable<InputStream> source) throws Exception {
        seekable = true;
        if (startAt > 0) {
            synchronized (this) {
                seekTo = startAt; // taken up at the first frame, so it begins there (seekAt needs the sound to be running)
            }
        }
        double from = 0;
        while (!closed) {
            double again;
            try (InputStream in = source.call()) {
                open = in;
                if (closed) return; // closed while it was being opened
                again = decode(in, from);
            } finally {
                open = null;
            }
            if (again < 0) return;
            from = again;
        }
    }

    /** Plays from {@code from} seconds; returns -1 at the end, or the second to begin again at after a jump back. */
    private double decode(InputStream in, double from) throws Exception {
        Bitstream stream = new Bitstream(in);
        try {
            Decoder decoder = new Decoder();
            Header header;
            double skipTo = from;
            clock = 0;
            while (!closed && (header = stream.readFrame()) != null) {
                double want;
                synchronized (this) { // taken and cleared in one step, so a jump asked for meanwhile is not lost
                    want = seekTo;
                    seekTo = -1;
                }
                if (want >= 0) {
                    jumped(want);
                    if (want < clock) return want;
                    skipTo = want;
                }
                double seconds = header.ms_per_frame() / 1000.0;
                if (clock < skipTo) { // on the way to the place: not decoded, not heard
                    clock += seconds;
                    stream.closeFrame();
                    continue;
                }
                SampleBuffer out = (SampleBuffer) decoder.decodeFrame(header, stream);
                if (speaker == null) {
                    start(out.getSampleFrequency(), out.getChannelCount());
                    base = clock;
                    baseSamples = 0;
                }
                short[] samples = out.getBuffer();
                for (int i = 0, n = out.getBufferLength(); i < n; i++) add(samples[i]);
                clock += seconds;
                stream.closeFrame();
            }
        } finally {
            stream.close();
        }
        return -1;
    }

    /** Throws away the sound that was ahead of a jump, and starts the clock at the place jumped to. */
    private void jumped(double to) {
        Speaker s = speaker;
        if (s == null) return;
        s.flush();
        filled = 0;
        ahead.clear();
        blockFilled = 0;
        sum = 0;
        weight = 0;
        shared = s.played() * Mic.RATE / rate;
        base = to;
        baseSamples = s.played();
    }

    private void wav(Path file) throws Exception {
        // Not file.toFile(): that would keep Windows from deleting a track while it plays.
        try (AudioInputStream in = AudioSystem.getAudioInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            AudioFormat f = in.getFormat();
            AudioFormat pcm = new AudioFormat(f.getSampleRate(), 16, f.getChannels(), true, false);
            try (AudioInputStream out = AudioSystem.getAudioInputStream(pcm, in)) {
                start((int) pcm.getSampleRate(), pcm.getChannels());
                byte[] bytes = new byte[8192];
                int n, odd = -1;
                while (!closed && (n = out.read(bytes)) > 0) {
                    for (int i = 0; i < n; i++) {
                        if (odd < 0) odd = bytes[i] & 255;
                        else {
                            add((short) (odd | bytes[i] << 8));
                            odd = -1;
                        }
                    }
                }
            }
        }
    }

    private void start(int rate, int channels) throws IOException {
        if (channels < 1 || channels > 2 || rate < 4000 || rate > 192_000) throw new IOException("Unsupported sound: " + rate + " Hz, " + channels);
        this.rate = rate;
        this.channels = channels;
        piece = new short[FRAME * channels];
        Speaker s = new Speaker(rate, channels, Integer.MAX_VALUE, 4);
        s.volume(volume);
        s.pause(paused);
        speaker = s;
        if (closed) s.close();
    }

    private void add(short sample) throws InterruptedException {
        piece[filled++] = sample;
        if (filled < piece.length) return;
        filled = 0;
        // Stay about a second ahead; a jump asked for while paused ends the wait, or it would never be taken up.
        while (!speaker.done() && speaker.waiting() > 24 && seekTo < 0) {
            share();
            Thread.sleep(20);
        }
        if (speaker.done()) throw new InterruptedException(); // stopped, or the sound card gave up: read no more
        if (equalize) equalizer.apply(piece, channels, rate);
        resample(piece);
        speaker.play(piece);
        share();
        piece = new short[piece.length];
    }

    /** Mixes a piece down to mono and averages it to 16 kHz, carrying what is left over into the next one. */
    private void resample(short[] samples) {
        for (int i = 0; i + channels <= samples.length; i += channels) {
            int mono = channels == 1 ? samples[i] : (samples[i] + samples[i + 1]) / 2;
            // In units of 1 / (rate * 16000) s a sample read lasts 16000 and a sample written lasts rate.
            for (int left = Mic.RATE; left > 0; ) {
                int part = Math.min(left, rate - weight);
                sum += (long) mono * part;
                weight += part;
                left -= part;
                if (weight < rate) continue;
                block[blockFilled++] = (short) (sum / rate);
                sum = 0;
                weight = 0;
                if (blockFilled < block.length) continue;
                ahead.add(block);
                block = new short[Mic.FRAME];
                blockFilled = 0;
            }
        }
    }

    /** Hands on the blocks the sound card has got to, a few at a time so they never go out in a burst. */
    private void share() {
        if (closed) return;
        long reached = speaker.played() * Mic.RATE / rate;
        for (int i = 0; i < 3 && !ahead.isEmpty() && shared + Mic.FRAME <= reached; i++) {
            heard.accept(ahead.poll());
            shared += Mic.FRAME;
        }
    }

    public void volume(float v) {
        volume = v;
        Speaker s = speaker;
        if (s != null) s.volume(v);
    }

    /** Holds the sound, or goes on from where it was. */
    public void pause(boolean on) {
        paused = on;
        Speaker s = speaker;
        if (s != null) s.pause(on);
    }

    public boolean paused() {
        return paused;
    }

    /** Where in the track the sound is, in seconds. */
    public double position() {
        Speaker s = speaker;
        return s == null ? base : base + Math.max(0, s.played() - baseSamples) / (double) rate;
    }

    /** A track in MP3 can be jumped about in; one in another format only paused. */
    public boolean seekable() {
        return seekable && speaker != null;
    }

    /** Jumps by that many seconds (negative for back), as soon as the reading thread comes to it. */
    public void seekBy(double seconds) {
        seekAt(position() + seconds);
    }

    /** Jumps to that many seconds into the track, as soon as the reading thread comes to it. */
    public synchronized void seekAt(double seconds) {
        if (!seekable()) return;
        seekTo = Math.max(0, seconds);
    }

    /** The track ended, was stopped or could not be played. */
    public boolean done() {
        Speaker s = speaker;
        return closed || failed || s != null && s.done();
    }

    /** Sound from the file has reached the sound card. */
    public boolean sounded() {
        Speaker s = speaker;
        return s != null && s.played() > 0;
    }

    /** The file could not be read, or it ended without a sample of it being played. */
    public boolean failed() {
        Speaker s = speaker;
        return failed || !closed && s != null && s.done() && s.played() == 0;
    }

    @Override
    public void close() {
        closed = true;
        Speaker s = speaker;
        if (s != null) s.close();
        InputStream in = open;
        if (in != null) {
            try {
                in.close(); // a read that waits for data ends now
            } catch (IOException ignored) {
            }
        }
    }
}
