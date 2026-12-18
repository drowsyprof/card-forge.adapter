package forgeadapter.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a limited deck (Sealed, a draft) may hold: the cards of its pool, as many of each as the pool
 * has, and any number of basic lands, as Forge's limited deck editor allows (it adds basic lands
 * from its Add Basic Lands dialog without taking them from the pool). Cards are counted by name.
 */
final class LimitedPool {
    private LimitedPool() { }

    /** The basic lands a limited deck may add freely (Forge's Add Basic Lands dialog: the five, and Wastes). */
    static final Set<String> BASICS = Set.of("Plains", "Island", "Swamp", "Mountain", "Forest", "Wastes");

    /** Counts by name. */
    static Map<String, Integer> counts(List<Map.Entry<String, Integer>> cards) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (var e : cards) m.merge(e.getKey(), e.getValue(), Integer::sum);
        return m;
    }

    /**
     * The pool with a Commander draft's free commanders added, one of each it doesn't have: a free
     * commander may be the deck's commander without being drafted (Forge's CommanderDraftUtil).
     */
    static Map<String, Integer> withFree(Map<String, Integer> pool, java.util.Collection<String> free) {
        Map<String, Integer> m = new LinkedHashMap<>(pool);
        for (String n : free) m.putIfAbsent(n, 1);
        return m;
    }

    /** A `key:value` deck tag's value (Forge's event tags, NetworkEvent.setEventTags), or null. */
    static String tagValue(java.util.Collection<String> tags, String key) {
        if (tags == null) return null;
        for (String t : tags) if (t.startsWith(key + ":")) return t.substring(key.length() + 1);
        return null;
    }

    /** The key counted most often, the first of equals; null when there are none. */
    static String mostCommon(Map<String, Integer> counts) {
        String best = null;
        for (var e : counts.entrySet()) if (best == null || e.getValue() > counts.get(best)) best = e.getKey();
        return best;
    }

    /**
     * Why this deck can't be built from this pool, or null when it can: the first card it has more
     * of than the pool. Both are counts by card name; the pool is every card the player opened or
     * drafted, wherever it is in the deck now.
     */
    static String problem(Map<String, Integer> pool, Map<String, Integer> deck) {
        return problem(pool, deck, "the pool");
    }

    /** As problem(pool, deck), naming the pool as given ("your collection" for a quest deck). */
    static String problem(Map<String, Integer> pool, Map<String, Integer> deck, String where) {
        for (var e : deck.entrySet()) {
            if (e.getValue() <= 0 || BASICS.contains(e.getKey())) continue;
            int have = pool.getOrDefault(e.getKey(), 0);
            if (e.getValue() > have) {
                return have == 0 ? e.getKey() + " isn't in " + where + "."
                    : e.getKey() + ": " + e.getValue() + " in the deck, " + have + " in " + where + ".";
            }
        }
        return null;
    }

    /** The pool's cards left over for the sideboard once the deck takes its share. Basic lands added beyond the pool aren't kept. */
    static Map<String, Integer> rest(Map<String, Integer> pool, Map<String, Integer> deck) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (var e : pool.entrySet()) {
            int left = e.getValue() - deck.getOrDefault(e.getKey(), 0);
            if (left > 0) out.put(e.getKey(), left);
        }
        return out;
    }
}
