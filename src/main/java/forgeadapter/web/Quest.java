package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.card.CardEdition;
import forge.card.MagicColor;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckGroup;
import forge.deck.DeckSection;
import forge.game.GameFormat;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.GameView;
import forge.game.player.RegisteredPlayer;
import forge.gamemodes.limited.BoosterDraft;
import forge.gamemodes.quest.QuestController;
import forge.gamemodes.quest.QuestDraftUtils;
import forge.gamemodes.quest.QuestEvent;
import forge.gamemodes.quest.QuestEventChallenge;
import forge.gamemodes.quest.QuestEventDraft;
import forge.gamemodes.quest.QuestEventDuel;
import forge.gamemodes.quest.QuestMode;
import forge.gamemodes.quest.QuestSpellShop;
import forge.gamemodes.quest.QuestTournamentController;
import forge.gamemodes.quest.QuestUtil;
import forge.gamemodes.quest.QuestWinLoseController;
import forge.gamemodes.quest.QuestWorld;
import forge.gamemodes.quest.StartingPoolPreferences;
import forge.gamemodes.quest.bazaar.IQuestBazaarItem;
import forge.gamemodes.quest.bazaar.QuestItemType;
import forge.gamemodes.quest.bazaar.QuestPetController;
import forge.gamemodes.quest.bazaar.QuestStallDefinition;
import forge.gamemodes.quest.data.DeckConstructionRules;
import forge.gamemodes.quest.data.GameFormatQuest;
import forge.gamemodes.quest.data.QuestAchievements;
import forge.gamemodes.quest.data.QuestAssets;
import forge.gamemodes.quest.data.QuestData;
import forge.gamemodes.quest.data.QuestPreferences.QPref;
import forge.gamemodes.quest.io.QuestDataIO;
import forge.gui.interfaces.IButton;
import forge.gui.interfaces.IWinLoseView;
import forge.item.BoosterBox;
import forge.item.BoosterPack;
import forge.item.FatPack;
import forge.item.InventoryItem;
import forge.item.PaperCard;
import forge.item.PreconDeck;
import forge.item.SealedProduct;
import forge.item.TournamentPack;
import forge.itemmanager.IItemManager;
import forge.localinstance.properties.ForgeConstants;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.localinstance.skin.FSkinProp;
import forge.model.FModel;
import forge.player.GamePlayerUtil;
import forge.util.ItemPool;
import org.apache.commons.lang3.tuple.Pair;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Forge's Quest mode, through Forge's own quest controller (FModel.getQuest()) and its saves in
 * Forge's quest folder, so a quest started here shows in Forge and the other way round. Each method
 * does what one of Forge's quest screens does (forge-gui-mobile forge/screens/quest): the screen is
 * named on the method. Everything here runs on the host's setup thread, one call at a time, with
 * Forge's dialogs going to the browser (SetupAsker).
 */
final class Quest {
    private Quest() { }

    /** A refusal the client can tell apart by its code. */
    static final class Refused extends IllegalArgumentException {
        final String code;
        Refused(String code, String message) { super(message); this.code = code; }
    }

    static QuestController qc() { return FModel.getQuest(); }

    static boolean active() { return qc() != null && qc().getAssets() != null; }

    static QuestController need() {
        loadCurrent();
        if (!active()) throw new Refused("noQuest", "Start or load a quest first.");
        return qc();
    }

    // ---------- Saves (LoadQuestScreen, QuestMenu.launchQuestMode) ----------

    static File saveDir() { return new File(ForgeConstants.QUEST_SAVE_DIR); }

    /** Loads Forge's current quest (QuestPreferences CURRENT_QUEST) when none is loaded, as QuestMenu.launchQuestMode does. */
    static void loadCurrent() {
        if (active()) return;
        String file = FModel.getQuestPreferences().getPref(QPref.CURRENT_QUEST);
        if (file == null || file.isBlank()) return;
        File f = new File(saveDir(), file);
        if (!f.isFile()) return;
        try { qc().load(QuestDataIO.loadData(f)); }
        catch (IOException | RuntimeException e) { System.err.println("Could not load the quest " + file + ": " + e); }
    }

    private static List<File> saveFiles() {
        File[] files = saveDir().listFiles((d, n) -> n.endsWith(".dat"));
        List<File> out = new ArrayList<>();
        if (files != null) for (File f : files) out.add(f);
        out.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return out;
    }

    /** Every quest in Forge's quest folder. */
    static JsonObject listJson() {
        loadCurrent();
        JsonObject m = new JsonObject();
        m.addProperty("type", "quests");
        String current = active() ? qc().getName() : null;
        if (current != null) m.addProperty("current", current);
        JsonArray list = new JsonArray();
        for (File f : saveFiles()) {
            JsonObject o = new JsonObject();
            String name = f.getName().substring(0, f.getName().length() - 4);
            o.addProperty("name", name);
            try {
                QuestData d = name.equals(current) ? null : QuestDataIO.loadData(f);
                QuestAchievements a = d == null ? qc().getAchievements() : d.getAchievements();
                QuestAssets s = d == null ? qc().getAssets() : d.getAssets();
                QuestMode mode = d == null ? qc().getMode() : d.getMode();
                o.addProperty("mode", mode == QuestMode.Fantasy ? "fantasy" : "classic");
                o.addProperty("commander", (d == null ? qc().getDeckConstructionRules() : d.deckConstructionRules) == DeckConstructionRules.Commander);
                o.addProperty("difficulty", a.getDifficulty());
                o.addProperty("wins", a.getWin());
                o.addProperty("losses", a.getLost());
                o.addProperty("credits", s.getCredits());
                o.addProperty("rank", qc().getRank(a.getLevel()));
            } catch (IOException | RuntimeException e) {
                o.addProperty("problem", "Forge could not read this quest.");
            }
            list.add(o);
        }
        m.add("quests", list);
        return m;
    }

    private static File saveFile(String name) {
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\") || name.contains(".."))
            throw new Refused("questFailed", "There is no quest named " + name + ".");
        File f = new File(saveDir(), name + ".dat");
        if (!f.isFile()) throw new Refused("questFailed", "There is no quest named " + name + ".");
        return f;
    }

    /** Loads a quest and makes it Forge's current one (LoadQuestScreen). */
    static void load(String name) {
        File f = saveFile(name);
        try { qc().load(QuestDataIO.loadData(f)); }
        catch (IOException e) { throw new Refused("questFailed", "Forge could not read the quest " + name + ": " + e.getMessage()); }
        FModel.getQuestPreferences().setPref(QPref.CURRENT_QUEST, name + ".dat");
        FModel.getQuestPreferences().save();
        duels = List.of();
    }

    /** Deletes a quest's save and its backup (LoadQuestScreen.deleteQuest). */
    static void delete(String name) {
        File f = saveFile(name);
        if (active() && name.equals(qc().getName())) qc().load(null);
        f.delete();
        new File(saveDir(), name + ".dat.bak").delete();
        if ((name + ".dat").equals(FModel.getQuestPreferences().getPref(QPref.CURRENT_QUEST))) {
            FModel.getQuestPreferences().setPref(QPref.CURRENT_QUEST, "");
            FModel.getQuestPreferences().save();
        }
    }

    // ---------- New quest (NewQuestScreen) ----------

    /** What Forge's New Quest screen lets the player choose from. */
    static JsonObject optionsJson() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "questOptions");
        JsonArray worlds = new JsonArray();
        for (QuestWorld w : FModel.getWorlds()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", w.getName());
            if (w.getFormat() != null) o.addProperty("format", true);
            worlds.add(o);
        }
        m.add("worlds", worlds);
        m.addProperty("defaultWorld", QuestWorld.MAINWORLDNAME);
        JsonArray formats = new JsonArray();
        for (GameFormat f : FModel.getFormats().getSanctionedList()) formats.add(f.getName());
        m.add("formats", formats);
        JsonArray precons = new JsonArray();
        for (PreconDeck p : QuestController.getPrecons()) if (QuestController.getPreconDeals(p).getMinWins() <= 0) precons.add(p.getName());
        m.add("precons", precons);
        JsonObject decks = new JsonObject();
        JsonArray draft = new JsonArray(), sealed = new JsonArray(), cube = new JsonArray();
        for (DeckGroup g : FModel.getDecks().getDraft()) if (g.getHumanDeck() != null) draft.add(g.getName());
        for (DeckGroup g : FModel.getDecks().getSealed()) if (g.getHumanDeck() != null) sealed.add(g.getName());
        for (Deck d : FModel.getDecks().getCubes()) cube.add(d.getName());
        decks.add("DraftDeck", draft);
        decks.add("SealedDeck", sealed);
        decks.add("Cube", cube);
        m.add("decks", decks);
        return m;
    }

    private static GameFormat sanctioned(String name) {
        for (GameFormat f : FModel.getFormats().getSanctionedList()) if (f.getName().equals(name)) return f;
        throw new Refused("questFailed", "Forge has no format named " + name + ".");
    }

    /** Makes a new quest as NewQuestScreen.newQuest and startNewQuest do, and makes it the current one. */
    static void create(QuestOptions o) {
        String name = QuestUtil.cleanString(o.name());
        if (name.isEmpty()) throw new Refused("questName", "Name the quest with letters or digits.");
        if (new File(saveDir(), name + ".dat").exists()) throw new Refused("questName", "A quest named " + name + " already exists.");
        QuestWorld world = FModel.getWorlds().get(o.world() == null ? QuestWorld.MAINWORLDNAME : o.world());
        if (world == null) throw new Refused("questFailed", "Forge has no quest world named " + o.world() + ".");
        Deck startDeck = null;
        GameFormat startFormat = null;
        GameFormat worldFormat = world.getFormat();
        if (worldFormat == null) {
            switch (o.pool()) {
                case "Sanctioned" -> startFormat = sanctioned(o.format());
                case "Casual" -> startFormat = o.sets().isEmpty() ? null : new GameFormatQuest("Custom", o.sets(), null);
                case "DraftDeck", "SealedDeck" -> {
                    DeckGroup g = (o.pool().equals("DraftDeck") ? FModel.getDecks().getDraft() : FModel.getDecks().getSealed()).get(o.deck());
                    if (g == null || g.getHumanDeck() == null) throw new Refused("questFailed", "There is no event named " + o.deck() + ".");
                    startDeck = g.getHumanDeck();
                }
                case "Cube" -> {
                    startDeck = FModel.getDecks().getCubes().get(o.deck());
                    if (startDeck == null) throw new Refused("questFailed", "Forge has no cube named " + o.deck() + ".");
                }
                case "Precon" -> {
                    PreconDeck p = QuestController.getPrecons().get(o.precon());
                    if (p == null) throw new Refused("questFailed", "Forge has no starter deck named " + o.precon() + ".");
                    startDeck = p.getDeck();
                }
                default -> { }
            }
        } else {
            startFormat = worldFormat;
        }
        GameFormat prizes;
        if (o.prizes() == null) {
            prizes = startFormat;
            if (prizes == null && startDeck != null) {
                Set<String> sets = new HashSet<>();
                for (PaperCard c : startDeck.getAllCardsInASinglePool().toFlatList()) sets.add(c.getEdition());
                prizes = new GameFormat("From deck", sets, null);
            }
        } else {
            prizes = switch (o.prizes()) {
                case "Sanctioned" -> sanctioned(o.prizeFormat());
                case "Casual" -> o.prizeSets().isEmpty() ? null : new GameFormat("Custom Prizes", o.prizeSets(), null);
                default -> null;
            };
        }
        List<Byte> colors = new ArrayList<>();
        for (String c : o.colors()) colors.add(switch (c) {
            case "W" -> MagicColor.WHITE; case "U" -> MagicColor.BLUE; case "B" -> MagicColor.BLACK;
            case "R" -> MagicColor.RED; case "G" -> MagicColor.GREEN; default -> MagicColor.COLORLESS;
        });
        StartingPoolPreferences.PoolType poolType = switch (o.distribution()) {
            case "random" -> StartingPoolPreferences.PoolType.RANDOM;
            case "surprise" -> StartingPoolPreferences.PoolType.RANDOM_BALANCED;
            case "boosters" -> StartingPoolPreferences.PoolType.BOOSTERS;
            default -> StartingPoolPreferences.PoolType.BALANCED;
        };
        StartingPoolPreferences prefs = new StartingPoolPreferences(poolType, colors, o.artifacts(), o.completeSet(), o.duplicates(), o.boosters());
        qc().newGame(name, o.difficulty(), o.fantasy() ? QuestMode.Fantasy : QuestMode.Classic, prizes, o.unlocks(), startDeck, startFormat,
            world.getName(), prefs, o.commander() ? DeckConstructionRules.Commander : DeckConstructionRules.Default);
        qc().save();
        FModel.getQuestPreferences().setPref(QPref.CURRENT_QUEST, name + ".dat");
        FModel.getQuestPreferences().save();
        duels = List.of();
    }

    // ---------- The hub: stats, duels, challenges (QuestStatsScreen, QuestDuelsScreen, QuestChallengesScreen) ----------

    /** The duels last listed, so a duel is started by its place in the list the player saw (Forge makes a new random one each time). */
    private static List<QuestEventDuel> duels = List.of();

    static JsonObject hubJson() {
        loadCurrent();
        JsonObject m = new JsonObject();
        m.addProperty("type", "quest");
        m.addProperty("key", "quest");
        if (!active()) { m.addProperty("active", false); return m; }
        QuestController q = qc();
        QuestAchievements a = q.getAchievements();
        QuestAssets s = q.getAssets();
        m.addProperty("active", true);
        m.addProperty("name", q.getName());
        m.addProperty("rank", q.getRank());
        m.addProperty("level", q.getLevel());
        m.addProperty("mode", q.getMode() == QuestMode.Fantasy ? "fantasy" : "classic");
        m.addProperty("commander", q.getDeckConstructionRules() == DeckConstructionRules.Commander);
        m.addProperty("difficulty", a.getDifficulty());
        m.addProperty("credits", s.getCredits());
        m.addProperty("life", s.getLife(q.getMode()));
        m.addProperty("wins", a.getWin());
        m.addProperty("losses", a.getLost());
        m.addProperty("streak", a.getWinStreakCurrent());
        m.addProperty("bestStreak", a.getWinStreakBest());
        if (q.getWorld() != null) m.addProperty("world", q.getWorld().getName());
        if (q.getFormat() != null) m.addProperty("format", q.getFormat().getName());
        m.addProperty("challengeIn", QuestUtil.nextChallengeInWins());
        m.addProperty("unlockTokens", q.getUnlocksTokens());
        m.addProperty("canUnlock", q.getUnlocksTokens() > 0 && q.getWorldFormat() == null);
        m.addProperty("draftTokens", a.getDraftTokens());
        JsonArray places = new JsonArray();
        for (int p = 1; p <= 4; p++) places.add(a.getWinsForPlace(p));
        m.add("places", places);
        Deck current = QuestUtil.getCurrentDeck();
        if (current != null) m.addProperty("deck", current.getName());
        m.add("decks", decksJson());
        // Fantasy mode's loadout (QuestUtil.updatePlantAndPetForView): the plant, a pet, the match length the charms allow.
        if (q.getMode() == QuestMode.Fantasy) {
            JsonObject loadout = new JsonObject();
            boolean plant = !q.getPetsStorage().getAvaliablePets(0, s).isEmpty();
            loadout.addProperty("plantOwned", plant);
            loadout.addProperty("plant", plant && q.getSelectedPet(0) != null);
            JsonArray pets = new JsonArray();
            for (QuestPetController p : q.getPetsStorage().getAvaliablePets(1, s)) pets.add(p.getName());
            loadout.add("pets", pets);
            if (q.getSelectedPet(1) != null) loadout.addProperty("pet", q.getSelectedPet(1));
            JsonArray lengths = new JsonArray();
            if (s.hasItem(QuestItemType.CHARM_VIM)) lengths.add(1);
            lengths.add(3);
            if (s.hasItem(QuestItemType.CHARM)) lengths.add(5);
            loadout.add("matchLengths", lengths);
            loadout.addProperty("zeppelin", s.getItemLevel(QuestItemType.ZEPPELIN));
            m.add("loadout", loadout);
        }
        m.addProperty("matchLength", q.getMatchLength());
        // Duels: the mobile client's QuestDuelsScreen.generateDuels.
        List<QuestEventDuel> list = q.getDuelsManager().generateDuels();
        duels = list == null ? List.of() : List.copyOf(list);
        JsonArray d = new JsonArray();
        for (int i = 0; i < duels.size(); i++) {
            QuestEventDuel e = duels.get(i);
            JsonObject o = event(e);
            o.addProperty("i", i);
            if (e.getIsRandomMatch()) o.addProperty("random", true);
            d.add(o);
        }
        m.add("duels", d);
        // Challenges, in Fantasy mode: QuestChallengesScreen.
        JsonArray c = new JsonArray();
        if (q.getMode() == QuestMode.Fantasy) {
            q.regenerateChallenges();
            for (String id : a.getCurrentChallenges()) {
                QuestEventChallenge e = q.getChallenges().get(id);
                if (e == null) continue;
                JsonObject o = event(e);
                o.addProperty("id", id);
                o.addProperty("credits", e.getCreditsReward());
                o.addProperty("aiLife", e.getAILife());
                if (e.getHumanLife() != null) o.addProperty("humanLife", e.getHumanLife());
                if (e.getHumanDeck() != null) o.addProperty("ownDeck", e.getHumanDeck().getName());
                if (e.isRepeatable()) o.addProperty("repeatable", true);
                if (e.isPersistent()) o.addProperty("persistent", true);
                c.add(o);
            }
        }
        m.add("challenges", c);
        return m;
    }

    private static JsonObject event(QuestEvent e) {
        JsonObject o = new JsonObject();
        o.addProperty("title", e.getTitle());
        if (e.getOpponentName() != null) o.addProperty("opponent", e.getOpponentName());
        if (e.getDifficulty() != null) o.addProperty("difficulty", e.getDifficulty().name().toLowerCase());
        if (e.getDescription() != null) o.addProperty("description", e.getDescription());
        if (e.getEventDeck() != null) o.addProperty("opponentDeck", e.getEventDeck().getName());
        if (e.getCardRewardList() != null) {
            JsonArray r = new JsonArray();
            for (InventoryItem i : e.getCardRewardList()) r.add(i.getName());
            if (!r.isEmpty()) o.add("rewards", r);
        }
        return o;
    }

    /** Fantasy mode's plant, pet and match length (QuestStatsScreen's controls), saved with the quest. */
    static void loadout(JsonObject m) {
        QuestController q = need();
        if (q.getMode() != QuestMode.Fantasy) throw new Refused("questFailed", "Only a Fantasy quest has pets and charms.");
        QuestAssets s = q.getAssets();
        if (m.has("plant")) {
            boolean on = m.get("plant").getAsBoolean();
            // Forge finds the plant by its English name (QuestStatsScreen).
            if (on && q.getPetsStorage().getAvaliablePets(0, s).isEmpty()) throw new Refused("questFailed", "You have no plant.");
            q.selectPet(0, on ? "Plant" : null);
        }
        if (m.has("pet")) {
            String pet = m.get("pet").isJsonNull() ? null : m.get("pet").getAsString();
            if (pet != null && q.getPetsStorage().getAvaliablePets(1, s).stream().noneMatch(p -> p.getName().equals(pet)))
                throw new Refused("questFailed", "You have no pet named " + pet + ".");
            q.selectPet(1, pet);
        }
        if (m.has("matchLength")) {
            int n = m.get("matchLength").getAsInt();
            boolean ok = n == 3 || (n == 1 && s.hasItem(QuestItemType.CHARM_VIM)) || (n == 5 && s.hasItem(QuestItemType.CHARM));
            if (!ok) throw new Refused("questFailed", "A match of " + n + " needs its charm from the bazaar.");
            q.setMatchLength(String.valueOf(n));
        }
        q.save();
    }

    /** Launches the zeppelin: new challenges, once until the next match (QuestStatsScreen's zeppelin button). */
    static void zeppelin() {
        QuestController q = need();
        if (q.getAssets().getItemLevel(QuestItemType.ZEPPELIN) != 1) throw new Refused("questFailed", "The zeppelin can't fly now.");
        q.getAchievements().setCurrentChallenges(null);
        q.getAssets().setItemLevel(QuestItemType.ZEPPELIN, 2);
        q.save();
    }

    /** Unlocks a set for credits (QuestUtil.chooseAndUnlockEdition: Forge asks which). */
    static void unlock() { need(); QuestUtil.chooseAndUnlockEdition(); qc().save(); }

    /** Travels to another world (QuestUtil.travelWorld: Forge asks where). */
    static void travel() { need(); QuestUtil.travelWorld(); duels = List.of(); }

    // ---------- Decks (QuestDecksScreen, the quest deck editor) ----------

    /** Forge's quest deck rules for a deck: Quest's, Commander's in a Commander quest, the world's if that's on (QuestUtil). */
    static String problem(Deck d) {
        QuestUtil.setEvent(null);
        return QuestUtil.getDeckConformanceProblemsBeforeGame(d);
    }

    private static JsonArray decksJson() {
        JsonArray a = new JsonArray();
        for (Deck d : qc().getMyDecks()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", d.getName());
            o.addProperty("cards", d.getMain().countAll());
            if (!d.getCommanders().isEmpty()) o.addProperty("commander", d.getCommanders().get(0).getName());
            String p = problem(d);
            if (p != null) o.addProperty("problem", p);
            a.add(o);
        }
        return a;
    }

    /** The cards the player owns, by name. */
    private static Map<String, Integer> owned() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (var e : qc().getCards().getCardpool()) m.merge(e.getKey().getName(), e.getValue(), Integer::sum);
        return m;
    }

    /** One deck for the editor, with the player's whole collection to build it from (null name: a new deck). */
    static JsonObject deckJson(String name) {
        QuestController q = need();
        JsonObject m = new JsonObject();
        m.addProperty("type", "questDeck");
        Deck d = name == null ? null : q.getMyDecks().get(name);
        if (name != null && d == null) throw new Refused("questFailed", "You have no quest deck named " + name + ".");
        if (d != null) {
            m.addProperty("name", d.getName());
            m.add("sections", DeckEditing.sectionsJson(d));
            String p = problem(d);
            if (p != null) m.addProperty("problem", p);
        } else {
            m.add("sections", DeckEditing.sectionsJson(new Deck("new")));
        }
        m.addProperty("commander", q.getDeckConstructionRules() == DeckConstructionRules.Commander);
        JsonArray pool = new JsonArray();
        for (var e : q.getCards().getCardpool()) {
            JsonObject c = DeckEditing.card(e.getKey(), null);
            c.addProperty("count", e.getValue());
            pool.add(c);
        }
        m.add("pool", pool);
        return m;
    }

    private static Map<String, Integer> counts(JsonArray list) {
        Map<String, Integer> m = new LinkedHashMap<>();
        if (list == null) return m;
        for (JsonElement e : list) {
            JsonObject o = e.getAsJsonObject();
            int n = o.has("count") ? o.get("count").getAsInt() : 1;
            if (n < 0 || n > 250) throw new Refused("questFailed", "Bad count for " + o.get("name"));
            if (n > 0) m.merge(o.get("name").getAsString(), n, Integer::sum);
        }
        return m;
    }

    /**
     * Saves a quest deck from the player's collection: each card as many times as the player owns it,
     * across the deck's sections, and basic lands freely, as the quest deck editor's Add Basic Lands
     * does (FDeckEditor.EditorConfigQuest). Makes it the current deck, as Forge's editor does on save.
     */
    static void saveDeck(JsonObject m) {
        QuestController q = need();
        String name = m.has("name") ? m.get("name").getAsString().trim() : "";
        if (name.isEmpty() || name.matches(".*[\\\\/:*?\"<>|].*")) throw new Refused("questFailed", "Name the deck without \\ / : * ? \" < > |.");
        String old = m.has("oldName") && !m.get("oldName").isJsonNull() ? m.get("oldName").getAsString() : null;
        Map<String, Integer> main = counts(m.has("main") ? m.getAsJsonArray("main") : null);
        Map<String, Integer> side = counts(m.has("sideboard") ? m.getAsJsonArray("sideboard") : null);
        Map<String, Integer> cmd = counts(m.has("commander") ? m.getAsJsonArray("commander") : null);
        Map<String, Integer> all = new LinkedHashMap<>(main);
        side.forEach((k, v) -> all.merge(k, v, Integer::sum));
        cmd.forEach((k, v) -> all.merge(k, v, Integer::sum));
        String p = LimitedPool.problem(owned(), all, "your collection");
        if (p != null) throw new Refused("questFailed", p);
        Map<String, PaperCard> printing = new LinkedHashMap<>();
        for (var e : q.getCards().getCardpool()) printing.putIfAbsent(e.getKey().getName(), e.getKey());
        Deck d = new Deck(name);
        d.getMain().addAll(cards(main, printing));
        if (!side.isEmpty()) d.getOrCreate(DeckSection.Sideboard).addAll(cards(side, printing));
        if (!cmd.isEmpty()) d.getOrCreate(DeckSection.Commander).addAll(cards(cmd, printing));
        if (old != null && !old.equals(name) && q.getMyDecks().contains(old)) q.getMyDecks().delete(old);
        q.getMyDecks().add(d);
        q.setCurrentDeck(name);
        q.save();
    }

    private static CardPool cards(Map<String, Integer> counts, Map<String, PaperCard> printing) {
        CardPool pool = new CardPool();
        for (var e : counts.entrySet()) {
            PaperCard c = printing.get(e.getKey());
            if (c == null) {
                // A basic land the player doesn't own: from one of the quest's land sets (FDeckEditor.supplyPrintForImporter).
                CardEdition set = qc().getDefaultLandSet();
                c = FModel.getMagicDb().getCommonCards().getCard(e.getKey(), set == null ? null : set.getCode());
                if (c == null) c = FModel.getMagicDb().getCommonCards().getCard(e.getKey());
            }
            if (c == null) throw new Refused("questFailed", "Forge has no card named " + e.getKey() + ".");
            pool.add(c, e.getValue());
        }
        return pool;
    }

    static void deleteDeck(String name) {
        QuestController q = need();
        if (!q.getMyDecks().contains(name)) throw new Refused("questFailed", "You have no quest deck named " + name + ".");
        q.getMyDecks().delete(name);
        if (name.equals(q.getCurrentDeck())) q.setCurrentDeck("DEFAULT");
        q.save();
    }

    /** Chooses the deck the quest's duels and challenges play (QuestDecksScreen). */
    static void selectDeck(String name) {
        QuestController q = need();
        if (!q.getMyDecks().contains(name)) throw new Refused("questFailed", "You have no quest deck named " + name + ".");
        q.setCurrentDeck(name);
        q.save();
    }

    // ---------- Spell shop (QuestSpellShopScreen, QuestSpellShop) ----------

    static String kind(InventoryItem i) {
        if (i instanceof PaperCard) return "card";
        if (i instanceof BoosterPack) return "booster";
        if (i instanceof TournamentPack) return "tournament";
        if (i instanceof FatPack) return "fatpack";
        if (i instanceof BoosterBox) return "box";
        if (i instanceof PreconDeck) return "precon";
        return "item";
    }

    /** An item's key in the shop's and the collection's lists. */
    static String key(InventoryItem i) {
        if (i instanceof PaperCard c) return "card|" + c.getName() + "|" + c.getEdition() + "|" + c.getArtIndex() + (c.isFoil() ? "|foil" : "");
        String ed = i instanceof SealedProduct s ? s.getEdition() : i instanceof PreconDeck p ? p.getEdition() : "";
        return kind(i) + "|" + i.getName() + "|" + ed;
    }

    private static JsonObject item(InventoryItem i, int count, int price) {
        JsonObject o = i instanceof PaperCard c ? DeckEditing.card(c, null) : new JsonObject();
        o.addProperty("key", key(i));
        o.addProperty("kind", kind(i));
        o.addProperty("name", i.getName());
        if (i instanceof SealedProduct s) { o.addProperty("set", s.getEdition()); o.addProperty("description", s.getDescription()); }
        // A booster's picture, where Forge's list has it (PackImages); Forge's other product pictures are gone.
        if (i instanceof BoosterPack b) { String pack = PackImages.forKey(b.getImageKey(false)); if (pack != null) o.addProperty("image", pack); }
        if (i instanceof PreconDeck p) o.addProperty("description", p.getDescription());
        o.addProperty("count", count);
        o.addProperty("price", price);
        if (i instanceof PaperCard c && c.isFoil()) o.addProperty("foil", true);
        return o;
    }

    private static int sellPrice(InventoryItem i) {
        return Math.max(Math.min((int) (QuestSpellShop.updateMultiplier() * QuestSpellShop.getCardValue(i)), qc().getCards().getSellPriceLimit()), 1);
    }

    static JsonObject shopJson() {
        QuestController q = need();
        JsonObject m = new JsonObject();
        m.addProperty("type", "questShop");
        m.addProperty("credits", q.getAssets().getCredits());
        double mult = QuestSpellShop.updateMultiplier();
        m.addProperty("sellPercent", (int) Math.round(mult * 100));
        m.addProperty("sellLimit", q.getCards().getSellPriceLimit());
        JsonArray shop = new JsonArray();
        for (var e : q.getCards().getShopList()) shop.add(item(e.getKey(), e.getValue(), QuestSpellShop.getCardValue(e.getKey())));
        m.add("shop", shop);
        QuestSpellShop.updateDecksForEachCard();
        JsonArray mine = new JsonArray();
        for (var e : q.getCards().getCardpool()) {
            JsonObject o = item(e.getKey(), e.getValue(), sellPrice(e.getKey()));
            Object decks = QuestSpellShop.fnDeckGet.apply(Pair.of(e.getKey(), e.getValue()));
            if (decks != null && !"0".equals(decks.toString())) o.addProperty("decks", Integer.parseInt(decks.toString()));
            if (q.getCards().isNew(e.getKey())) o.addProperty("new", true);
            mine.add(o);
        }
        m.add("owned", mine);
        return m;
    }

    /** The entries of a pool the items name ({ key, count }), each at most as many as the pool has. */
    private static <T extends InventoryItem> List<Map.Entry<InventoryItem, Integer>> pick(Iterable<Map.Entry<T, Integer>> pool, JsonArray items) {
        Map<String, Map.Entry<T, Integer>> byKey = new LinkedHashMap<>();
        for (var e : pool) byKey.put(key(e.getKey()), e);
        List<Map.Entry<InventoryItem, Integer>> out = new ArrayList<>();
        for (JsonElement el : items) {
            JsonObject o = el.getAsJsonObject();
            String k = o.get("key").getAsString();
            int n = o.has("count") ? o.get("count").getAsInt() : 1;
            var e = byKey.get(k);
            if (e == null) throw new Refused("questFailed", "That item isn't there any more.");
            if (n < 1 || n > e.getValue()) throw new Refused("questFailed", "There are only " + e.getValue() + " of " + e.getKey().getName() + ".");
            out.add(Pair.of(e.getKey(), n));
        }
        if (out.isEmpty()) throw new Refused("questFailed", "Choose something first.");
        return out;
    }

    @SuppressWarnings("unchecked")
    private static IItemManager<InventoryItem> manager(ItemPool<InventoryItem> pool) {
        return Stubs.of(IItemManager.class, Map.of("getPool", a -> pool));
    }

    /** Buys from the shop as its Buy button does (QuestSpellShop.buy); boosters' cards are shown as Forge shows them (showCardList). */
    static void buy(JsonArray items) {
        QuestController q = need();
        var chosen = pick(q.getCards().getShopList(), items);
        long cost = QuestSpellShop.getTotalBuyCost(chosen);
        if (cost > q.getAssets().getCredits()) throw new Refused("questCredits", "You need " + (cost - q.getAssets().getCredits()) + " more credits.");
        QuestSpellShop.buy(chosen, manager(new ItemPool<>(InventoryItem.class)), manager(new ItemPool<>(InventoryItem.class)), false);
        q.save();
    }

    /** Sells from the collection (QuestSpellShop.sell). */
    static void sell(JsonArray items) {
        QuestController q = need();
        QuestSpellShop.updateMultiplier();
        var chosen = pick(q.getCards().getCardpool(), items);
        QuestSpellShop.sell(chosen, manager(new ItemPool<>(InventoryItem.class)), manager(new ItemPool<>(InventoryItem.class)), false);
        q.save();
    }

    /** Sells every card beyond a playset (QuestSpellShop.sellExtras). */
    static void sellExtras() {
        QuestController q = need();
        QuestSpellShop.updateMultiplier();
        ItemPool<InventoryItem> mine = new ItemPool<>(InventoryItem.class);
        mine.addAllOfType(q.getCards().getCardpool());
        QuestSpellShop.sellExtras(manager(new ItemPool<>(InventoryItem.class)), manager(mine));
        q.save();
    }

    // ---------- Bazaar (QuestBazaarScreen) ----------

    static JsonObject bazaarJson() {
        QuestController q = need();
        if (q.getMode() != QuestMode.Fantasy) throw new Refused("questFailed", "Only a Fantasy quest has the bazaar.");
        QuestAssets s = q.getAssets();
        JsonObject m = new JsonObject();
        m.addProperty("type", "questBazaar");
        m.addProperty("credits", s.getCredits());
        m.addProperty("life", s.getLife(q.getMode()));
        JsonArray stalls = new JsonArray();
        for (String name : q.getBazaar().getStallNames()) {
            QuestStallDefinition def = q.getBazaar().getStall(name);
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("title", def.getDisplayName());
            o.addProperty("fluff", def.getFluff());
            JsonArray items = new JsonArray();
            List<IQuestBazaarItem> list = q.getBazaar().getItems(q, name);
            for (int i = 0; i < list.size(); i++) {
                IQuestBazaarItem it = list.get(i);
                JsonObject io = new JsonObject();
                io.addProperty("i", i);
                io.addProperty("name", it.getPurchaseName());
                io.addProperty("description", it.getPurchaseDescription(s));
                io.addProperty("price", it.getBuyingPrice(s));
                items.add(io);
            }
            o.add("items", items);
            stalls.add(o);
        }
        m.add("stalls", stalls);
        return m;
    }

    /** Buys a bazaar item as its Buy button does (QuestUtil.buyQuestItem). */
    static void bazaarBuy(String stall, int i, String name) {
        QuestController q = need();
        if (q.getBazaar().getStall(stall) == null) throw new Refused("questFailed", "There is no stall named " + stall + ".");
        List<IQuestBazaarItem> list = q.getBazaar().getItems(q, stall);
        if (i < 0 || i >= list.size() || (name != null && !name.equals(list.get(i).getPurchaseName())))
            throw new Refused("questFailed", "That item isn't for sale any more.");
        IQuestBazaarItem it = list.get(i);
        int cost = it.getBuyingPrice(q.getAssets());
        if (cost > q.getAssets().getCredits()) throw new Refused("questCredits", "You need " + (cost - q.getAssets().getCredits()) + " more credits.");
        QuestUtil.buyQuestItem(it);
    }

    // ---------- Playing a duel or challenge (QuestUtil.finishStartingGame) ----------

    /** A quest match to start: the decks, the opponent and how Forge sets the match up. */
    record Start(String kind, String title, Deck mine, Deck theirs, String aiName, String aiProfile, GameType base,
                 boolean commander, MatchTuning tuning) { }

    /** The name the player plays under: Forge's player name (FPref.PLAYER_NAME), as Forge's quest player has. */
    static String playerName() {
        String n = FModel.getPreferences().getPref(FPref.PLAYER_NAME);
        return n == null || n.isBlank() ? "Player" : n.trim();
    }

    /**
     * Sets up a duel (by its place in the last list) or a challenge (by id) as QuestUtil.startGame
     * does: the player's deck (a challenge's own deck, else the current one), Forge's deck checks,
     * the event's opponent, life totals and cards in play, and the match's rules.
     */
    static Start start(String kind, int index, String title, String id, boolean allowIllegal) {
        QuestController q = need();
        QuestEvent event;
        if (kind.equals("duel")) {
            if (index < 0 || index >= duels.size() || (title != null && !title.equals(duels.get(index).getTitle())))
                throw new Refused("questFailed", "That duel isn't offered any more. Look at the duels again.");
            event = duels.get(index);
        } else if (kind.equals("challenge")) {
            if (id == null || !q.getAchievements().getCurrentChallenges().contains(id) || q.getChallenges().get(id) == null)
                throw new Refused("questFailed", "That challenge isn't offered.");
            event = q.getChallenges().get(id);
        } else throw new Refused("questFailed", "Unknown kind of quest match: " + kind + ".");
        QuestUtil.setEvent(event);
        Deck mine = event instanceof QuestEventChallenge c && c.getHumanDeck() != null ? c.getHumanDeck() : QuestUtil.getCurrentDeck();
        if (mine == null) throw new Refused("questNoDeck", "Choose a quest deck first.");
        if (!allowIllegal && FModel.getPreferences().getPrefBoolean(FPref.ENFORCE_DECK_LEGALITY)) {
            String p = QuestUtil.getDeckConformanceProblemsBeforeGame(mine);
            if (p != null) throw new IllegalQuestDeck("Your deck isn't legal for this quest. " + mine.getName() + ": " + p);
        }
        // What finishStartingGame does in the background before the match.
        q.getDuelsManager().randomizeOpponents();
        q.setCurrentEvent(event);
        q.save();
        boolean commander = q.getDeckConstructionRules() == DeckConstructionRules.Commander;
        int lifeAI = 20 + (commander ? 20 : 0);
        Integer lifeHuman = null;
        int extraLife = 0;
        boolean useBazaar = true;
        Boolean forceAnte = null;
        if (event instanceof QuestEventChallenge c) {
            lifeAI = c.getAILife();
            lifeHuman = c.getHumanLife();
            if (q.getAssets().hasItem(QuestItemType.ZEPPELIN)) extraLife = 3;
            useBazaar = c.isUseBazaar();
            forceAnte = c.isForceAnte();
        }
        final int aiLife = lifeAI, bonus = extraLife;
        final Integer humanLife = lifeHuman;
        final boolean bazaar = useBazaar;
        final Boolean ante = forceAnte;
        final QuestEvent ev = event;
        MatchTuning tuning = new MatchTuning() {
            @Override public void rules(GameRules r) {
                var prefs = FModel.getPreferences();
                r.setPlayForAnte(ante != null ? ante : prefs.getPrefBoolean(FPref.UI_ANTE));
                r.setMatchAnteRarity(prefs.getPrefBoolean(FPref.UI_ANTE_MATCH_RARITY));
                r.setGamesPerMatch(qc().getMatchLength());
                r.setOrderCombatants(prefs.getPrefBoolean(FPref.LEGACY_ORDER_COMBATANTS));
                r.setUseGrayText(prefs.getPrefBoolean(FPref.UI_GRAY_INACTIVE_TEXT));
            }
            @Override public void seat(int seat, RegisteredPlayer rp) {
                rp.setRandomFoil(FModel.getPreferences().getPrefBoolean(FPref.UI_RANDOM_FOIL));
                if (seat == 0) {
                    rp.setStartingLife(humanLife != null ? humanLife : qc().getAssets().getLife(qc().getMode()) + bonus);
                    if (bazaar) rp.addExtraCardsOnBattlefield(QuestUtil.getHumanStartingCards(qc(), ev));
                } else if (bazaar) {
                    rp.setStartingLife(aiLife);
                    rp.addExtraCardsOnBattlefield(QuestUtil.getComputerStartingCards(ev));
                }
            }
        };
        String ai = event.getOpponentName() == null ? event.getTitle() : event.getOpponentName();
        return new Start(kind, event.getTitle(), mine, event.getEventDeck(), ai, event.getProfile(), GameType.Quest, commander, tuning);
    }

    /** A deck Forge's quest rules refuse; WebHost reports it as illegalDeck. */
    static final class IllegalQuestDeck extends IllegalArgumentException {
        IllegalQuestDeck(String m) { super(m); }
    }

    // ---------- After a game (QuestWinLose, QuestWinLoseController) ----------

    /** The win/lose screen Forge's controller fills: its messages and the cards won, for questResult. */
    static final class Rewards implements IWinLoseView<IButton> {
        private final IButton continueButton = Stubs.of(IButton.class), restart = Stubs.of(IButton.class), quit = Stubs.of(IButton.class);
        final JsonArray messages = new JsonArray();
        final JsonArray cards = new JsonArray();
        @Override public IButton getBtnContinue() { return continueButton; }
        @Override public IButton getBtnRestart() { return restart; }
        @Override public IButton getBtnQuit() { return quit; }
        @Override public void hide() { }
        @Override public void showRewards(Runnable r) { r.run(); }
        @Override public void showCards(String title, List<PaperCard> list) {
            JsonObject o = new JsonObject();
            o.addProperty("title", title);
            o.add("cards", cardList(list));
            cards.add(o);
        }
        @Override public void showMessage(String message, String title, FSkinProp icon) {
            JsonObject o = new JsonObject();
            if (title != null) o.addProperty("title", title);
            o.addProperty("text", message);
            messages.add(o);
        }
    }

    static JsonArray cardList(List<PaperCard> list) {
        CardPool pool = new CardPool();
        if (list != null) for (PaperCard c : list) if (c != null) pool.add(c);
        JsonArray a = new JsonArray();
        for (var e : pool) {
            JsonObject c = DeckEditing.card(e.getKey(), null);
            c.addProperty("count", e.getValue());
            a.add(c);
        }
        return a;
    }

    /** What WebHost keeps after a game: the message for the player and how to quit the match early. */
    record Finished(JsonObject message, Runnable quit) { }

    /**
     * A duel's or challenge's game is over: Forge's QuestWinLoseController gives this game's ante and,
     * once the match is over, the match's rewards (credits, cards, boosters), and records the win or
     * loss (actionOnQuit) as Forge's win/lose screen does when the player leaves it.
     */
    static Finished duelResult(GameView view) {
        Rewards r = new Rewards();
        QuestWinLoseController ctrl = new QuestWinLoseController(view, r);
        ctrl.showRewards();
        boolean over = view.isMatchOver();
        if (over) ctrl.actionOnQuit();
        JsonObject m = result(view, over, r);
        return new Finished(m, over ? null : ctrl::actionOnQuit);
    }

    private static JsonObject result(GameView view, boolean over, Rewards r) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "questResult");
        m.addProperty("key", "questResult");
        var me = GamePlayerUtil.getQuestPlayer();
        boolean won = false;
        try { won = view.getOutcome() != null && view.getOutcome().isWinner(me); } catch (RuntimeException e) { /* no outcome */ }
        m.addProperty("won", won);
        m.addProperty("matchOver", over);
        if (over) m.addProperty("matchWon", view.isMatchWonBy(me));
        if (r != null) { m.add("messages", r.messages); m.add("cards", r.cards); }
        if (active()) m.addProperty("credits", qc().getAssets().getCredits());
        return m;
    }

    // ---------- Quest Draft tournaments (QuestTournamentsScreen, QuestTournamentController) ----------

    /** Forge's tournament controller, on a stand-in for its screen that keeps the mode it sets. */
    private static QuestTournamentController tournaments(QuestDraftUtils.Mode[] mode) {
        forge.gamemodes.quest.IQuestTournamentView view = Stubs.of(forge.gamemodes.quest.IQuestTournamentView.class, Map.of(
            "getMode", a -> mode[0],
            "setMode", a -> { mode[0] = (QuestDraftUtils.Mode) a[0]; return null; }));
        return new QuestTournamentController(view);
    }

    static JsonObject draftsJson() {
        QuestController q = need();
        QuestDraftUtils.Mode[] mode = {QuestDraftUtils.Mode.EMPTY};
        tournaments(mode).update();
        QuestAchievements a = q.getAchievements();
        JsonObject m = new JsonObject();
        m.addProperty("type", "questDrafts");
        m.addProperty("mode", switch (mode[0]) { case SELECT_TOURNAMENT -> "select"; case PREPARE_DECK -> "prepare"; case TOURNAMENT_ACTIVE -> "active"; default -> "empty"; });
        m.addProperty("credits", q.getAssets().getCredits());
        m.addProperty("tokens", a.getDraftTokens());
        JsonArray places = new JsonArray();
        for (int p = 1; p <= 4; p++) places.add(a.getWinsForPlace(p));
        m.add("places", places);
        JsonArray events = new JsonArray();
        if (a.getDraftEvents() != null) for (int i = 0; i < a.getDraftEvents().size(); i++) {
            QuestEventDraft e = a.getDraftEvents().get(i);
            JsonObject o = new JsonObject();
            o.addProperty("i", i);
            o.addProperty("title", e.getTitle());
            o.addProperty("fee", e.getEntryFee());
            o.addProperty("block", e.getBlock());
            o.addProperty("age", e.getAge());
            o.addProperty("boosters", e.getBoosterList());
            o.addProperty("canAfford", !e.canEnter());
            events.add(o);
        }
        m.add("events", events);
        QuestEventDraft d = a.getCurrentDraft();
        if (d != null && mode[0] != QuestDraftUtils.Mode.SELECT_TOURNAMENT && mode[0] != QuestDraftUtils.Mode.EMPTY) {
            JsonObject c = new JsonObject();
            c.addProperty("title", d.getTitle());
            c.addProperty("started", d.isStarted());
            JsonArray st = new JsonArray();
            for (String s : d.getStandings()) {
                JsonObject o = new JsonObject();
                if (s.equals(QuestEventDraft.HUMAN)) { o.addProperty("who", "you"); o.addProperty("name", playerName()); }
                else if (s.equals(QuestEventDraft.UNDETERMINED)) o.addProperty("who", "undetermined");
                else { o.addProperty("who", "ai"); o.addProperty("name", d.getAINames()[Integer.parseInt(s) - 1]); }
                st.add(o);
            }
            c.add("standings", st);
            if (d.isStarted()) {
                c.addProperty("matchesLeft", d.playerHasMatchesLeft());
                int place = QuestBracket.nextPlace(d.getStandings(), QuestEventDraft.UNDETERMINED);
                if (place >= 0) c.addProperty("nextRound", QuestBracket.round(place));
                if (!d.playerHasMatchesLeft()) c.addProperty("placement", d.getPlayerPlacement());
            }
            DeckGroup g = q.getDraftDecks().get(QuestEventDraft.DECK_NAME);
            if (g != null && g.getHumanDeck() != null) {
                c.addProperty("deck", g.getHumanDeck().getMain().countAll());
                String p = GameType.QuestDraft.getDeckFormat().getDeckConformanceProblem(g.getHumanDeck());
                if (p != null) c.addProperty("problem", p);
            }
            m.add("current", c);
        }
        return m;
    }

    /**
     * Joins a tournament and drafts it, as QuestTournamentController.startDraft and the drafting screen
     * do: Forge takes the fee (QuestEventDraft.enter), the picks go to the browser as `draft` messages,
     * and the finished draft is kept as the quest's tournament deck (QuestDraftUtils.completeDraft).
     * Stopping the draft gives the fee back (QuestTournamentController.cancelDraft). False when stopped.
     */
    static boolean joinDraft(int i, Limited.DraftRun run, Consumer<JsonObject> out) throws InterruptedException {
        QuestController q = need();
        QuestAchievements a = q.getAchievements();
        if (a.getDraftEvents() == null || i < 0 || i >= a.getDraftEvents().size()) throw new Refused("questFailed", "That tournament isn't offered any more.");
        QuestEventDraft e = a.getDraftEvents().get(i);
        if (e.canEnter()) throw new Refused("questCredits", "You need " + (e.getEntryFee() - q.getAssets().getCredits()) + " more credits.");
        QuestUtil.setDraftEvent(e);
        BoosterDraft d = e.enter();
        if (!run.picks(d, out)) {
            q.getAssets().addCredits(e.getEntryFee());
            q.getAchievements().deleteDraft(e);
            q.save();
            return false;
        }
        d.postDraftActions();
        DeckGroup g = new DeckGroup(QuestEventDraft.DECK_NAME);
        Deck human = new Deck(d.getHumanPlayer().getDeck(), QuestEventDraft.DECK_NAME);
        Deck[] ai = Limited.DraftRun.keepNotes(d, human);
        g.setHumanDeck(human);
        g.addAiDecks(ai);
        QuestDraftUtils.completeDraft(g);
        return true;
    }

    /** Starts the tournament once the deck is built (QuestTournamentController.startTournament). */
    static void startTournament() {
        QuestController q = need();
        DeckGroup g = q.getDraftDecks().get(QuestEventDraft.DECK_NAME);
        if (g == null || q.getAchievements().getCurrentDraft() == null) throw new Refused("questFailed", "Draft a tournament first.");
        String p = GameType.QuestDraft.getDeckFormat().getDeckConformanceProblem(g.getHumanDeck());
        if (p != null && FModel.getPreferences().getPrefBoolean(FPref.ENFORCE_DECK_LEGALITY)) throw new IllegalQuestDeck("Your tournament deck isn't legal: " + p);
        tournaments(new QuestDraftUtils.Mode[]{QuestDraftUtils.Mode.PREPARE_DECK}).startTournament();
    }

    /** Spends a draft token on a tournament of the player's choosing (QuestTournamentController.spendToken: Forge asks). */
    static void spendToken() { need(); tournaments(new QuestDraftUtils.Mode[]{QuestDraftUtils.Mode.SELECT_TOURNAMENT}).spendToken(); }

    /** Leaves the tournament, or collects its prizes (QuestTournamentController.endTournamentAndAwardPrizes: Forge asks and shows them). */
    static void leaveTournament() {
        need();
        tournaments(new QuestDraftUtils.Mode[]{QuestDraftUtils.Mode.TOURNAMENT_ACTIVE}).endTournamentAndAwardPrizes();
        qc().save();
    }

    /**
     * The tournament's next match for the player, as Forge's own client plays them
     * (QuestTournamentController.startNextMatch on the mobile client): matches between two AI players
     * are decided by Forge's simulation (QuestDraftUtils.injectRandomMatchOutcome) until the next is
     * the player's. Null when the player has no match left.
     */
    static Start draftStart(boolean allowIllegal) {
        QuestController q = need();
        QuestEventDraft d = q.getAchievements().getCurrentDraft();
        if (d == null || !d.isStarted()) throw new Refused("questFailed", "Start the tournament first.");
        if (!d.playerHasMatchesLeft()) return null;
        int place;
        int opponent;
        for (int guard = 0; ; guard++) {
            place = QuestBracket.nextPlace(d.getStandings(), QuestEventDraft.UNDETERMINED);
            if (place < 0 || guard > QuestBracket.PLACES) return null;
            opponent = QuestBracket.humanOpponent(d.getStandings(), place, QuestEventDraft.HUMAN);
            if (opponent >= 0) break;
            QuestDraftUtils.injectRandomMatchOutcome(false);
        }
        if (!allowIllegal) {
            String p = QuestDraftUtils.getDeckLegality();
            if (p != null) throw new IllegalQuestDeck("Your tournament deck isn't legal: " + p);
        }
        DeckGroup g = q.getAssets().getDraftDeckStorage().get(QuestEventDraft.DECK_NAME);
        int ai = QuestBracket.aiIndex(d.getStandings(), opponent);
        String aiName = d.getAINames()[ai];
        MatchTuning tuning = new MatchTuning() {
            @Override public void rules(GameRules r) {
                // QuestDraftUtils.createQuestDraftRuleset
                var prefs = FModel.getPreferences();
                r.setPlayForAnte(false);
                r.setMatchAnteRarity(false);
                r.setGamesPerMatch(3);
                r.setManaBurn(prefs.getPrefBoolean(FPref.LEGACY_MANABURN));
                r.setOrderCombatants(prefs.getPrefBoolean(FPref.LEGACY_ORDER_COMBATANTS));
                r.setUseGrayText(prefs.getPrefBoolean(FPref.UI_GRAY_INACTIVE_TEXT));
            }
        };
        return new Start("draft", d.getTitle(), g.getHumanDeck(), g.getAiDecks().get(ai), aiName, null, GameType.QuestDraft, false, tuning);
    }

    /**
     * A tournament game is over (QuestDraftWinLose.showRewards): once the match is over, its winner
     * takes the place in the bracket. Quitting before then forfeits the match to the opponent.
     */
    static Finished draftResult(GameView view, String opponent) {
        boolean over = view.isMatchOver();
        QuestEventDraft d = qc().getAchievements().getCurrentDraft();
        if (over && d != null) {
            d.setWinner(view.getWinningPlayerName());
            qc().save();
        }
        JsonObject m = result(view, over, null);
        m.addProperty("draft", true);
        if (d != null) m.addProperty("matchesLeft", d.playerHasMatchesLeft());
        Runnable quit = over ? null : () -> {
            QuestEventDraft cur = qc().getAchievements().getCurrentDraft();
            if (cur != null) { cur.setWinner(opponent); qc().save(); }
        };
        return new Finished(m, quit);
    }
}
