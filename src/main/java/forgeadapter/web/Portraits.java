package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Forge's player avatars (the pictures its lobby offers each player, by avatar index), as a
 * person's portrait in our games: each person's profile picks one (`portrait` in setProfile and in
 * a start message's seats), and a person's seat without commander art shows it.
 *
 * Forge keeps them in its skin's sprite_avatars.png (ForgeConstants.SPRITE_AVATARS_FILE), a grid of
 * 100 by 100 cells, and numbers them as its FSkin does (forge-gui-mobile's FSkin.loadFull): row by
 * row, skipping the first cell and any cell whose centre pixel is transparent. We read the default
 * skin's sheet, so the indexes are Forge's with its default skin.
 *
 * Also the checks on a person's name and portrait. No Forge objects.
 */
final class Portraits {
    /** A cell's size in Forge's sprite sheet. */
    static final int CELL = 100;
    /** The longest name a person may give themselves, as the lobby's name fields allow. */
    static final int MAX_NAME = 40;

    private final BufferedImage sheet;
    private final List<int[]> cells;

    Portraits(BufferedImage sheet) {
        this.sheet = sheet;
        this.cells = sheet == null ? List.of() : cells(sheet);
    }

    /** Forge's avatars from its sprite sheet file; none when it can't be read. */
    static Portraits load(Path file) {
        try {
            if (file != null && Files.isRegularFile(file)) return new Portraits(javax.imageio.ImageIO.read(file.toFile()));
        } catch (IOException e) {
            System.err.println("Could not read Forge's avatars: " + e.getMessage());
        }
        return new Portraits(null);
    }

    /** Each avatar's cell (its top-left corner), by index, as Forge's FSkin numbers them. */
    static List<int[]> cells(BufferedImage img) {
        List<int[]> out = new ArrayList<>();
        for (int y = 0; y + CELL <= img.getHeight(); y += CELL) {
            for (int x = 0; x + CELL <= img.getWidth(); x += CELL) {
                if (x == 0 && y == 0) continue;
                int alpha = img.getRGB(x + CELL / 2, y + CELL / 2) >>> 24;
                if (alpha == 0) continue;
                out.add(new int[]{x, y});
            }
        }
        return out;
    }

    int count() { return cells.size(); }

    boolean has(int index) { return index >= 0 && index < cells.size(); }

    /** The URL the host serves an avatar's picture at. */
    static String url(int index) { return "/portrait?i=" + index; }

    /** An avatar's picture, a 100 by 100 PNG, or null for an index Forge doesn't have. */
    byte[] png(int index) throws IOException {
        if (!has(index)) return null;
        int[] c = cells.get(index);
        BufferedImage out = new BufferedImage(CELL, CELL, BufferedImage.TYPE_INT_ARGB);
        out.getGraphics().drawImage(sheet.getSubimage(c[0], c[1], CELL, CELL), 0, 0, null);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(out, "png", b);
        return b.toByteArray();
    }

    /** The welcome's list: `[{ "index": 0, "url": "/portrait?i=0" }, ...]`. */
    JsonArray toJson() {
        JsonArray a = new JsonArray();
        for (int i = 0; i < cells.size(); i++) {
            JsonObject o = new JsonObject();
            o.addProperty("index", i);
            o.addProperty("url", url(i));
            a.add(o);
        }
        return a;
    }

    /**
     * A name a person gives themselves, trimmed: null for none (blank), or an IllegalArgumentException
     * when it is too long or has a control character (a line break, a tab...).
     */
    static String name(String raw) {
        if (raw == null) return null;
        // Checked before trimming, which would quietly drop a control character at either end.
        if (raw.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("A name can't have line breaks or other control characters.");
        String n = raw.trim();
        if (n.isEmpty()) return null;
        if (n.length() > MAX_NAME) throw new IllegalArgumentException("A name is at most " + MAX_NAME + " characters.");
        return n;
    }

    /** A portrait index from a message's field: null when it is missing or -1 (none), or an IllegalArgumentException when Forge has no such avatar. */
    Integer index(JsonObject m, String key) {
        JsonElement e = m == null ? null : m.get(key);
        if (e == null || e.isJsonNull()) return null;
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("A portrait is an avatar's number.");
        int i = e.getAsInt();
        if (i == -1) return null;
        if (!has(i)) throw new IllegalArgumentException("There is no avatar " + i + ".");
        return i;
    }

    /** Each seat's portrait from a start message's seats (`portrait`), in seat order: null where there is none. */
    List<Integer> ofSeats(JsonObject start) {
        List<Integer> out = new ArrayList<>();
        if (start == null || !start.has("seats") || !start.get("seats").isJsonArray()) return out;
        for (JsonElement e : start.getAsJsonArray("seats")) out.add(e.isJsonObject() ? index(e.getAsJsonObject(), "portrait") : null);
        return out;
    }
}
