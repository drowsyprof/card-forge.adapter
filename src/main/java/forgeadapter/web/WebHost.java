package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import forge.deck.Deck;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.GameView;
import forge.game.card.CardView;
import forge.game.player.PlayerView;
import forge.game.player.RegisteredPlayer;
import forge.game.spellability.StackItemView;
import forge.game.zone.ZoneType;
import forge.gamemodes.match.HostedMatch;
import forge.interfaces.IGameController;
import forge.localinstance.properties.ForgeConstants;
import forge.player.GamePlayerUtil;
import forge.util.ITriggerEvent;
import forgeadapter.ForgeRuntime;
import forgeadapter.HeadlessGui;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Runs Forge for the seats we play (people in browsers, programs), against each other or
 * Forge's AI. Each seat has its own connections and its own Forge GUI.
 * Serves the game over a WebSocket at /ws, card images at /img, and its routes. Protocol: docs/adapter-protocol.md.
 * Usage, from the adapter's folder: node scripts/start.mjs, or
 * mvn -q compile exec:java -Dexec.mainClass=forgeadapter.web.WebHost
 */
public final class WebHost {
    static final ITriggerEvent CLICK = new ITriggerEvent() {
        @Override public int getButton() { return 1; }
        @Override public int getX() { return 0; }
        @Override public int getY() { return 0; }
    };

    /** The host's tables (Table, docs/multi-table.md): the main table first, then those the app's matches open. */
    private final List<Table> tables = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** The seat each connection is on, from its hello. */
    private final java.util.Map<Channel, Session> seatOf = new java.util.concurrent.ConcurrentHashMap<>();
    private final DeckCatalog catalog;
    /** A Play Online game's lobby before it starts: guests choose their own seats' decks (Lobby). */
    private final SetupAsker setupAsker;
    private HeadlessGui gui;
    /** Forge's "enforce deck legality" preference for each match the host starts (DeckLegality); never saved. */
    private final DeckLegality deckLegality = new DeckLegality(
        () -> forge.model.FModel.getPreferences().getPrefBoolean(forge.localinstance.properties.ForgePreferences.FPref.ENFORCE_DECK_LEGALITY),
        on -> forge.model.FModel.getPreferences().setPref(forge.localinstance.properties.ForgePreferences.FPref.ENFORCE_DECK_LEGALITY, String.valueOf(on)));
    /** Forge's Download Card Images, for Options (ImageDownloads). Its progress goes to every page but guests'. */
    private final ImageDownloads imageDownloads = new ImageDownloads(m -> { for (Session x : allSessions()) x.send(m.deepCopy()); });
    private final java.util.Map<String, java.util.function.Consumer<JsonObject>> extraMessages = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean adventureScreen;

    /** The main table, id 0: every mode the host had before tables. Its sessions are the seats' sessions, seat 0's the host's own page. */
    private final Table main = addTable(new Table(Table.MAIN));

    // ---------- What the host does besides seating players and playing Forge's games ----------
    // Each in a class of its own; they reach the host's tables, seats and games through Host.

    /** What those classes may use of the host (Host). */
    private final Host services = new Services();

    /** The HTTP and WebSocket server, and its routes. */
    private final HttpServer http = new HttpServer(services);
    /** The events of each game, for the app's records (GameEvents). */
    private final GameEvents records = new GameEvents(services);
    /** Forge's limited events and their rounds. */
    private final LimitedRunner limited = new LimitedRunner(services);
    /** Drafting with people at the table. */
    private final TableDraftRunner tableDraft = new TableDraftRunner(services);
    /** Sealed games dealt as Jumpstart. */
    private final SealedRunner sealed = new SealedRunner(services);
    /** Forge's puzzles. */
    private final PuzzleRunner puzzles = new PuzzleRunner(services);
    /** Forge's Quest mode. */
    private final QuestRunner quest = new QuestRunner(services);
    /** Forge's Planar Conquest. */
    private final ConquestRunner conquest = new ConquestRunner(services);
    /** Forge's gauntlets. */
    private final GauntletRunner gauntlet = new GauntletRunner(services);
    /** Matches between decks the app asks for (DeckMatches). */
    private final DeckMatches deckMatches = new DeckMatches(services);
    /** The app's own connections and its calls on them (ServerCalls). */
    private final ServerCalls serverCalls;

    private WebHost(DeckCatalog catalog) {
        this.catalog = catalog;
        this.serverCalls = new ServerCalls(catalog, tableDraft, deckMatches, this::table,
            () -> List.copyOf(http.routes.keySet()));
        this.setupAsker = new SetupAsker(session(0));
        route("/seats", (ctx, req) -> HttpServer.respond(ctx, HttpResponseStatus.OK, "application/json; charset=utf-8",
            seatsListing().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), "no-store"));
    }

    /**
     * GET /seats: the current game and its seats, as in the seats message, for a program to see
     * the seats before it joins one.
     */
    private JsonObject seatsListing() {
        JsonObject o = new JsonObject();
        SeatPlan p = main.plan;
        WebGuiGame first = null;
        for (WebGuiGame g : main.games) if (g != null) { first = g; break; }
        boolean inGame = first != null && first.getGameView() != null && !first.getGameView().isGameOver();
        o.addProperty("inGame", inGame);
        if (first != null) o.addProperty("gameNo", first.gameNo());
        o.add("seats", p == null ? new com.google.gson.JsonArray() : seatsMessage(p).get("seats"));
        // The other tables' games (the app's matches), each with its table.
        com.google.gson.JsonArray others = new com.google.gson.JsonArray();
        for (Table t : tables) {
            if (t.isMain() || t.plan == null) continue;
            WebGuiGame tf = null;
            for (WebGuiGame g : t.games) if (g != null) { tf = g; break; }
            JsonObject to = new JsonObject();
            to.addProperty("table", t.id);
            to.addProperty("inGame", tf != null && tf.getGameView() != null && !tf.getGameView().isGameOver());
            if (tf != null) to.addProperty("gameNo", tf.gameNo());
            to.add("seats", seatsMessage(t, t.plan).get("seats"));
            others.add(to);
        }
        if (!others.isEmpty()) o.add("tables", others);
        // The app adds its own listings (its table draft's seats).
        return o;
    }

    private JsonObject seatsMessage(SeatPlan p) { return seatsMessage(main, p); }

    private JsonObject seatsMessage(Table t, SeatPlan p) {
        return p.toJson(i -> t.session(i).connected(), t.deckNames);
    }

    /** The main table's session for a seat, made the first time it's used. */
    private Session session(int seat) { return main.session(seat); }

    private Table addTable(Table t) { tables.add(t); return t; }

    /** Every session at every table, for the host's own messages (decks, card images, the table door). */
    private List<Session> allSessions() {
        List<Session> out = new ArrayList<>();
        for (Table t : tables) out.addAll(t.sessions);
        out.addAll(serverCalls.sessions());
        return out;
    }

    /** The current game's GUI for a session's seat at its table, or null when the seat isn't a connection's seat in it. */
    private WebGuiGame gameFor(Session s) {
        return s.table == null ? null : s.table.gameFor(s.seat);
    }

    /** Every session at the main table, for messages about its game. */
    private void sendAll(JsonObject m) { main.sendAll(m); }

    /** The deck list to every page (the app leaves other seats' table draft decks out of a guest's). */
    private void sendDecks() {
        serverCalls.sendFacts(catalog.unsent(), null);
        JsonObject all = catalog.toJson();
        for (Session x : allSessions()) x.send(all.deepCopy());
    }

    /** Tells every seat who sits where and which seats have a connection. */
    private void sendSeats() { sendSeats(main); }

    /** Tells every seat at a table who sits where and which seats have a connection. */
    private void sendSeats(Table t) {
        SeatPlan p = t.plan;
        if (p == null) return;
        JsonObject m = seatsMessage(t, p);
        t.sendAll(m);
        // The app keeps each table's seats for its claims and /seats, whether or not a page is there.
        JsonObject toServer = m.deepCopy();
        toServer.addProperty("table", t.id);
        serverCalls.send(toServer);
    }

    /** A new game at a table (the app's `gameStarted` event), with its seats as `seats` lists them. */
    private void gameStarted(Table t, SeatPlan p) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "gameStarted");
        m.addProperty("table", t.id);
        m.add("seats", p.toJson(i -> t.session(i).connected(), t.deckNames).get("seats"));
        serverCalls.send(m);
    }

    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        Path res = ForgeRuntime.defaultRes();
        ForgeRuntime.start(res, true);
        ForgeRuntime.gui().invokeInEdtAndWait(WebHost::setPreferences);
        System.out.printf("Forge started in %d ms.%n", System.currentTimeMillis() - t0);
        DeckCatalog catalog = new DeckCatalog();
        catalog.add("precon", "Forge precons", res.resolve("quest/precons"));
        catalog.add("commander", "Forge Commander precons", res.resolve("quest/commanderprecons"));
        // The player's own decks: Forge's decks folder, where Forge's deck editor keeps them.
        Path decks = Path.of(forge.localinstance.properties.ForgeConstants.DECK_BASE_DIR);
        catalog.addMine(decks);
        // The player's Adventure saves: their decks to play and edit, their characters' portraits.
        Campaign campaign = Campaign.forge();
        catalog.addCampaign(campaign);
        WebHost host = new WebHost(catalog);
        host.deckEditing = new DeckEditing(catalog, decks, campaign);
        // The card list for the client's search (DeckEditing.serveCardList).
        host.route("/cards.json", host.deckEditing::serveCardList);
        host.route("/campaign/portrait", (ctx, req) -> {
            var q = new io.netty.handler.codec.http.QueryStringDecoder(req.uri()).parameters();
            byte[] png = null;
            try { png = campaign.portrait(q.getOrDefault("save", List.of("")).get(0)); }
            catch (IllegalArgumentException e) { /* no such save */ }
            if (png == null) HttpServer.respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0], "no-store");
            else HttpServer.respond(ctx, HttpResponseStatus.OK, "image/png", png, "public, max-age=86400");
        });
        host.gui = ForgeRuntime.gui();
        host.http.images = new CardImages(host.gui);
        host.adventure = AdventureLauncher.fromEnv(System.getenv());
        if (host.adventure != null) Runtime.getRuntime().addShutdownHook(new Thread(host.adventure::stop, "Adapter-AdventureStop"));
        host.http.serve(port());
    }

    /** The deck editor's messages (DeckEditing), or null where this host has no decks folder of its own. */
    private DeckEditing deckEditing;

    /**
     * Answers the deck editor: to the connection that asked, since a search or a deck is one page's.
     * Saving and deleting write to this computer's decks folder, so only the app's own connections may.
     */
    private void deckMessage(Session s, Channel ch, String t, JsonObject m) {
        if (deckEditing == null) { s.sendTo(ch, errorMessage("This host has no decks folder to edit.", "deckFailed")); return; }
        try {
            List<JsonObject> replies = deckEditing.handle(t, m);
            s.sendTo(ch, replies.get(0));
            // A saved or deleted deck changes the deck list every page shows: sent after the reply,
            // since reading every deck again can take longer than the client waits for one.
            if (DeckEditing.WRITES.contains(t)) sendDecks();
        } catch (IllegalArgumentException e) {
            JsonObject err = errorMessage(e.getMessage(), e instanceof DeckEditing.Refused r ? r.code : "deckFailed");
            if (m.has("ref")) err.add("ref", m.get("ref"));
            s.sendTo(ch, err);
        }
    }

    /** Starts Adventure when the client asks (the app's launcher sets it up, AdventureLauncher), or null. */
    private AdventureLauncher adventure;

    /**
     * Forge preferences the client relies on, for this session only: they aren't saved, because the
     * preferences file is Forge's own, shared with the player's other Forge installs. (Forge saves
     * its preferences itself at times, which would keep them.) Run on Forge's UI thread once Forge
     * has started. Settings Forge reads per seat go in SeatYieldPrefs instead, which leaves the
     * file alone; this one PlayerControllerHuman reads only from the global preferences.
     */
    public static void setPreferences() {
        var prefs = forge.model.FModel.getPreferences();
        // Ask scry as "which go to the bottom", not by reordering the whole library.
        prefs.setPref(forge.localinstance.properties.ForgePreferences.FPref.UI_SELECT_FROM_CARD_DISPLAYS, false);
        // Forge asks every seat the order of cards going to the graveyard, and WebGuiGame answers by
        // each person's setting (SeatPrompts.asksGraveyardOrder). Forge's own lost-mana prompt is off:
        // it reaches only Forge's GUI player, and the client warns each person itself (the prompt's manaLost).
        PREFS.override("UI_ALLOW_ORDER_GRAVEYARD_WHEN_NEEDED", forge.localinstance.properties.ForgeConstants.GRAVEYARD_ORDERING_ALWAYS);
        PREFS.override("UI_MANA_LOST_PROMPT", "false");
    }

    /**
     * Forge's preferences as the host changes them (HostPrefs): overrides that are never saved, and
     * Options' values, which are. Reads FModel's preferences when first used, once Forge has started.
     */
    static final HostPrefs PREFS = new HostPrefs(new HostPrefs.Store() {
        private forge.localinstance.properties.ForgePreferences p() { return forge.model.FModel.getPreferences(); }
        private forge.localinstance.properties.ForgePreferences.FPref f(String name) { return forge.localinstance.properties.ForgePreferences.FPref.valueOf(name); }
        @Override public String get(String pref) { return p().getPref(f(pref)); }
        @Override public void set(String pref, String value) { p().setPref(f(pref), value); }
        @Override public void save() { p().save(); }
    });

    /** Forge's languages for card pictures, Scryfall's code to its name (ForgeConstants). */
    static java.util.Map<String, String> languageNames() {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        for (var e : ForgeConstants.getScryfallCardLanguageMapping().entrySet()) m.put(e.getValue(), e.getKey());
        return m;
    }

    /** The host's own settings in Options (HostOptions), from Forge's preferences file. */
    static HostOptions hostOptions() { return HostOptions.fromPrefs(PREFS::saved, List.copyOf(languageNames().keySet())); }

    /** Options' Forge settings for the host's pages (adapter-protocol.md, Forge's settings). */
    static JsonObject forgePrefsMessage() {
        JsonObject o = new JsonObject();
        o.addProperty("type", "forgePrefs");
        o.add("rules", defaultRules().toJson());
        o.add("ruleChoices", GameRulesChoice.choicesJson());
        JsonObject h = hostOptions().toJson(languageNames());
        for (String k : h.keySet()) o.add(k, h.get(k));
        return o;
    }

    /**
     * Options changes Forge's settings: saved in Forge's preferences file (HostPrefs.set), so Forge's
     * own screens and every game without a lobby use them. The rules take effect as the next game
     * starts (applyRules); the art preference at once, as Forge's mobile settings apply it
     * (SettingsPage: StaticData.setCardArtPreference, setEnableSmartCardArtSelection). Every page of
     * the host's own gets the new settings.
     */
    private void setForgePrefs(JsonObject m) {
        GameRulesChoice rules = m.has("rules") ? defaultRules().with(m.get("rules")) : null;
        HostOptions options = hostOptions().with(m, List.copyOf(languageNames().keySet()));
        java.util.Map<String, String> prefs = new java.util.LinkedHashMap<>();
        if (rules != null) prefs.putAll(rules.prefs());
        prefs.putAll(options.prefs());
        PREFS.set(prefs);
        forge.StaticData.instance().setCardArtPreference(options.art());
        forge.StaticData.instance().setEnableSmartCardArtSelection(options.smartArt());
        JsonObject msg = forgePrefsMessage();
        for (Session x : allSessions()) x.send(msg.deepCopy());
    }

    /**
     * Forge's sound settings follow the host's own page's (the client's `sound`, `volume` and
     * `musicVolume`), for Adventure's screen, which plays Forge's own sounds and music. Saved only
     * when they change.
     */
    private static void soundPrefs(JsonElement settings) {
        if (settings == null || !settings.isJsonObject()) return;
        JsonObject o = settings.getAsJsonObject();
        java.util.Map<String, String> p = new java.util.LinkedHashMap<>();
        try {
            if (o.has("sound")) p.put("UI_ENABLE_SOUNDS", String.valueOf(o.get("sound").getAsBoolean()));
            if (o.has("volume")) p.put("UI_VOL_SOUNDS", String.valueOf(Math.round(Math.max(0, Math.min(1, o.get("volume").getAsDouble())) * 100)));
            if (o.has("musicVolume")) {
                double v = Math.max(0, Math.min(1, o.get("musicVolume").getAsDouble()));
                p.put("UI_ENABLE_MUSIC", String.valueOf(v > 0));
                p.put("UI_VOL_MUSIC", String.valueOf(Math.round(v * 100)));
            }
        } catch (RuntimeException e) {
            return; // not the client's settings as it sends them
        }
        p.entrySet().removeIf(e -> e.getValue().equals(PREFS.saved(e.getKey())));
        if (!p.isEmpty()) PREFS.set(p);
    }

    /** A seat's random deck from Forge's own generator, as Forge's lobby offers them, in RandomDeckGenerator.getRandomDecks's order. */
    static final List<String> FORGE_RANDOM = List.of("random:generated", "random:user", "random:favorite");

    /**
     * A seat's deck by id (DeckCatalog.get). Forge's random decks (FORGE_RANDOM) come from Forge's
     * RandomDeckGenerator for the game's type: a deck Forge builds, one of the player's own decks or
     * one of their favorites, as Forge's lobby picks them; with no deck of the player's to pick, Forge
     * builds one. "random" is one of the precons, and for an AI seat, with Options' automatic AI deck
     * choice on, one the AI plays well where it can (DeckCatalog.get's aiFilter).
     *
     * @param commanderType the game's commander format (Setup.commanderType), or null for Constructed
     */
    /** Decks a start gave as lists, by their seat ids (list:<seat>): the latest start's. */
    private final java.util.Map<String, Deck> listDecks = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * A start whose seats give decks as lists: `deck` is `{ "name": ..., "sections": { "Main": [{ name, set, count }] } }`,
     * each card found in Forge's card database (DeckEditing.build). Each such deck is kept as list:<seat>,
     * and the start goes on with that id in its place.
     */
    private JsonObject withListDecks(JsonObject m) { return withListDecks(m, "list:"); }

    /** As withListDecks(m), with the decks kept under `prefix` + seat, so starts at several tables don't share keys. */
    private JsonObject withListDecks(JsonObject m, String prefix) {
        if (!m.has("seats") || !m.get("seats").isJsonArray()) return m;
        JsonObject copy = m.deepCopy();
        var seats = copy.getAsJsonArray("seats");
        for (int i = 0; i < seats.size(); i++) {
            if (!seats.get(i).isJsonObject()) continue;
            JsonObject seat = seats.get(i).getAsJsonObject();
            if (!seat.has("deck") || !seat.get("deck").isJsonObject()) continue;
            JsonObject list = seat.getAsJsonObject("deck");
            String name = list.has("name") && list.get("name").isJsonPrimitive() ? list.get("name").getAsString() : "Deck";
            Deck d = DeckEditing.build(new Deck(name), DeckSections.parse(list));
            listDecks.put(prefix + i, d);
            seat.addProperty("deck", prefix + i);
        }
        return copy;
    }

    private Deck seatDeck(String id, String format, String legal, GameType commanderType, boolean ai) {
        int kind = FORGE_RANDOM.indexOf(id);
        if (kind < 0) return catalog.get(id, format, legal, ai && "random".equals(id) && hostOptions().autoAiDecks());
        if (legal != null) throw new IllegalArgumentException("A format with deck rules takes a random legal deck (random), not " + id + ".");
        GameType type = commanderType != null ? commanderType : GameType.Constructed;
        Deck d = forge.deck.RandomDeckGenerator.getRandomDecks(() -> type, ai).get(kind).getDeck();
        if (d == null) throw new IllegalArgumentException("Forge found no deck for " + id + ".");
        return d;
    }

    /** Options' rules (GameRulesChoice), from Forge's preferences file: every game without a lobby plays by them. */
    static GameRulesChoice defaultRules() { return GameRulesChoice.fromPrefs(PREFS::saved); }

    /**
     * Puts a game's rules in place as it starts (GameRulesChoice). The mulligan rule and filtered hands
     * are Forge's StaticData's, the AI's sideboarding AiProfileUtil's, all shared by every game on the
     * host, as FModel sets them from the preferences when Forge starts; a match's tables play by
     * one set of rules. Undo and the AI's time limit are read from the preferences as the game goes
     * (PlayerControllerHuman.chooseSpellAbilityToPlay, HostedMatch.startGame), so they are overrides
     * (HostPrefs), never saved. Cheating and sideboarding go in the match's own GameRules, as Forge's
     * HostedMatch.getDefaultRules puts them. Depends on those classes of Forge's; recheck on an upgrade.
     */
    static void applyRules(GameRulesChoice r, GameRules rules) {
        forge.StaticData.instance().setMulliganRule(forge.MulliganDefs.MulliganRule.valueOf(r.mulligan()));
        forge.StaticData.instance().setFilteredHandsEnabled(r.filteredHands());
        var side = forge.ai.AiProfileUtil.AISideboardingMode.normalizedValueOf(r.aiSideboarding());
        forge.ai.AiProfileUtil.setAiSideboardingMode(side);
        PREFS.override(GameRulesChoice.UI_UNDO_MODE, r.undo());
        PREFS.override(GameRulesChoice.MATCH_AI_TIMEOUT, String.valueOf(r.aiTimeout()));
        if (rules == null) return;
        rules.setAllowCheatShuffle(r.aiCheats());
        rules.setAISideboardingEnabled(side != forge.ai.AiProfileUtil.AISideboardingMode.Off);
        rules.setSideboardForAI(side == forge.ai.AiProfileUtil.AISideboardingMode.HumanForAI);
    }

    private static int port() { return Integer.parseInt(System.getenv().getOrDefault("PORT", "7171")); }

    // ---------- Embedded: Adventure's duels ----------

    /** True when another Forge front end (Adventure) runs this process and starts the matches. */
    private boolean embedded;

    /**
     * A host inside a process where another Forge front end has started Forge and owns its UI thread
     * (Adventure's libGDX app). It serves the app on PORT from a background thread, and plays only
     * the matches that front end starts, through {@link #adventureSeat}. The lobby's start requests
     * are refused.
     */
    public static WebHost embedded() {
        WebHost host = new WebHost(new DeckCatalog());
        host.embedded = true;
        host.http.images = new CardImages(forge.gui.GuiBase.getInterface());
        int port = port();
        Thread t = new Thread(() -> {
            try { host.http.serve(port); }
            catch (Exception e) { System.err.println("The web host stopped:"); e.printStackTrace(); }
        }, "Adapter-WebHost");
        t.setDaemon(true);
        t.start();
        return host;
    }

    /**
     * A new seat for a match the front end is about to start: the IGuiGame to give Forge for the
     * human player. The browser is told a game started, as for one of ours.
     *
     * @param afterFinish given the finished game's view after each game's gameover message is sent;
     *     between the games of a match (an Adventure boss's best of three), only once the page asks
     *     for the next game (nextGame), as Forge's win/lose screen waits for its Continue
     */
    public forge.gui.interfaces.IGuiGame adventureSeat(java.util.function.Consumer<GameView> afterFinish) {
        for (WebGuiGame old : main.games) if (old != null) old.cancelQuestions();
        forgetGame();
        adventureNext = null;
        Session seat = session(0);
        WebGuiGame g = new WebGuiGame(seat, ++gameCount, -1, null);
        for (Session x : main.sessions) x.setGame(gameCount);
        g.setAfterFinish(() -> {
            GameView v = g.getGameView();
            boolean over;
            try { over = v == null || v.isMatchOver(); } catch (RuntimeException e) { over = true; }
            if (over) { adventureNext = null; afterFinish.accept(v); return; }
            // Forge would start the match's next game now (DuelBridge); the page would miss it and
            // Adventure would wait on it. The page's nextGame starts it, and the page hears it started.
            adventureNext = () -> {
                for (Session x : main.sessions) {
                    x.forget("gameover");
                    x.forget("state");
                    x.forget("prompt");
                    x.forgetPrefix("ask:");
                }
                g.nextGameOfMatch();
                JsonObject started = new JsonObject();
                started.addProperty("type", "started");
                started.addProperty("gameNo", g.gameNo());
                sendAll(started);
                afterFinish.accept(v);
            };
        });
        main.plan = null;
        main.games = new WebGuiGame[]{g};
        JsonObject started = new JsonObject();
        started.addProperty("type", "started");
        started.addProperty("gameNo", g.gameNo());
        seat.send(started);
        return g;
    }

    /** The next game of the Adventure match just played, waiting on the page's nextGame; null when none. */
    private volatile Runnable adventureNext;

    /** Starts the Adventure match's next game (adventureSeat). */
    private void adventureNextGame(Session from) {
        Runnable next = adventureNext;
        adventureNext = null;
        if (next == null) { error(from, "There is no next game in this match.", "setupFailed"); return; }
        next.run();
    }

    /** Runs work on Forge's UI thread: ours (HeadlessGui) or the front end's. */
    static void post(Runnable r) {
        forge.gui.GuiBase.getInterface().invokeInEdtLater(r);
    }

    private static Path findUp(String relative) {
        Path p = Path.of("").toAbsolutePath();
        while (p != null) {
            Path c = p.resolve(relative);
            if (java.nio.file.Files.isDirectory(c)) return c;
            p = p.getParent();
        }
        return null;
    }

    // ---------- Game ----------

    static final int PROTOCOL = 20;

    private int gameCount;
    private final java.util.concurrent.ExecutorService setup = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Adapter-Setup");
        t.setDaemon(true);
        return t;
    });

    /**
     * Starts a game. A game in progress is conceded first, and the new game starts only after Forge
     * reports the old one finished, so the two never overlap.
     */
    private void startGame(SeatPlan seats, Setup how, Session from) {
        // A Sealed setup still waiting on a packet choice would hold this start up for good.
        setupAsker.cancel();
        List<Deck> decks = seatDecks(seats, how);
        // A lobby match of several games keeps its decks and setup for its next games (nextGame).
        lobbyRun = how.tuning() instanceof LobbyMatch ? new LobbyRun(decks, how) : null;
        setup.execute(() -> {
            try { replaceGame(seats, decks, how); }
            catch (Exception e) { System.err.println("Could not start a game:"); e.printStackTrace(); error(from, "Could not start the game: " + e.getMessage(), "setupFailed"); }
        });
    }

    /** Each seat's deck for a start, checked against the setup's deck rules (IllegalDeck when one breaks them). */
    private List<Deck> seatDecks(SeatPlan seats, Setup how) {
        String format = how.format() != null ? how.format().kind() : how.commanderType() == null ? "constructed" : "commander";
        String legal = how.format() == null || how.allowIllegal() ? null : how.format().code();
        List<Deck> decks = new ArrayList<>();
        String dealerName = Variants.dealer(Setup.names(how.variants()));
        GameType dealer = dealerName == null ? null : GameType.valueOf(dealerName);
        for (int seatNo = 0; seatNo < seats.size(); seatNo++) {
            SeatPlan.Seat s = seats.get(seatNo);
            // A seat with no deck (SeatStart.NO_DECK): its cards are the ones it starts with.
            if (SeatStart.NO_DECK.equals(s.deck())) { decks.add(new Deck(s.name() == null ? "No deck" : s.name())); continue; }
            // A deck given as a list in the start (list:<seat>), one a guest brought to the lobby (guest:<seat>), or one of the host's.
            if (dealer == null) {
                Deck listed = listDecks.get(s.deck());
                Deck d = listed != null ? listed : seatDeck(s.deck(), format, legal, how.commanderType(), !s.connected());
                decks.add(d);
                continue;
            }
            // Momir Basic and MoJhoSto deal every seat the same deck of basics with its avatars (GameType.autoGenerateDeck).
            Deck d = dealer.autoGenerateDeck(null);
            d.setName(Variants.name(dealerName));
            decks.add(d);
        }
        // A seat whose start says so (checked: false) isn't held to the format.
        List<Deck> checkedDecks = new ArrayList<>();
        for (int i = 0; i < decks.size(); i++) if (seats.get(i).start().checked()) checkedDecks.add(decks.get(i));
        how.check(checkedDecks);
        return decks;
    }

    /**
     * Ends a table's game for everyone still in it, as a draw, if one is running: false when none is.
     * Forge's thread may be waiting on one of our questions, even before the game is set up (its
     * notices about the AI's decks); those are answered first, then the game ends once it exists.
     */
    private boolean endGame(Table at) {
        if (at.match == null) return false;
        HostedMatch hm = at.match;
        WebGuiGame[] current = at.games;
        for (WebGuiGame g : current) if (g != null) g.ending();
        Thread ender = new Thread(() -> {
            for (int i = 0; i < 100 && hm.getGame() == null; i++) {
                try { Thread.sleep(100); } catch (InterruptedException e) { return; }
            }
            // No one has lost: the game ends with no winner, as an agreed draw does (DrawOfferCoordinator).
            post(() -> endForEveryone(hm, forge.game.GameEndReason.Draw));
        }, "Adapter-EndGame");
        ender.setDaemon(true);
        ender.start();
        return true;
    }

    // ---------- The app's games, each at a table of its own ----------

    /** The app connection's game messages (appGame). */
    static final java.util.Set<String> APP_GAMES = java.util.Set.of("startGame", "nextGame", "endGame", "closeGame", "zoneCards", "setSVar", "moveCard", "setHandSize");

    /** Each app game's decks and setup, by table, for its match's next game. */
    private final java.util.Map<Integer, LobbyRun> appRuns = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * An app connection's game message. `startGame` opens a table and starts a game there, as `start`
     * does at the main table; `nextGame`, `endGame` and `closeGame` name the game's `table`. Each
     * answers this connection, with the message's `ref`.
     */
    private void appGame(Channel ch, String t, JsonObject m) {
        java.util.function.Consumer<JsonObject> reply = o -> {
            if (m.has("ref")) o.add("ref", m.get("ref"));
            ch.writeAndFlush(new io.netty.handler.codec.http.websocketx.TextWebSocketFrame(o.toString()));
        };
        java.util.function.BiConsumer<String, String> fail = (msg, code) -> reply.accept(errorMessage(msg, code));
        if (t.equals("startGame")) { appStartGame(m, reply, fail); return; }
        Table at = m.has("table") && m.get("table").isJsonPrimitive() ? table(m.get("table").getAsInt()) : null;
        if (at == null) { fail.accept("There is no game at that table.", "noGame"); return; }
        switch (t) {
            case "nextGame" -> {
                LobbyRun run = at.isMain() ? lobbyRun : appRuns.get(at.id);
                HostedMatch hm = at.match;
                if (run == null || hm == null || hm.getMatch() == null || hm.getMatch().isMatchOver() || hm.getGame() != null && !hm.getGame().isGameOver()) {
                    fail.accept("There is no next game in this match.", "setupFailed");
                    return;
                }
                setup.execute(() -> {
                    try { continueMatch(at, run.decks(), run.how()); reply.accept(startedMessage(at)); }
                    catch (Exception e) { System.err.println("Could not start the match's next game:"); e.printStackTrace(); fail.accept("Could not start the next game: " + e.getMessage(), "setupFailed"); }
                });
            }
            case "endGame" -> {
                if (!endGame(at)) { fail.accept("No game is running at that table.", "noGame"); return; }
                JsonObject o = new JsonObject();
                o.addProperty("type", "gameEnded");
                o.addProperty("table", at.id);
                reply.accept(o);
            }
            case "zoneCards", "setSVar", "moveCard", "setHandSize" -> {
                forge.game.Game g = at.match == null ? null : at.match.getGame();
                if (g == null || g.isGameOver()) { fail.accept("No game is running at that table.", "noGame"); return; }
                try { gameTool(at, g, t, m, reply); }
                catch (IllegalArgumentException e) { fail.accept(e.getMessage(), "badMessage"); }
            }
            case "closeGame" -> {
                if (at.isMain()) { fail.accept("The main table can't be closed.", "badMessage"); return; }
                endGame(at);
                appRuns.remove(at.id);
                closeTable(at);
                JsonObject o = new JsonObject();
                o.addProperty("type", "gameClosed");
                o.addProperty("table", at.id);
                reply.accept(o);
            }
            default -> { }
        }
    }

    /**
     * The app's tools on a running game (docs/adapter-protocol.md, "Changing a game"), as Forge's
     * own Dev Mode changes a game (PlayerControllerHuman.DevModeCheats): run in Forge's game thread
     * (GameAction.invoke), then every seat at the table is sent the game again.
     * zoneCards: a player's cards in a zone, every card's face shown, hidden zones included.
     * setSVar: sets a script variable on a card (Card.setSVar), which card scripts can test
     * (Card.HasSVar) or use. moveCard: moves a card to a zone (GameAction.moveTo; the top of a
     * library). setHandSize: a player's maximum hand size and the size Forge resets it to
     * (Player.setMaxHandSize, setStartingHandSize).
     */
    private void gameTool(Table at, forge.game.Game g, String t, JsonObject m, java.util.function.Consumer<JsonObject> reply) {
        JsonObject o = new JsonObject();
        o.addProperty("type", t);
        o.addProperty("table", at.id);
        switch (t) {
            case "zoneCards" -> {
                forge.game.player.Player p = gamePlayer(g, m);
                forge.game.zone.ZoneType z = gameZone(m);
                JsonArray cards = new JsonArray();
                for (forge.game.card.Card c : p.getCardsIn(z)) cards.add(ViewJson.card(c.getView(), ViewJson.Viewer.ALL));
                o.addProperty("player", p.getId());
                o.addProperty("zone", z.name());
                o.add("cards", cards);
                reply.accept(o);
                return;
            }
            case "setSVar" -> {
                forge.game.card.Card c = gameCard(g, m);
                String name = str(m, "svar"), value = m.has("value") && !m.get("value").isJsonNull() ? m.get("value").getAsString() : "True";
                if (name == null || !name.matches("[A-Za-z][A-Za-z0-9]{0,39}")) throw new IllegalArgumentException("Not an SVar name: " + name + ".");
                if (value.length() > 1000) throw new IllegalArgumentException("An SVar's value is at most 1000 characters.");
                g.getAction().invoke(() -> { c.setSVar(name, value); afterTool(at, o, reply); });
            }
            case "moveCard" -> {
                forge.game.card.Card c = gameCard(g, m);
                forge.game.zone.ZoneType z = gameZone(m);
                g.getAction().invoke(() -> { g.getAction().moveTo(z, c, 0, null, null); afterTool(at, o, reply); });
            }
            case "setHandSize" -> {
                forge.game.player.Player p = gamePlayer(g, m);
                Integer max = m.has("max") && !m.get("max").isJsonNull() ? m.get("max").getAsInt() : null;
                Integer starting = m.has("starting") && !m.get("starting").isJsonNull() ? m.get("starting").getAsInt() : null;
                if (max != null && (max < 0 || max > 1000) || starting != null && (starting < 0 || starting > 1000)) throw new IllegalArgumentException("A hand size is a whole number from 0 to 1000.");
                g.getAction().invoke(() -> {
                    if (starting != null) p.setStartingHandSize(starting);
                    if (max != null) p.setMaxHandSize(max);
                    afterTool(at, o, reply);
                });
            }
            default -> throw new IllegalArgumentException("Not a game tool: " + t);
        }
    }

    private void afterTool(Table at, JsonObject o, java.util.function.Consumer<JsonObject> reply) {
        for (WebGuiGame w : at.games) if (w != null) w.markDirty();
        reply.accept(o);
    }

    private static forge.game.player.Player gamePlayer(forge.game.Game g, JsonObject m) {
        if (!m.has("player") || !m.get("player").isJsonPrimitive()) throw new IllegalArgumentException("Name a player by id.");
        int id = m.get("player").getAsInt();
        for (forge.game.player.Player p : g.getPlayers()) if (p.getId() == id) return p;
        throw new IllegalArgumentException("No player " + id + " in this game.");
    }

    private static forge.game.card.Card gameCard(forge.game.Game g, JsonObject m) {
        if (!m.has("card") || !m.get("card").isJsonPrimitive()) throw new IllegalArgumentException("Name a card by id.");
        forge.game.card.Card c = g.findById(m.get("card").getAsInt());
        if (c == null) throw new IllegalArgumentException("No card " + m.get("card").getAsInt() + " in this game.");
        return c;
    }

    /** The zones the tools take: a player's own. */
    private static final java.util.Set<forge.game.zone.ZoneType> TOOL_ZONES = java.util.EnumSet.of(forge.game.zone.ZoneType.Library,
        forge.game.zone.ZoneType.Hand, forge.game.zone.ZoneType.Battlefield, forge.game.zone.ZoneType.Graveyard,
        forge.game.zone.ZoneType.Exile, forge.game.zone.ZoneType.Command);

    private static forge.game.zone.ZoneType gameZone(JsonObject m) {
        String z = str(m, "zone");
        for (forge.game.zone.ZoneType t : TOOL_ZONES) if (t.name().equals(z)) return t;
        throw new IllegalArgumentException("Not a zone: " + z + ". Use Library, Hand, Battlefield, Graveyard, Exile or Command.");
    }

    /** startGame: a new table and a game at it, from a message shaped as `start`. Answers `gameStarted` with the table, its game and seats. */
    private void appStartGame(JsonObject m, java.util.function.Consumer<JsonObject> reply, java.util.function.BiConsumer<String, String> fail) {
        if (embedded) { fail.accept("This adapter runs inside Adventure: its games are Adventure's duels.", "setupFailed"); return; }
        Table t = openTable();
        try {
            JsonObject start = withListDecks(m, "list:" + t.id + ":");
            SeatPlan seats = SeatPlan.from(start);
            for (int i = 0; i < seats.size(); i++) aiProfile(seats.get(i).aiProfile());
            Setup how = Setup.from(start, seats.size()).withPortraits(portraits().ofSeats(start));
            List<Deck> decks = seatDecks(seats, how);
            if (how.tuning() instanceof LobbyMatch) appRuns.put(t.id, new LobbyRun(decks, how));
            SeatPlan plan = seats;
            setup.execute(() -> {
                try {
                    replaceGame(t, plan, decks, how, null, null, null);
                    JsonObject o = startedMessage(t);
                    o.addProperty("type", "gameStarted");
                    SeatPlan named = t.plan != null ? t.plan : plan;
                    o.add("seats", named.toJson(i -> t.session(i).connected(), t.deckNames).get("seats"));
                    reply.accept(o);
                } catch (Exception e) {
                    System.err.println("Could not start a game:");
                    e.printStackTrace();
                    tables.remove(t);
                    fail.accept("Could not start the game: " + e.getMessage(), "setupFailed");
                }
            });
        }
        catch (IllegalDeck e) { tables.remove(t); fail.accept(e.getMessage(), "illegalDeck"); }
        catch (IllegalArgumentException e) { tables.remove(t); fail.accept(e.getMessage(), "setupFailed"); }
    }

    /** The `started` message for a table's current game: its table, number and id. */
    private JsonObject startedMessage(Table t) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "started");
        o.addProperty("table", t.id);
        o.addProperty("gameNo", gameCount);
        if (t.lastGameId != null) o.addProperty("gameId", t.lastGameId);
        return o;
    }

    /** A lobby match's decks and setup, for its next game (nextGame); null when the last start wasn't one. */
    record LobbyRun(List<Deck> decks, Setup how) { }
    private volatile LobbyRun lobbyRun;

    /**
     * nextGame: the lobby match's next game, as Forge's Continue does after a game of a match
     * (continueMatch). Forge asks each person to sideboard first when the match allows it.
     */
    private void nextLobbyGame(Session from) {
        LobbyRun run = lobbyRun;
        HostedMatch hm = main.match;
        if (run == null || hm == null || hm.getMatch() == null || hm.getMatch().isMatchOver()
            || hm.getGame() != null && !hm.getGame().isGameOver()) {
            error(from, "There is no next game in this match.", "setupFailed");
            return;
        }
        setup.execute(() -> {
            try { continueMatch(run.decks(), run.how()); }
            catch (Exception e) {
                System.err.println("Could not start the match's next game:");
                e.printStackTrace();
                error(from, "Could not start the next game: " + e.getMessage(), "setupFailed");
            }
        });
    }

    /** A puzzle to play: Forge's own, which sets up the board and enforces the goal, and what the client is told of it. */
    record PuzzleStart(forge.gamemodes.puzzle.Puzzle forge, PuzzleFiles.Info info) { }

    /**
     * How a match is set up: Forge's variants (Commander, Brawl, Oathbreaker, Two-Headed Giant) and
     * one team number per seat, in seat order. Seats are built the way Forge's own lobby builds them.
     */
    /** @param format the format whose deck rules the decks keep to (DeckFormats: Brawl, Modern...), or null */
    /**
     * @param archenemy the archenemy's seat in Archenemy, or -1
     * @param avatars each seat's Vanguard avatar by card name, in seat order ("" or missing: the deck's own, else random), or null
     * @param base the game type Forge plays the match as (Draft, Sealed...), or null for Constructed
     * @param tuning what the mode changes in the match's rules and seats (Quest's life and cards in play), or null
     * @param portraits each seat's portrait, a Forge avatar index (Portraits), in seat order: null where there is none; or null
     */
    record Setup(EnumSet<GameType> variants, int[] teams, boolean allowIllegal, DeckFormats.Format format,
                 int archenemy, List<String> avatars, GameType base, MatchTuning tuning, List<Integer> portraits, GameRulesChoice rules) {
        Setup(EnumSet<GameType> variants, int[] teams, boolean allowIllegal, DeckFormats.Format format,
              int archenemy, List<String> avatars, GameType base, MatchTuning tuning) {
            this(variants, teams, allowIllegal, format, archenemy, avatars, base, tuning, null, null);
        }
        /** This setup with the seats' portraits (Portraits.ofSeats). */
        Setup withPortraits(List<Integer> p) {
            return new Setup(variants, teams, allowIllegal, format, archenemy, avatars, base, tuning, p == null ? null : java.util.Collections.unmodifiableList(new ArrayList<>(p)), rules);
        }
        /** This setup with the lobby's rules (GameRulesChoice), or null for Options' defaults. */
        Setup withRules(GameRulesChoice r) {
            return new Setup(variants, teams, allowIllegal, format, archenemy, avatars, base, tuning, portraits, r);
        }
        /** Seat i's portrait, or null. */
        Integer portrait(int i) { return portraits == null || i >= portraits.size() ? null : portraits.get(i); }
        Setup(EnumSet<GameType> variants, int[] teams, boolean allowIllegal, DeckFormats.Format format,
              int archenemy, List<String> avatars, GameType base) {
            this(variants, teams, allowIllegal, format, archenemy, avatars, base, null);
        }
        static final Setup CONSTRUCTED = new Setup(EnumSet.noneOf(GameType.class), null, false, null, -1, null, null);

        static Setup from(JsonObject m, int seats) {
            String mode = m.has("mode") ? m.get("mode").getAsString() : "constructed";
            EnumSet<GameType> v = EnumSet.noneOf(GameType.class);
            // A DeckFormats code plays as its Forge GameType (Brawl, Oathbreaker...) or as Constructed (Modern...).
            DeckFormats.Format format = DeckFormats.of(mode);
            // A table draft's decks play by Forge's Draft rules (a Commander draft's as CommanderDraft, with Commander's).
            GameType base = null;
            switch (mode) {
                case "constructed" -> { }
                case "commander" -> v.add(GameType.Commander);
                case "draft", "commanderDraft" -> {
                    base = GameType.valueOf(TableDraft.gameType(mode));
                    if (base == GameType.CommanderDraft) v.add(GameType.Commander);
                }
                default -> {
                    if (format == null) throw new IllegalArgumentException("Unknown mode: " + mode);
                    if (format.gameType() != null) v.add(GameType.valueOf(format.gameType()));
                }
            }
            int[] teams = null;
            boolean shared = false;
            if (m.has("twoHeadedGiant") && m.get("twoHeadedGiant").getAsBoolean()) {
                if (seats != 4) throw new IllegalArgumentException("Two-Headed Giant needs four players: two teams of two.");
                v.add(GameType.TwoHeadedGiant);
                teams = new int[]{0, 0, 1, 1}; // Forge pairs seats in order: the first two seats are a team.
            } else if (m.has("teams") && m.get("teams").isJsonArray()) {
                var arr = m.getAsJsonArray("teams");
                if (arr.size() != seats) throw new IllegalArgumentException("teams needs one number per seat, in seat order.");
                teams = new int[seats];
                for (int i = 0; i < seats; i++) teams[i] = arr.get(i).getAsInt();
                if (java.util.Arrays.stream(teams).distinct().count() < 2) throw new IllegalArgumentException("Everyone is on the same team.");
                // sharedTeamTurns: each team shares its life and turns (CR 805, 810), by Forge's Two-Headed
                // Giant team rules, which work for a team of any size. Teams of one need none of it.
                if (m.has("sharedTeamTurns") && m.get("sharedTeamTurns").getAsBoolean()) {
                    if (m.has("variants")) throw new IllegalArgumentException("Shared team turns take no other variants.");
                    int[] t = teams;
                    if (java.util.Arrays.stream(t).anyMatch(x -> java.util.Arrays.stream(t).filter(y -> y == x).count() > 1)) v.add(GameType.TwoHeadedGiant);
                    shared = true;
                }
            }
            // Forge's variants on top of the format (Variants): Archenemy, Planechase, Vanguard...
            if (m.has("variants") && m.get("variants").isJsonArray()) {
                List<String> codes = new ArrayList<>();
                for (var e : m.getAsJsonArray("variants")) codes.add(e.getAsString());
                for (String t : Variants.parse(codes)) v.add(GameType.valueOf(t));
            }
            // Forge's lobby keeps Two-Headed Giant from Commander; shared team turns may bring Commander decks.
            String clash = shared ? null : Variants.conflict(names(v));
            if (clash != null) throw new IllegalArgumentException(clash);
            int archenemy = -1;
            if (v.contains(GameType.Archenemy)) {
                if (teams != null) throw new IllegalArgumentException("Archenemy seats its own teams: the archenemy against everyone else.");
                archenemy = m.has("archenemy") ? m.get("archenemy").getAsInt() : 0;
                teams = Variants.archenemyTeams(seats, archenemy);
            }
            List<String> avatars = null;
            if (m.has("avatars") && m.get("avatars").isJsonArray()) {
                avatars = new ArrayList<>();
                for (var e : m.getAsJsonArray("avatars")) avatars.add(e.isJsonNull() ? "" : e.getAsString());
            }
            // A match of several games (LobbyMatch): its length and sideboarding go to Forge's rules and the seats' views.
            LobbyMatch lm = LobbyMatch.from(m);
            return new Setup(v, teams, m.has("allowIllegal") && m.get("allowIllegal").getAsBoolean(), format, archenemy, avatars, base,
                lm.games() > 1 ? lm : MatchTuning.ONE_GAME)
                // The lobby's rules (GameRulesChoice): what it leaves out is Options' default.
                .withRules(m.has("rules") ? defaultRules().with(m.get("rules")) : null);
        }

        /** GameTypes by name, as Variants takes them. */
        static java.util.Set<String> names(java.util.Set<GameType> v) {
            java.util.Set<String> s = new java.util.HashSet<>();
            for (GameType t : v) s.add(t.name());
            return s;
        }

        /** The commander variant in use, for its deck rules, or null. */
        GameType commanderType() {
            for (GameType t : List.of(GameType.Oathbreaker, GameType.Brawl, GameType.TinyLeaders, GameType.DuelCommander, GameType.Commander)) if (variants.contains(t)) return t;
            return null;
        }

        /** Throws with every deck's problems under this setup's deck rules, unless illegal decks are allowed. */
        void check(List<Deck> all) {
            GameType t = base == GameType.CommanderDraft ? base : commanderType();
            if (t == null && base == GameType.Draft) t = base;
            if ((t == null && format == null) || allowIllegal || Variants.dealer(names(variants)) != null) return;
            List<String> problems = new ArrayList<>();
            for (Deck d : all) {
                String p = format != null ? DeckCatalog.problem(format, d) : t.getDeckFormat().getDeckConformanceProblem(d);
                if (p != null) problems.add(d.getName() + ": " + p);
            }
            String name = format != null ? format.name() : t.name();
            if (!problems.isEmpty()) throw new IllegalDeck("Not legal for " + name + ". " + String.join(" ", problems));
        }

        /**
         * A seat as Forge's lobby builds it (GameLobby.startGame): the deck's own scheme and planar
         * decks and Vanguard avatar where it has them, else Forge's random ones (DeckgenUtil, and a
         * random avatar as FVanguardChooser picks one).
         */
        RegisteredPlayer seat(Deck deck, int index, int seats, boolean ai) {
            if (variants.isEmpty()) {
                RegisteredPlayer rp = new RegisteredPlayer(deck);
                if (teams != null) rp.setTeamNumber(teams[index]);
                if (base != null && base.isCardPoolLimited()) rp.assignConspiracies();
                return rp;
            }
            boolean schemer = Variants.hasSchemes(names(variants), index, archenemy);
            Iterable<forge.item.PaperCard> schemes = schemer
                ? section(deck, forge.deck.DeckSection.Schemes, forge.deck.DeckgenUtil::generateSchemePool).toFlatList() : null;
            Iterable<forge.item.PaperCard> planes = variants.contains(GameType.Planechase)
                ? section(deck, forge.deck.DeckSection.Planes, forge.deck.DeckgenUtil::generatePlanarPool).toFlatList() : null;
            forge.deck.CardPool avatar = variants.contains(GameType.Vanguard) ? avatarFor(deck, index, ai) : null;
            RegisteredPlayer rp = RegisteredPlayer.forVariants(seats, variants, deck, schemes, schemer, planes, avatar);
            if (teams != null) rp.setTeamNumber(teams[index]);
            // A draft's conspiracies start in the command zone (GauntletMini.startRound).
            if (base != null && base.isCardPoolLimited()) rp.assignConspiracies();
            return rp;
        }

        private static forge.deck.CardPool section(Deck deck, forge.deck.DeckSection s, java.util.function.Supplier<forge.deck.CardPool> random) {
            forge.deck.CardPool own = deck.get(s);
            return own != null && own.countAll() > 0 ? own : random.get();
        }

        /** The seat's Vanguard avatar: the one named for it, else its deck's, else a random one Forge allows for that kind of player. */
        private forge.deck.CardPool avatarFor(Deck deck, int index, boolean ai) {
            forge.deck.CardPool pool = new forge.deck.CardPool();
            String named = avatars != null && index < avatars.size() ? avatars.get(index) : "";
            if (named != null && !named.isEmpty()) {
                forge.item.PaperCard c = null;
                for (forge.item.PaperCard p : forge.model.FModel.getAvatarPool().toFlatList()) if (p.getName().equals(named)) { c = p; break; }
                if (c == null) throw new IllegalArgumentException("Forge has no Vanguard avatar named " + named + ".");
                pool.add(c);
                return pool;
            }
            forge.deck.CardPool own = deck.get(forge.deck.DeckSection.Avatar);
            if (own != null && own.countAll() > 0) return own;
            // FVanguardChooser's random choice: no avatar marked for no random decks, nor for no AI decks on an AI's seat.
            List<forge.item.PaperCard> allowed = new ArrayList<>();
            for (forge.item.PaperCard p : forge.model.FModel.getAvatarPool().toFlatList()) {
                var hints = p.getRules().getAiHints();
                if (hints.getRemRandomDecks() || (ai && hints.getRemAIDecks())) continue;
                allowed.add(p);
            }
            pool.add(forge.util.Aggregates.random(allowed));
            return pool;
        }
    }

    /** A deck isn't legal for the chosen format; the client may offer to start anyway. */
    static final class IllegalDeck extends IllegalArgumentException {
        IllegalDeck(String message) { super(message); }
    }

    /** A card by name from Forge's card database, any printing, or null. */
    private static forge.item.PaperCard cardNamed(String name) {
        return name == null ? null : forge.StaticData.instance().getCommonCards().getCard(name);
    }

    /** The URL of a card's art (GET /img with crop), for a player's avatar; null for no card. */
    private static String avatarUrl(forge.item.PaperCard card) {
        if (card == null) return null;
        return "/img?key=" + java.net.URLEncoder.encode(card.getImageKey(false), java.nio.charset.StandardCharsets.UTF_8) + "&crop=1";
    }

    /** Drops what every seat keeps from the last game, so a connection that joins doesn't get it. */
    private void forgetGame() { forgetGame(main); }

    private void forgetGame(Table t) {
        for (Session s : t.sessions) {
            s.forget("gameover");
            s.forget("state");
            s.forget("prompt");
            s.forget("seats");
            s.forget("gauntlet");
            s.forgetPrefix("ask:");
        }
    }

    /**
     * Ends the current game, if one is running, and starts one with these seats and decks (one deck
     * per seat). Connections' seats each get a WebGuiGame on their seat's session; Forge's AI plays
     * the rest.
     */
    private void replaceGame(SeatPlan unnamed, List<Deck> decks, Setup how) throws InterruptedException {
        replaceGame(unnamed, decks, how, null, null, null);
    }

    /**
     * @param puzzle the puzzle the game plays (startPuzzle), or null
     * @param matchRules the match's rules (a gauntlet round's GameType and number of games), or null for a single game
     * @param starter starts the match instead, on Forge's UI thread, for a mode Forge starts its own matches for
     *     (Planar Conquest's ConquestController.startBattle): it gets the first seat's view and returns the match; or null
     */
    private void replaceGame(SeatPlan unnamed, List<Deck> decks, Setup how, PuzzleStart puzzle, GameRules matchRules,
                             java.util.function.Function<WebGuiGame, HostedMatch> starter) throws InterruptedException {
        replaceGame(main, unnamed, decks, how, puzzle, matchRules, starter);
    }

    /** As above, at a table: the main table's, or one a match opened. */
    private void replaceGame(Table t, SeatPlan unnamed, List<Deck> decks, Setup how, PuzzleStart puzzle, GameRules matchRules,
                             java.util.function.Function<WebGuiGame, HostedMatch> starter) throws InterruptedException {
        // Any other start at the main table ends a lobby t.match: nextGame has nothing to continue.
        if (t.isMain() && !(how.tuning() instanceof LobbyMatch)) lobbyRun = null;
        WebGuiGame[] old = t.games;
        WebGuiGame oldFirst = null;
        for (WebGuiGame o : old) if (o != null) { o.cancelQuestions(); if (oldFirst == null) oldFirst = o; }
        GameView oldView = oldFirst == null ? null : oldFirst.getGameView();
        if (oldView != null && !oldView.isGameOver()) {
            // Every seat we play concedes, then the game ends for everyone: with several of Forge's
            // AIs left, they would otherwise play it on to the end in the background.
            HostedMatch oldMatch = t.match;
            post(() -> {
                // A watching view plays no seat, so it has nothing to concede.
                for (WebGuiGame o : old) if (o != null && !o.watchesOnly()) { IGameController c = o.getGameController(); if (c != null) c.concede(); }
                endForEveryone(oldMatch, forge.game.GameEndReason.AllHumansLost);
            });
            if (!oldFirst.awaitFinished(5000)) System.err.println("Old game did not finish within 5 seconds; starting anyway.");
        }
        forgetGame(t);
        // Names and avatars wait for the decks, which may have been picked at random: a seat without
        // a given name takes its commander's (SeatPlan.named), and its avatar is that card's art.
        List<forge.item.PaperCard> commanders = new ArrayList<>();
        for (Deck d : decks) commanders.add(d.getCommanders().isEmpty() ? null : d.getCommanders().get(0));
        // A seat playing a campaign deck takes its Adventure character's name and portrait (Campaign).
        List<Campaign.Slot> characters = new ArrayList<>();
        for (int i = 0; i < unnamed.size(); i++) {
            Campaign.Key k = Campaign.key(unnamed.get(i).deck());
            Campaign.Slot cs = null;
            if (k != null && catalog.campaign() != null) cs = catalog.campaign().slots().get(k.slot());
            characters.add(cs);
        }
        SeatPlan seats = unnamed.named(commanders.stream().map(c -> c == null ? null : c.getName()).toList(),
            characters.stream().map(c -> c == null ? null : c.character()).toList());
        java.util.Map<String, String> avatars = new java.util.HashMap<>();
        java.util.Set<String> pixel = new java.util.HashSet<>();
        for (int i = 0; i < seats.size(); i++) {
            if (characters.get(i) != null) {
                avatars.put(seats.get(i).name(), Campaign.portraitUrl(characters.get(i)));
                pixel.add(seats.get(i).name());
                continue;
            }
            // A person's own portrait (a Forge avatar, Portraits) where the seat has no commander to show.
            Integer portrait = how.portrait(i);
            if (portrait != null && commanders.get(i) == null && seats.get(i).connected()) {
                avatars.put(seats.get(i).name(), Portraits.url(portrait));
                continue;
            }
            String url = avatarUrl(commanders.get(i) != null ? commanders.get(i) : cardNamed(seats.artCard(i)));
            if (url != null) avatars.put(seats.get(i).name(), url);
        }
        t.art.setPlayers(avatars, pixel);
        t.art.setBackground(null);
        t.art.setVariants(how.variants().stream().map(v -> Variants.code(v.name())).filter(java.util.Objects::nonNull).toList());
        t.art.setPuzzle(puzzle == null ? null : puzzle.info().toJson());
        int n = seats.size(), gameNo = ++gameCount;
        for (Session x : t.sessions) x.setGame(gameNo);
        forge.LobbyPlayer[] lobby = new forge.LobbyPlayer[n];
        WebGuiGame[] next = new WebGuiGame[n];
        boolean guiPlayerUsed = false;
        for (int i = 0; i < n; i++) {
            SeatPlan.Seat s = seats.get(i);
            if (s.connected()) {
                // The first seat we play at the main table is Forge's own GUI player, as in a one-seat game; the
                // others get their own, as does every seat at a match's tables, whose games run beside it.
                if (!guiPlayerUsed && t.isMain()) {
                    lobby[i] = GamePlayerUtil.getGuiPlayer();
                    lobby[i].setName(s.name());
                    guiPlayerUsed = true;
                } else {
                    lobby[i] = new forge.player.LobbyPlayerHuman(s.name());
                }
                next[i] = seatGui(t, seats, i, gameNo, how, lobby[i]);
            } else {
                lobby[i] = GamePlayerUtil.createAiPlayer(s.name(), aiProfile(s.aiProfile()));
            }
        }
        // The first seat played by Forge's AI: its page (the host's own) watches the game through a view
        // Forge plays no player for (SeatPlan.firstSeatView).
        SeatPlan.FirstSeatView watch = seats.firstSeatView();
        WebGuiGame watcher = null;
        if (watch != SeatPlan.FirstSeatView.NONE) {
            watcher = new WebGuiGame(t.session(0), gameNo, how.teams() == null ? -1 : how.teams()[0], lobby[0]);
            watcher.watchAs(seats.get(0).name());
            next[0] = watcher;
        }
        final WebGuiGame spectator = watcher;
        // Open seats start unclaimed; whoever held one in the last game claims again (the app's claims).
        gameStarted(t, seats);
        String[] names = new String[n];
        for (int i = 0; i < n; i++) names[i] = decks.get(i).getName();
        t.deckNames = names;
        t.plan = seats;
        t.matchPlan = seats;

        for (WebGuiGame g : next) if (g != null) g.setTable(next);
        t.games = next;
        String gameId = records.startRecording(t, seats, names, decks, how, gameNo, next);
        t.lastGameId = gameId;
        JsonObject started = new JsonObject();
        started.addProperty("type", "started");
        started.addProperty("gameNo", gameNo);
        started.addProperty("gameId", gameId);
        t.sendAll(started);
        sendSeats(t);
        post(() -> SetupFailure.guard(() -> {
            // Forge's deck legality between t.games: off for a lobby t.match with no deck rules (Open), else the player's own (DeckLegality).
            deckLegality.forMatch(how.allowIllegal() && how.tuning() instanceof LobbyMatch);
            if (starter != null) {
                applyRules(how.rules() != null ? how.rules() : defaultRules(), null);
                t.match = starter.apply(next[0]);
                t.registered = t.match == null || t.match.getMatch() == null ? new RegisteredPlayer[0] : t.match.getMatch().getPlayers().toArray(new RegisteredPlayer[0]);
                System.out.printf("Game %d started: %s vs %s.%n", gameNo, seats.get(0).name(), seats.size() > 1 ? seats.get(1).name() : "?");
                return;
            }
            List<RegisteredPlayer> players = new ArrayList<>();
            java.util.Map<RegisteredPlayer, forge.gui.interfaces.IGuiGame> guis = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) {
                RegisteredPlayer rp = how.seat(decks.get(i), i, n, !seats.get(i).connected());
                if (how.tuning() != null) how.tuning().seat(i, rp);
                // How the seat starts beyond its deck (SeatStart): its hand, life and starting cards.
                SeatStarts.apply(seats.get(i).start(), rp);
                rp.setPlayer(lobby[i]);
                // A puzzle's hands are its own: no opening hand is drawn (PuzzleScreen).
                if (puzzle != null) rp.setStartingHand(0);
                players.add(rp);
                if (next[i] != null && next[i] != spectator) guis.put(rp, next[i]);
            }
            t.registered = players.toArray(new RegisteredPlayer[0]);
            // With no human seat, the adapter starts each game itself (WatchedMatch).
            t.match = watch == SeatPlan.FirstSeatView.FORGE ? new WatchedMatch() : new HostedMatch();
            // With no human seat, Forge plays AI against AI and asks its GUI for a view to watch with
            // (HostedMatch.startGame); it paces the AI's moves for watching (FControlGamePlayback).
            GameRules rules = matchRules != null ? matchRules : new GameRules(puzzle != null ? GameType.Puzzle : how.base() != null ? how.base() : GameType.Constructed);
            // The lobby's rules, or Options' (GameRulesChoice).
            applyRules(how.rules() != null ? how.rules() : defaultRules(), rules);
            if (how.tuning() != null) how.tuning().rules(rules);
            if (how.tuning() != null) {
                // A mode's own setup as the first turn starts (MatchTuning.started).
                HostedMatch hm = t.match;
                MatchTuning tuning = how.tuning();
                hm.setStartGameHook(() -> tuning.started(hm.getGame()));
            }
            if (puzzle != null) {
                // As Forge's PuzzleScreen: one game, the puzzle's board put in place as it starts, and a win saved as solved.
                rules.setGamesPerMatch(1);
                HostedMatch hm = t.match;
                hm.setStartGameHook(() -> puzzle.forge().applyToGame(hm.getGame()));
                hm.setEndGameHook(() -> {
                    forge.game.Game g = hm.getGame();
                    if (g != null && g.getOutcome() != null) puzzle.forge().savePuzzleSolve(g.getOutcome().isWinner(GamePlayerUtil.getGuiPlayer()));
                });
            }
            if (watch == SeatPlan.FirstSeatView.FORGE) {
                HeadlessGui.setNextGuiGame(spectator);
                // Ours are single games. With no human seat, Forge plays the match's next game on its own
                // once one ends (HostedMatch.startGame: "let AI decide next game"); a won game ends a
                // one-game match and leaves the result showing, and WatchedMatch ends it after a draw.
                rules.setGamesPerMatch(1);
            }
            try {
                t.match.startMatch(rules, how.variants(), players, guis, null);
            } finally {
                HeadlessGui.setNextGuiGame(null);
            }
            // With connections at other seats, the watching page is added as a spectator, given the
            // game's view first as Forge does for its own (HostedMatch.startGame, humanCount == 0).
            if (watch == SeatPlan.FirstSeatView.SPECTATOR && t.match.getGame() != null) {
                spectator.setGameView(null);
                spectator.setGameView(t.match.getGameView());
                t.match.registerSpectator(spectator);
            }
            List<String> table = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                String who = seats.get(i).player().code();
                if (lobby[i] instanceof forge.ai.LobbyPlayerAi ai) who += " " + ai.getAiProfile();
                table.add(seats.get(i).name() + " (" + who + ", " + decks.get(i).getName() + ")");
            }
            System.out.printf("Game %d started: %s.%n", gameNo, String.join(" vs ", table));
        }, message -> startFailed(t, message)));
    }

    /**
     * A game that failed as Forge started it (SetupFailure): every page is told, so none waits on
     * it, and its game record is ended as abandoned.
     */
    private void startFailed(Table t, String message) {
        records.abandoned(t);
        t.sendAll(errorMessage(message, "setupFailed"));
    }

    /** The view for a connection's seat, with the seat's options (SeatPlan.Seat). */
    private WebGuiGame seatGui(Table t, SeatPlan seats, int i, int gameNo, Setup how, forge.LobbyPlayer player) {
        SeatPlan.Seat s = seats.get(i);
        WebGuiGame gui = new WebGuiGame(t.session(i), gameNo, how.teams() == null ? -1 : how.teams()[i], player);
        // The person's own prompt settings, as their page last sent them (SeatPrompts).
        gui.setPrompts(t.session(i).prompts);
        // Sideboarding between a match's games asks the seat's connection, unless the seat says not to
        // (`sideboarding`) or the lobby match is set not to sideboard (LobbyMatch).
        gui.setSideboarding(s.sideboarding() && !(how.tuning() instanceof LobbyMatch lm && !lm.sideboarding()));
        gui.setOnSideboarded((mainCards, side) -> {
            Deck d = new Deck("sideboarded");
            d.getMain().add(mainCards);
            d.getOrCreate(forge.deck.DeckSection.Sideboard).add(side);
            records.seatCards(t, i, d);
        });
        return gui;
    }

    /**
     * Starts the next game of the current match (a gauntlet round played as a best of three), as
     * Forge's Continue does after a game (HostedMatch.continueMatch). Each game gets fresh views, so
     * it has its own game number and game record, as a new game would.
     */
    private void continueMatch(List<Deck> decks, Setup how) { continueMatch(main, decks, how); }

    /** As above, at a table. */
    private void continueMatch(Table t, List<Deck> decks, Setup how) {
        HostedMatch hm = t.match;
        RegisteredPlayer[] regs = t.registered;
        // Each game of a match starts with the seats the match started with: a seat Forge's AI took
        // over (changeSeat) lasts the rest of its game only, as Forge's new game makes each player's
        // controller again from the registered player.
        SeatPlan seats = t.matchPlan;
        if (hm == null || seats == null || hm.getMatch() == null || hm.getMatch().isMatchOver()) throw new IllegalStateException("No match to continue.");
        for (WebGuiGame o : t.games) if (o != null) o.cancelQuestions();
        forgetGame(t);
        int n = seats.size(), gameNo = ++gameCount;
        for (Session x : t.sessions) x.setGame(gameNo);
        WebGuiGame[] next = new WebGuiGame[n];
        for (int i = 0; i < n; i++) if (seats.get(i).connected()) next[i] = seatGui(t, seats, i, gameNo, how, regs[i].getPlayer());
        gameStarted(t, seats);
        for (WebGuiGame g : next) if (g != null) g.setTable(next);
        t.games = next;
        t.plan = seats;
        t.lastGameId = records.startRecording(t, seats, t.deckNames, decks, how, gameNo, next);
        JsonObject started = new JsonObject();
        started.addProperty("type", "started");
        started.addProperty("gameNo", gameNo);
        started.addProperty("gameId", t.lastGameId);
        t.sendAll(started);
        sendSeats(t);
        post(() -> SetupFailure.guard(() -> {
            java.util.Map<RegisteredPlayer, forge.gui.interfaces.IGuiGame> guis = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) if (next[i] != null) guis.put(regs[i], next[i]);
            setMatchGuis(hm, guis);
            if (hm instanceof WatchedMatch w) w.nextGame(); else hm.continueMatch();
            System.out.printf("Game %d started: game %d of the match.%n", gameNo, hm.getMatch().getOutcomes().size() + 1);
        }, message -> startFailed(t, message)));
    }

    /**
     * Gives a match's next game its views. HostedMatch keeps the views it was started with for every
     * game of the match, in its private field {@code guis} (forge-gui HostedMatch, read again by
     * startGame for each game); a Forge upgrade that renames it fails here and in WebHostForgeTest.
     */
    static void setMatchGuis(HostedMatch hm, java.util.Map<RegisteredPlayer, forge.gui.interfaces.IGuiGame> guis) {
        try {
            java.lang.reflect.Field f = HostedMatch.class.getDeclaredField("guis");
            f.setAccessible(true);
            f.set(hm, guis);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Forge's HostedMatch has no guis field to give the next game its views", e);
        }
    }

    /**
     * Serves requests for this path with the handler, on Netty's thread. The handler writes the
     * response; the request is released when it returns.
     */
    public void route(String path, java.util.function.BiConsumer<ChannelHandlerContext, FullHttpRequest> handler) {
        http.routes.put(path, handler);
    }

    /**
     * Passes browser messages of this type to the handler, on Netty's thread, instead of the game.
     * They aren't kept in the session log, so a handler can take many (mouse moves).
     */
    public void onMessage(String type, java.util.function.Consumer<JsonObject> handler) {
        extraMessages.put(type, handler);
    }

    /** Tells the client (welcome.adventureScreen) that Adventure's screen streams at /adventure/screen. */
    public void offerAdventureScreen() { adventureScreen = true; }

    /**
     * Handles one message from a connection. A connection is on a seat from its hello (seat 0 when
     * the hello names none); everything it sends after that is for its seat.
     */

    /** Messages that act in a seat's game, which a watching connection may not send. */
    private static final java.util.Set<String> GAME_ACTIONS = java.util.Set.of(
        "answer", "ok", "cancel", "card", "player", "stack", "mana", "xSource", "alphaStrike", "undo", "passUntilEndOfTurn", "yield", "autoYield", "stops", "prompts", "concede");

    /** A connection closed: off its seat, and every seat hears it. */
    private void closed(Channel ch) {
        serverCalls.closed(ch);
        Session s = seatOf.remove(ch);
        if (s != null && s.table != null && !s.table.isMain()) { s.detach(ch); sendSeats(s.table); }
        else if (s != null) {
            s.detach(ch);
            sendSeats();
        }
    }

    /** A message from a connection's socket (receive). */
    private void received(Channel ch, String text) {
        try { receive(ch, text); }
        catch (RuntimeException e) {
            // Tell the client too, so it doesn't wait on a request the host never acted on.
            System.err.println("Bad message: " + text);
            e.printStackTrace();
            error(seatOf.getOrDefault(ch, session(0)), "The host couldn't use a request from the page. Its log has the details.", "badMessage");
        }
    }

    private void receive(Channel ch, String text) {
        JsonObject m = JsonParser.parseString(text).getAsJsonObject();
        String t = m.get("t").getAsString();
        var extra = extraMessages.get(t);
        if (extra != null) { extra.accept(m); return; }
        if (t.equals("hello") && m.has("server") && m.get("server").getAsBoolean()) { serverCalls.hello(ch, forgeInfo()); return; }
        // The app's own connection: its calls, its games at tables of their own, and any seat connection's
        // message that isn't about a seat (decks, settings, Forge's modes), answered to it alone.
        Session app = serverCalls.session(ch);
        if (app != null) {
            if (APP_GAMES.contains(t)) { appGame(ch, t, m); return; }
            if (ServerCalls.takes(t)) { serverCalls.message(ch, t, m); return; }
        }
        if (t.equals("hello")) { hello(ch, m); return; }
        Session s = app != null ? app : seatOf.get(ch);
        if (s == null) s = join(ch, session(0)); // a client that sent no hello
        if (t.equals("soundPrefs")) {
            // The host's page's menu settings, which the app keeps: their sound settings are Forge's too, for Adventure's screen.
            if (!embedded && m.has("settings")) soundPrefs(m.get("settings"));
            return;
        }
        if (t.equals("endGame")) {
            if (embedded || !endGame(main)) error(s, "No game is running to end.", "noGame");
            return;
        }
        if (t.equals("changeSeat")) {
            changeSeat(s, m);
            return;
        }
        // Which connection may act for a seat is the app's to decide.
        WebGuiGame game = gameFor(s);
        // The deck editor's messages, all of them (DeckEditing.MESSAGES), so a new one can't be left out here.
        if (DeckEditing.MESSAGES.contains(t)) {
            if (DeckEditing.SLOW.contains(t)) {
                Session fs = s; Channel fch = ch; String ft = t; JsonObject fm = m;
                Thread th = new Thread(() -> deckMessage(fs, fch, ft, fm), "Adapter-" + ft);
                th.setDaemon(true);
                th.start();
            }
            else deckMessage(s, ch, t, m);
            return;
        }
        switch (t) {
            case "answer" -> {
                // Answers complete a waiting call directly, never through the UI thread.
                int id = m.get("id").getAsInt();
                if (id < 0) setupAsker.answer(id, m.get("value"));
                else if (game != null) game.answer(id, m.get("value"));
            }
            case "startAdventure" -> {
                if (adventure == null) error(s, "This adapter can't start Adventure: it was started without FORGE_ADAPTER_ADVENTURE_COMMAND. Run scripts/adventure.mjs instead.", "noAdventure");
                else adventure.start(s::send);
            }
            case "listDecks" -> s.sendTo(ch, catalog.toJson());
            case "draftChoices" -> s.sendTo(ch, DraftChoices.message());
            case "cardImages" -> {
                // Counting checks every printing's file: off the message thread.
                Session fs = s; Channel fch = ch; JsonObject fm = m;
                Thread th = new Thread(() -> {
                    try { fs.sendTo(fch, imageDownloads.status(ImageScope.from(fm))); }
                    catch (IllegalArgumentException e) { error(fs, e.getMessage(), "badMessage"); }
                }, "Adapter-cardImages");
                th.setDaemon(true);
                th.start();
            }
            case "downloadCardImages" -> {
                try { imageDownloads.start(ImageScope.from(m)); }
                catch (IllegalArgumentException e) { error(s, e.getMessage(), "badMessage"); }
                catch (IllegalStateException e) { error(s, e.getMessage(), "busy"); }
            }
            case "cancelCardImages" -> imageDownloads.cancel();
            case "nextGame" -> { if (embedded) adventureNextGame(s); else nextLobbyGame(s); }
            case "start" -> {
                if (embedded) { refuseStart(s); return; }
                limited.endLimitedRun();
                try {
                    // Decks given as lists, each kept for its seat as list:<seat>.
                    m = withListDecks(m);
                    SeatPlan seats = SeatPlan.from(m);
                    for (int i = 0; i < seats.size(); i++) aiProfile(seats.get(i).aiProfile());
                    gauntlet.gauntletRun = null;
                    // Each person's portrait, a Forge avatar (Portraits); checked here, shown when the seat has no commander art.
                    startGame(seats, Setup.from(m, seats.size()).withPortraits(portraits().ofSeats(m)), s);
                }
                catch (IllegalDeck e) { error(s, e.getMessage(), "illegalDeck"); }
                catch (IllegalArgumentException e) { error(s, e.getMessage(), "setupFailed"); }
            }
            case "cancelSetup" -> {
                setupAsker.cancel();
                limited.cancelDraft();
                tableDraft.cancel();
            }
            case "quests", "questOptions", "questNew", "questLoad", "questDelete", "quest", "questLoadout", "questZeppelin", "questUnlock",
                 "questTravel", "questDeck", "questSaveDeck", "questDeleteDeck", "questSelectDeck", "questShop", "questBuy", "questSell",
                 "questSellExtras", "questBazaar", "questBazaarBuy", "questPlay", "questContinue", "questQuit", "questDrafts", "questDraftJoin",
                 "questDraftStart", "questDraftNext", "questDraftLeave", "questSpendToken" -> {
                quest.message(s, t, m);
            }
            case "conquests", "conquest", "loadConquest", "deleteConquest", "conquestPlanes", "conquestStartCommanders", "conquestStartPlaneswalkers",
                 "newConquest", "conquestMove", "conquestBattle", "conquestEnd", "conquestCommander", "conquestPlaneswalker", "conquestPlaneswalk",
                 "conquestAether", "conquestPull", "conquestCollection", "conquestExile", "conquestRetrieve", "conquestDeck", "saveConquestDeck",
                 "conquestStats" -> conquest.message(t, m, s);
            case "stops" -> {
                if (game != null) game.setStops(phases(m.getAsJsonArray("mine")), phases(m.getAsJsonArray("theirs")));
            }
            case "prompts" -> {
                // The person's own prompt settings for their seat (SeatPrompts).
                try { SeatPrompts p = SeatPrompts.from(m); s.prompts = p; if (game != null) game.setPrompts(p); }
                catch (IllegalArgumentException e) { error(s, e.getMessage(), "badMessage"); }
            }
            case "forgePrefs" -> s.sendTo(ch, forgePrefsMessage());
            case "setForgePrefs" -> {
                try { setForgePrefs(m); }
                catch (IllegalArgumentException e) { error(s, e.getMessage(), "badMessage"); }
            }
            case "listGauntlets", "startGauntlet", "playGauntlet", "quitGauntlet", "deleteGauntlet", "renameGauntlet" -> gauntlet.message(t, m, s);
            case "boosterSets" -> s.send(Boosters.setsJson());
            case "openBoosters" -> s.sendTo(ch, Boosters.boosters(m));
            case "listPuzzles", "startPuzzle" -> puzzles.message(t, m, s, ch);
            case "listBlocks", "startSealed" -> sealed.message(t, m, s);
            case "limitedEvents", "getLimited", "saveLimited", "deleteLimited", "startLimited", "draftPick", "playLimited", "limitedNext", "limitedQuit" -> limited.message(t, m, s, ch);
            case "startTableDraft" -> tableDraft.message(t, m, s);
            default -> { if (game != null) postAct(game, t, m); }
        }
    }

    /**
     * Changes a seat during the game (SeatPlan.changed): its name, who plays it and a connection's
     * seat's options. Forge's AI takes a
     * seat over as Forge's own server does it when a player doesn't come back (FServerManager.convertToAI):
     * a new AI controller, then the seat's waiting input cleared so the game thread goes on.
     */
    private void changeSeat(Session from, JsonObject m) {
        SeatPlan p = main.plan;
        WebGuiGame[] guis = main.games;
        if (p == null || embedded || main.match == null) { error(from, "No game is running to change a seat in.", "changeFailed"); return; }
        int seat = m.has("seat") && m.get("seat").isJsonPrimitive() ? m.get("seat").getAsInt() : -1;
        SeatPlan next;
        try { next = p.changed(seat, m); }
        catch (IllegalArgumentException e) { error(from, e.getMessage(), "changeFailed"); return; }
        SeatPlan.Seat was = p.get(seat), now = next.get(seat);
        main.plan = next;
        WebGuiGame gui = seat < guis.length ? guis[seat] : null;
        boolean toAi = was.player() != SeatPlan.Player.AI && now.player() == SeatPlan.Player.AI;
        HostedMatch hm = main.match;
        RegisteredPlayer rp = seat < main.registered.length ? main.registered[seat] : null;
        post(() -> {
            forge.game.Game g = hm.getGame();
            forge.game.player.Player fp = null;
            if (g != null && rp != null) for (forge.game.player.Player x : g.getPlayers()) if (x.getRegisteredPlayer() == rp) fp = x;
            if (fp == null) return;
            if (!fp.getName().equals(now.name())) {
                MatchArt.rename(fp.getName(), now.name());
                fp.setName(now.name());
            }
            if (toAi && fp.getController() instanceof forge.player.PlayerControllerHuman pch) {
                forge.ai.LobbyPlayerAi ai = new forge.ai.LobbyPlayerAi(now.name(), null);
                fp.dangerouslySetController(new forge.ai.PlayerControllerAi(g, fp, ai));
                // Forge's server also seats the AI for the match's later games (RegisteredPlayer.setPlayer).
                // Ours are single games, and the seat's result is told by its registered lobby player.
                if (gui != null) gui.handedToAi();
                pch.getInputQueue().clearInputs();
            }
            System.out.printf("Seat %d changed: %s (%s).%n", seat, now.name(), now.player().code());
            for (WebGuiGame x : guis) if (x != null) x.markDirty();
        });
        sendSeats();
    }

    /**
     * Ends a match's game for everyone still in it, as Forge's own client does when the people in a
     * game leave it (AbstractGuiGame.concede: "Leaving after losing ends the game for everyone still
     * in it"): game over for the given reason, then the waiting inputs released.
     * Call on the UI thread.
     */
    static void endForEveryone(HostedMatch hm, forge.game.GameEndReason reason) {
        forge.game.Game g = hm == null ? null : hm.getGame();
        if (g == null || g.isGameOver()) return;
        g.getAction().invoke(() -> {
            // A draw marks everyone still in the game as drawing first, as Forge's agreed draw does
            // (DrawOfferCoordinator.resolve); without it, the players left are counted as winners.
            if (reason == forge.game.GameEndReason.Draw) for (forge.game.player.Player p : g.getPlayers()) p.intentionalDraw();
            g.setGameOver(reason);
            forge.gamemodes.match.DrawOfferCoordinator.releaseInputQueues(g);
        });
    }

    /**
     * The profile to create a Forge AI player with (GamePlayerUtil.createAiPlayer's override): one of
     * Forge's (AiProfileUtil), a random one for "random", or "" for Forge's own preference. Throws
     * for a name Forge doesn't have.
     */
    private static String aiProfile(String chosen) {
        if (chosen == null) return "";
        if (chosen.equals("random")) return forge.ai.AiProfileUtil.getRandomProfile();
        if (!forge.ai.AiProfileUtil.getAvailableProfiles().contains(chosen)) throw new IllegalArgumentException("Unknown AI profile: " + chosen + ".");
        return chosen;
    }

    /** A connection's hello: checks the protocol, puts it on its seat and welcomes it. */

    /**
     * What every welcome says of Forge: its version, the AI profiles, Vanguard avatars and
     * player avatars it has, the backdrops and music a start may choose, and whether this adapter
     * runs inside Adventure or can start it.
     */
    private JsonObject forgeInfo() {
        JsonObject w = new JsonObject();
        // Adventure's backdrops and music tracks, for an app's own use (Backdrop, Music).
        w.add("scenes", Music.scenesJson());
        w.addProperty("forge", forge.util.BuildInfo.getVersionString());
        if (embedded) w.addProperty("host", "adventure");
        // Forge's AI profiles (res/ai), for the lobby's choice on a Forge AI seat. Both lists are left out
        // while Forge is still loading (Adventure's host, WhileLoading); the lobby isn't open then.
        com.google.gson.JsonArray profiles = WhileLoading.orNone(() -> {
            com.google.gson.JsonArray l = new com.google.gson.JsonArray();
            // Forge lists them in folder order; ours goes from the usual one through styles to the strongest.
            List<String> order = List.of("Default", "Cautious", "Reckless", "Experimental", "Hard", "Hardest");
            forge.ai.AiProfileUtil.getAvailableProfiles().stream()
                .sorted(java.util.Comparator.comparingInt((String n) -> order.indexOf(n) < 0 ? order.size() : order.indexOf(n)).thenComparing(n -> n))
                .forEach(l::add);
            return l;
        });
        if (profiles != null) w.add("aiProfiles", profiles);
        // Forge's Vanguard avatars, for the lobby's choice in a Vanguard game; noAi: Forge's AI can't play it.
        com.google.gson.JsonArray vanguards = WhileLoading.orNone(() -> {
            com.google.gson.JsonArray l = new com.google.gson.JsonArray();
            forge.model.FModel.getAvatarPool().toFlatList().stream()
                .sorted(java.util.Comparator.comparing(forge.item.PaperCard::getName)).forEach(c -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("name", c.getName());
                    if (c.getRules().getAiHints().getRemAIDecks()) o.addProperty("noAi", true);
                    l.add(o);
                });
            return l;
        });
        if (vanguards != null) w.add("vanguards", vanguards);
        // Forge's player avatars, for each person's portrait (Portraits). Left out while Forge is still loading.
        com.google.gson.JsonArray pics = WhileLoading.orNone(() -> portraits().toJson());
        if (pics != null && !pics.isEmpty()) w.add("portraits", pics);
        if (adventureScreen) w.addProperty("adventureScreen", true);
        if (adventure != null) w.addProperty("startsAdventure", true);
        return w;
    }

    private void hello(Channel ch, JsonObject m) {
        int v = m.has("protocol") ? m.get("protocol").getAsInt() : PROTOCOL;
        if (v != PROTOCOL) {
            JsonObject e = new JsonObject();
            e.addProperty("type", "error");
            e.addProperty("code", "protocol");
            e.addProperty("protocol", PROTOCOL);
            e.addProperty("message", "Host speaks protocol " + PROTOCOL + ", client sent " + v + ".");
            session(0).sendTo(ch, e);
            return;
        }
        // Who may connect to which seat is the app's to check.
        // `table` sits a connection at one of the tables a match opened.
        int tableId = m.has("table") && !m.get("table").isJsonNull() ? m.get("table").getAsInt() : Table.MAIN;
        Table claimTable = table(tableId);
        if (claimTable == null) {
            JsonObject e = new JsonObject();
            e.addProperty("type", "error");
            e.addProperty("message", "There is no table " + tableId + ".");
            e.addProperty("code", "noGame");
            session(0).sendTo(ch, e);
            return;
        }
        int seat = m.has("seat") && !m.get("seat").isJsonNull() ? m.get("seat").getAsInt() : 0;
        if (seat < 0 || seat >= SeatPlan.MAX_SEATS) {
            JsonObject e = new JsonObject();
            e.addProperty("type", "error");
            e.addProperty("message", "There is no seat " + seat + ". Seats are numbered from 0 to " + (SeatPlan.MAX_SEATS - 1) + ".");
            e.addProperty("code", "badMessage");
            session(0).sendTo(ch, e);
            return;
        }
        // A claim sits at its table; a page at the seat its people play now (away: another table's, for a match).
        Session s = !claimTable.isMain() ? claimTable.session(seat) : away.getOrDefault(seat, session(seat));
        join(ch, s);
        if (!claimTable.isMain()) sendSeats(claimTable);
        WebGuiGame game = gameFor(s);
        JsonObject w = forgeInfo();
        w.addProperty("type", "welcome");
        w.addProperty("protocol", PROTOCOL);
        w.addProperty("seat", seat);
        w.addProperty("inGame", game != null && game.getGameView() != null && !game.getGameView().isGameOver());
        if (game != null) w.addProperty("gameNo", game.gameNo());
        String savedAs = s.table == null ? null : s.table.recordingId;
        if (game != null && savedAs != null) w.addProperty("gameId", savedAs);
        s.sendTo(ch, w);
        if (s.table != null && !s.table.isMain()) s.sendTo(ch, seatedMessage(s));
        if (game != null) game.markDirty();
    }

    /**
     * Puts a connection on a seat's session, off any other, and sends it what the seat keeps
     * (state, prompt, open questions). Every seat hears that the seat's connections changed.
     */
    private Session join(Channel ch, Session s) {
        Session before = seatOf.put(ch, s);
        if (before != null && before != s) before.detach(ch);
        if (before != s) s.attach(ch);
        if (s.table != null && !s.table.isMain()) { sendSeats(s.table); return s; }
        sendSeats();
        return s;
    }

    // ---------- More tables (docs/multi-table.md) ----------

    private final java.util.concurrent.atomic.AtomicInteger tableIds = new java.util.concurrent.atomic.AtomicInteger(Table.MAIN);
    /**
     * Main table seats whose people play at another table now, with the seat they play there: their
     * connections are there, and a page of theirs that connects again goes there too.
     */
    private final java.util.Map<Integer, Session> away = new java.util.concurrent.ConcurrentHashMap<>();

    /** A new table, for a match played beside the main table's game. */
    private Table openTable() {
        return addTable(new Table(tableIds.incrementAndGet()));
    }

    /** A table by id, or null. */
    private Table table(int id) {
        for (Table t : tables) if (t.id == id) return t;
        return null;
    }

    /**
     * Closes a table whose game is over: its people go back to their main table seats, and its
     * pictures and token choices go.
     */
    private void closeTable(Table t) {
        if (t == null || t.isMain()) return;
        for (var e : java.util.List.copyOf(away.entrySet())) if (e.getValue().table == t) seatHome(e.getKey());
        for (WebGuiGame g : t.games) if (g != null) g.cancelQuestions();
        tables.remove(t);
    }

    /** The seated message: which table and seat this page plays now. */
    private static JsonObject seatedMessage(Session s) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "seated");
        m.addProperty("table", s.table == null ? Table.MAIN : s.table.id);
        m.addProperty("seat", s.seat);
        return m;
    }

    /** Moves the people at a main table seat to a seat at another table, for a match there. */
    private void seatAt(int homeSeat, Session where) {
        Session from = away.getOrDefault(homeSeat, main.session(homeSeat));
        away.put(homeSeat, where);
        for (Channel ch : from.channels()) {
            join(ch, where);
            where.sendTo(ch, seatedMessage(where));
        }
        if (from.table != null && from.table.isMain()) sendSeats();
    }

    /** Brings the people at a main table seat back from another table. */
    private void seatHome(int homeSeat) {
        Session from = away.remove(homeSeat);
        if (from == null) return;
        Session home = main.session(homeSeat);
        for (Channel ch : from.channels()) {
            join(ch, home);
            home.sendTo(ch, seatedMessage(home));
        }
        sendSeats(from.table);
    }

    private static java.util.Set<forge.game.phase.PhaseType> phases(com.google.gson.JsonArray arr) {
        java.util.Set<forge.game.phase.PhaseType> out = EnumSet.noneOf(forge.game.phase.PhaseType.class);
        if (arr != null) arr.forEach(e -> out.add(forge.game.phase.PhaseType.valueOf(e.getAsString())));
        return out;
    }

    private void refuseStart(Session s) { error(s, "This host plays Adventure's duels. Start one from the Adventure window.", "setupFailed"); }

    /** Sends an error to a seat's connections. */
    /** A message's string field, or null. */
    static String str(JsonObject m, String key) {
        var v = m.get(key);
        return v != null && v.isJsonPrimitive() ? v.getAsString() : null;
    }

    /** A message's string field, or null (as str). */
    static String text(JsonObject m, String field) {
        return m.has(field) && m.get(field).isJsonPrimitive() ? m.get(field).getAsString() : null;
    }

    /** A message's number field, or null. */
    static Integer intOf(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : null;
    }

    private void error(Session s, String message, String code) {
        s.send(errorMessage(message, code));
    }

    static JsonObject errorMessage(String message, String code) {
        JsonObject e = new JsonObject();
        e.addProperty("type", "error");
        e.addProperty("message", message);
        if (code != null) e.addProperty("code", code);
        return e;
    }

    /** Tells every page the lobby: each person seat's deck, and whether someone is on it. */

    private volatile Portraits portraits;

    /** Forge's player avatars, read from its default skin's sprite sheet the first time they're needed. */
    private Portraits portraits() {
        Portraits p = portraits;
        if (p == null) portraits = p = Portraits.load(Path.of(forge.localinstance.properties.ForgeConstants.DEFAULT_SKINS_DIR, forge.localinstance.properties.ForgeConstants.SPRITE_AVATARS_FILE));
        return p;
    }


    /**
     * The actions that name the prompt they were pressed on (`decision`) and are dropped when it has
     * gone. A pass-the-turn press that lands on the next turn would give that whole turn away.
     */
    static final java.util.Set<String> PRESSES = java.util.Set.of("ok", "cancel", "passUntilEndOfTurn");

    /** Runs a player action on the thread Forge's own client runs that click on (ActionThread). */
    private void postAct(WebGuiGame game, String t, JsonObject m) {
        if (ActionThread.gameThread(t, embedded)) forge.util.ThreadUtil.invokeInGameThread(() -> act(game, t, m));
        else post(() -> act(game, t, m));
    }

    /** Runs a player action, on the thread postAct chose. */
    private void act(WebGuiGame game, String t, JsonObject m) {
        IGameController c = game.getGameController();
        if (c == null) return;
        // A button press says which decision it answers. One for an earlier prompt is dropped.
        if (PRESSES.contains(t) && !game.isCurrent(m.has("decision") && !m.get("decision").isJsonNull() ? m.get("decision").getAsInt() : null)) {
            System.out.println("Dropped \"" + t + "\" for an earlier prompt.");
            return;
        }
        switch (t) {
            case "ok" -> c.selectButtonOk();
            case "cancel" -> c.selectButtonCancel();
            case "card" -> {
                CardView card = findCard(game, m.get("id").getAsInt());
                if (card != null) c.selectCard(card, null, CLICK);
            }
            case "player" -> {
                PlayerView p = findPlayer(game, m.get("id").getAsInt());
                if (p != null) c.selectPlayer(p, CLICK);
            }
            case "stack" -> {
                StackItemView s = findStackItem(game, m.get("id").getAsInt());
                if (s != null) c.selectStackItem(s);
            }
            case "mana" -> {
                // Pays with floating mana of one type, as clicking the mana pool does in Forge's own
                // client: one point per click. Forge's controller does it only while a cost is
                // being paid (PlayerControllerHuman.useMana), and only if the cost can use that
                // mana (InputPayMana.useManaFromPool, ManaPool.tryPayCostWithColor).
                Byte type = m.has("color") && m.get("color").isJsonPrimitive() ? ViewJson.manaType(m.get("color").getAsString()) : null;
                if (type != null) c.useMana(type);
            }
            case "alphaStrike" -> c.alphaStrike();
            case "undo" -> c.undoLastAction();
            case "concede" -> c.concede();
            case "passUntilEndOfTurn" -> {
                if (c instanceof forge.player.PlayerControllerHuman h) {
                    // As Forge's own "end turn": set the yield, then pass the priority we're holding.
                    // Setting the yield alone leaves the current priority prompt waiting.
                    h.autoPassUntilEndOfTurn();
                    if (h.getInputProxy().getInput() instanceof forge.gamemodes.match.input.InputPassPriority) c.selectButtonOk();
                }
            }
            case "yield" -> yieldAction(game, c, m);
            case "autoYield" -> {
                // Forge's "always pass on this ability" (Auto-Yield in its stack menu): Forge passes
                // for the seat whenever an ability with this key is on top of the stack
                // (PlayerControllerHuman.skipsPromptForStackOrPhase), and passes now if one is. The
                // scope, this card or every copy of the ability, is Forge's preference
                // (UI_AUTO_DECISION_MODE, YieldController.isAbilityScope).
                if (c instanceof forge.player.PlayerControllerHuman h && m.has("key") && m.get("key").isJsonPrimitive()) {
                    boolean on = !m.has("on") || m.get("on").getAsBoolean();
                    h.setShouldAutoYield(m.get("key").getAsString(), on, h.getYieldController().isAbilityScope());
                    game.markDirty();
                }
            }
            default -> System.err.println("Unknown action: " + t);
        }
    }

    /**
     * Sets or ends one of Forge's yields for the seat (Yields): until the stack is empty, until a step
     * of a player's turn, or none. Then, as Forge's own buttons do, passes the priority the seat holds,
     * through "ok" so that a stale press and shared team priority are handled as for any pass.
     * Depends on Forge's YieldController (setAutoPassUntilStackEmpty, setMarker,
     * clearActiveYieldAndDispatch); recheck on an upgrade.
     */
    private void yieldAction(WebGuiGame game, IGameController c, JsonObject m) {
        if (!(c instanceof forge.player.PlayerControllerHuman h)) return;
        Yields.Request r;
        try { r = Yields.parse(m); }
        catch (IllegalArgumentException e) { System.err.println("yield: " + e.getMessage()); return; }
        forge.gamemodes.match.YieldController yc = h.getYieldController();
        switch (r.until()) {
            case NONE -> {
                yc.clearActiveYieldAndDispatch();
                game.markDirty();
                return;
            }
            // Not stopped by what opponents add, so it passes until the stack is really empty.
            case STACK -> yc.setAutoPassUntilStackEmpty(true, false);
            case STEP -> {
                PlayerView owner = findPlayer(game, r.player());
                if (owner == null) return;
                forge.game.phase.PhaseType phase = forge.game.phase.PhaseType.valueOf(r.phase());
                yc.setMarker(owner, phase, forge.gamemodes.match.YieldController.isPriorityAtOrPastMarker(game.getGameView(), owner, phase));
            }
        }
        game.updateAutoPassPrompt();
        game.markDirty();
        if (h.getInputProxy().getInput() instanceof forge.gamemodes.match.input.InputPassPriority) act(game, "ok", m);
    }

    private static CardView findCard(WebGuiGame game, int id) {
        GameView g = game.getGameView();
        for (PlayerView p : g.getPlayers()) for (ZoneType z : ZoneType.values()) {
            var cards = p.getCards(z);
            if (cards != null) for (CardView c : cards) if (c.getId() == id) return c;
        }
        for (StackItemView s : g.getStack()) if (s.getSourceCard() != null && s.getSourceCard().getId() == id) return s.getSourceCard();
        return null;
    }

    private static PlayerView findPlayer(WebGuiGame game, int id) {
        for (PlayerView p : game.getGameView().getPlayers()) if (p.getId() == id) return p;
        return null;
    }

    private static StackItemView findStackItem(WebGuiGame game, int id) {
        for (StackItemView s : game.getGameView().getStack()) if (s.getId() == id) return s;
        return null;
    }

    /** Host, for the classes that run the host's modes and features. */
    private final class Services implements Host {
        @Override public void onSetupThread(Runnable work) { setup.execute(work); }
        @Override public boolean mayStart(Session from) {
            if (!embedded) return true;
            refuseStart(from);
            return false;
        }
        @Override public void replaceGame(SeatPlan seats, List<Deck> decks, Setup how) throws InterruptedException {
            WebHost.this.replaceGame(seats, decks, how);
        }
        @Override public void replaceGame(SeatPlan seats, List<Deck> decks, Setup how, PuzzleStart puzzle, GameRules matchRules,
                                          java.util.function.Function<WebGuiGame, HostedMatch> starter) throws InterruptedException {
            WebHost.this.replaceGame(seats, decks, how, puzzle, matchRules, starter);
        }
        @Override public void replaceGame(Table t, SeatPlan seats, List<Deck> decks, Setup how, PuzzleStart puzzle, GameRules matchRules,
                                          java.util.function.Function<WebGuiGame, HostedMatch> starter) throws InterruptedException {
            WebHost.this.replaceGame(t, seats, decks, how, puzzle, matchRules, starter);
        }
        @Override public void continueMatch(List<Deck> decks, Setup how) { WebHost.this.continueMatch(decks, how); }
        @Override public void continueMatch(Table t, List<Deck> decks, Setup how) { WebHost.this.continueMatch(t, decks, how); }
        @Override public void forgetGame() { WebHost.this.forgetGame(); }
        @Override public void playAsLobbyMatch(List<Deck> decks, Setup how) { lobbyRun = new LobbyRun(decks, how); }
        @Override public int gameNo() { return gameCount; }
        @Override public Table mainTable() { return main; }
        @Override public Table openTable() { return WebHost.this.openTable(); }
        @Override public void closeTable(Table t) { WebHost.this.closeTable(t); }
        @Override public Deck seatDeck(String id, String format, String legal, GameType commanderType, boolean ai) {
            return WebHost.this.seatDeck(id, format, legal, commanderType, ai);
        }
        @Override public void endModeRuns() {
            limited.endLimitedRun();
            gauntlet.gauntletRun = null;
        }
        @Override public void gameFinished(int gameNo, String firstSeatName, GameView view) {
            limited.limitedResult(gameNo, firstSeatName, view);
            quest.questResult(gameNo, view);
        }
        @Override public SetupAsker setupAsker() { return setupAsker; }
        @Override public void askThrough(HeadlessGui.Chooser chooser) { gui.setChooser(chooser); }
        @Override public Session session(int seat) { return WebHost.this.session(seat); }
        @Override public List<Session> allSessions() { return WebHost.this.allSessions(); }
        @Override public Session seatOf(Channel ch) { return seatOf.get(ch); }
        @Override public void seatAt(int homeSeat, Session where) { WebHost.this.seatAt(homeSeat, where); }
        @Override public void sendAll(JsonObject m) { WebHost.this.sendAll(m); }
        @Override public void sendSeats() { WebHost.this.sendSeats(); }
        @Override public void sendDecks() { WebHost.this.sendDecks(); }
        @Override public void error(Session s, String message, String code) { WebHost.this.error(s, message, code); }
        @Override public void received(Channel ch, String text) { WebHost.this.received(ch, text); }
        @Override public void closed(Channel ch) { WebHost.this.closed(ch); }
        @Override public void route(String path, java.util.function.BiConsumer<ChannelHandlerContext, FullHttpRequest> handler) {
            WebHost.this.route(path, handler);
        }
        @Override public DeckCatalog catalog() { return catalog; }
        @Override public Portraits portraits() { return WebHost.this.portraits(); }
        @Override public HttpServer http() { return http; }
        @Override public GameEvents records() { return records; }
        @Override public LimitedRunner limited() { return limited; }
        @Override public void toChannel(Channel ch, JsonObject m) { ch.writeAndFlush(new TextWebSocketFrame(m.toString())); }
        @Override public void toServer(JsonObject m) { serverCalls.send(m); }
        @Override public TableDraftRunner tableDraft() { return tableDraft; }
    }
}
