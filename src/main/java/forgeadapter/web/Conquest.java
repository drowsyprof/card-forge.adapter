package forgeadapter.web;

import forgeadapter.HeadlessGui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.StaticData;
import forge.card.CardEdition;
import forge.card.CardRarity;
import forge.card.ColorSet;
import forge.card.MagicColor;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckFormat;
import forge.deck.DeckSection;
import forge.game.GameType;
import forge.game.GameView;
import forge.gamemodes.planarconquest.ConquestAwardPool;
import forge.gamemodes.planarconquest.ConquestBattle;
import forge.gamemodes.planarconquest.ConquestChaosBattle;
import forge.gamemodes.planarconquest.ConquestCommander;
import forge.gamemodes.planarconquest.ConquestController;
import forge.gamemodes.planarconquest.ConquestData;
import forge.gamemodes.planarconquest.ConquestEvent;
import forge.gamemodes.planarconquest.ConquestLocation;
import forge.gamemodes.planarconquest.ConquestPlane;
import forge.gamemodes.planarconquest.ConquestPlaneData;
import forge.gamemodes.planarconquest.ConquestPreferences;
import forge.gamemodes.planarconquest.ConquestPreferences.CQPref;
import forge.gamemodes.planarconquest.ConquestRegion;
import forge.gamemodes.planarconquest.ConquestReward;
import forge.gamemodes.planarconquest.ConquestUtil;
import forge.gamemodes.planarconquest.IVConquestStats;
import forge.gui.UiCommand;
import forge.gui.interfaces.IButton;
import forge.gui.interfaces.IWinLoseView;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgeConstants;
import forge.localinstance.skin.FSkinProp;
import forge.model.FModel;
import forge.util.Aggregates;
import forge.util.FileUtil;
import forge.util.Localizer;
import forge.util.MyRandom;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Forge's Planar Conquest, on Forge's own model (FModel.getConquest(): ConquestController and its
 * ConquestData), so a conquest started here shows in Forge and the other way round: the saves are
 * Forge's, in its conquest saves folder. What Forge's mobile screens do on top of the model
 * (forge.screens.planarconquest: the map, the rewards after a battle, the Aether, the collection) is
 * done here, with the parts that need no Forge objects in ConquestRules.
 *
 * <p>Every method runs on the host's setup thread, one at a time: Forge's dialogs (the conquest's
 * name, the exile and retrieve confirmations) wait there for the browser's answer (SetupAsker).
 * Battles are Forge's: ConquestController.startBattle sets the game up with the event's variants, and
 * its showGameOutcome and finishEvent, the calls Forge's own ConquestWinLose makes, record the result.
 */
final class Conquest {
    /** What the host does for a battle: the table, the game, and a match's next game. */
    interface Table {
        /**
         * Starts a battle's game: Forge's startBattle, with this seat's view as the game's GUI, the
         * player's deck and the opponent's for the game record. ended gets the game's view after each
         * game, failed is told when the game could not start.
         */
        void startBattle(ConquestBattle battle, Deck mine, Deck theirs, Consumer<GameView> ended, Runnable failed);
        /** Starts the match's next game (a chaos battle is the best of three). */
        void continueMatch();
    }

    private final Table table;
    /** The battle Forge is playing (ConquestController's active battle), or null. */
    private ConquestBattle battle;
    /** Its win/lose buttons once its game is over and Forge has shown the outcome; null while it is played. */
    private WinLose view;
    /** A chaos battle the Chaos Wheel brought, waiting to be fought (Forge launches it straight away). */
    private boolean pendingChaos;

    Conquest(Table table) { this.table = table; }

    private static ConquestController controller() { return FModel.getConquest(); }

    /** The conquest being played, loading the one Forge last played (CQPref.CURRENT_CONQUEST) if none is. */
    private static ConquestData model() {
        ConquestData m = controller().getModel();
        if (m != null) return m;
        String current = FModel.getConquestPreferences().getPref(CQPref.CURRENT_CONQUEST);
        for (ConquestData d : saved()) {
            if (d.getName().equals(current)) { controller().setModel(d); return d; }
        }
        return null;
    }

    private static ConquestData need() {
        ConquestData m = model();
        if (m == null) throw new IllegalArgumentException("No conquest is open.");
        return m;
    }

    /** Forge's saved conquests: each folder of its conquest saves folder (LoadConquestScreen). */
    private static List<ConquestData> saved() {
        List<ConquestData> out = new ArrayList<>();
        File[] dirs = new File(ForgeConstants.CONQUEST_SAVE_DIR).listFiles();
        if (dirs == null) return out;
        for (File f : dirs) if (f.isDirectory()) {
            try { out.add(new ConquestData(f)); }
            catch (RuntimeException e) { System.err.println("Could not read the conquest in " + f + ": " + e); }
        }
        out.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return out;
    }

    /** Handles one conquest message; out is the asking seat. */
    void handle(String t, JsonObject m, Consumer<JsonObject> out) {
        try {
            switch (t) {
                case "conquests" -> out.accept(list());
                case "conquest" -> { settle(out); out.accept(state()); }
                case "loadConquest" -> { settle(out); load(str(m, "name")); out.accept(state()); }
                case "deleteConquest" -> { delete(str(m, "name")); out.accept(list()); }
                case "conquestPlanes" -> out.accept(planes());
                case "conquestStartCommanders" -> out.accept(startCommanders(str(m, "plane")));
                case "conquestStartPlaneswalkers" -> out.accept(startPlaneswalkers(str(m, "plane"), str(m, "commander"), str(m, "set")));
                case "newConquest" -> { settle(out); create(m, out); }
                case "conquestMove" -> { settle(out); out.accept(move(m)); }
                case "conquestBattle" -> battle(m, out);
                case "conquestEnd" -> end(str(m, "action"), out);
                case "conquestCommander" -> { settle(out); selectCommander(str(m, "name"), str(m, "set")); out.accept(state()); }
                case "conquestPlaneswalker" -> { settle(out); selectPlaneswalker(str(m, "name"), str(m, "set")); out.accept(state()); }
                case "conquestPlaneswalk" -> { settle(out); planeswalk(str(m, "plane")); out.accept(state()); out.accept(planes()); }
                case "conquestAether" -> out.accept(aether(m.has("filters") && m.get("filters").isJsonObject() ? m.getAsJsonObject("filters") : null, false));
                case "conquestPull" -> { settle(out); out.accept(aether(m.getAsJsonObject("filters"), true)); out.accept(state()); }
                case "conquestCollection" -> out.accept(collection());
                case "conquestExile", "conquestRetrieve" -> {
                    settle(out);
                    exileOrRetrieve(t.equals("conquestExile"), m.getAsJsonArray("cards"));
                    out.accept(collection());
                    out.accept(state());
                }
                case "conquestDeck" -> out.accept(deck(commander(str(m, "commander"), str(m, "set"))));
                case "saveConquestDeck" -> {
                    ConquestCommander c = commander(str(m, "commander"), str(m, "set"));
                    saveDeck(c, m.getAsJsonArray("main"));
                    out.accept(deck(c));
                    out.accept(state());
                }
                case "conquestStats" -> out.accept(stats());
                default -> { }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            out.accept(WebHost.errorMessage(e.getMessage(), "conquestFailed"));
        }
    }

    // ---------- Saves ----------

    private static JsonObject list() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquests");
        JsonArray arr = new JsonArray();
        String current = FModel.getConquestPreferences().getPref(CQPref.CURRENT_CONQUEST);
        for (ConquestData d : saved()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", d.getName());
            o.addProperty("progress", d.getProgress());
            o.addProperty("cards", d.getUnlockedCardCount());
            o.addProperty("shards", d.getAEtherShards());
            try {
                o.addProperty("plane", label(d.getCurrentPlane().getName()));
                o.add("commander", card(d.getSelectedCommander().getCard()));
                o.add("planeswalker", card(d.getPlaneswalker()));
            } catch (RuntimeException e) { /* an unreadable save still lists */ }
            if (d.getName().equals(current)) o.addProperty("current", true);
            arr.add(o);
        }
        m.add("conquests", arr);
        return m;
    }

    /** Opens a saved conquest, as LoadConquestScreen.changeConquest does. */
    private static void load(String name) {
        for (ConquestData d : saved()) {
            if (d.getName().equals(name)) {
                FModel.getConquestPreferences().setPref(CQPref.CURRENT_CONQUEST, d.getName());
                FModel.getConquestPreferences().save();
                controller().setModel(d);
                return;
            }
        }
        throw new IllegalArgumentException("There is no conquest named " + name + ".");
    }

    /** Deletes a saved conquest's folder, as LoadConquestScreen.deleteConquest does. */
    private void delete(String name) {
        for (ConquestData d : saved()) {
            if (!d.getName().equals(name)) continue;
            ConquestData open = controller().getModel();
            if (open != null && open.getDirectory().equals(d.getDirectory())) {
                if (battle != null) throw new IllegalStateException("Finish the battle first.");
                controller().setModel(null);
            }
            FileUtil.deleteDirectory(d.getDirectory());
            return;
        }
        throw new IllegalArgumentException("There is no conquest named " + name + ".");
    }

    // ---------- A new conquest (NewConquestScreen) ----------

    /** The planes a planeswalker can reach (ConquestPlaneSelector): for a new conquest's first plane, and for planeswalking. */
    private static JsonObject planes() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestPlanes");
        ConquestData model = controller().getModel();
        JsonArray arr = new JsonArray();
        for (ConquestPlane p : FModel.getPlanes()) {
            if (p.isUnreachable()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", p.getName());
            o.addProperty("label", label(p.getName()));
            o.addProperty("description", p.getDescription() == null ? "" : p.getDescription().replace("\\n", "\n"));
            JsonArray art = new JsonArray();
            for (PaperCard c : p.getPlaneCards()) { art.add(card(c)); if (art.size() >= 6) break; }
            o.add("art", art);
            if (model != null) {
                o.addProperty("unlocked", model.isPlaneUnlocked(p));
                if (p == model.getCurrentPlane()) o.addProperty("current", true);
            }
            arr.add(o);
        }
        m.add("planes", arr);
        if (model != null) {
            m.addProperty("emblems", model.getPlaneswalkEmblems());
            m.addProperty("unlockCost", unlockCost(model));
        }
        return m;
    }

    private static int unlockCost(ConquestData model) {
        ConquestPreferences prefs = FModel.getConquestPreferences();
        return ConquestRules.unlockCost(prefs.getPrefInt(CQPref.PLANESWALK_FIRST_UNLOCK), prefs.getPrefInt(CQPref.PLANESWALK_UNLOCK_INCREASE), model.getUnlockedPlaneCount());
    }

    private static ConquestPlane reachable(String name) {
        ConquestPlane p = name == null ? null : FModel.getPlanes().get(name);
        if (p == null || p.isUnreachable()) throw new IllegalArgumentException("There is no plane to reach named " + name + ".");
        return p;
    }

    /** The commanders a new conquest can start with on a plane: the plane's commanders (SelectStartingCommanderStep). */
    private static JsonObject startCommanders(String plane) {
        ConquestPlane p = reachable(plane);
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestStartCommanders");
        m.addProperty("plane", p.getName());
        JsonArray arr = new JsonArray();
        for (PaperCard c : p.getCommanders()) arr.add(card(c));
        m.add("cards", arr);
        return m;
    }

    private static PaperCard startCommander(ConquestPlane p, String name, String set) {
        PaperCard any = null;
        for (PaperCard c : p.getCommanders()) {
            if (!c.getName().equals(name)) continue;
            if (set == null || c.getEdition().equals(set)) return c;
            any = c;
        }
        if (any == null) throw new IllegalArgumentException(name + " isn't one of " + label(p.getName()) + "'s commanders.");
        return any;
    }

    /**
     * The starting planeswalkers for a commander: Forge's choice, those within its colour identity
     * (ConquestUtil.getStartingPlaneswalkerOptions; a plane that ignores Forge's excluded sets offers
     * their planeswalkers too).
     */
    private static JsonObject startPlaneswalkers(String plane, String commander, String set) {
        ConquestPlane p = reachable(plane);
        PaperCard c = startCommander(p, commander, set);
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestStartPlaneswalkers");
        m.addProperty("commander", c.getName());
        JsonArray arr = new JsonArray();
        List<PaperCard> list = new ArrayList<>();
        for (PaperCard pw : ConquestUtil.getStartingPlaneswalkerOptions(c, p)) list.add(pw);
        list.sort((a, b) -> a.getName().compareTo(b.getName()));
        for (PaperCard pw : list) arr.add(card(pw));
        m.add("cards", arr);
        return m;
    }

    /**
     * Starts a new conquest as NewConquestScreen.newConquest does: Forge asks for its name, then makes
     * it with the chosen plane, commander (and its generated deck) and planeswalker, and makes it the
     * current conquest.
     */
    private void create(JsonObject m, Consumer<JsonObject> out) {
        ConquestPlane plane = reachable(str(m, "plane"));
        PaperCard commander = startCommander(plane, str(m, "commander"), str(m, "commanderSet"));
        String pwName = str(m, "planeswalker"), pwSet = str(m, "planeswalkerSet");
        PaperCard planeswalker = null;
        for (PaperCard pw : ConquestUtil.getStartingPlaneswalkerOptions(commander, plane)) {
            if (pw.getName().equals(pwName) && (pwSet == null || planeswalker == null)) planeswalker = pw;
        }
        if (planeswalker == null) throw new IllegalArgumentException(pwName + " can't start a conquest with " + commander.getName() + ".");
        String name = ConquestUtil.promptForName();
        if (name == null) { out.accept(WebHost.errorMessage("The new conquest was cancelled.", "setupCancelled")); return; }
        if (new File(ForgeConstants.CONQUEST_SAVE_DIR, name.replace(' ', '_')).exists()) {
            throw new IllegalArgumentException("A conquest named " + name + " already exists.");
        }
        ConquestController qc = controller();
        qc.setModel(new ConquestData(name, plane, planeswalker, commander));
        qc.getDecks().add(qc.getModel().getCommanders().iterator().next().getDeck()); // keeps the starting deck
        qc.getModel().saveData();
        FModel.getConquestPreferences().setPref(CQPref.CURRENT_CONQUEST, name);
        FModel.getConquestPreferences().save();
        pendingChaos = false;
        JsonObject s = state();
        s.addProperty("new", true);
        out.accept(s);
    }

    // ---------- The map (ConquestMultiverseScreen) ----------

    /** The open conquest: the planeswalker, its plane's map, the commanders. {none: true} when there is none. */
    JsonObject state() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquest");
        m.addProperty("key", "conquest");
        ConquestData model = model();
        if (model == null) { m.addProperty("none", true); return m; }
        m.addProperty("name", model.getName());
        m.addProperty("shards", model.getAEtherShards());
        m.addProperty("emblems", model.getPlaneswalkEmblems());
        m.addProperty("progress", model.getProgress());
        m.add("planeswalker", card(model.getPlaneswalker()));
        ConquestPlane plane = model.getCurrentPlane();
        ConquestPlaneData data = model.getCurrentPlaneData();
        ConquestRules.Grid grid = grid(plane);
        JsonObject p = new JsonObject();
        p.addProperty("name", plane.getName());
        p.addProperty("label", label(plane.getName()));
        p.addProperty("rows", grid.rows());
        p.addProperty("cols", grid.cols());
        JsonArray regions = new JsonArray();
        for (ConquestRegion r : plane.getRegions()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", r.getName());
            o.addProperty("colors", letters(r.getColorSet()));
            PaperCard art = regionArt(r);
            if (art != null) o.add("art", card(art));
            regions.add(o);
        }
        p.add("regions", regions);
        m.add("plane", p);
        ConquestLocation here = model.getCurrentLocation();
        JsonObject loc = new JsonObject();
        loc.addProperty("region", here.getRegionIndex());
        loc.addProperty("row", here.getRow());
        loc.addProperty("col", here.getCol());
        m.add("location", loc);
        boolean[] conquered = new boolean[grid.events()];
        for (int i = 0; i < grid.regions(); i++)
            for (int r = 0; r < grid.rows(); r++)
                for (int c = 0; c < grid.cols(); c++) conquered[grid.index(i, r, c)] = data.hasConquered(i, r, c);
        JsonArray events = new JsonArray();
        for (int i = 0; i < grid.regions(); i++) {
            for (int r = 0; r < grid.rows(); r++) {
                for (int c = 0; c < grid.cols(); c++) {
                    ConquestEvent e = plane.getEvent(new ConquestLocation(plane, i, r, c));
                    JsonObject o = new JsonObject();
                    o.addProperty("region", i);
                    o.addProperty("row", r);
                    o.addProperty("col", c);
                    o.addProperty("name", e.getName());
                    if (e.getDescription() != null) o.addProperty("description", e.getDescription());
                    o.addProperty("opponent", e.getOpponentName());
                    JsonArray variants = new JsonArray();
                    for (GameType v : e.getVariants()) variants.add(v.name().toLowerCase());
                    o.add("variants", variants);
                    try { PaperCard a = e.getAvatarCard(); if (a != null) o.add("avatar", card(a)); }
                    catch (RuntimeException ex) { /* no avatar */ }
                    o.addProperty("status", grid.status(conquered, i, r, c));
                    ConquestEvent.ConquestEventRecord rec = data.getEventRecord(i, r, c);
                    o.addProperty("tier", rec == null ? -1 : rec.getHighestConqueredTier());
                    o.addProperty("wins", rec == null ? 0 : rec.getTotalWins());
                    o.addProperty("losses", rec == null ? 0 : rec.getTotalLosses());
                    events.add(o);
                }
            }
        }
        m.add("events", events);
        JsonArray commanders = new JsonArray();
        ConquestCommander selected = model.getSelectedCommander();
        for (ConquestCommander c : model.getCommanders()) {
            JsonObject o = new JsonObject();
            o.add("card", card(c.getCard()));
            o.addProperty("origin", c.getOrigin());
            o.addProperty("wins", c.getRecord().getWins());
            o.addProperty("losses", c.getRecord().getLosses());
            String problem = DeckFormat.PlanarConquest.getDeckConformanceProblem(c.getDeck());
            if (problem != null) o.addProperty("problem", problem);
            o.addProperty("deck", c.getDeck().getMain().countAll());
            if (c == selected) o.addProperty("selected", true);
            commanders.add(o);
        }
        m.add("commanders", commanders);
        JsonArray walkers = new JsonArray();
        for (PaperCard pw : model.getSortedPlaneswalkers()) {
            JsonObject o = card(pw);
            if (pw == model.getPlaneswalker()) o.addProperty("selected", true);
            walkers.add(o);
        }
        m.add("planeswalkers", walkers);
        JsonObject chaos = new JsonObject();
        chaos.addProperty("wins", model.getChaosBattleRecord().getWins());
        chaos.addProperty("losses", model.getChaosBattleRecord().getLosses());
        chaos.addProperty("pending", pendingChaos);
        m.add("chaos", chaos);
        if (battle != null) {
            JsonObject b = new JsonObject();
            b.addProperty("event", battle.getEventName());
            b.addProperty("opponent", battle.getOpponentName());
            b.addProperty("chaos", battle instanceof ConquestChaosBattle);
            b.addProperty("over", view != null);
            m.add("battle", b);
        }
        m.add("stats", statLines(model, plane));
        return m;
    }

    private static ConquestRules.Grid grid(ConquestPlane p) {
        return new ConquestRules.Grid(p.getRegions().size(), p.getRowsPerRegion(), p.getCols());
    }

    /**
     * The card a region's art is from, as Forge picks it: ConquestRegion.getArt finds the card and
     * asks the GUI for its picture, and HeadlessGui answers with the card. The client shows the
     * card's front face, also when Forge would pick the back face.
     */
    private static PaperCard regionArt(ConquestRegion r) {
        try {
            return r.getArt() instanceof HeadlessGui.CardArt a ? a.card() : null;
        } catch (RuntimeException e) {
            return null; // a region whose art card isn't in Forge's database
        }
    }

    /**
     * Moves the planeswalker as the map does when a square is tapped (PlaneGrid.tap and its
     * MoveAnimation): along Forge's path through conquered squares, closing the way to a secret plane
     * the last square opened, and saving the new location.
     */
    private JsonObject move(JsonObject m) {
        if (battle != null) throw new IllegalStateException("Finish the battle first.");
        ConquestData model = need();
        ConquestPlane plane = model.getCurrentPlane();
        int region = m.get("region").getAsInt(), row = m.get("row").getAsInt(), col = m.get("col").getAsInt();
        if (!grid(plane).contains(region, row, col)) throw new IllegalArgumentException("That square isn't on the plane.");
        ConquestLocation dest = new ConquestLocation(plane, region, row, col);
        JsonArray steps = new JsonArray();
        if (!model.getCurrentLocation().equals(dest)) {
            List<ConquestLocation> path = model.getPath(dest);
            if (path == null) throw new IllegalArgumentException("The planeswalker can't reach that square yet.");
            String secret = model.getCurrentLocation().getEvent().getTemporaryUnlock();
            if (secret != null) ConquestUtil.setPlaneTemporarilyAccessible(secret, false);
            model.setCurrentLocation(path.get(path.size() - 1));
            model.saveData();
            for (ConquestLocation l : path) {
                JsonObject o = new JsonObject();
                o.addProperty("region", l.getRegionIndex());
                o.addProperty("row", l.getRow());
                o.addProperty("col", l.getCol());
                steps.add(o);
            }
        }
        JsonObject s = state();
        s.add("path", steps);
        return s;
    }

    /** Planeswalks to an unlocked plane, or unlocks one for planeswalk emblems (ConquestPlaneswalkScreen). */
    private void planeswalk(String name) {
        if (battle != null) throw new IllegalStateException("Finish the battle first.");
        ConquestData model = need();
        ConquestPlane p = reachable(name);
        if (p == model.getCurrentPlane()) return;
        if (model.isPlaneUnlocked(p)) {
            model.planeswalkTo(p);
            model.saveData();
            return;
        }
        int cost = unlockCost(model);
        if (!model.spendPlaneswalkEmblems(cost)) {
            throw new IllegalArgumentException("Unlocking " + label(p.getName()) + " takes " + cost + " planeswalk emblems; you have " + model.getPlaneswalkEmblems() + ".");
        }
        model.unlockPlane(p);
        model.saveData();
    }

    // ---------- Battles ----------

    /**
     * Battles the event at the planeswalker's square (ConquestMultiverseScreen.launchEvent), or the
     * chaos battle the Chaos Wheel brought (launchChaosBattle). Forge's ConquestController starts it.
     */
    private void battle(JsonObject m, Consumer<JsonObject> out) {
        boolean chaos = m.has("chaos") && m.get("chaos").getAsBoolean();
        if (battle != null && view == null) throw new IllegalStateException("A battle is being played. Go back to it, or end its game first.");
        settle(out);
        ConquestData model = need();
        String problem = DeckFormat.PlanarConquest.getDeckConformanceProblem(model.getSelectedCommander().getDeck());
        if (problem != null) {
            throw new IllegalArgumentException(Localizer.getInstance().getMessage("lblCantSelectDeckBecause", model.getSelectedCommander().getName(), problem));
        }
        ConquestBattle b;
        if (chaos) {
            if (!pendingChaos) throw new IllegalArgumentException("No chaos battle is waiting.");
            b = new ConquestChaosBattle();
            pendingChaos = false;
        } else {
            ConquestLocation loc = model.getCurrentLocation();
            b = loc.getEvent().createBattle(loc, 0);
        }
        start(b, model, out);
    }

    private void start(ConquestBattle b, ConquestData model, Consumer<JsonObject> out) {
        Deck theirs = b.getOpponentDeck();
        battle = b;
        view = null;
        table.startBattle(b, model.getSelectedCommander().getDeck(), theirs,
            gv -> gameEnded(b, gv, out),
            () -> { if (battle == b) { battle = null; } out.accept(state()); });
    }

    /**
     * A battle's game is over: Forge's conquest result handling, as its ConquestWinLose shows the
     * rewards (ConquestController.showGameOutcome: the win or loss recorded, a secret plane opened).
     * The seat gets the buttons Forge's win/lose screen would show.
     */
    private void gameEnded(ConquestBattle b, GameView gv, Consumer<JsonObject> out) {
        if (battle != b || gv == null) return;
        WinLose v = new WinLose();
        try { controller().showGameOutcome(gv, v); }
        catch (RuntimeException e) { System.err.println("Forge could not record the battle's outcome: " + e); }
        view = v;
        out.accept(result(b, gv, v));
        out.accept(state());
    }

    private static JsonObject result(ConquestBattle b, GameView gv, WinLose v) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestResult");
        m.addProperty("key", "conquestResult");
        boolean won = false, over = true;
        try { over = gv.isMatchOver(); } catch (RuntimeException e) { /* a single game */ }
        try { won = over ? b.wasConquered() : gv.isWinner(forge.player.GamePlayerUtil.getGuiPlayer()); } catch (RuntimeException e) { /* a loss */ }
        m.addProperty("won", won);
        m.addProperty("matchOver", over);
        m.addProperty("chaos", b instanceof ConquestChaosBattle);
        m.addProperty("event", b.getEventName());
        JsonArray actions = new JsonArray();
        if (v.cont.isVisible()) actions.add(action("continue", v.cont.getText()));
        if (v.restart.isVisible()) actions.add(action("retry", v.restart.getText()));
        actions.add(action("quit", v.quit.getText()));
        m.add("actions", actions);
        return m;
    }

    private static JsonObject action(String code, String label) {
        JsonObject o = new JsonObject();
        o.addProperty("code", code);
        o.addProperty("label", label == null ? "" : label);
        return o;
    }

    /**
     * A button of Forge's win/lose screen: continue a chaos battle's match, retry a lost event
     * (Forge restarts the match; here the event is battled again), or quit back to the map, which
     * gives the rewards.
     */
    private void end(String action, Consumer<JsonObject> out) {
        ConquestBattle b = battle;
        WinLose v = view;
        if (b == null || v == null) { out.accept(state()); return; }
        switch (action == null ? "quit" : action) {
            case "continue" -> {
                if (!v.cont.isVisible()) throw new IllegalArgumentException("The match is over.");
                view = null;
                table.continueMatch();
            }
            case "retry" -> {
                if (!v.restart.isVisible()) throw new IllegalArgumentException("There is nothing to retry.");
                settle(out);
                ConquestData model = need();
                start(b.getLocation().getEvent().createBattle(b.getLocation(), b.getTier()), model, out);
            }
            default -> { settle(out); out.accept(state()); }
        }
    }

    /**
     * Ends a battle whose game is over, as quitting Forge's win/lose screen does
     * (ConquestController.finishEvent), then gives what the map screen gives when it opens again
     * (ConquestMultiverseScreen.onActivate). A battle still being played is left alone.
     */
    private void settle(Consumer<JsonObject> out) {
        ConquestBattle b = battle;
        WinLose v = view;
        if (b == null || v == null) return;
        controller().finishEvent(v);
        battle = null;
        view = null;
       
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestRewards");
        m.addProperty("event", b.getEventName());
        m.add("steps", rewards(b));
        out.accept(m);
        JsonObject clear = new JsonObject();
        clear.addProperty("type", "conquestResult");
        clear.addProperty("key", "conquestResult");
        clear.addProperty("done", true);
        out.accept(clear);
    }

    /** The rewards for a battle won, each a step the client shows in turn (ConquestRules.afterBattle). */
    private JsonArray rewards(ConquestBattle b) {
        JsonArray steps = new JsonArray();
        if (!b.wasConquered()) return steps;
        ConquestData model = need();
        boolean chaos = b instanceof ConquestChaosBattle;
        boolean first = false;
        if (!chaos) {
            ConquestEvent.ConquestEventRecord rec = model.getCurrentPlaneData().getEventRecord(b.getLocation());
            first = rec != null && rec.getWins(b.getTier()) == 1 && rec.getHighestConqueredTier() == b.getTier();
        }
        ConquestPreferences prefs = FModel.getConquestPreferences();
        for (String step : ConquestRules.afterBattle(true, chaos, first)) {
            switch (step) {
                case "chaosBoosters" -> boosters(((ConquestChaosBattle) b).getAwardPool(), 3, steps);
                case "badge" -> {
                    int emblems = prefs.getPrefInt(CQPref.PLANESWALK_CONQUER_EMBLEMS);
                    model.rewardPlaneswalkEmblems(emblems);
                    JsonObject o = step("badge");
                    o.addProperty("tier", b.getTier());
                    o.addProperty("emblems", emblems);
                    steps.add(o);
                }
                case "commander" -> {
                    ConquestReward r = controller().awardRegionCommander(b.getLocation());
                    model.saveData();
                    if (r != null) {
                        JsonObject o = step("commander");
                        o.addProperty("region", b.getLocation().getRegion().getName());
                        o.add("card", card(r.getCard()));
                        if (r.isDuplicate()) o.addProperty("shards", r.getReplacementShards());
                        steps.add(o);
                    }
                }
                case "wheel" -> {
                    float rotation = ConquestRules.spinWheel(MyRandom.getRandom());
                    ConquestEvent.ChaosWheelOutcome outcome = ConquestEvent.ChaosWheelOutcome.getWheelOutcome(rotation);
                    JsonObject o = step("wheel");
                    o.addProperty("outcome", outcome.name().toLowerCase());
                    o.addProperty("rotation", rotation);
                    steps.add(o);
                    boolean all = model.getUnlockedPlaneCount() == model.getAccessiblePlaneCount();
                    for (String give : ConquestRules.wheelGives(outcome.name(), all)) wheel(give, model, prefs, steps);
                }
                default -> { }
            }
        }
        model.saveData();
        return steps;
    }

    private void wheel(String give, ConquestData model, ConquestPreferences prefs, JsonArray steps) {
        switch (give) {
            case "booster" -> boosters(model.getCurrentPlane().getAwardPool(), 1, steps);
            case "booster2" -> boosters(model.getCurrentPlane().getAwardPool(), 2, steps);
            case "shards", "shards2" -> {
                int n = prefs.getPrefInt(CQPref.AETHER_WHEEL_SHARDS) * (give.equals("shards2") ? 2 : 1);
                model.rewardAEtherShards(n);
                model.saveData();
                JsonObject o = step("shards");
                o.addProperty("amount", n);
                steps.add(o);
            }
            case "emblems" -> {
                int n = prefs.getPrefInt(CQPref.PLANESWALK_WHEEL_EMBLEMS);
                model.rewardPlaneswalkEmblems(n);
                model.saveData();
                JsonObject o = step("emblems");
                o.addProperty("amount", n);
                steps.add(o);
            }
            case "allPlanes" -> steps.add(step("allPlanes"));
            case "chaos" -> { pendingChaos = true; steps.add(step("chaos")); }
            default -> { }
        }
    }

    /** Boosters as AwardBoosterHelper gives them: each a step, then the shards for duplicates. */
    private static void boosters(ConquestAwardPool pool, int count, JsonArray steps) {
        ConquestData model = need();
        int before = model.getAEtherShards();
        for (int n = 1; n <= count; n++) {
            List<ConquestReward> rewards = controller().awardBooster(pool);
            JsonObject o = step("booster");
            o.addProperty("n", n);
            o.addProperty("of", count);
            JsonArray cards = new JsonArray();
            for (ConquestReward r : rewards) {
                JsonObject c = card(r.getCard());
                if (r.isDuplicate()) c.addProperty("shards", r.getReplacementShards());
                cards.add(c);
            }
            o.add("cards", cards);
            steps.add(o);
        }
        int got = model.getAEtherShards() - before;
        if (got > 0) {
            JsonObject o = step("shards");
            o.addProperty("amount", got);
            o.addProperty("duplicates", true);
            steps.add(o);
        }
        model.saveData();
    }

    private static JsonObject step(String kind) {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind);
        return o;
    }

    // ---------- Commanders and planeswalkers ----------

    private static ConquestCommander commander(String name, String set) {
        ConquestCommander any = null;
        for (ConquestCommander c : need().getCommanders()) {
            if (!c.getName().equals(name)) continue;
            if (set == null || c.getCard().getEdition().equals(set)) return c;
            any = c;
        }
        if (any == null) throw new IllegalArgumentException("You have no commander named " + name + ".");
        return any;
    }

    /** Chooses the commander to battle with, refusing one whose deck Forge finds unfit (ConquestCommandersScreen.onClose). */
    private void selectCommander(String name, String set) {
        if (battle != null) throw new IllegalStateException("Finish the battle first.");
        ConquestData model = need();
        ConquestCommander c = commander(name, set);
        String problem = DeckFormat.PlanarConquest.getDeckConformanceProblem(c.getDeck());
        if (problem != null) throw new IllegalArgumentException(Localizer.getInstance().getMessage("lblCantSelectDeckBecause", c.getName(), problem));
        if (model.getSelectedCommander() != c) { model.setSelectedCommander(c); model.saveData(); }
    }

    /** Chooses the planeswalker (ConquestPlaneswalkersScreen.onClose). */
    private static void selectPlaneswalker(String name, String set) {
        ConquestData model = need();
        PaperCard any = null;
        for (PaperCard pw : model.getSortedPlaneswalkers()) {
            if (!pw.getName().equals(name)) continue;
            if (set == null || pw.getEdition().equals(set)) { any = pw; break; }
            if (any == null) any = pw;
        }
        if (any == null) throw new IllegalArgumentException("You have no planeswalker named " + name + ".");
        if (model.getPlaneswalker() != any) { model.setPlaneswalker(any); model.saveData(); }
    }

    // ---------- The Aether (ConquestAEtherScreen) ----------

    /**
     * The Aether: the plane's cards not yet unlocked (no basic lands), filtered by colour, type,
     * rarity and mana value, and the shards a pull costs; with pull, a card pulled as
     * pullFromTheAEther does: a rarity from the filter's odds, lowered while none of it is left.
     */
    private static JsonObject aether(JsonObject filters, boolean pull) {
        ConquestData model = need();
        ConquestPlane plane = model.getCurrentPlane();
        ConquestCommander commander = model.getSelectedCommander();
        ColorSet colors = filters != null && filters.has("colors") ? colorsOf(filters.get("colors").getAsString()) : commander.getCard().getRules().getColorIdentity();
        ConquestUtil.TypeFilter type = pick(ConquestUtil.TypeFilter.class, filters, "type", ConquestUtil.TypeFilter.CREATURE);
        ConquestUtil.RarityFilter rarity = pick(ConquestUtil.RarityFilter.class, filters, "rarity", ConquestUtil.RarityFilter.COMMON);
        ConquestUtil.CMCFilter cmc = pick(ConquestUtil.CMCFilter.class, filters, "cmc", ConquestUtil.CMCFilter.CMC_LOW_MID);
        Set<PaperCard> pool = new HashSet<>(), filtered = new HashSet<>(), strict = new HashSet<>();
        for (PaperCard card : plane.getCardPool().getAllCards()) {
            if (!model.hasUnlockedCard(card) && !card.getRules().getType().isBasicLand()) pool.add(card);
        }
        CardRarity selected = rarity.getRarity();
        ColorSet identity = commander.getCard().getRules().getColorIdentity();
        for (PaperCard card : pool) {
            if (card.getRules().getColorIdentity().hasNoColorsExcept(colors) && type.test(card) && rarity.test(card) && cmc.test(card)) {
                filtered.add(card);
                if (selected == card.getRarity()) strict.add(card);
            } else if (card.getRarity() == CardRarity.BasicLand && !card.isVeryBasicLand() && !card.getName().equals("Wastes")
                    && !MagicColor.Constant.SNOW_LANDS.contains(card.getName()) && selected == CardRarity.Common
                    && cmc == ConquestUtil.CMCFilter.CMC_LOW && card.getRules().getColorIdentity().hasNoColorsExcept(identity)) {
                filtered.add(card);
            }
        }
        int cost = filtered.isEmpty() ? 0 : ConquestUtil.getShardValue(selected, CQPref.AETHER_BASE_PULL_COST);
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestAether");
        if (pull) {
            if (filtered.isEmpty() || strict.isEmpty()) throw new IllegalArgumentException("Nothing in the Aether fits these filters.");
            if (model.getAEtherShards() < cost) throw new IllegalArgumentException("A pull costs " + cost + " shards; you have " + model.getAEtherShards() + ".");
            CardRarity rolled = rarity.getRarity(MyRandom.getRandom().nextDouble());
            List<PaperCard> from = new ArrayList<>();
            for (String code : ConquestRules.pullRarities(rolled.name(), selected.name())) {
                CardRarity r = CardRarity.valueOf(code);
                for (PaperCard c : filtered) {
                    if (r == c.getRarity() || (r == CardRarity.Rare && c.getRarity() == CardRarity.Special)
                            || (r == CardRarity.Common && c.getRarity() == CardRarity.BasicLand)) from.add(c);
                }
                if (!from.isEmpty()) break;
            }
            PaperCard got = Aggregates.random(from);
            if (got == null) throw new IllegalArgumentException("Nothing in the Aether fits these filters.");
            pool.remove(got); filtered.remove(got); strict.remove(got);
            model.spendAEtherShards(cost);
            model.unlockCard(got);
            model.saveData();
            m.add("pulled", card(got));
            m.addProperty("spent", cost);
            if (filtered.isEmpty()) cost = 0;
        }
        JsonObject f = new JsonObject();
        f.addProperty("colors", letters(colors));
        f.addProperty("type", type.name());
        f.addProperty("rarity", rarity.name());
        f.addProperty("cmc", cmc.name());
        m.add("filters", f);
        JsonObject options = new JsonObject();
        options.add("type", options(ConquestUtil.TypeFilter.values()));
        options.add("rarity", options(ConquestUtil.RarityFilter.values()));
        options.add("cmc", options(ConquestUtil.CMCFilter.values()));
        m.add("options", options);
        m.addProperty("cost", cost);
        m.addProperty("strict", strict.size());
        m.addProperty("filtered", filtered.size());
        m.addProperty("pool", pool.size());
        m.addProperty("shards", model.getAEtherShards());
        return m;
    }

    private static <E extends Enum<E>> E pick(Class<E> type, JsonObject filters, String key, E fallback) {
        if (filters == null || !filters.has(key)) return fallback;
        try { return Enum.valueOf(type, filters.get(key).getAsString()); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Unknown " + key + " filter: " + filters.get(key).getAsString()); }
    }

    private static JsonArray options(Enum<?>[] values) {
        JsonArray a = new JsonArray();
        for (Enum<?> v : values) {
            JsonObject o = new JsonObject();
            o.addProperty("code", v.name());
            o.addProperty("label", v.toString());
            a.add(o);
        }
        return a;
    }

    // ---------- The collection (ConquestCollectionScreen) ----------

    /** The unlocked cards and the exiled ones, each with the shards exiling it gives or retrieving it costs. */
    private static JsonObject collection() {
        ConquestData model = need();
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestCollection");
        JsonArray cards = new JsonArray();
        List<PaperCard> all = new ArrayList<>();
        model.getUnlockedCards().forEach(all::add);
        all.sort((a, b) -> a.getName().compareTo(b.getName()));
        for (PaperCard c : all) {
            JsonObject o = card(c);
            boolean exiled = model.isInExile(c);
            if (exiled) {
                o.addProperty("exiled", true);
                o.addProperty("cost", ConquestUtil.getShardValue(c, CQPref.AETHER_BASE_RETRIEVE_COST));
            } else {
                o.addProperty("value", ConquestUtil.getShardValue(c, CQPref.AETHER_BASE_EXILE_VALUE));
            }
            cards.add(o);
        }
        m.add("cards", cards);
        m.addProperty("shards", model.getAEtherShards());
        ConquestPreferences prefs = FModel.getConquestPreferences();
        double base = prefs.getPrefInt(CQPref.AETHER_BASE_DUPLICATE_VALUE);
        m.addProperty("info", Localizer.getInstance().getMessage("lblExileRetrieveProportion",
            Math.round(100 * prefs.getPrefInt(CQPref.AETHER_BASE_EXILE_VALUE) / base), Math.round(100 * prefs.getPrefInt(CQPref.AETHER_BASE_RETRIEVE_COST) / base)));
        return m;
    }

    /** Exiles cards for shards, or retrieves them for shards, with Forge's own checks and confirmation (ConquestData.exileCards and retrieveCardsFromExile). */
    private void exileOrRetrieve(boolean exile, JsonArray list) {
        if (battle != null) throw new IllegalStateException("Finish the battle first.");
        ConquestData model = need();
        List<PaperCard> cards = new ArrayList<>();
        for (JsonElement e : list) {
            JsonObject o = e.getAsJsonObject();
            PaperCard found = null;
            for (PaperCard c : model.getUnlockedCards()) {
                if (c.getName().equals(str(o, "name")) && (!o.has("set") || c.getEdition().equals(str(o, "set")))
                        && (!o.has("art") || c.getArtIndex() == o.get("art").getAsInt())) { found = c; break; }
            }
            if (found == null) throw new IllegalArgumentException("You haven't unlocked " + str(o, "name") + ".");
            if (model.isInExile(found) != !exile) throw new IllegalArgumentException(found.getName() + (exile ? " is already in exile." : " isn't in exile."));
            if (!cards.contains(found)) cards.add(found);
        }
        int total = 0;
        for (PaperCard c : cards) total += ConquestUtil.getShardValue(c, exile ? CQPref.AETHER_BASE_EXILE_VALUE : CQPref.AETHER_BASE_RETRIEVE_COST);
        if (exile) model.exileCards(cards, total);
        else model.retrieveCardsFromExile(cards, total);
    }

    // ---------- A commander's deck (ConquestDeckEditor) ----------

    /**
     * A commander's deck for Forge's conquest deck editor (FDeckEditor.EditorConfigPlanarConquest): the
     * commander, the deck, and the cards it can take: the unlocked cards outside exile
     * (ConquestUtil.getAvailablePool), in the sideboard, and basic lands in any number.
     */
    private static JsonObject deck(ConquestCommander c) {
        Deck d = c.getDeck();
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestDeck");
        m.addProperty("kind", "conquest");
        m.addProperty("name", c.getName());
        m.add("commander", card(c.getCard()));
        Map<String, Integer> pool = available(), deck = new LinkedHashMap<>();
        for (var e : d.getMain()) deck.merge(e.getKey().getName(), e.getValue(), Integer::sum);
        Map<String, Integer> rest = LimitedPool.rest(pool, deck);
        JsonObject sections = new JsonObject();
        JsonArray cmd = new JsonArray();
        JsonObject cc = card(c.getCard());
        cc.addProperty("count", 1);
        cmd.add(cc);
        sections.add("Commander", cmd);
        sections.add("Main", DeckEditing.sectionsJson(d).get("Main"));
        JsonArray side = new JsonArray();
        Map<String, PaperCard> printing = printings();
        for (var e : rest.entrySet()) {
            PaperCard pc = printing.get(e.getKey());
            if (pc == null || pc.getName().equals(c.getName())) continue;
            JsonObject o = card(pc);
            o.addProperty("count", e.getValue());
            side.add(o);
        }
        sections.add("Sideboard", side);
        m.add("sections", sections);
        String problem = DeckFormat.PlanarConquest.getDeckConformanceProblem(d);
        if (problem != null) m.addProperty("problem", problem);
        return m;
    }

    /** The cards a deck can take, by name: ConquestUtil.getAvailablePool, each printing once. */
    private static Map<String, Integer> available() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (var e : ConquestUtil.getAvailablePool()) m.merge(e.getKey().getName(), e.getValue(), Integer::sum);
        return m;
    }

    private static Map<String, PaperCard> printings() {
        Map<String, PaperCard> m = new LinkedHashMap<>();
        for (var e : ConquestUtil.getAvailablePool()) m.putIfAbsent(e.getKey().getName(), e.getKey());
        return m;
    }

    /**
     * Saves a commander's deck: main is a list of { name, count }, each from the available cards (and
     * any number of basic lands, from the planes' sets as Forge's basic land dialog offers them). The
     * deck keeps its commander; Forge's deck rules are checked when the commander battles.
     */
    private void saveDeck(ConquestCommander c, JsonArray main) {
        if (battle != null) throw new IllegalStateException("Finish the battle first.");
        Map<String, Integer> want = new LinkedHashMap<>();
        for (JsonElement e : main) {
            JsonObject o = e.getAsJsonObject();
            int n = o.has("count") ? o.get("count").getAsInt() : 1;
            if (n < 0 || n > 250) throw new IllegalArgumentException("Bad count for " + str(o, "name"));
            if (n > 0) want.merge(str(o, "name"), n, Integer::sum);
        }
        String problem = LimitedPool.problem(available(), want);
        if (problem != null) throw new IllegalArgumentException(problem.replace("pool", "collection"));
        Deck old = c.getDeck();
        Map<String, PaperCard> printing = new LinkedHashMap<>();
        for (var e : old.getMain()) printing.putIfAbsent(e.getKey().getName(), e.getKey());
        printings().forEach(printing::putIfAbsent);
        Deck d = new Deck(c.getName());
        d.setDirectory(old.getDirectory());
        d.getOrCreate(DeckSection.Commander).add(c.getCard());
        CardPool cards = new CardPool();
        for (var e : want.entrySet()) {
            PaperCard pc = printing.get(e.getKey());
            if (pc == null && LimitedPool.BASICS.contains(e.getKey())) pc = basic(e.getKey(), old);
            if (pc == null) throw new IllegalArgumentException("Forge has no card named " + e.getKey() + ".");
            cards.add(pc, e.getValue());
        }
        d.getMain().addAll(cards);
        controller().getDecks().add(d);
        c.reloadDeck();
    }

    /** A basic land from the first of the planes' sets that has one (ConquestUtil.getBasicLandSets), else Forge's default printing. */
    private static PaperCard basic(String name, Deck deck) {
        try {
            for (CardEdition ed : ConquestUtil.getBasicLandSets(deck)) {
                PaperCard pc = StaticData.instance().getCommonCards().getCard(name, ed.getCode());
                if (pc != null) return pc;
            }
        } catch (RuntimeException e) { /* fall back */ }
        return StaticData.instance().getCommonCards().getCard(name);
    }

    // ---------- Statistics (ConquestStatsScreen) ----------

    private static JsonObject stats() {
        ConquestData model = need();
        JsonObject m = new JsonObject();
        m.addProperty("type", "conquestStats");
        m.add("plane", statLines(model, model.getCurrentPlane()));
        m.add("all", statLines(model, null));
        return m;
    }

    /** Forge's statistics lines (ConquestData.updateStatLabels), as its stats screen shows them. */
    private static JsonArray statLines(ConquestData model, ConquestPlane plane) {
        Button[] labels = new Button[8];
        for (int i = 0; i < labels.length; i++) labels[i] = new Button();
        IVConquestStats v = new IVConquestStats() {
            @Override public IButton getLblAEtherShards() { return labels[0]; }
            @Override public IButton getLblPlaneswalkEmblems() { return labels[1]; }
            @Override public IButton getLblTotalWins() { return labels[2]; }
            @Override public IButton getLblTotalLosses() { return labels[3]; }
            @Override public IButton getLblConqueredEvents() { return labels[4]; }
            @Override public IButton getLblUnlockedCards() { return labels[5]; }
            @Override public IButton getLblCommanders() { return labels[6]; }
            @Override public IButton getLblPlaneswalkers() { return labels[7]; }
        };
        JsonArray a = new JsonArray();
        try { model.updateStatLabels(v, plane); }
        catch (RuntimeException e) { return a; }
        for (Button b : labels) a.add(b.getText());
        return a;
    }

    // ---------- Helpers ----------

    /** A card for the client (DeckEditing.card) with its rarity, Forge's CardRarity name. */
    static JsonObject card(PaperCard c) {
        if (c == null) return null;
        JsonObject o = DeckEditing.card(c, null);
        o.addProperty("rarity", c.getRarity().name());
        return o;
    }

    /** A plane's name as Forge shows it: underscores as spaces. */
    static String label(String plane) { return plane == null ? "" : plane.replace('_', ' '); }

    private static String letters(ColorSet cs) {
        StringBuilder b = new StringBuilder();
        if (cs.hasWhite()) b.append('W');
        if (cs.hasBlue()) b.append('U');
        if (cs.hasBlack()) b.append('B');
        if (cs.hasRed()) b.append('R');
        if (cs.hasGreen()) b.append('G');
        return b.toString();
    }

    private static ColorSet colorsOf(String letters) {
        int mask = 0;
        for (char ch : letters.toUpperCase().toCharArray()) {
            switch (ch) {
                case 'W' -> mask |= MagicColor.WHITE;
                case 'U' -> mask |= MagicColor.BLUE;
                case 'B' -> mask |= MagicColor.BLACK;
                case 'R' -> mask |= MagicColor.RED;
                case 'G' -> mask |= MagicColor.GREEN;
                default -> throw new IllegalArgumentException("Unknown colour: " + ch);
            }
        }
        return ColorSet.fromMask(mask);
    }

    private static String str(JsonObject m, String key) {
        return m.has(key) && !m.get(key).isJsonNull() ? m.get(key).getAsString() : null;
    }

    /** A button or label of Forge's win/lose screen and stats screen, which the host doesn't draw. */
    static final class Button implements IButton {
        private String text = "", tip;
        private boolean visible = true, enabled = true, selected;
        @Override public boolean isEnabled() { return enabled; }
        @Override public void setEnabled(boolean b0) { enabled = b0; }
        @Override public boolean isVisible() { return visible; }
        @Override public void setVisible(boolean b0) { visible = b0; }
        @Override public String getToolTipText() { return tip; }
        @Override public void setToolTipText(String s0) { tip = s0; }
        @Override public String getText() { return text; }
        @Override public void setText(String text0) { text = text0; }
        @Override public boolean isSelected() { return selected; }
        @Override public void setSelected(boolean b0) { selected = b0; }
        @Override public boolean requestFocusInWindow() { return false; }
        @Override public void setCommand(UiCommand command0) { }
        @Override public void setImage(FSkinProp color) { }
        @Override public void setTextColor(int r, int g, int b) { }
    }

    /**
     * Forge's win/lose screen for a conquest battle, without the screen: ConquestWinLose hides
     * Continue and Restart, then Forge's showGameOutcome sets what each button says and shows.
     */
    static final class WinLose implements IWinLoseView<Button> {
        final Button cont = new Button(), restart = new Button(), quit = new Button();
        WinLose() {
            cont.setVisible(false);
            restart.setVisible(false);
            quit.setText(Localizer.getInstance().getMessage("btnQuit"));
        }
        @Override public Button getBtnContinue() { return cont; }
        @Override public Button getBtnRestart() { return restart; }
        @Override public Button getBtnQuit() { return quit; }
        @Override public void hide() { }
        @Override public void showRewards(Runnable runnable) { runnable.run(); }
        @Override public void showCards(String title, List<PaperCard> cards) { }
        @Override public void showMessage(String message, String title, FSkinProp icon) { }
    }
}
