package forgeadapter.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The cards of a deck as the client sends them (`saveDeck`, `checkDeck`): `sections`, an object of
 * Main, Sideboard and Commander, each a list of { name, set, count }. Checks the shape only; which
 * cards exist and what is legal is Forge's to say. No Forge objects.
 */
final class DeckSections {
    private DeckSections() { }

    static final List<String> SECTIONS = List.of("Commander", "Main", "Sideboard");
    static final int MAX_COUNT = 999;

    /** art: Forge's art index within the set, or 0 for its default. */
    record Line(String section, String name, String set, int art, int count) { }

    static List<Line> parse(JsonObject m) {
        JsonElement s = m.get("sections");
        if (s == null || !s.isJsonObject()) throw new IllegalArgumentException("The deck has no sections.");
        List<Line> lines = new ArrayList<>();
        for (var e : s.getAsJsonObject().entrySet()) {
            if (!SECTIONS.contains(e.getKey())) throw new IllegalArgumentException("Unknown deck section: " + e.getKey());
            if (!e.getValue().isJsonArray()) throw new IllegalArgumentException(e.getKey() + " isn't a list of cards.");
            for (JsonElement c : e.getValue().getAsJsonArray()) {
                if (!c.isJsonObject()) throw new IllegalArgumentException("A card in " + e.getKey() + " isn't { name, set, count }.");
                JsonObject o = c.getAsJsonObject();
                String name = text(o, "name");
                if (name == null || name.isBlank() || name.length() > 200) throw new IllegalArgumentException("A card in " + e.getKey() + " has no name.");
                String set = text(o, "set");
                if (set != null && (set.isBlank() || set.length() > 12 || !set.matches("[A-Za-z0-9_]+"))) set = null;
                int count = o.has("count") && o.get("count").isJsonPrimitive() && o.get("count").getAsJsonPrimitive().isNumber() ? o.get("count").getAsInt() : -1;
                if (count < 1 || count > MAX_COUNT) throw new IllegalArgumentException(name + " needs a count from 1 to " + MAX_COUNT + ".");
                int art = o.has("art") && o.get("art").isJsonPrimitive() && o.get("art").getAsJsonPrimitive().isNumber() ? o.get("art").getAsInt() : 0;
                if (art < 0 || art > 99 || set == null) art = 0;
                lines.add(new Line(e.getKey(), name.trim(), set, art, count));
            }
        }
        return lines;
    }

    private static String text(JsonObject o, String key) {
        JsonElement v = o.get(key);
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() ? v.getAsString() : null;
    }
}
