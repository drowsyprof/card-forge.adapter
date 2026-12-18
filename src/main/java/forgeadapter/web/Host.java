package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.GameView;
import forge.gamemodes.match.HostedMatch;
import forgeadapter.HeadlessGui;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.FullHttpRequest;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * What WebHost offers the classes that run its modes and features (the runners, HttpServer,
 * GameEvents). They reach the host only through this, so WebHost's own state
 * stays private and what each class needs from it is listed in one place.
 *
 * <p>Games, tables and Forge's questions are the adapter's (docs/adapter-protocol.md); seats, pages,
 * lobbies and game records are the app's.
 */
interface Host {

    // ---------- Games and tables (the adapter's) ----------

    /** Runs work on the host's setup thread, where every game is started and ended. */
    void onSetupThread(Runnable work);

    /**
     * Whether a page may start a game here. A host that plays Adventure's duels refuses: it tells the
     * page so and returns false.
     */
    boolean mayStart(Session from);

    /** Starts a game at the main table, ending the one there. */
    void replaceGame(SeatPlan seats, List<Deck> decks, WebHost.Setup how) throws InterruptedException;

    /** As above, with a puzzle, the match's rules, or a mode that starts Forge's match itself (see WebHost.replaceGame). */
    void replaceGame(SeatPlan seats, List<Deck> decks, WebHost.Setup how, WebHost.PuzzleStart puzzle, GameRules matchRules,
                     Function<WebGuiGame, HostedMatch> starter) throws InterruptedException;

    /** As above, at a table. */
    void replaceGame(Table t, SeatPlan seats, List<Deck> decks, WebHost.Setup how, WebHost.PuzzleStart puzzle, GameRules matchRules,
                     Function<WebGuiGame, HostedMatch> starter) throws InterruptedException;

    /** The next game of the main table's match. */
    void continueMatch(List<Deck> decks, WebHost.Setup how);

    /** The next game of a table's match. */
    void continueMatch(Table t, List<Deck> decks, WebHost.Setup how);

    /** Ends the main table's game, if any, and forgets it. */
    void forgetGame();

    /** Lets nextGame continue this lobby-style match (a match of games started with decks as lists). */
    void playAsLobbyMatch(List<Deck> decks, WebHost.Setup how);

    /** The number of the game started last, at any table. */
    int gameNo();

    /** The main table, 0. */
    Table mainTable();

    /** Opens a table for a match beside the main table's. */
    Table openTable();

    void closeTable(Table t);

    /** A seat's deck by id, as a lobby's start reads it (WebHost.seatDeck). */
    Deck seatDeck(String id, String format, String legal, GameType commanderType, boolean ai);

    /** Ends the limited run and gauntlet in progress: another game is starting. */
    void endModeRuns();

    /** Tells the modes a game ended: a limited round or a quest duel may be waiting on it. */
    void gameFinished(int gameNo, String firstSeatName, GameView view);

    // ---------- Forge's questions outside a game (the adapter's) ----------

    /** Sends Forge's setup dialogs to the host's page. */
    SetupAsker setupAsker();

    /** Who answers Forge's dialogs outside a game from now on (HeadlessGui.setChooser); null for Forge's defaults. */
    void askThrough(HeadlessGui.Chooser chooser);

    // ---------- Seats and pages (the app's) ----------

    /** A seat of the main table. */
    Session session(int seat);

    /** Every seat's session at every table. */
    List<Session> allSessions();

    /** The seat a connection is on, or null. */
    Session seatOf(Channel ch);

    /** Moves the pages of a main table seat to a seat at another table, or back (Tables). */
    void seatAt(int homeSeat, Session where);

    void sendAll(JsonObject m);

    void sendSeats();

    void sendDecks();

    void error(Session s, String message, String code);

    /** A message from a page's WebSocket (HttpServer). */
    void received(Channel ch, String text);

    /** A page's WebSocket closed (HttpServer). */
    void closed(Channel ch);

    /** Adds an HTTP route. */
    void route(String path, BiConsumer<ChannelHandlerContext, FullHttpRequest> handler);

    // ---------- Shared parts ----------

    DeckCatalog catalog();



    Portraits portraits();


    HttpServer http();

    GameEvents records();

    LimitedRunner limited();

    // ---------- The app's own connection ----------

    /** Sends a message on one connection: the answer to a call from the app. */
    void toChannel(Channel ch, JsonObject m);

    /** Sends an event to the app's own connections (WebHost.serverHello). */
    void toServer(JsonObject m);

    TableDraftRunner tableDraft();
}
