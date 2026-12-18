package forgeadapter.web;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The shape of an answer before it reaches Forge: indexes within the question's options and count, whole
 * numbers within its bounds, one amount per target, sideboard counts within what the player owns. Forge
 * can't use an answer of another shape at all. The rules Forge's own dialogs enforce (VAssignCombatDamage's
 * lethal damage in order, VAssignGenericAmount's limits) are the app's to check
 * in the controls that replace those dialogs. Also Forge's own
 * default answers, for a seat out of time. Nothing in this class touches Forge, so it can be tested on its own.
 */
final class Answers {
    private Answers() { }

    /**
     * An answer that picks options by index.
     *
     * @return the indexes in the order given, or null unless the answer is an array of between min
     *         and max different whole numbers, each from 0 to size - 1
     */
    static List<Integer> indexes(JsonElement answer, int size, int min, int max) {
        if (answer == null || !answer.isJsonArray()) return null;
        List<Integer> out = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (JsonElement e : answer.getAsJsonArray()) {
            Integer i = wholeNumber(e);
            if (i == null || i < 0 || i >= size || !seen.add(i)) return null;
            out.add(i);
        }
        if (out.size() < Math.min(min, size) || out.size() > max) return null;
        return out;
    }

    /**
     * Between a match's games, how many of each of a player's cards go in the main deck. Forge's
     * own sideboarding screens (forge-gui-mobile FSideboardDialog, the desktop's dual list) only
     * move the player's own cards between the main deck and the sideboard; PlayerControllerHuman
     * .sideboard checks sizes itself, when deck legality is enforced. So the answer is one count per
     * card of the player's pool, each from 0 to the copies the player has.
     * @return the counts, or null unless the answer is one whole number per card within those limits
     */
    static int[] sideboardMain(JsonElement answer, int[] owned) {
        int[] n = amounts(answer, owned.length);
        if (n == null) return null;
        for (int i = 0; i < owned.length; i++) if (n[i] > owned[i]) return null;
        return n;
    }

    /** An answer that gives one amount per option: an array of exactly size whole numbers, none negative. Null otherwise. */
    static int[] amounts(JsonElement answer, int size) {
        if (answer == null || !answer.isJsonArray() || answer.getAsJsonArray().size() != size) return null;
        int[] out = new int[size];
        for (int i = 0; i < size; i++) {
            Integer n = wholeNumber(answer.getAsJsonArray().get(i));
            if (n == null || n < 0) return null;
            out[i] = n;
        }
        return out;
    }

    /**
     * An answer that names a number outright ({@code {"number": 12}}), as Forge's number box after
     * "Other..." takes one (GuiBase getInteger asks it within its bounds).
     *
     * @return the number, or null unless the answer is such an object with a whole number from min to max
     */
    static Integer number(JsonElement answer, int min, int max) {
        if (answer == null || !answer.isJsonObject() || !answer.getAsJsonObject().has("number")) return null;
        Integer n = wholeNumber(answer.getAsJsonObject().get("number"));
        return n == null || n < min || n > max ? null : n;
    }

    private static Integer wholeNumber(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return null;
        double d = e.getAsDouble();
        if (d != Math.rint(d) || Math.abs(d) > Integer.MAX_VALUE) return null;
        return (int) d;
    }

    /**
     * How combat damage from one creature may be split, as Forge's VAssignCombatDamage has it: for Forge's default split.
     *
     * @param lethal      lethal damage for each target, blockers first, in Forge's order
     * @param hasDefender true if the last target is the defending player, planeswalker or battle
     *                    (offered only to a creature that may assign damage past its blockers)
     * @param ordered     true if blockers must be dealt lethal damage in order, each before the next
     *                    gets any (Forge's older damage assignment order); false if the blockers may
     *                    be dealt damage in any split
     * @param free        true if the damage may be divided in any way at all
     */
    record CombatRules(int[] lethal, boolean hasDefender, boolean ordered, boolean free) { }

    /** Forge's own starting split: lethal damage to each target in order, and what is left over to the last one. */
    static int[] defaultCombatDamage(int total, CombatRules rules) {
        int n = rules.lethal().length;
        int[] out = new int[n];
        int left = total;
        for (int i = 0; i < n && left > 0; i++) {
            int d = Math.min(Math.max(0, rules.lethal()[i]), left);
            out[i] = d;
            left -= d;
        }
        if (left > 0 && n > 0) out[n - 1] += left;
        return out;
    }

    /** Forge's default division: 1 each if required, then the rest in order up to each limit (one an app's check of the division accepts). */
    static int[] defaultGenericAmount(int[] max, int total, boolean atLeastOne) {
        int[] out = new int[max.length];
        int left = total;
        if (atLeastOne) for (int i = 0; i < out.length && left > 0; i++) { out[i] = 1; left--; }
        for (int i = 0; i < out.length && left > 0; i++) {
            int d = Math.min(Math.max(0, max[i] - out[i]), left);
            out[i] += d;
            left -= d;
        }
        return out;
    }
}
