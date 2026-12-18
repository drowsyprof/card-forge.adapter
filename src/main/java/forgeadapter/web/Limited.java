package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.StaticData;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckGroup;
import forge.deck.DeckSection;
import forge.gamemodes.limited.BoosterDraft;
import forge.gamemodes.limited.LimitedDeckEvaluator;
import forge.gamemodes.limited.LimitedPoolType;
import forge.gamemodes.limited.SealedCardPoolGenerator;
import forge.gamemodes.limited.SealedDeckBuilder;
import forge.gamemodes.limited.WinstonDraft;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.util.storage.IStorage;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * Forge's limited events: Sealed pools, booster drafts and Winston drafts, kept as Forge keeps them
 * (DeckGroups in its decks folder: decks/sealed, decks/draft, decks/winston), so an event made here
 * shows in Forge's own client and the other way round. Each event is the player's deck, which holds
 * the whole pool (the deck in Main, the rest in Sideboard), and the AI players' decks.
 *
 * <p>The setup runs Forge's own code, whose questions (which block, which packs, which cube) reach
 * the browser through SetupAsker. The picks of a draft go to the browser as `draft` messages and come
 * back as `draftPick`.
 */
final class Limited {
    private Limited() { }

    /** The kinds of event, by the code the protocol uses. */
    static final List<String> KINDS = List.of("sealed", "draft", "winston");

    static IStorage<DeckGroup> storage(String kind) {
        return switch (kind) {
            case "sealed" -> FModel.getDecks().getSealed();
            case "draft" -> FModel.getDecks().getDraft();
            case "winston" -> FModel.getDecks().getWinston();
            // The current quest's Quest Draft tournament deck (QuestController.getDraftDecks), kept in its save.
            case "questDraft" -> {
                if (FModel.getQuest().getAssets() == null) throw new IllegalArgumentException("Load a quest first.");
                yield FModel.getQuest().getDraftDecks();
            }
            default -> throw new IllegalArgumentException("Unknown kind of limited event: " + kind);
        };
    }

    /** Forge's pool types for Sealed and drafts, by the name the protocol uses (LimitedPoolType's). */
    static LimitedPoolType poolType(String name) {
        try { return LimitedPoolType.valueOf(name); }
        catch (IllegalArgumentException | NullPointerException e) { throw new IllegalArgumentException("Unknown pool: " + name); }
    }

    static DeckGroup event(String kind, String name) {
        DeckGroup g = name == null ? null : storage(kind).get(name);
        if (g == null || g.getHumanDeck() == null) throw new IllegalArgumentException("There is no " + kind + " event named " + name + ".");
        return g;
    }

    /** The game type an event's games are played as: Forge plays drafts as Draft (CommanderDraft with a commander), Sealed as Sealed. */
    static forge.game.GameType gameType(String kind, Deck deck) {
        if (kind.equals("sealed")) return forge.game.GameType.Sealed;
        if (kind.equals("winston")) return forge.game.GameType.Winston;
        if (kind.equals("questDraft")) return forge.game.GameType.QuestDraft;
        // A Commander draft's deck plays and is checked as one before its commander is chosen, too.
        return commander(deck) || commanderDraft(deck) ? forge.game.GameType.CommanderDraft : forge.game.GameType.Draft;
    }

    static boolean commander(Deck deck) {
        CardPool c = deck.get(DeckSection.Commander);
        return c != null && !c.isEmpty();
    }

    /** A deck id naming an event's deck for a seat: limited:<kind>/<event name> (DeckCatalog.get). */
    static final String DECK_PREFIX = "limited:";

    /**
     * The player's deck of an event named by a deck id (DECK_PREFIX): its main deck (and commander),
     * named after the event. Unknown kinds and events throw.
     */
    static Deck deckOf(String id) {
        String rest = id.substring(DECK_PREFIX.length());
        int slash = rest.indexOf('/');
        if (slash < 0) throw new IllegalArgumentException("Unknown deck: " + id);
        String kind = rest.substring(0, slash);
        if (!KINDS.contains(kind)) throw new IllegalArgumentException("Unknown kind of limited event: " + kind);
        Deck human = event(kind, rest.substring(slash + 1)).getHumanDeck();
        Deck d = new Deck(human.getName());
        d.getMain().addAll(human.getMain());
        if (human.has(DeckSection.Commander)) d.getOrCreate(DeckSection.Commander).addAll(human.get(DeckSection.Commander));
        d.getTags().addAll(human.getTags());
        return d;
    }

    /** The deck tag that names the product an event was opened or drafted from (Forge's product name). */
    static final String TAG_PRODUCT = "limitedProduct";

    /**
     * The sets an event's pool comes from: the edition codes of its cards, basic lands aside, in
     * order. An M15 prerelease pool is M15 and PM15 (the hunt's promo).
     */
    static List<String> sets(Deck d) {
        java.util.TreeSet<String> codes = new java.util.TreeSet<>();
        for (PaperCard c : poolCards(d)) {
            if (c.getRules().getType().isBasicLand()) continue;
            codes.add(c.getEdition());
        }
        return new ArrayList<>(codes);
    }

    /** Every event of every kind: { kind, name, opponents, deck, pool, sets, product, commander, problem }. */
    static JsonObject listJson() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "limitedEvents");
        JsonArray list = new JsonArray();
        for (String kind : KINDS) {
            for (DeckGroup g : storage(kind)) {
                Deck d = g.getHumanDeck();
                if (d == null) continue;
                JsonObject o = new JsonObject();
                o.addProperty("kind", kind);
                o.addProperty("name", g.getName());
                o.addProperty("opponents", g.getAiDecks().size());
                o.addProperty("deck", d.getMain().countAll());
                o.addProperty("pool", pool(d).values().stream().mapToInt(Integer::intValue).sum());
                JsonArray sets = new JsonArray();
                for (String c : sets(d)) sets.add(c);
                o.add("sets", sets);
                String product = LimitedPool.tagValue(d.getTags(), TAG_PRODUCT);
                if (product != null) o.addProperty("product", product);
                if (commander(d)) o.addProperty("commander", true);
                String p = gameType(kind, d).getDeckFormat().getDeckConformanceProblem(d);
                if (p != null) o.addProperty("problem", p);
                list.add(o);
            }
        }
        m.add("events", list);
        return m;
    }

    /** One event for the deck builder: the player's deck by section, and the opponents' deck names and colours. */
    static JsonObject eventJson(String kind, String name) {
        DeckGroup g = event(kind, name);
        JsonObject m = new JsonObject();
        m.addProperty("type", "limitedEvent");
        m.addProperty("kind", kind);
        m.addProperty("name", g.getName());
        m.add("sections", DeckEditing.sectionsJson(g.getHumanDeck()));
        // The main deck's size under the event's rules (Forge's DeckFormat: 40 for Draft and Sealed, 59 and a commander for a Commander draft).
        var range = gameType(kind, g.getHumanDeck()).getDeckFormat().getMainRange();
        if (commanderDraft(g.getHumanDeck())) {
            m.addProperty("commanderDraft", true);
            m.add("commanders", commandersJson(g.getHumanDeck()));
        }
        if (range != null) m.addProperty("mainMin", range.getMinimum());
        JsonArray opps = new JsonArray();
        for (Deck d : g.getAiDecks()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", d.getName());
            o.addProperty("colors", colors(d));
            opps.add(o);
        }
        m.add("opponents", opps);
        String p = gameType(kind, g.getHumanDeck()).getDeckFormat().getDeckConformanceProblem(g.getHumanDeck());
        if (p != null) m.addProperty("problem", p);
        return m;
    }

    /** Every card of a deck's pool, each printing once per copy. */
    private static List<PaperCard> poolCards(Deck d) {
        List<PaperCard> out = new ArrayList<>();
        for (DeckSection s : List.of(DeckSection.Commander, DeckSection.Main, DeckSection.Sideboard)) {
            CardPool p = d.get(s);
            if (p != null) out.addAll(p.toFlatList());
        }
        return out;
    }

    /** The tags that mark a table draft's events: the draft, and the lobby seat whose person drafted it. */
    static final String TAG_TABLE = "tableDraft", TAG_TABLE_SEAT = "tableSeat";

    /**
     * Saves a table draft (TableDraft) as one event for each person at the table, as Forge's network
     * draft hands each person their own pool (BoosterDraftHost.addFinishDraft): their picks, and the
     * AI drafters' decks as the opponents, each built as Forge builds them (LimitedPlayerAI.buildDeck),
     * with every drafter's draft notes. Returns each pod seat's event name; null for AI seats.
     */
    static String[] saveTable(BoosterDraft d, int[] lobbySeat, String[] names, String tableId) {
        return saveTable(d, lobbySeat, names, tableId, new boolean[lobbySeat.length]);
    }

    /**
     * As above; a pod seat with `build` set also gets its main deck built from its picks
     * (buildFromPicks, as Forge builds a Sealed deck), the rest of its picks staying in the sideboard.
     */
    static String[] saveTable(BoosterDraft d, int[] lobbySeat, String[] names, String tableId, boolean[] build) {
        return saveTable(d, lobbySeat, names, tableId, build, null);
    }

    /** As above; `aiOut`, when given, gets each Forge AI drafter's built deck, in pod order (the pod's AI seats). */
    static String[] saveTable(BoosterDraft d, int[] lobbySeat, String[] names, String tableId, boolean[] build, List<Deck> aiOut) {
        List<forge.gamemodes.limited.LimitedPlayer> players = d.getAllPlayers();
        String land = forge.gamemodes.limited.IBoosterDraft.LAND_SET_CODE[0] != null ? forge.gamemodes.limited.IBoosterDraft.LAND_SET_CODE[0].getCode() : null;
        List<Deck> ai = new ArrayList<>();
        for (var p : players) {
            if (!(p instanceof forge.gamemodes.limited.LimitedPlayerAI a)) continue;
            Deck deck = a.buildDeck(land);
            deck.setDraftNotes(a.getSerializedDraftNotes());
            ai.add(deck);
        }
        if (aiOut != null) aiOut.addAll(ai);
        String[] out = new String[players.size()];
        for (int i = 0; i < players.size(); i++) {
            var p = players.get(i);
            if (p instanceof forge.gamemodes.limited.LimitedPlayerAI) continue;
            String name = newName("draft", d.getProductName() + " · " + names[i]);
            Deck human = new Deck(p.getDeck(), name);
            if (i < build.length && build[i]) { if (d.isCommanderDraft()) buildCommanderFromPicks(human, land); else buildFromPicks(human, land); }
            human.setDirectory(storage("draft").getName());
            human.setDraftNotes(p.getSerializedDraftNotes());
            tagDraft(d, human);
            human.getTags().add(TAG_TABLE + ":" + tableId);
            human.getTags().add(TAG_TABLE_SEAT + ":" + lobbySeat[i]);
            DeckGroup g = new DeckGroup(name);
            g.setHumanDeck(human);
            for (Deck x : ai) g.addAiDeck(new Deck(x, x.getName()));
            storage("draft").add(g);
            out[i] = name;
        }
        return out;
    }

    /**
     * Builds a drafted deck's main deck from its picks (the sideboard) as Forge builds a deck from a
     * pool it didn't draft itself: SealedDeckBuilder, which takes the two colours of the pool's
     * best-ranked third (CardRanker) and builds as an AI drafter's deck is built. Basic lands come
     * from `land`, the draft's land set. The picks not in the deck stay in the sideboard.
     */
    static void buildFromPicks(Deck deck, String land) {
        var pool = deck.getOrCreate(forge.deck.DeckSection.Sideboard);
        List<forge.item.PaperCard> picks = pool.toFlatList();
        if (picks.isEmpty()) return;
        Deck built = new forge.gamemodes.limited.SealedDeckBuilder(new ArrayList<>(picks)).buildDeck(land);
        var main = deck.getOrCreate(forge.deck.DeckSection.Main);
        main.clear();
        for (var e : built.getMain()) {
            main.add(e.getKey(), e.getValue());
            // A pick in the deck leaves the sideboard; basic lands come from outside the pool.
            int inPool = pool.count(e.getKey());
            if (inPool > 0) pool.remove(e.getKey(), Math.min(inPool, e.getValue()));
        }
    }

    /**
     * Builds a Commander draft deck from its picks (the sideboard) as Forge builds its AI drafters'
     * when they drafted no commander (CommanderLimitedPlayerAI.buildDeck): CommanderDraftDeckBuilder
     * picks a commander, and a partner where it can, from the pool's colours, and builds the main deck
     * around them. Basic lands come from `land`. The picks not in the deck stay in the sideboard.
     * Depends on Forge's CommanderDraftDeckBuilder and CommanderDeckColors; recheck on an upgrade.
     */
    static void buildCommanderFromPicks(Deck deck, String land) {
        var pool = deck.getOrCreate(forge.deck.DeckSection.Sideboard);
        List<forge.item.PaperCard> picks = pool.toFlatList();
        if (picks.isEmpty()) return;
        Deck built = new forge.gamemodes.limited.CommanderDraftDeckBuilder(new ArrayList<>(picks),
            new forge.gamemodes.limited.CommanderDeckColors()).buildDeck(land);
        for (forge.deck.DeckSection section : List.of(forge.deck.DeckSection.Commander, forge.deck.DeckSection.Main)) {
            var from = built.get(section);
            var to = deck.getOrCreate(section);
            to.clear();
            if (from == null) continue;
            for (var e : from) {
                to.add(e.getKey(), e.getValue());
                int inPool = pool.count(e.getKey());
                if (inPool > 0) pool.remove(e.getKey(), Math.min(inPool, e.getValue()));
            }
        }
        forge.gamemodes.limited.CommanderDraftUtil.markCommanderDraftDeck(deck);
    }

    /**
     * The deck tags that mark a Commander draft's deck (as Forge tags a network event's decks,
     * NetworkEvent.setEventTags). Events drafted before Forge worked out free commanders from the
     * drafted cards also carry their free commander's name (TAG_FREE_COMMANDER), still read.
     */
    static final String TAG_DRAFT_TYPE = "draftType", TAG_FREE_COMMANDER = "freeCommander";

    /**
     * Tags a just-drafted deck from Forge's draft with its product (TAG_PRODUCT); a Commander draft
     * (BoosterDraft.isCommanderDraft) also gets our tag and Forge's own (CommanderDraftUtil.markCommanderDraftDeck, which LimitedMatch reads).
     */
    static void tagDraft(BoosterDraft d, Deck human) {
        if (d.getProductName() != null) human.getTags().add(TAG_PRODUCT + ":" + d.getProductName());
        if (!d.isCommanderDraft()) return;
        human.getTags().add(TAG_DRAFT_TYPE + ":Commander");
        forge.gamemodes.limited.CommanderDraftUtil.markCommanderDraftDeck(human);
    }

    /**
     * Whether an event's deck is a Commander draft's: tagged so when drafted (tagDraft, or Forge's
     * CommanderDraftUtil.isCommanderDraftDeck, which also takes a deck with a commander). An untagged
     * event counts when Forge would draft its pool as Commander: every card but the basic lands from
     * an edition Forge drafts as Commander (DeckFormat.isCommanderDraft).
     */
    static boolean commanderDraft(Deck d) {
        if ("Commander".equals(LimitedPool.tagValue(d.getTags(), TAG_DRAFT_TYPE))) return true;
        if (forge.gamemodes.limited.CommanderDraftUtil.isCommanderDraftDeck(d)) return true;
        return forge.deck.DeckFormat.isCommanderDraft(poolCards(d));
    }

    /**
     * A Commander draft's free commanders, that the pool doesn't have: the free commanders of the
     * editions its cards come from (DeckFormat.getFreeCommanders, as Forge's CommanderDraftDeckBuilder
     * offers them), and an older event's tagged one.
     */
    static List<PaperCard> freeCommanders(Deck d) {
        List<PaperCard> pool = poolCards(d);
        java.util.Set<String> have = new java.util.HashSet<>();
        for (PaperCard c : pool) have.add(c.getName());
        List<String> names = new ArrayList<>(forge.deck.DeckFormat.getFreeCommanders(pool));
        String tagged = LimitedPool.tagValue(d.getTags(), TAG_FREE_COMMANDER);
        if (tagged != null && !tagged.isEmpty()) names.add(tagged);
        List<PaperCard> out = new ArrayList<>();
        for (String n : names) {
            if (have.contains(n) || out.stream().anyMatch(c -> c.getName().equals(n))) continue;
            PaperCard c = StaticData.instance().getCommonCards().getCard(n);
            if (c != null) out.add(c);
        }
        return out;
    }

    /**
     * A Commander draft's commanders to choose from, as Forge's CommanderDraftDeckBuilder gathers
     * them: the pool's cards that can be commanders, then the free ones (`free`). A card that can
     * take a partner among them has `partner` and `partners`, the ones it can be paired with under
     * Commander draft's rule (CardRules.canBePartnerCommanders, with the partnership an edition
     * implies for monocoloured commanders: DeckFormat.hasImpliedPartnership).
     */
    static JsonArray commandersJson(Deck d) {
        List<PaperCard> pool = poolCards(d);
        List<PaperCard> list = new ArrayList<>();
        for (PaperCard c : pool) {
            if (c.getRules().canBeCommander() && list.stream().noneMatch(x -> x.getName().equals(c.getName()))) list.add(c);
        }
        List<PaperCard> free = freeCommanders(d);
        list.addAll(free);
        boolean implied = forge.deck.DeckFormat.hasImpliedPartnership(pool);
        JsonArray a = new JsonArray();
        for (PaperCard c : list) {
            JsonObject o = DeckEditing.card(c, null);
            if (free.contains(c)) o.addProperty("free", true);
            JsonArray with = new JsonArray();
            for (PaperCard p : list) if (p != c && c.getRules().canBePartnerCommanders(p.getRules(), implied)) with.add(p.getName());
            if (!with.isEmpty()) {
                o.addProperty("partner", true);
                o.add("partners", with);
            }
            a.add(o);
        }
        return a;
    }

    static String colors(Deck d) {
        int mask = 0;
        for (var e : d.getMain()) mask |= e.getKey().getRules().getColor().getColor();
        forge.card.ColorSet cs = forge.card.ColorSet.fromMask(mask);
        StringBuilder b = new StringBuilder();
        if (cs.hasWhite()) b.append('W');
        if (cs.hasBlue()) b.append('U');
        if (cs.hasBlack()) b.append('B');
        if (cs.hasRed()) b.append('R');
        if (cs.hasGreen()) b.append('G');
        return b.toString();
    }

    /** A deck's whole pool by card name: every section, as the player opened or drafted it. */
    static Map<String, Integer> pool(Deck d) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (DeckSection s : List.of(DeckSection.Commander, DeckSection.Main, DeckSection.Sideboard)) {
            CardPool p = d.get(s);
            if (p != null) for (var e : p) m.merge(e.getKey().getName(), e.getValue(), Integer::sum);
        }
        return m;
    }

    /**
     * Saves the player's deck for an event: `main` and `commander` are lists of { name, count }, taken
     * from the pool (any number of basic lands besides, LimitedPool); the rest of the pool goes to the
     * sideboard. Each card keeps the printing it has in the pool.
     */
    static void saveDeck(String kind, String name, JsonArray main, JsonArray commander) {
        DeckGroup g = event(kind, name);
        Deck old = g.getHumanDeck();
        Map<String, PaperCard> printing = new LinkedHashMap<>();
        for (DeckSection s : List.of(DeckSection.Commander, DeckSection.Main, DeckSection.Sideboard)) {
            CardPool p = old.get(s);
            if (p != null) for (var e : p) printing.putIfAbsent(e.getKey().getName(), e.getKey());
        }
        Map<String, Integer> mainCounts = counts(main), cmdCounts = counts(commander);
        Map<String, Integer> all = new LinkedHashMap<>(mainCounts);
        cmdCounts.forEach((k, v) -> all.merge(k, v, Integer::sum));
        Map<String, Integer> pool = pool(old);
        Map<String, Integer> allowed = pool;
        if (commanderDraft(old)) {
            List<String> free = new ArrayList<>();
            for (PaperCard c : freeCommanders(old)) { free.add(c.getName()); printing.putIfAbsent(c.getName(), c); }
            // A free commander may only be the commander.
            for (String n : free) if (mainCounts.containsKey(n)) throw new IllegalArgumentException(n + " can only be your commander.");
            allowed = LimitedPool.withFree(pool, free);
        }
        String problem = LimitedPool.problem(allowed, all);
        if (problem != null) throw new IllegalArgumentException(problem);
        Deck d = new Deck(old.getName());
        d.getMain().addAll(cards(mainCounts, printing));
        CardPool cmd = cards(cmdCounts, printing);
        if (!cmd.isEmpty()) d.getOrCreate(DeckSection.Commander).addAll(cmd);
        d.getOrCreate(DeckSection.Sideboard).addAll(cards(LimitedPool.rest(pool, all), printing));
        d.setDirectory(old.getDirectory());
        d.setDraftNotes(old.getDraftNotes()); // Conspiracy's draft notes, which games read (DraftRun.keepNotes)
        d.getTags().addAll(old.getTags()); // what kind of draft it was (tagDraft)
        g.setHumanDeck(d);
        storage(kind).add(g);
        if (kind.equals("questDraft")) FModel.getQuest().save();
    }

    private static Map<String, Integer> counts(JsonArray list) {
        Map<String, Integer> m = new LinkedHashMap<>();
        if (list == null) return m;
        for (JsonElement e : list) {
            JsonObject o = e.getAsJsonObject();
            int n = o.has("count") ? o.get("count").getAsInt() : 1;
            if (n < 0 || n > 250) throw new IllegalArgumentException("Bad count for " + o.get("name"));
            if (n > 0) m.merge(o.get("name").getAsString(), n, Integer::sum);
        }
        return m;
    }

    private static CardPool cards(Map<String, Integer> counts, Map<String, PaperCard> printing) {
        CardPool p = new CardPool();
        for (var e : counts.entrySet()) {
            PaperCard c = printing.get(e.getKey());
            if (c == null) c = StaticData.instance().getCommonCards().getCard(e.getKey());
            if (c == null) throw new IllegalArgumentException("Forge has no card named " + e.getKey() + ".");
            p.add(c, e.getValue());
        }
        return p;
    }

    static void delete(String kind, String name) {
        event(kind, name);
        storage(kind).delete(name);
    }

    /** A name for a new event that no event of its kind has: the product and the time. */
    static String newName(String kind, String product) {
        String base = (product == null || product.isBlank() ? kind : product).replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        base = base + " " + new SimpleDateFormat("yyyy-MM-dd HH.mm").format(new Date());
        String name = base;
        for (int i = 2; storage(kind).contains(name); i++) name = base + " (" + i + ")";
        return name;
    }

    /**
     * A Sealed event as Forge's SealedCardPoolGenerator.generateSealedDeck makes one, without its name
     * prompt: the player's pool, and seven AI pools, each built into a deck by Forge's SealedDeckBuilder
     * and ranked. Null when the setup was cancelled.
     */
    static DeckGroup newSealed(LimitedPoolType type) {
        SealedCardPoolGenerator sd = new SealedCardPoolGenerator(type);
        if (sd.isEmpty()) return null;
        CardPool human = sd.getCardPool(true);
        if (human == null) return null;
        String name = newName("sealed", productName(sd));
        Deck deck = new Deck(name);
        deck.getTags().add(TAG_PRODUCT + ":" + productName(sd));
        deck.getOrCreate(DeckSection.Sideboard).addAll(human);
        DeckGroup sealed = new DeckGroup(name);
        deck.setDirectory(storage("sealed").getName());
        sealed.setHumanDeck(deck);
        for (int i = 0; i < 7; i++) {
            try {
                CardPool ai = sd.getCardPool(false);
                if (ai == null) return null;
                sealed.addAiDeck(new SealedDeckBuilder(ai.toFlatList()).buildDeck(sd.getLandSetCode()));
            } catch (IllegalStateException e) {
                break; // Forge ran out of cards for more pools
            }
        }
        sealed.rankAiDecks(new LimitedDeckEvaluator.LimitedDeckComparer());
        storage("sealed").add(sealed);
        return sealed;
    }

    /** SealedCardPoolGenerator's product name (private in Forge), or null. */
    private static String productName(SealedCardPoolGenerator sd) {
        try {
            java.lang.reflect.Field f = SealedCardPoolGenerator.class.getDeclaredField("productName");
            f.setAccessible(true);
            return (String) f.get(sd);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "Sealed";
        }
    }

    /**
     * A draft in progress: its picks wait on the browser's answers. It is the draft's log (Forge's
     * IDraftLog, which Forge's drafting screen shows for Conspiracy): what the draft-matters cards did,
     * sent with each pick as `log`.
     */
    static final class DraftRun implements forge.gamemodes.limited.IDraftLog {
        private final BlockingQueue<JsonObject> answers = new LinkedBlockingQueue<>();
        private final List<String> log = new java.util.concurrent.CopyOnWriteArrayList<>();
        private volatile boolean cancelled;
        final String kind;

        DraftRun(String kind) { this.kind = kind; }

        void answer(JsonObject m) { answers.offer(m); }

        void cancel() { cancelled = true; answers.offer(new JsonObject()); }

        boolean cancelled() { return cancelled; }

        @Override
        public void addLogEntry(String message) { if (message != null && !message.isBlank()) log.add(message); }

        List<String> logLines() { return List.copyOf(log); }

        /**
         * Keeps each drafter's draft notes in their deck, as Forge's deck editor does when a draft
         * ends (FDeckEditor.completeDraft): Conspiracy's cards read them in games (Match copies a
         * deck's notes to its player). Sets the player's deck's and returns the AI decks, built once.
         */
        static Deck[] keepNotes(BoosterDraft d, Deck human) {
            human.setDraftNotes(d.getHumanPlayer().getSerializedDraftNotes());
            Deck[] ai = d.getComputerDecks();
            forge.gamemodes.limited.LimitedPlayer[] players = d.getOpposingPlayers();
            for (int i = 0; i < ai.length && i < players.length; i++) ai[i].setDraftNotes(players[i].getSerializedDraftNotes());
            return ai;
        }

        private JsonObject take() throws InterruptedException {
            JsonObject a = answers.take();
            return cancelled ? null : a;
        }

        /**
         * Runs a booster draft to its end as Forge's drafting screen does (DraftingProcessScreen):
         * each of the player's packs goes out, each pick comes back, and Forge's AI drafters pick in
         * between. Saves the event and returns it, or null when cancelled.
         */
        DeckGroup booster(BoosterDraft d, Consumer<JsonObject> out) throws InterruptedException {
            if (!picks(d, out)) return null;
            d.postDraftActions();
            String name = newName("draft", d.getProductName());
            DeckGroup g = new DeckGroup(name);
            Deck human = new Deck(d.getHumanPlayer().getDeck(), name);
            human.setDirectory(storage("draft").getName());
            Deck[] ai = keepNotes(d, human);
            tagDraft(d, human);
            g.setHumanDeck(human);
            g.addAiDecks(ai);
            storage("draft").add(g);
            return g;
        }

        /** The picks of a booster draft, to its last pack (Quest Draft uses them too). False when cancelled. */
        boolean picks(BoosterDraft d, Consumer<JsonObject> out) throws InterruptedException {
            d.setLogEntry(this);
            int pick = 0, round = -1;
            while (d.hasNextChoice()) {
                CardPool pack = d.nextChoice();
                if (pack == null) break;
                if (d.getRound() != round) { round = d.getRound(); pick = 0; }
                pick++;
                List<PaperCard> cards = pack.toFlatList();
                JsonObject m = state("booster", d.getProductName(), d.getHumanPlayer().getDeck());
                m.addProperty("round", round);
                m.addProperty("rounds", d.getNumRounds());
                m.addProperty("pick", pick);
                m.addProperty("pass", DraftPass.direction(round));
                m.addProperty("players", d.getPodSize());
                m.add("pack", list(cards));
                if (!log.isEmpty()) m.add("log", strings(log));
                JsonObject notes = notesJson(d.getHumanPlayer().getDraftNotes());
                if (notes.size() > 0) m.add("notes", notes);
                while (true) {
                    out.accept(m);
                    JsonObject a = take();
                    if (a == null) return false;
                    int i = a.has("i") ? a.get("i").getAsInt() : -1;
                    if (i < 0 || i >= cards.size()) { m.addProperty("error", "Choose one of the pack's cards."); continue; }
                    d.setChoice(cards.get(i));
                    break;
                }
            }
            return true;
        }

        /**
         * Runs a Winston draft as Forge's Winston screen does (CEditorWinstonProcess): the player
         * looks at the active pile and takes it or passes; passing the last pile takes the top card of
         * the deck. Forge's AI takes its turn after each of the player's. Returns the saved event, or null.
         */
        DeckGroup winston(WinstonDraft w, Consumer<JsonObject> out) throws InterruptedException {
            Deck human = new Deck("Winston");
            human.getOrCreate(DeckSection.Sideboard);
            while (w.hasNextChoice()) {
                CardPool pile = w.nextChoice();
                if (pile == null) break;
                JsonObject m = state("winston", "Winston", human);
                m.addProperty("pile", w.getCurrentBoosterIndex() + 1);
                m.addProperty("piles", w.getNumPiles());
                m.addProperty("deckLeft", w.getDeckSize());
                m.add("pack", list(pile.toFlatList()));
                JsonObject a = null;
                while (a == null) {
                    out.accept(m);
                    a = take();
                    if (a == null) return null;
                    if (!a.has("take")) { m.addProperty("error", "Take the pile or pass it."); a = null; }
                }
                CardPool got = a.get("take").getAsBoolean() ? w.takeActivePile(true) : w.passActivePile(true);
                if (got != null) human.get(DeckSection.Sideboard).addAll(got);
            }
            String name = newName("winston", "Winston");
            DeckGroup g = new DeckGroup(name);
            Deck d = new Deck(human, name);
            d.setDirectory(storage("winston").getName());
            g.setHumanDeck(d);
            fillColorPreference(w);
            g.addAiDecks(w.getComputerDecks());
            storage("winston").add(g);
            return g;
        }

        /**
         * Works around a crash in Forge's Winston draft (Forge 2.0.17 (ef8103c8f1)): WinstonDraftAI.determineDeckColor
         * takes the first three colours of its private colorPreference list, but the code that fills
         * that list is commented out, so it is empty and building the AI's deck throws. Fills it as that
         * commented-out code meant to: the five colours, most drafted first, counted over the AI's picks.
         * Depends on WinstonDraft's private draftAI field, WinstonDraftAI's private colorPreference and
         * BoosterDraftAI's decks; if they change, this logs and does nothing.
         */
        @SuppressWarnings("unchecked")
        static void fillColorPreference(WinstonDraft w) {
            try {
                java.lang.reflect.Field ai = WinstonDraft.class.getDeclaredField("draftAI");
                ai.setAccessible(true);
                Object draftAI = ai.get(w);
                java.lang.reflect.Field pref = draftAI.getClass().getDeclaredField("colorPreference");
                pref.setAccessible(true);
                List<Byte> colors = (List<Byte>) pref.get(draftAI);
                if (colors.size() >= 3) return;
                java.lang.reflect.Field decks = forge.gamemodes.limited.BoosterDraftAI.class.getDeclaredField("decks");
                decks.setAccessible(true);
                List<List<PaperCard>> picks = (List<List<PaperCard>>) decks.get(draftAI);
                int[] count = new int[5];
                for (PaperCard c : picks.isEmpty() ? List.<PaperCard>of() : picks.get(0)) {
                    forge.card.ColorSet cs = c.getRules().getColor();
                    for (int i = 0; i < 5; i++) if (cs.hasAnyColor(forge.card.MagicColor.WUBRG[i])) count[i]++;
                }
                Integer[] order = {0, 1, 2, 3, 4};
                java.util.Arrays.sort(order, (x, y) -> count[y] - count[x]);
                colors.clear();
                for (int i : order) colors.add(forge.card.MagicColor.WUBRG[i]);
            } catch (ReflectiveOperationException | RuntimeException e) {
                System.err.println("Could not set the Winston AI's colours: " + e);
            }
        }

        private static JsonObject state(String draft, String product, Deck picked) {
            JsonObject m = new JsonObject();
            m.addProperty("type", "draft");
            m.addProperty("key", "draft");
            m.addProperty("draft", draft);
            if (product != null) m.addProperty("product", product);
            m.add("picked", DeckEditing.sectionsJson(picked));
            return m;
        }

        private static JsonArray strings(List<String> list) {
            JsonArray a = new JsonArray();
            for (String x : list) a.add(x);
            return a;
        }

        /** A drafter's notes (LimitedPlayer.getDraftNotes): { card name: [what was noted] }. */
        static JsonObject notesJson(Map<String, List<String>> notes) {
            JsonObject o = new JsonObject();
            if (notes == null) return o;
            for (var e : notes.entrySet()) {
                if (e.getValue() == null || e.getValue().isEmpty()) continue;
                o.add(e.getKey(), strings(e.getValue()));
            }
            return o;
        }

        private static JsonArray list(List<PaperCard> cards) {
            JsonArray a = new JsonArray();
            for (int i = 0; i < cards.size(); i++) {
                JsonObject c = DeckEditing.card(cards.get(i), null);
                c.addProperty("i", i);
                a.add(c);
            }
            return a;
        }
    }
}
