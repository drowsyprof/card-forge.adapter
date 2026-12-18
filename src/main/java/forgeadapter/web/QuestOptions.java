package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A new quest's options, as the questNew message gives them: Forge's New Quest screen
 * (forge-gui-mobile NewQuestScreen) with its fields as codes. Checks their shape only; Quest turns
 * them into Forge's objects (formats, precons, decks) and Forge makes the quest.
 *
 * @param name        the quest's name, before Forge's QuestUtil.cleanString
 * @param difficulty  0 easy, 1 medium, 2 hard, 3 expert (Forge's difficulty index)
 * @param fantasy     Forge's Fantasy mode (QuestMode.Fantasy: life, pets, the bazaar), else Classic
 * @param commander   Forge's Commander quest (DeckConstructionRules.Commander)
 * @param world       the starting world's name, or null for Forge's Main world
 * @param pool        the starting pool: one of POOLS (Forge's StartingPoolType names)
 * @param format      a sanctioned format's name, for pool Sanctioned
 * @param sets        set codes, for pool Casual (none: no restriction)
 * @param precon      a starter deck's name, for pool Precon
 * @param deck        a draft's, sealed pool's or cube's name, for DraftDeck, SealedDeck and Cube
 * @param distribution how Forge deals the pool: one of DISTRIBUTIONS (StartingPoolPreferences.PoolType)
 * @param boosters    how many boosters, for distribution boosters
 * @param colors      the pool's preferred colours, for distribution balanced: W U B R G and C
 * @param artifacts   include artifacts in the pool
 * @param completeSet start with every card of the pool's sets
 * @param duplicates  allow duplicates in the pool
 * @param prizes      what prizes come from: null for the same as the pool, or Complete, Sanctioned, Casual
 * @param prizeFormat a sanctioned format's name, for prizes Sanctioned
 * @param prizeSets   set codes, for prizes Casual
 * @param unlocks     allow unlocking sets
 */
record QuestOptions(String name, int difficulty, boolean fantasy, boolean commander, String world,
                    String pool, String format, List<String> sets, String precon, String deck,
                    String distribution, int boosters, List<String> colors, boolean artifacts, boolean completeSet,
                    boolean duplicates, String prizes, String prizeFormat, List<String> prizeSets, boolean unlocks) {

    /** Forge's starting pool types that its New Quest screen offers (StartingPoolType). */
    static final List<String> POOLS = List.of("Complete", "Sanctioned", "Casual", "Precon", "DraftDeck", "SealedDeck", "Cube");
    /** The pools whose cards come from one of the player's limited decks. */
    static final Set<String> DECK_POOLS = Set.of("DraftDeck", "SealedDeck", "Cube");
    /** The prize choices besides "the same as the starting pool" (null). */
    static final List<String> PRIZES = List.of("Complete", "Sanctioned", "Casual");
    /** How Forge deals the starting pool, by StartingPoolPreferences.PoolType. */
    static final List<String> DISTRIBUTIONS = List.of("balanced", "random", "surprise", "boosters");
    static final List<String> COLORS = List.of("W", "U", "B", "R", "G", "C");

    /** Reads and checks a questNew message. Throws IllegalArgumentException saying what is wrong. */
    static QuestOptions from(JsonObject m) {
        String name = text(m, "name");
        if (name == null) throw new IllegalArgumentException("Name the quest.");
        int difficulty = m.has("difficulty") ? m.get("difficulty").getAsInt() : 0;
        if (difficulty < 0 || difficulty > 3) throw new IllegalArgumentException("Unknown difficulty: " + difficulty + ".");
        String mode = text(m, "mode");
        if (mode != null && !mode.equals("classic") && !mode.equals("fantasy")) throw new IllegalArgumentException("Unknown quest mode: " + mode + ".");
        String pool = text(m, "pool");
        if (pool == null) pool = "Complete";
        if (!POOLS.contains(pool)) throw new IllegalArgumentException("Unknown starting pool: " + pool + ".");
        String format = text(m, "format"), precon = text(m, "precon"), deck = text(m, "deck");
        if (pool.equals("Sanctioned") && format == null) throw new IllegalArgumentException("Choose the starting pool's format.");
        if (pool.equals("Precon") && precon == null) throw new IllegalArgumentException("Choose a starter deck.");
        if (DECK_POOLS.contains(pool) && deck == null) throw new IllegalArgumentException("Choose the deck the pool comes from.");
        String distribution = text(m, "distribution");
        if (distribution == null) distribution = "balanced";
        if (!DISTRIBUTIONS.contains(distribution)) throw new IllegalArgumentException("Unknown pool distribution: " + distribution + ".");
        int boosters = m.has("boosters") ? m.get("boosters").getAsInt() : 10;
        if (boosters < 1 || boosters > 99) throw new IllegalArgumentException("Between 1 and 99 boosters.");
        List<String> colors = list(m, "colors");
        for (String c : colors) if (!COLORS.contains(c)) throw new IllegalArgumentException("Unknown colour: " + c + ".");
        String prizes = text(m, "prizes");
        if (prizes != null && !PRIZES.contains(prizes)) throw new IllegalArgumentException("Unknown prize pool: " + prizes + ".");
        String prizeFormat = text(m, "prizeFormat");
        if ("Sanctioned".equals(prizes) && prizeFormat == null) throw new IllegalArgumentException("Choose the prizes' format.");
        List<String> sets = list(m, "sets"), prizeSets = list(m, "prizeSets");
        for (String s : sets) checkSet(s);
        for (String s : prizeSets) checkSet(s);
        return new QuestOptions(name, difficulty, "fantasy".equals(mode), flag(m, "commander"), text(m, "world"),
            pool, format, sets, precon, deck, distribution, boosters, colors, flag(m, "artifacts", true), flag(m, "completeSet"),
            flag(m, "duplicates"), prizes, prizeFormat, prizeSets, flag(m, "unlocks", true));
    }

    private static void checkSet(String code) {
        if (!code.matches("[A-Za-z0-9_]{1,10}")) throw new IllegalArgumentException("Unknown set code: " + code + ".");
    }

    private static String text(JsonObject m, String key) {
        if (!m.has(key) || m.get(key).isJsonNull()) return null;
        String s = m.get(key).getAsString().trim();
        return s.isEmpty() ? null : s;
    }

    private static boolean flag(JsonObject m, String key) { return flag(m, key, false); }

    private static boolean flag(JsonObject m, String key, boolean fallback) {
        return m.has(key) && !m.get(key).isJsonNull() ? m.get(key).getAsBoolean() : fallback;
    }

    private static List<String> list(JsonObject m, String key) {
        List<String> out = new ArrayList<>();
        if (!m.has(key) || !m.get(key).isJsonArray()) return out;
        JsonArray a = m.getAsJsonArray(key);
        for (JsonElement e : a) { String s = e.getAsString().trim(); if (!s.isEmpty()) out.add(s); }
        return out;
    }
}
