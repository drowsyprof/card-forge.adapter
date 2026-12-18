package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Forge's Gauntlet bookkeeping that needs no Forge objects: what happens to a gauntlet after each
 * game (GauntletWinLoseController.showOutcome), the names Forge gives new gauntlets
 * (GauntletUtil.setDefaultGauntletName), the choices its new-gauntlet screen offers
 * (forge-gui-mobile NewGauntletScreen), and the messages the client gets about them.
 */
final class GauntletProgress {
    private GauntletProgress() { }

    /** GauntletIO's file name prefixes. A quick gauntlet's save is deleted when it ends; the others are reset. */
    static final String PREFIX_QUICK = "Quick_", PREFIX_CUSTOM = "Custom_", PREFIX_COMMANDER = "Commander_", PREFIX_LOCKED = "LOCKED_";
    static final String SUFFIX_DATA = ".dat";

    /** How many opponents a quick or custom gauntlet may have (NewGauntletScreen: GuiChoose.getInteger(3, 50)). */
    static final int MIN_OPPONENTS = 3, MAX_OPPONENTS = 50;

    /** The opponents' deck types Forge's quick gauntlet offers (NewGauntletScreen), by DeckType name. */
    static final List<String> QUICK_DECK_TYPES = List.of(
        "CUSTOM_DECK", "PRECONSTRUCTED_DECK", "QUEST_OPPONENT_DECK", "COLOR_DECK", "STANDARD_COLOR_DECK",
        "STANDARD_CARDGEN_DECK", "MODERN_COLOR_DECK", "PIONEER_CARDGEN_DECK", "HISTORIC_CARDGEN_DECK",
        "MODERN_CARDGEN_DECK", "LEGACY_CARDGEN_DECK", "VINTAGE_CARDGEN_DECK", "PAUPER_CARDGEN_DECK", "THEME_DECK");
    /** The same for a quick Commander gauntlet. */
    static final List<String> COMMANDER_DECK_TYPES = List.of("COMMANDER_DECK", "PRECON_COMMANDER_DECK", "RANDOM_COMMANDER_DECK");

    /**
     * The deck types on offer: the card-based archetype decks (*_CARDGEN_DECK) need Forge's deck
     * generation matrix, which Forge's own DeckType.ConstructedOptions leave out when it isn't loaded.
     */
    static List<String> deckTypes(boolean commander, boolean matrixLoaded) {
        List<String> out = new ArrayList<>();
        for (String t : commander ? COMMANDER_DECK_TYPES : QUICK_DECK_TYPES) if (matrixLoaded || !t.endsWith("_CARDGEN_DECK")) out.add(t);
        return out;
    }

    /** Checks a quick gauntlet's choices: the number of opponents and at least one offered deck type. */
    static void checkQuick(int opponents, List<String> chosen, List<String> offered) {
        if (opponents < MIN_OPPONENTS || opponents > MAX_OPPONENTS)
            throw new IllegalArgumentException("A gauntlet has " + MIN_OPPONENTS + " to " + MAX_OPPONENTS + " opponents.");
        if (chosen.isEmpty()) throw new IllegalArgumentException("Choose at least one kind of deck for the opponents.");
        for (String t : chosen) if (!offered.contains(t)) throw new IllegalArgumentException("Unknown kind of opponent deck: " + t + ".");
    }

    /** Checks a custom gauntlet's number of opponents, one deck chosen for each (NewGauntletScreen.createCustomGauntlet). */
    static void checkCustom(int opponents) {
        if (opponents < MIN_OPPONENTS || opponents > MAX_OPPONENTS)
            throw new IllegalArgumentException("A custom gauntlet has " + MIN_OPPONENTS + " to " + MAX_OPPONENTS + " opponents: choose a deck for each.");
    }

    /** A name with only letters, digits, '-', '_' and spaces kept, as Forge cleans a new gauntlet name (QuestUtil.cleanString). */
    static String cleanName(String in) {
        StringBuilder out = new StringBuilder();
        for (char c : in.toCharArray()) if (Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == ' ') out.append(c);
        return out.toString();
    }

    /**
     * A saved gauntlet's new name, as Forge's load screen checks it (LoadGauntletScreen.renameGauntlet):
     * cleaned, not empty, and no saved gauntlet's name in any case. Null when it is the same name.
     *
     * @param others the names of the saved gauntlets
     */
    static String renameTo(String old, String requested, List<String> others) {
        String name = cleanName(requested == null ? "" : requested).trim();
        if (name.equals(old)) return null;
        if (name.isEmpty()) throw new IllegalArgumentException("Give the gauntlet a name.");
        if (!safeName(name)) throw new IllegalArgumentException("A gauntlet can't be named " + name + ".");
        // Forge checks every saved gauntlet, this one too, so a change of case alone is refused.
        for (String o : others) if (o.equalsIgnoreCase(name))
            throw new IllegalArgumentException("There is already a gauntlet named " + o + ". Choose another name.");
        return name;
    }

    /** The first free name prefix + 1, 2, 3... among the gauntlet files there are (setDefaultGauntletName). */
    static String defaultName(String prefix, Set<String> fileNames) {
        int n = 1;
        while (fileNames.contains(prefix + n + SUFFIX_DATA)) n++;
        return prefix + n;
    }

    /** A gauntlet's name without Forge's prefix for contests (GauntletData.getDisplayName). */
    static String displayName(String name) {
        return name.startsWith(PREFIX_LOCKED) ? name.substring(PREFIX_LOCKED.length()) : name;
    }

    /** Whether a name is safe as a gauntlet file name in Forge's gauntlet folder. */
    static boolean safeName(String name) {
        return name != null && !name.isBlank() && name.length() <= 200 && !name.contains("/") && !name.contains("\\")
            && !name.startsWith(".") && !name.startsWith(PREFIX_LOCKED);
    }

    /** What the gauntlet does next, after a game. */
    enum Outcome {
        /** The round's match isn't over: its next game. */
        NEXT_GAME("nextGame"),
        /** The round is won and opponents are left: the next round. */
        NEXT_ROUND("nextRound"),
        /** The last round is won. */
        COMPLETE("complete"),
        /** A round's match is lost: the gauntlet is over. */
        FAILED("failed");

        final String code;
        Outcome(String code) { this.code = code; }
        /** Whether the gauntlet is over, and its save deleted (a quick gauntlet) or reset. */
        boolean ends() { return this == COMPLETE || this == FAILED; }
    }

    /**
     * After a game, as GauntletWinLoseController.showOutcome does it.
     *
     * @param completed the rounds completed before this game
     * @param record the round's record as Forge writes it, "won - lost"
     * @param deleteSave the save is deleted (a quick gauntlet that ended); otherwise an ended gauntlet is reset
     */
    record After(int completed, String record, Outcome outcome, boolean deleteSave) { }

    /**
     * @param gamesWon games of the round's match the player has won, this one included
     * @param playedBefore games of the match before this one (GameView.getNumPlayedGamesInMatch)
     */
    static After afterGame(String name, int completed, int rounds, int gamesWon, int playedBefore, boolean matchOver, boolean matchWon) {
        // Forge's record: wins, then the games played including this one less the wins.
        String record = gamesWon + " - " + (playedBefore - gamesWon + 1);
        if (!matchOver) return new After(completed, record, Outcome.NEXT_GAME, false);
        int done = completed + 1;
        Outcome o = !matchWon ? Outcome.FAILED : done == rounds ? Outcome.COMPLETE : Outcome.NEXT_ROUND;
        return new After(done, record, o, o.ends() && name.startsWith(PREFIX_QUICK));
    }

    /** A record "won - lost" as [won, lost], or null for none yet ("" or Forge's "Ongoing"). */
    static int[] parseRecord(String record) {
        if (record == null) return null;
        String[] parts = record.split("-");
        if (parts.length != 2) return null;
        try { return new int[]{Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim())}; }
        catch (NumberFormatException e) { return null; }
    }

    /** A gauntlet as the client sees it: its opponents in order, with each played round's record. */
    static JsonObject summary(String name, boolean commander, String deck, int completed, String timestamp, List<String> eventNames, List<String> records) {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("title", displayName(name));
        o.addProperty("kind", commander ? "commander" : "gauntlet");
        if (deck != null) o.addProperty("deck", deck);
        o.addProperty("completed", completed);
        o.addProperty("rounds", eventNames.size());
        if (timestamp != null) o.addProperty("timestamp", timestamp);
        JsonArray events = new JsonArray();
        for (int i = 0; i < eventNames.size(); i++) {
            JsonObject e = new JsonObject();
            e.addProperty("name", eventNames.get(i));
            int[] r = parseRecord(i < records.size() ? records.get(i) : null);
            if (r != null) { e.addProperty("won", r[0]); e.addProperty("lost", r[1]); }
            events.add(e);
        }
        o.add("events", events);
        return o;
    }
}
