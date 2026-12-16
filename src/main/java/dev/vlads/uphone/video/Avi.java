package dev.vlads.uphone.video;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Motion JPEG in an AVI file: a video that ordinary players open, written and read without any library. Every frame
 * is a JPEG picture, shown for the same time. The sound, when there is any, is 16-bit mono PCM and follows the
 * pictures.
 */
public final class Avi {
    private static final int HEADER = 324; // everything before the first frame
    private static final int MOVI = 320;   // where the "movi" list type sits; index offsets count from here
    private static final int SOUND_STRL = 100; // the sound stream's header, or as many bytes of padding
    private static final int RATE = dev.vlads.uphone.audio.Mic.RATE;

    private Avi() {
    }

    public static final class Writer implements Closeable {
        private final RandomAccessFile file;
        private final int width, height, fps;
        private final List<int[]> index = new ArrayList<>(); // offset, size, 1 for sound
        private int largest, pictures, samples;
        private boolean closed;

        public Writer(Path path, int width, int height, int fps) throws IOException {
            this.width = width;
            this.height = height;
            this.fps = fps;
            Files.createDirectories(path.getParent());
            Files.deleteIfExists(path);
            file = new RandomAccessFile(path.toFile(), "rw");
            file.write(new byte[HEADER]); // written again in close(), when the counts are known
        }

        public int frames() {
            return pictures;
        }

        public void frame(byte[] jpeg) throws IOException {
            if (closed) return;
            chunk("00dc", jpeg, 0);
            pictures++;
            largest = Math.max(largest, jpeg.length);
        }

        /** The sound of the whole video, after its last frame: a second to a piece. */
        public void sound(short[] pcm) throws IOException {
            if (closed || pcm == null) return;
            for (int from = 0; from < pcm.length; from += RATE) {
                ByteBuffer piece = little(Math.min(RATE, pcm.length - from) * 2);
                piece.asShortBuffer().put(pcm, from, piece.capacity() / 2);
                chunk("01wb", piece.array(), 1);
            }
            samples += pcm.length;
        }

        private void chunk(String id, byte[] data, int sound) throws IOException {
            long at = file.getFilePointer();
            file.write(little(8).put(fourcc(id)).putInt(data.length).array());
            file.write(data);
            if ((data.length & 1) != 0) file.write(0);
            index.add(new int[]{(int) (at - MOVI), data.length, sound});
        }

        @Override
        public void close() throws IOException {
            if (closed) return;
            closed = true;
            try (file) {
                int moviEnd = (int) file.getFilePointer();
                ByteBuffer idx = little(8 + index.size() * 16).put(fourcc("idx1")).putInt(index.size() * 16);
                for (int[] e : index) idx.put(fourcc(e[2] == 1 ? "01wb" : "00dc")).putInt(0x10).putInt(e[0]).putInt(e[1]);
                file.write(idx.array());
                int total = (int) file.getFilePointer();

                ByteBuffer h = little(HEADER);
                h.put(fourcc("RIFF")).putInt(total - 8).put(fourcc("AVI "));
                h.put(fourcc("LIST")).putInt(192 + SOUND_STRL).put(fourcc("hdrl"));
                h.put(fourcc("avih")).putInt(56);
                h.putInt(1_000_000 / fps).putInt(largest * fps + (samples > 0 ? RATE * 2 : 0)).putInt(0).putInt(0x10)
                        .putInt(pictures).putInt(0).putInt(samples > 0 ? 2 : 1).putInt(largest).putInt(width).putInt(height)
                        .putInt(0).putInt(0).putInt(0).putInt(0);
                h.put(fourcc("LIST")).putInt(116).put(fourcc("strl"));
                h.put(fourcc("strh")).putInt(56);
                h.put(fourcc("vids")).put(fourcc("MJPG")).putInt(0).putShort((short) 0).putShort((short) 0).putInt(0)
                        .putInt(1).putInt(fps).putInt(0).putInt(pictures).putInt(largest).putInt(-1).putInt(0)
                        .putShort((short) 0).putShort((short) 0).putShort((short) width).putShort((short) height);
                h.put(fourcc("strf")).putInt(40);
                h.putInt(40).putInt(width).putInt(height).putShort((short) 1).putShort((short) 24).put(fourcc("MJPG"))
                        .putInt(width * height * 3).putInt(0).putInt(0).putInt(0).putInt(0);
                if (samples > 0) {
                    h.put(fourcc("LIST")).putInt(SOUND_STRL - 8).put(fourcc("strl"));
                    h.put(fourcc("strh")).putInt(56);
                    h.put(fourcc("auds")).putInt(0).putInt(0).putShort((short) 0).putShort((short) 0).putInt(0)
                            .putInt(2).putInt(RATE * 2).putInt(0).putInt(samples).putInt(RATE * 2).putInt(-1).putInt(2)
                            .putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
                    h.put(fourcc("strf")).putInt(16);
                    h.putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16);
                } else {
                    h.put(fourcc("JUNK")).putInt(SOUND_STRL - 8);
                }
                h.position(HEADER - 12);
                h.put(fourcc("LIST")).putInt(moviEnd - MOVI).put(fourcc("movi"));
                file.seek(0);
                file.write(h.array());
            }
        }
    }

    /** Reads back the files {@link Writer} makes, also the silent ones of older versions. */
    public static final class Reader implements Closeable {
        private final RandomAccessFile file;
        private final List<long[]> frames = new ArrayList<>(); // position, size
        private final List<long[]> sounds = new ArrayList<>();
        public final int fps, width, height;

        public Reader(Path path) throws IOException {
            file = new RandomAccessFile(path.toFile(), "r");
            try {
                byte[] head = new byte[72]; // up to the size of a picture
                file.readFully(head);
                ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
                if (!new String(head, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")) throw new IOException("not an AVI file");
                fps = Math.max(1, 1_000_000 / Math.max(1, h.getInt(32)));
                width = h.getInt(64);
                height = h.getInt(68);
                // To the list that holds the frames: the header before it is longer in videos with sound.
                long at = 12;
                byte[] chunk = new byte[12];
                while (true) {
                    file.seek(at);
                    file.readFully(chunk);
                    int size = ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    if (size < 0) throw new IOException("not an AVI file");
                    if (new String(chunk, 0, 4, StandardCharsets.US_ASCII).equals("LIST")
                            && new String(chunk, 8, 4, StandardCharsets.US_ASCII).equals("movi")) break;
                    at += 8 + size + (size & 1);
                }
                at += 12;
                while (at + 8 <= file.length()) {
                    file.seek(at);
                    file.readFully(chunk, 0, 8);
                    int size = ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    String id = new String(chunk, 0, 4, StandardCharsets.US_ASCII);
                    if (size < 0 || at + 8 + size > file.length()) break;
                    if (id.equals("00dc")) frames.add(new long[]{at + 8, size});
                    else if (id.equals("01wb")) sounds.add(new long[]{at + 8, size});
                    else break;
                    at += 8 + size + (size & 1);
                }
            } catch (IOException e) {
                file.close();
                throw e;
            }
        }

        public int frames() {
            return frames.size();
        }

        /** The sound at {@code Mic.RATE}, one channel, or null for a silent video. */
        public short[] sound() throws IOException {
            long bytes = 0;
            for (long[] s : sounds) bytes += s[1];
            if (bytes < 2 || bytes > 16L << 20) return null;
            short[] pcm = new short[(int) (bytes / 2)];
            int at = 0;
            for (long[] s : sounds) {
                byte[] data = new byte[(int) s[1]];
                file.seek(s[0]);
                file.readFully(data);
                int n = Math.min(data.length / 2, pcm.length - at);
                ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm, at, n);
                at += n;
            }
            return pcm;
        }

        public byte[] frame(int i) throws IOException {
            long[] f = frames.get(i);
            byte[] data = new byte[(int) f[1]];
            file.seek(f[0]);
            file.readFully(data);
            return data;
        }

        @Override
        public void close() throws IOException {
            file.close();
        }
    }

    private static ByteBuffer little(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] fourcc(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }
}
