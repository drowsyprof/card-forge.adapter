package forgeadapter.screen;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class FramesTest {
    /** RGBA rows bottom to top, as glReadPixels gives them. */
    private static ByteBuffer pixels(int w, int h, int[][] rgbTopDown) {
        ByteBuffer b = ByteBuffer.allocate(w * h * 4);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int rgb = rgbTopDown[h - 1 - y][x];
            b.put((byte) (rgb >> 16)).put((byte) (rgb >> 8)).put((byte) rgb).put((byte) 0xff);
        }
        return b.flip();
    }

    @Test
    void turnsOpenGlRowsTheRightWayUp() {
        BufferedImage img = Frames.image(pixels(2, 2, new int[][] {{0xff0000, 0x00ff00}, {0x0000ff, 0xffffff}}), 2, 2, 1);
        assertEquals(0xff0000, img.getRGB(0, 0) & 0xffffff);
        assertEquals(0x00ff00, img.getRGB(1, 0) & 0xffffff);
        assertEquals(0x0000ff, img.getRGB(0, 1) & 0xffffff);
    }

    @Test
    void stepTwoTakesEveryOtherPixel() {
        int[][] rows = {{1, 2, 3, 4}, {5, 6, 7, 8}, {9, 10, 11, 12}, {13, 14, 15, 16}};
        BufferedImage img = Frames.image(pixels(4, 4, rows), 4, 4, 2);
        assertEquals(2, img.getWidth());
        assertEquals(1, img.getRGB(0, 0) & 0xffffff);
        assertEquals(3, img.getRGB(1, 0) & 0xffffff);
        assertEquals(9, img.getRGB(0, 1) & 0xffffff);
    }

    @Test
    void portraitsKeepTheirTransparency() throws Exception {
        ByteBuffer b = ByteBuffer.allocate(2 * 4);
        b.put(new byte[] {(byte) 0xff, 0, 0, (byte) 0xff, 0, 0, 0, 0}).flip(); // one row: red, then clear
        BufferedImage img = Frames.imageWithAlpha(b, 2, 1);
        assertEquals(0xffff0000, img.getRGB(0, 0));
        assertEquals(0, img.getRGB(1, 0) >>> 24);
        byte[] png = Frames.png(img);
        assertEquals((byte) 0x89, png[0]);
        assertEquals('P', png[1]);
    }

    @Test
    void stepKeepsFramesUnderTheWidth() {
        assertEquals(1, Frames.step(1280, 1600));
        assertEquals(2, Frames.step(2560, 1600));
        assertEquals(3, Frames.step(3840, 1600));
    }

    @Test
    void aPartIsABoundaryHeadersAndTheJpeg() throws Exception {
        byte[] jpeg = Frames.jpeg(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), 0.8f);
        assertEquals((byte) 0xff, jpeg[0]);
        assertEquals((byte) 0xd8, jpeg[1]);
        String part = new String(Frames.part(jpeg), StandardCharsets.ISO_8859_1);
        assertTrue(part.startsWith("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: " + jpeg.length + "\r\n\r\n"));
        assertTrue(part.endsWith("\r\n"));
        assertEquals(part.indexOf("\r\n\r\n") + 4 + jpeg.length + 2, part.length());
    }
}
