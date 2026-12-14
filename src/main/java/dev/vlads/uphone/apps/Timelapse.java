package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.video.Frames;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A building filmed slowly: a picture of the world every few seconds, written straight into a GIF that plays them ten
 * a second. It goes on with the phone away. The pictures are taken and written off the game's thread.
 */
final class Timelapse {
    static final int MOST = 240;
    private static final int LINES = 360;

    final Path part = Gallery.folder().resolve("uphone_timelapse_" + System.currentTimeMillis() + ".gif.part");
    private final float aspect, zoom;
    private final long every;
    private long next;
    private volatile boolean busy, stopped;
    /** Pictures written so far. */
    volatile int frames;
    // Worker thread only.
    private ImageWriter writer;
    private ImageOutputStream out;
    private NativeImage poster;
    private int width, height;
    private boolean broken;

    Timelapse(float aspect, float zoom, int seconds) {
        this.aspect = aspect;
        this.zoom = zoom;
        this.every = seconds * 1_000_000_000L;
    }

    /** Called each time the world is drawn. */
    void capture(long now) {
        if (busy || stopped || frames >= MOST || now < next) return;
        if (net.minecraft.client.Minecraft.getInstance().isPaused()) return; // nothing moves: no pictures of the same moment
        next = now + every;
        busy = true;
        Frames.grab(true, img -> Frames.WORKER.execute(() -> add(img)));
    }

    private void add(NativeImage img) {
        try (img) {
            if (stopped || broken) return;
            if (writer == null) {
                try (NativeImage first = Frames.cut(img, aspect, 1, LINES)) {
                    width = first.getWidth();
                    height = first.getHeight();
                }
                Files.createDirectories(part.getParent());
                writer = ImageIO.getImageWritersByFormatName("gif").next();
                out = ImageIO.createImageOutputStream(part.toFile());
                writer.setOutput(out);
                writer.prepareWriteSequence(null);
            }
            try (NativeImage frame = Frames.cutTo(img, aspect, zoom, width, height)) {
                BufferedImage picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                picture.setRGB(0, 0, width, height, frame.getPixels(), 0, width);
                writer.writeToSequence(new IIOImage(picture, null, meta(picture)), null);
                if (poster == null) poster = Frames.cutTo(frame, aspect, 1, width, height);
                frames++;
            }
        } catch (IOException | RuntimeException e) {
            broken = true;
            UPhone.LOG.warn("Could not add a picture to the time-lapse", e);
        } finally {
            busy = false;
        }
    }

    /** A tenth of a second a picture, round and round. */
    private IIOMetadata meta(BufferedImage picture) throws IOException {
        IIOMetadata meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(picture), null);
        String format = meta.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(format);
        IIOMetadataNode timing = child(root, "GraphicControlExtension");
        timing.setAttribute("disposalMethod", "none");
        timing.setAttribute("userInputFlag", "FALSE");
        timing.setAttribute("transparentColorFlag", "FALSE");
        timing.setAttribute("delayTime", "10");
        timing.setAttribute("transparentColorIndex", "0");
        if (frames == 0) {
            IIOMetadataNode loop = new IIOMetadataNode("ApplicationExtension");
            loop.setAttribute("applicationID", "NETSCAPE");
            loop.setAttribute("authenticationCode", "2.0");
            loop.setUserObject(new byte[]{1, 0, 0});
            child(root, "ApplicationExtensions").appendChild(loop);
        }
        meta.setFromTree(format, root);
        return meta;
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) {
            if (root.item(i).getNodeName().equals(name)) return (IIOMetadataNode) root.item(i);
        }
        IIOMetadataNode node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }

    /** Worker thread, after the pictures: closes the file and gives the first of them, or null when there is none. */
    NativeImage finish() {
        stopped = true;
        try {
            if (writer != null) {
                writer.endWriteSequence();
                writer.dispose();
                out.close();
            }
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not finish the time-lapse {}", part, e);
        }
        return poster;
    }
}
