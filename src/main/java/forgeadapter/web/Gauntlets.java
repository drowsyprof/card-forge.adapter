package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.deck.DeckType;
import forge.gamemodes.gauntlet.GauntletData;
import forge.gamemodes.gauntlet.GauntletIO;
import forge.gamemodes.gauntlet.GauntletUtil;
import forge.localinstance.properties.ForgeConstants;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Forge's gauntlets on disk, through Forge's own GauntletIO: the player's saved gauntlets in
 * Forge's gauntlet folder (so a gauntlet started here shows in Forge and Forge's here), Forge's
 * contests (the LOCKED_ files in res/defaults/gauntlet), and new gauntlets made as Forge's
 * new-gauntlet screen makes them (forge-gui-mobile NewGauntletScreen, GauntletUtil).
 */
final class Gauntlets {
    /** Forge's contests, read once: they are part of Forge's res folder. */
    private List<GauntletData> contests;

    /** The number of games in a gauntlet round's match: Forge's "matches per game" preference. */
    static int gamesPerMatch() {
        return FModel.getPreferences().getPrefInt(FPref.UI_MATCHES_PER_GAME);
    }

    /** The saved gauntlets, Forge's contests and the quick gauntlet's choices (the gauntlets message). */
    JsonObject listJson() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "gauntlets");
        JsonArray saved = new JsonArray();
        for (GauntletData gd : saved()) saved.add(summary(gd));
        m.add("saved", saved);
        JsonArray list = new JsonArray();
        for (GauntletData gd : contests()) list.add(summary(gd));
        m.add("contests", list);
        JsonObject types = new JsonObject();
        boolean matrix = FModel.isdeckGenMatrixLoaded();
        types.add("gauntlet", strings(GauntletProgress.deckTypes(false, matrix)));
        types.add("commander", strings(GauntletProgress.deckTypes(true, matrix)));
        m.add("deckTypes", types);
        m.addProperty("gamesPerMatch", gamesPerMatch());
        m.addProperty("minOpponents", GauntletProgress.MIN_OPPONENTS);
        m.addProperty("maxOpponents", GauntletProgress.MAX_OPPONENTS);
        return m;
    }

    static JsonObject summary(GauntletData gd) {
        List<String> names = new ArrayList<>(gd.getEventNames() == null ? List.of() : gd.getEventNames());
        // Forge leaves some event names blank (its random theme decks): the deck's own name stands in.
        List<Deck> decks = gd.getDecks() == null ? List.of() : gd.getDecks();
        for (int i = 0; i < names.size() && i < decks.size(); i++) {
            String n = names.get(i);
            if ((n == null || n.isBlank()) && decks.get(i) != null) names.set(i, decks.get(i).getName());
        }
        List<String> records = gd.getEventRecords() == null ? List.of() : gd.getEventRecords();
        return GauntletProgress.summary(gd.getName(), gd.isCommanderGauntlet(), gd.getUserDeck() == null ? null : gd.getUserDeck().getName(),
            gd.getCompleted(), gd.getTimestamp(), names, records);
    }

    private static JsonArray strings(List<String> list) {
        JsonArray a = new JsonArray();
        list.forEach(a::add);
        return a;
    }

    /** The player's saved gauntlets, by name, as Forge's load screen lists them. Forge deletes a file it can't read. */
    List<GauntletData> saved() {
        folder().mkdirs();
        File[] files = GauntletIO.getGauntletFilesUnlocked(null);
        List<GauntletData> out = new ArrayList<>();
        if (files != null) for (File f : files) {
            GauntletData gd = GauntletIO.loadGauntlet(f);
            if (gd != null && gd.getDecks() != null) out.add(gd);
        }
        out.sort(Comparator.comparing(gd -> gd.getName().toLowerCase()));
        return out;
    }

    synchronized List<GauntletData> contests() {
        if (contests == null) {
            List<GauntletData> out = new ArrayList<>();
            File[] files = GauntletIO.getGauntletFilesLocked();
            if (files != null) for (File f : files) {
                GauntletData gd = GauntletIO.loadGauntlet(f);
                if (gd != null && gd.getDecks() != null) out.add(gd);
            }
            out.sort(Comparator.comparing(gd -> gd.getName().toLowerCase()));
            contests = out;
        }
        return contests;
    }

    /** A saved gauntlet by name. */
    GauntletData load(String name) {
        if (!GauntletProgress.safeName(name)) throw new IllegalArgumentException("No saved gauntlet named " + name + ".");
        File f = GauntletIO.getGauntletFile(name);
        GauntletData gd = f.isFile() ? GauntletIO.loadGauntlet(f) : null;
        if (gd == null || gd.getDecks() == null) throw new IllegalArgumentException("No saved gauntlet named " + name + ".");
        if (gd.getCompleted() >= gd.getDecks().size()) throw new IllegalArgumentException(name + " has no rounds left to play.");
        return gd;
    }

    /** Deletes a saved gauntlet's file, as Forge's load screen's Delete does. */
    void delete(String name) {
        if (!GauntletProgress.safeName(name)) throw new IllegalArgumentException("No saved gauntlet named " + name + ".");
        File f = GauntletIO.getGauntletFile(name);
        if (!f.isFile()) throw new IllegalArgumentException("No saved gauntlet named " + name + ".");
        if (!f.delete()) throw new IllegalStateException("Could not delete " + f + ".");
    }

    /**
     * A quick gauntlet: the player's deck against opponents Forge picks or generates from the
     * chosen deck types (GauntletUtil.createQuickGauntlet or createCommanderGauntlet). Forge saves it.
     */
    GauntletData quick(Deck userDeck, int opponents, List<String> deckTypes, boolean commander) {
        GauntletProgress.checkQuick(opponents, deckTypes, GauntletProgress.deckTypes(commander, FModel.isdeckGenMatrixLoaded()));
        List<DeckType> types = new ArrayList<>();
        for (String t : deckTypes) types.add(DeckType.valueOf(t));
        folder().mkdirs();
        GauntletData gd = commander
            ? GauntletUtil.createCommanderGauntlet(userDeck, opponents, types, null)
            : GauntletUtil.createQuickGauntlet(userDeck, opponents, types, null);
        // Forge skips a deck type that found no deck (no Commander decks of the player's own, say).
        if (gd.getDecks().isEmpty()) {
            GauntletIO.getGauntletFile(gd).delete();
            throw new IllegalArgumentException("Forge found no opponent decks of those kinds.");
        }
        return gd;
    }

    /**
     * A custom gauntlet: the player's deck against the opponents' decks in order, one round each, as
     * Forge's custom gauntlet makes it (NewGauntletScreen.createCustomGauntlet, promptForAiDeck and
     * launchGauntlet): each round is named after its deck, and the save is named Custom_1, 2, 3...
     */
    GauntletData custom(Deck userDeck, List<Deck> opponents, boolean commander) {
        GauntletProgress.checkCustom(opponents.size());
        GauntletData gd = new GauntletData(commander);
        gd.setDecks(new ArrayList<>(opponents));
        List<String> names = new ArrayList<>();
        for (Deck d : opponents) names.add(d.getName());
        gd.setEventNames(names);
        gd.setUserDeck(userDeck);
        folder().mkdirs();
        gd.setName(GauntletProgress.defaultName(GauntletProgress.PREFIX_CUSTOM, fileNames()));
        gd.reset();
        return gd;
    }

    /**
     * Renames a saved gauntlet, as Forge's load screen does (LoadGauntletScreen.renameGauntlet,
     * GauntletData.rename). playing: the gauntlet being played, renamed in place when it is this one,
     * so its next save goes to the new name. Returns the new name.
     */
    String rename(String name, String requested, GauntletData playing) {
        if (!GauntletProgress.safeName(name) || !GauntletIO.getGauntletFile(name).isFile())
            throw new IllegalArgumentException("No saved gauntlet named " + name + ".");
        List<String> names = new ArrayList<>();
        for (GauntletData gd : saved()) names.add(gd.getName());
        String to = GauntletProgress.renameTo(name, requested, names);
        if (to == null) return name;
        GauntletData gd = playing != null && playing.getName().equals(name) ? playing : GauntletIO.loadGauntlet(GauntletIO.getGauntletFile(name));
        if (gd == null) throw new IllegalArgumentException("Could not read the gauntlet " + name + ".");
        gd.rename(to);
        if (!GauntletIO.getGauntletFile(to).isFile()) throw new IllegalStateException("Could not rename " + name + " to " + to + ".");
        return to;
    }

    /** A copy of one of Forge's contests to play with the player's deck (NewGauntletScreen.createGauntletContest). */
    GauntletData contest(String name, Deck userDeck) {
        GauntletData contest = null;
        for (GauntletData c : contests()) if (c.getName().equals(name) || c.getDisplayName().equals(name)) contest = c;
        if (contest == null) throw new IllegalArgumentException("Forge has no gauntlet contest named " + name + ".");
        GauntletData gd = new GauntletData();
        gd.setDecks(new ArrayList<>(contest.getDecks()));
        gd.setEventNames(new ArrayList<>(contest.getEventNames()));
        gd.setUserDeck(userDeck);
        folder().mkdirs();
        gd.setName(GauntletProgress.defaultName(contest.getDisplayName() + "_", fileNames()));
        // NewGauntletScreen.launchGauntlet: an unplayed record for each round, stamped and saved.
        gd.reset();
        return gd;
    }

    private static Set<String> fileNames() {
        Set<String> names = new HashSet<>();
        File[] files = GauntletIO.getGauntletFilesUnlocked(null);
        if (files != null) for (File f : files) names.add(f.getName());
        return names;
    }

    private static File folder() {
        return new File(ForgeConstants.GAUNTLET_DIR.userPrefLoc);
    }
}
