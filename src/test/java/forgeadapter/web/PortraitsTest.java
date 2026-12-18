package forgeadapter.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortraitsTest {
    /** A sheet of 3 by 2 cells, each painted but the ones listed (left transparent at the centre). */
    private static BufferedImage sheet(int... empty) {
        BufferedImage img = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);
        for (int cy = 0; cy < 2; cy++) for (int cx = 0; cx < 3; cx++) {
            int n = cy * 3 + cx;
            if (Arrays.stream(empty).anyMatch(e -> e == n)) continue;
            img.setRGB(cx * 100 + 50, cy * 100 + 50, 0xff000000 | (n * 40));
        }
        return img;
    }

    private static JsonObject msg(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    @Test
    void avatarsAreNumberedAsForgesSkinNumbersThem() {
        // Forge skips the first cell and any cell transparent at its centre, row by row.
        List<int[]> cells = Portraits.cells(sheet(4));
        assertEquals(4, cells.size());
        assertArrayEquals(new int[]{100, 0}, cells.get(0));
        assertArrayEquals(new int[]{200, 0}, cells.get(1));
        assertArrayEquals(new int[]{0, 100}, cells.get(2));
        assertArrayEquals(new int[]{200, 100}, cells.get(3), "the empty fifth cell is skipped");
    }

    @Test
    void anAvatarIsServedAsItsOwnPicture() throws Exception {
        Portraits p = new Portraits(sheet());
        assertEquals(5, p.count());
        byte[] png = p.png(2);
        assertNotNull(png);
        BufferedImage back = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
        assertEquals(100, back.getWidth());
        assertEquals(3 * 40, back.getRGB(50, 50) & 0xff, "the third avatar is the sheet's fourth cell");
        assertNull(p.png(5));
        assertNull(p.png(-1));
        assertEquals("/portrait?i=2", p.toJson().get(2).getAsJsonObject().get("url").getAsString());
        assertEquals(0, new Portraits(null).count(), "no sheet: no avatars");
    }

    @Test
    void aNameIsTrimmedAndKeptShortAndPlain() {
        assertEquals("Ann", Portraits.name("  Ann "));
        assertNull(Portraits.name("   "));
        assertNull(Portraits.name(null));
        assertEquals("Zoë the Ünseen", Portraits.name("Zoë the Ünseen"));
        assertThrows(IllegalArgumentException.class, () -> Portraits.name("x".repeat(41)));
        assertThrows(IllegalArgumentException.class, () -> Portraits.name("Ann\nBo"));
        assertThrows(IllegalArgumentException.class, () -> Portraits.name("Ann\u0007"));
    }

    @Test
    void aPortraitMustBeOneOfForgesAvatars() {
        Portraits p = new Portraits(sheet());
        assertEquals(3, p.index(msg("{\"portrait\":3}"), "portrait"));
        assertNull(p.index(msg("{\"portrait\":-1}"), "portrait"), "-1 is none");
        assertNull(p.index(msg("{}"), "portrait"));
        assertThrows(IllegalArgumentException.class, () -> p.index(msg("{\"portrait\":5}"), "portrait"));
        assertThrows(IllegalArgumentException.class, () -> p.index(msg("{\"portrait\":\"x\"}"), "portrait"));
        List<Integer> seats = p.ofSeats(msg("{\"seats\":[{\"deck\":\"a\",\"portrait\":1},{\"deck\":\"b\"}]}"));
        assertEquals(Arrays.asList(1, null), seats);
        assertThrows(IllegalArgumentException.class, () -> p.ofSeats(msg("{\"seats\":[{\"deck\":\"a\",\"portrait\":9}]}")));
        assertTrue(p.ofSeats(msg("{\"deck\":\"a\"}")).isEmpty());
    }
}
