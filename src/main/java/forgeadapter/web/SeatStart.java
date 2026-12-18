package forgeadapter.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * How a seat starts a game, beyond its deck, as a start message's seat gives it (each field optional):
 *
 * <ul>
 * <li>{@code startingHand}: the opening hand's size (0 for none);
 * <li>{@code startingLife}: the seat's starting life, in place of the game type's;
 * <li>{@code commandCards}, {@code battlefieldCards}: cards the seat starts with in its command zone
 *     or on the battlefield, each {@code "Name"} or {@code "Name|SET"} (Forge's set code). A card
 *     put onto the battlefield enters with its counters (a planeswalker's loyalty);
 * <li>{@code checked}: false when the seat's deck isn't held to the game's format;
 * </ul>
 *
 * A seat's deck id {@code "none"} gives it no deck at all. No Forge objects.
 */
record SeatStart(Integer startingHand, Integer startingLife, List<String> commandCards, List<String> battlefieldCards,
                 boolean checked) {

    /** The deck id of a seat with no deck. */
    static final String NO_DECK = "none";

    static final SeatStart NONE = new SeatStart(null, null, List.of(), List.of(), true);

    /** An SVar to set on library cards of these rarities. */

    boolean any() { return !equals(NONE); }

    /** The fields of a start message's seat; NONE when it gives none. Throws IllegalArgumentException for a bad one. */
    static SeatStart of(JsonObject s) {
        Integer hand = number(s, "startingHand", 0, 100), life = number(s, "startingLife", 1, 100000);
        List<String> command = cards(s, "commandCards"), battlefield = cards(s, "battlefieldCards");
        boolean checked = !s.has("checked") || s.get("checked").isJsonNull() || s.get("checked").getAsBoolean();
        SeatStart out = new SeatStart(hand, life, command, battlefield, checked);
        return out.equals(NONE) ? NONE : out;
    }

    private static Integer number(JsonObject s, String key, int min, int max) {
        if (!s.has(key) || s.get(key).isJsonNull()) return null;
        JsonElement v = s.get(key);
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber() || v.getAsDouble() != Math.rint(v.getAsDouble()) || v.getAsInt() < min || v.getAsInt() > max) {
            throw new IllegalArgumentException(key + " is a whole number from " + min + " to " + max + ".");
        }
        return v.getAsInt();
    }

    private static List<String> cards(JsonObject s, String key) {
        if (!s.has(key) || s.get(key).isJsonNull()) return List.of();
        if (!s.get(key).isJsonArray()) throw new IllegalArgumentException(key + " is a list of card names.");
        List<String> out = new ArrayList<>();
        for (JsonElement e : s.getAsJsonArray(key)) {
            String c = e.isJsonPrimitive() ? e.getAsString().trim() : "";
            if (c.isEmpty() || c.length() > 200) throw new IllegalArgumentException("Not a card: " + e);
            out.add(c);
        }
        if (out.size() > 100) throw new IllegalArgumentException("At most 100 " + key + ".");
        return List.copyOf(out);
    }

    /** A card's name and set from "Name" or "Name|SET". */
    static String[] nameAndSet(String card) {
        int bar = card.lastIndexOf('|');
        return bar > 0 ? new String[]{card.substring(0, bar), card.substring(bar + 1)} : new String[]{card, null};
    }

    /** The keys a seat's start fields use, so a seat change can't give them. */
    static final List<String> KEYS = List.of("startingHand", "startingLife", "commandCards", "battlefieldCards", "checked");
}
