package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.game.player.RegisteredPlayer;
import forge.gamemodes.match.HostedMatch;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One table of the host: the game played at it, its seats and their connections (docs/multi-table.md).
 * The main table, id 0, plays every mode the host had before tables; the app's matches open more, one per
 * match it plays at once. Game numbers are one count for the whole host (WebHost.gameCount).
 */
final class Table {
    /** The main table's id. */
    static final int MAIN = 0;

    final int id;
    /** A session per seat, made the first time a seat is used. */
    final List<Session> sessions = new CopyOnWriteArrayList<>();
    /** The current game's GUI for each connection's seat (and the first seat's watching view). */
    volatile WebGuiGame[] games = new WebGuiGame[0];
    /** The seats of the game being played; matchPlan, the seats its match started with (continueMatch). */
    volatile SeatPlan plan, matchPlan;
    volatile HostedMatch match;
    volatile RegisteredPlayer[] registered = new RegisteredPlayer[0];
    /** The current game's deck names, by seat, for the seats message. */
    volatile String[] deckNames;
    /** The pictures, music and variants of the game played here (the main table's are MatchArt's own). */
    final MatchArt.Art art;
    /** The id of the last game started here, and of the one being recorded (GameEvents), null once it has ended. */
    volatile String lastGameId;
    volatile String recordingId;

    Table(int id) {
        this.id = id;
        this.art = id == MAIN ? MatchArt.MAIN : new MatchArt.Art();
    }

    /** The session for a seat, made the first time it's used. */
    Session session(int seat) {
        synchronized (sessions) {
            while (sessions.size() <= seat) sessions.add(new Session(this, sessions.size()));
            return sessions.get(seat);
        }
    }

    /** The current game's GUI for a seat, or null when the seat isn't a connection's seat in it. */
    WebGuiGame gameFor(int seat) {
        WebGuiGame[] g = games;
        return seat >= 0 && seat < g.length ? g[seat] : null;
    }

    /** Every session at this table, for messages about the whole table. */
    void sendAll(JsonObject m) {
        for (Session s : sessions) s.send(m.deepCopy());
    }

    boolean isMain() { return id == MAIN; }
}
