package dev.vlads.uphone.apps;

import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.net.Audius;
import dev.vlads.uphone.video.Clip;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The start of a catalog track as the sound of a video. A video only names its track: each phone takes the first
 * seconds from {@link Audius} itself and holds them in memory until the game closes, as the catalog's terms allow.
 * Nothing of the music goes into the video, to the disk or to the relay. Used on the game's thread.
 */
final class LoopMusic {
    private static final short[] NONE = new short[0], LOADING = new short[0];
    private static final Map<String, short[]> KEPT = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, short[]> eldest) {
            return size() > 12;
        }
    };

    private static final Map<String, Long> FAILED = new java.util.HashMap<>();

    private LoopMusic() {
    }

    /** The sound, at {@code Mic.RATE}; null while it is on its way, empty when it could not be had. */
    static short[] get(String id) {
        short[] pcm = KEPT.get(id);
        if (pcm == null || pcm == NONE && System.currentTimeMillis() - FAILED.getOrDefault(id, 0L) > 60_000) {
            KEPT.put(id, LOADING);
            Util.ioPool().execute(() -> {
                short[] got = fetch(id);
                Minecraft.getInstance().execute(() -> {
                    KEPT.put(id, got);
                    if (got == NONE) FAILED.put(id, System.currentTimeMillis()); // tried again in a minute
                });
            });
            return null;
        }
        return pcm == LOADING ? null : pcm;
    }

    private static short[] fetch(String id) {
        try (InputStream in = new BufferedInputStream(Audius.stream(id), 64 * 1024)) {
            Bitstream stream = new Bitstream(in);
            Decoder decoder = new Decoder();
            short[] out = new short[Mic.RATE * Clip.LOOP_SECONDS];
            int filled = 0, weight = 0;
            long sum = 0;
            Header header;
            while (filled < out.length && (header = stream.readFrame()) != null) {
                SampleBuffer frame = (SampleBuffer) decoder.decodeFrame(header, stream);
                int rate = frame.getSampleFrequency(), channels = frame.getChannelCount();
                if (rate < 4000 || rate > 192_000 || channels < 1 || channels > 2) break;
                short[] samples = frame.getBuffer();
                // Down to mono and averaged to 16 kHz, what is left over carried into the next sample.
                for (int i = 0; i + channels <= frame.getBufferLength() && filled < out.length; i += channels) {
                    int mono = channels == 1 ? samples[i] : (samples[i] + samples[i + 1]) / 2;
                    for (int left = Mic.RATE; left > 0 && filled < out.length; ) {
                        int part = Math.min(left, rate - weight);
                        sum += (long) mono * part;
                        weight += part;
                        left -= part;
                        if (weight < rate) continue;
                        out[filled++] = (short) (sum / rate);
                        sum = 0;
                        weight = 0;
                    }
                }
                stream.closeFrame();
            }
            return filled == 0 ? NONE : java.util.Arrays.copyOf(out, filled);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return NONE;
        } catch (Exception e) {
            UPhone.LOG.debug("Could not take the music of a loop", e);
            return NONE;
        }
    }
}
