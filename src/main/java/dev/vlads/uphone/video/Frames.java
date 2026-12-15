package dev.vlads.uphone.video;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Pictures of the game for the camera and the video call: grabbing them, cutting them and packing them as JPEG. */
public final class Frames {
    /** Cutting and compressing happen here, off the game's drawing. */
    public static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "UPhone camera");
        t.setDaemon(true);
        return t;
    });

    private Frames() {
    }

    /**
     * Grabs the picture on screen right now. Call it after the world is drawn and before the hand and the HUD.
     * With {@code half}, large windows are read at half size, which is far cheaper.
     */
    public static void grab(boolean half, Consumer<NativeImage> then) {
        RenderTarget target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        int f = half && target.width >= 1200 && target.width % 2 == 0 && target.height % 2 == 0 ? 2 : 1;
        Screenshot.takeScreenshot(target, f, then);
    }

    /**
     * The middle of a picture: {@code aspect} is width over height of the part to keep, {@code zoom} narrows it
     * further, and the result is scaled to at most {@code maxHeight}. Sizes are even. Does not close the source.
     */
    public static NativeImage cut(NativeImage src, float aspect, float zoom, int maxHeight) {
        int w = src.getWidth(), h = src.getHeight();
        float cw = w, ch = h;
        if (w / (float) h > aspect) cw = h * aspect;
        else ch = w / aspect;
        int ih = Math.max(2, Math.min(h, Math.round(ch / zoom)));
        int oh = Math.min(maxHeight, ih), ow = Math.round(oh * cw / ch);
        return cutTo(src, aspect, zoom, Math.max(2, ow & ~1), Math.max(2, oh & ~1));
    }

    /** A rectangle of the picture, given as shares of it, no taller than {@code maxHeight}. */
    public static NativeImage cutRect(NativeImage src, float x, float y, float w, float h, int maxHeight) {
        int sw = src.getWidth(), sh = src.getHeight();
        int px = Math.max(0, Math.min(sw - 2, Math.round(x * sw))), py = Math.max(0, Math.min(sh - 2, Math.round(y * sh)));
        int iw = Math.max(2, Math.min(sw - px, Math.round(w * sw))), ih = Math.max(2, Math.min(sh - py, Math.round(h * sh)));
        int oh = Math.max(2, Math.min(maxHeight, ih) & ~1), ow = Math.max(2, Math.round(oh * (float) iw / ih) & ~1);
        NativeImage out = new NativeImage(ow, oh, false);
        src.resizeSubRectTo(px, py, iw, ih, out);
        return out;
    }

    /** The same middle part, scaled to exactly the given size. */
    public static NativeImage cutTo(NativeImage src, float aspect, float zoom, int outW, int outH) {
        return cutTo(src, aspect, zoom, 0.5f, 0.5f, outW, outH);
    }

    /** The same around another spot: {@code cx}, {@code cy} are the middle of the cut as shares of the picture. */
    public static NativeImage cutTo(NativeImage src, float aspect, float zoom, float cx, float cy, int outW, int outH) {
        int w = src.getWidth(), h = src.getHeight();
        float cw = w, ch = h;
        if (w / (float) h > aspect) cw = h * aspect;
        else ch = w / aspect;
        int iw = Math.max(2, Math.min(w, Math.round(cw / zoom))), ih = Math.max(2, Math.min(h, Math.round(ch / zoom)));
        NativeImage out = new NativeImage(outW, outH, false);
        int x = Math.max(0, Math.min(w - iw, Math.round(w * cx - iw / 2f)));
        int y = Math.max(0, Math.min(h - ih, Math.round(h * cy - ih / 2f)));
        src.resizeSubRectTo(x, y, iw, ih, out);
        return out;
    }

    public static byte[] jpeg(NativeImage img, float quality) throws IOException {
        int w = img.getWidth(), h = img.getHeight();
        BufferedImage picture = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        picture.setRGB(0, 0, w, h, img.getPixels(), 0, w);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(picture, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** Any picture Java can read (PNG, JPEG, GIF, BMP) as an image the game can upload. */
    public static NativeImage decode(byte[] data, int maxSide) throws IOException {
        return toNative(read(data, 8192, 8192), maxSide);
    }

    /** A small picture of any kind (an icon from a trusted host): checked to be no larger than 512 by 512 before it is read. */
    public static NativeImage decodeIcon(byte[] data, int maxSide) throws IOException {
        return toNative(read(data, 512, 512), maxSide);
    }

    /** A picture from another player: only JPEG, and small enough that a made-up one cannot fill the memory. */
    public static NativeImage decodeRemote(byte[] data, int maxSide) throws IOException {
        return toNative(readRemote(data, 2048, 2048), maxSide);
    }

    /** The same left as a picture, no larger than {@code width} by {@code height}. */
    public static BufferedImage readRemote(byte[] data, int width, int height) throws IOException {
        if (data.length < 2 || data[0] != (byte) 0xFF || data[1] != (byte) 0xD8) throw new IOException("not a JPEG");
        return read(data, width, height);
    }

    /** The size is checked from the header, before the picture takes any memory. */
    private static BufferedImage read(byte[] data, int width, int height) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("not a picture");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                if (reader.getWidth(0) > width || reader.getHeight(0) > height) throw new IOException("picture too large");
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    public static NativeImage toNative(BufferedImage b, int maxSide) {
        int w = b.getWidth(), h = b.getHeight();
        float s = Math.min(1, maxSide / (float) Math.max(w, h));
        int ow = Math.max(1, Math.round(w * s)), oh = Math.max(1, Math.round(h * s));
        NativeImage full = new NativeImage(w, h, false);
        int[] px = b.getRGB(0, 0, w, h, null, 0, w);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) full.setPixel(x, y, px[y * w + x]);
        if (ow == w && oh == h) return full;
        NativeImage small = new NativeImage(ow, oh, false);
        full.resizeSubRectTo(0, 0, w, h, small);
        full.close();
        return small;
    }
}
