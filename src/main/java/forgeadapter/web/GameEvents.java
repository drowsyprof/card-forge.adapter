package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.game.GameType;
import forge.game.GameView;
import io.netty.channel.Channel;
import io.netty.handler.codec.http.HttpResponseStatus;
import forgeadapter.web.WebHost.Setup;

import java.util.ArrayList;
import java.util.List;

/**
 * What a game record is made of, from Forge: the game's seats, decks and mode as it starts, its boards with
 * every card shown as the first GUI sends them, its sideboarded decks, and its result and Forge's game log
 * at the end. The app keeps the game records:
 * this sends it each of these as an event (recordStart, recordState, recordSeatCards, recordEnd,
 * recordAbandon) on its own connection.
 *
 * <p>Adapter: the record events (docs/adapter-protocol.md).
 */
final class GameEvents {
    private final Host host;

    GameEvents(Host host) { this.host = host; }

    /** A game's id: when it started, and the host's game number, so ids sort by time. */
    static String gameId(long epochMillis, int gameNo) {
        var t = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(epochMillis), java.time.ZoneId.systemDefault());
        return String.format("%04d%02d%02d-%02d%02d%02d-%d", t.getYear(), t.getMonthValue(), t.getDayOfMonth(), t.getHour(), t.getMinute(), t.getSecond(), gameNo);
    }

    private void event(Table t, String type, JsonObject m) {
        m.addProperty("type", type);
        m.addProperty("table", t.id);
        host.toServer(m);
    }

    /** The game at a table was cut off before its end (a failed start): its game record ends as abandoned. */
    void abandoned(Table t) {
        t.recordingId = null;
        event(t, "recordAbandon", new JsonObject());
    }

    /** A seat's deck as it is played, after sideboarding between a match's games. */
    void seatCards(Table t, int seat, Deck d) {
        JsonObject m = new JsonObject();
        m.addProperty("seat", seat);
        m.add("cards", deckList(d));
        event(t, "recordSeatCards", m);
    }

    /**
     * Starts a game's record: its seats, decks and mode now, its boards as the first GUI sends them, with
     * every card shown, and its result and log at the end. Returns its id.
     */
    String startRecording(Table t, SeatPlan seats, String[] deckNames, List<Deck> decks, Setup how, int gameNo, WebGuiGame[] guis) {
        String id = gameId(System.currentTimeMillis(), gameNo);
        JsonObject info = new JsonObject();
        info.addProperty("id", id);
        info.addProperty("gameNo", gameNo);
        GameType type = how.commanderType();
        info.addProperty("mode", type == null ? "constructed" : type.name().toLowerCase());
        if (how.format() != null) info.addProperty("format", how.format().code());
        if (how.variants().contains(GameType.TwoHeadedGiant)) info.addProperty("twoHeadedGiant", true);
        JsonObject puzzle = t.art.puzzle();
        if (puzzle != null) {
            JsonObject p = new JsonObject();
            p.add("id", puzzle.get("id"));
            p.add("name", puzzle.get("name"));
            info.add("puzzle", p);
        }
        com.google.gson.JsonArray variantCodes = new com.google.gson.JsonArray();
        for (GameType v : how.variants()) { String c = Variants.code(v.name()); if (c != null) variantCodes.add(c); }
        if (!variantCodes.isEmpty()) info.add("variants", variantCodes);
        JsonObject seatList = seats.toJson(i -> false, deckNames);
        com.google.gson.JsonArray list = seatList.getAsJsonArray("seats");
        for (com.google.gson.JsonElement e : list) e.getAsJsonObject().remove("connected");
        if (how.teams() != null) for (int i = 0; i < list.size(); i++) list.get(i).getAsJsonObject().addProperty("team", how.teams()[i]);
        // Each seat's deck list, by section (Main, Commander...), for the review's decks tab.
        for (int i = 0; i < list.size() && i < decks.size(); i++) list.get(i).getAsJsonObject().add("cards", deckList(decks.get(i)));
        info.add("seats", list);
        t.recordingId = id;
        JsonObject start = new JsonObject();
        start.add("info", info);
        event(t, "recordStart", start);
        // One GUI is enough: the saved boards show every card, whichever seat's view they came from.
        for (WebGuiGame g : guis) {
            if (g == null) continue;
            g.setRecording(new WebGuiGame.Recording() {
                @Override public void state(GameView view) {
                    JsonObject game = ViewJson.game(view, ViewJson.Viewer.ALL, x -> null, t.art);
                    // The newest few log lines say what just happened; the whole log is saved at the end.
                    com.google.gson.JsonArray log = savedLog(view), recent = new com.google.gson.JsonArray();
                    for (int k = Math.max(0, log.size() - 6); k < log.size(); k++) recent.add(log.get(k));
                    game.add("log", recent);
                    game.addProperty("logLength", log.size());
                    JsonObject m = new JsonObject();
                    m.addProperty("id", id);
                    m.add("game", game);
                    event(t, "recordState", m);
                }
                @Override public void finished(GameView view) {
                    JsonObject m = new JsonObject();
                    m.addProperty("id", id);
                    m.add("result", result(view));
                    m.add("log", savedLog(view));
                    if (id.equals(t.recordingId)) t.recordingId = null;
                    event(t, "recordEnd", m);
                    host.gameFinished(gameNo, seats.get(0).name(), view);
                }
            });
            break;
        }
        return id;
    }

    /**
     * A deck's cards by section, for the game record: {"Main": [{"name", "set", "count"}], ...}.
     * Sections with no cards are left out.
     */
    static JsonObject deckList(Deck deck) {
        JsonObject out = new JsonObject();
        for (var section : deck) {
            com.google.gson.JsonArray cards = new com.google.gson.JsonArray();
            for (var entry : section.getValue()) {
                JsonObject c = new JsonObject();
                c.addProperty("name", entry.getKey().getName());
                c.addProperty("set", entry.getKey().getEdition());
                c.addProperty("count", entry.getValue());
                cards.add(c);
            }
            if (!cards.isEmpty()) out.add(section.getKey().name(), cards);
        }
        return out;
    }

    /** A finished game's result for the game record: who won, a draw, the winning team, the turn. */
    private static JsonObject result(GameView g) {
        JsonObject r = new JsonObject();
        r.addProperty("winner", g.getWinningPlayerName());
        r.addProperty("turn", g.getTurn());
        try {
            forge.game.GameOutcome o = g.getOutcome();
            if (o != null) {
                r.addProperty("draw", o.isDraw());
                if (g.getWinningTeam() >= 0) r.addProperty("winningTeam", g.getWinningTeam());
            }
        } catch (RuntimeException e) { /* the outcome isn't readable: the winner's name is enough */ }
        return r;
    }

    /**
     * The log lines a game record keeps: Forge's log at its default verbosity (Medium, which leaves out
     * phases, mana and information lines), without its turn lines, since the review marks each turn
     * from the boards. Oldest first. Depends on GameLog.getLogEntriesForTypes returning newest first.
     */
    private static final java.util.Set<forge.game.GameLogEntryType> SAVED_LOG = savedLogTypes();
    private static java.util.Set<forge.game.GameLogEntryType> savedLogTypes() {
        java.util.Set<forge.game.GameLogEntryType> t = java.util.EnumSet.copyOf(forge.game.GameLogVerbosity.MEDIUM.getIncludedTypes());
        t.remove(forge.game.GameLogEntryType.TURN);
        return t;
    }
    private static com.google.gson.JsonArray savedLog(GameView g) {
        com.google.gson.JsonArray out = new com.google.gson.JsonArray();
        if (g.getGameLog() == null) return out;
        java.util.List<forge.game.GameLogEntry> entries = new ArrayList<>(g.getGameLog().getLogEntriesForTypes(SAVED_LOG));
        java.util.Collections.reverse(entries);
        for (forge.game.GameLogEntry e : entries) out.add(e.message());
        return out;
    }
}
