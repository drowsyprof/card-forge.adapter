package forgeadapter.screen;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Turns frames read back from OpenGL into the JPEG parts of an MJPEG stream
 * (multipart/x-mixed-replace), which a browser shows in an img element.
 */
public final class Frames {
    private Frames() { }

    public static final String BOUNDARY = "frame";
    public static final String CONTENT_TYPE = "multipart/x-mixed-replace; boundary=" + BOUNDARY;

    /**
     * An image of RGBA pixels as glReadPixels gives them: rows bottom to top, tightly packed. Takes
     * every step-th pixel in each direction, so step 2 halves a Retina back buffer.
     */
    public static BufferedImage image(ByteBuffer rgba, int width, int height, int step) {
        int w = width / step, h = height / step;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] out = ((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < h; y++) {
            int src = (height - 1 - y * step) * width * 4, dst = y * w;
            for (int x = 0; x < w; x++) {
                int i = src + x * step * 4;
                out[dst + x] = (rgba.get(i) & 0xff) << 16 | (rgba.get(i + 1) & 0xff) << 8 | (rgba.get(i + 2) & 0xff);
            }
        }
        return img;
    }

    /** Like {@link #image} at step 1, keeping the alpha channel (for portraits on a transparent ground). */
    public static BufferedImage imageWithAlpha(ByteBuffer rgba, int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] out = ((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < height; y++) {
            int src = (height - 1 - y) * width * 4, dst = y * width;
            for (int x = 0; x < width; x++) {
                int i = src + x * 4;
                out[dst + x] = (rgba.get(i + 3) & 0xff) << 24 | (rgba.get(i) & 0xff) << 16 | (rgba.get(i + 1) & 0xff) << 8 | (rgba.get(i + 2) & 0xff);
            }
        }
        return img;
    }

    public static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(16 * 1024);
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /** The step that keeps a frame at most maxWidth pixels wide. */
    public static int step(int width, int maxWidth) {
        int step = 1;
        while (width / step > maxWidth) step++;
        return step;
    }

    public static byte[] jpeg(BufferedImage img, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam p = writer.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(quality);
            writer.write(null, new IIOImage(img, null, null), p);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /** One part of the stream: boundary, headers, the JPEG, and the line break that ends it. */
    public static byte[] part(byte[] jpeg) {
        byte[] head = ("--" + BOUNDARY + "\r\nContent-Type: image/jpeg\r\nContent-Length: " + jpeg.length + "\r\n\r\n")
            .getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[head.length + jpeg.length + 2];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(jpeg, 0, out, head.length, jpeg.length);
        out[out.length - 2] = '\r';
        out[out.length - 1] = '\n';
        return out;
    }
}
