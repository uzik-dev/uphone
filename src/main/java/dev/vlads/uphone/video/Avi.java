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
 * is a JPEG picture, shown for the same time. No sound.
 */
public final class Avi {
    private static final int HEADER = 224; // everything before the first frame
    private static final int MOVI = 220;   // where the "movi" list type sits; index offsets count from here

    private Avi() {
    }

    public static final class Writer implements Closeable {
        private final RandomAccessFile file;
        private final int width, height, fps;
        private final List<int[]> index = new ArrayList<>(); // offset, size
        private int largest;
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
            return index.size();
        }

        public void frame(byte[] jpeg) throws IOException {
            if (closed) return;
            long at = file.getFilePointer();
            ByteBuffer head = little(8).put(fourcc("00dc")).putInt(jpeg.length);
            file.write(head.array());
            file.write(jpeg);
            if ((jpeg.length & 1) != 0) file.write(0);
            index.add(new int[]{(int) (at - MOVI), jpeg.length});
            largest = Math.max(largest, jpeg.length);
        }

        @Override
        public void close() throws IOException {
            if (closed) return;
            closed = true;
            try (file) {
                int moviEnd = (int) file.getFilePointer();
                ByteBuffer idx = little(8 + index.size() * 16).put(fourcc("idx1")).putInt(index.size() * 16);
                for (int[] e : index) idx.put(fourcc("00dc")).putInt(0x10).putInt(e[0]).putInt(e[1]);
                file.write(idx.array());
                int total = (int) file.getFilePointer();

                ByteBuffer h = little(HEADER);
                h.put(fourcc("RIFF")).putInt(total - 8).put(fourcc("AVI "));
                h.put(fourcc("LIST")).putInt(192).put(fourcc("hdrl"));
                h.put(fourcc("avih")).putInt(56);
                h.putInt(1_000_000 / fps).putInt(largest * fps).putInt(0).putInt(0x10).putInt(index.size())
                        .putInt(0).putInt(1).putInt(largest).putInt(width).putInt(height)
                        .putInt(0).putInt(0).putInt(0).putInt(0);
                h.put(fourcc("LIST")).putInt(116).put(fourcc("strl"));
                h.put(fourcc("strh")).putInt(56);
                h.put(fourcc("vids")).put(fourcc("MJPG")).putInt(0).putShort((short) 0).putShort((short) 0).putInt(0)
                        .putInt(1).putInt(fps).putInt(0).putInt(index.size()).putInt(largest).putInt(-1).putInt(0)
                        .putShort((short) 0).putShort((short) 0).putShort((short) width).putShort((short) height);
                h.put(fourcc("strf")).putInt(40);
                h.putInt(40).putInt(width).putInt(height).putShort((short) 1).putShort((short) 24).put(fourcc("MJPG"))
                        .putInt(width * height * 3).putInt(0).putInt(0).putInt(0).putInt(0);
                h.position(HEADER - 12);
                h.put(fourcc("LIST")).putInt(moviEnd - MOVI).put(fourcc("movi"));
                file.seek(0);
                file.write(h.array());
            }
        }
    }

    /** Reads back the files {@link Writer} makes. */
    public static final class Reader implements Closeable {
        private final RandomAccessFile file;
        private final List<long[]> frames = new ArrayList<>(); // position, size
        public final int fps;

        public Reader(Path path) throws IOException {
            file = new RandomAccessFile(path.toFile(), "r");
            try {
                byte[] head = new byte[HEADER];
                file.readFully(head);
                ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
                if (!new String(head, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")) throw new IOException("not an AVI file");
                fps = Math.max(1, 1_000_000 / Math.max(1, h.getInt(32)));
                long at = HEADER;
                byte[] chunk = new byte[8];
                while (at + 8 <= file.length()) {
                    file.seek(at);
                    file.readFully(chunk);
                    int size = ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    if (!new String(chunk, 0, 4, StandardCharsets.US_ASCII).equals("00dc") || size < 0) break;
                    frames.add(new long[]{at + 8, size});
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
