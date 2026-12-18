package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.deck.io.DeckSerializer;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.player.RegisteredPlayer;
import forge.gamemodes.match.HostedMatch;
import forge.interfaces.IGameController;
import forge.player.GamePlayerUtil;
import io.netty.channel.Channel;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Matches between decks, for an app that runs its own events
 *: its players' decks, a match at a table of its own with
 * its people's pages moved there, a match between two of Forge's AIs off-screen, and the decks' values
 * for Forge's quick result. The server asks on its own connection (WebHost.serverMessage), and hears
 * each match's games as events (tableMatchGame, aiMatchGame).
 *
 * <p>Adapter: docs/adapter-protocol.md, Tables and matches.
 */
final class DeckMatches {
    private final Host host;

    DeckMatches(Host host) { this.host = host; }

    /** The app's messages for its matches. */
    static final Set<String> MESSAGES = Set.of("matchDecks", "tableMatch", "tableMatchNext", "tableMatchStop", "aiMatch", "deckValues");

    /** A match at a table of its own: its id (the server's), the table, its decks and setup for each game, and its latest game. */
    private static final class TableMatch {
        final String id;
        final Table table;
        final List<Deck> decks;
        final WebHost.Setup how;
        volatile int gameNo = -1;
        TableMatch(String id, Table table, List<Deck> decks, WebHost.Setup how) { this.id = id; this.table = table; this.decks = decks; this.how = how; }
    }
    private final Map<String, TableMatch> tables = new java.util.concurrent.ConcurrentHashMap<>();
    /** Plays Forge AI matches, one after another, off the setup thread. */
    private final java.util.concurrent.ExecutorService ai = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ai-match");
        t.setDaemon(true);
        return t;
    });

    void message(String t, JsonObject m, Channel ch) {
        // A match at a table starts on the setup thread, where every game starts and ends.
        if (t.equals("tableMatch")) { host.onSetupThread(() -> answer(t, m, ch)); return; }
        answer(t, m, ch);
    }

    private void answer(String t, JsonObject m, Channel ch) {
        JsonObject reply;
        try {
            reply = switch (t) {
                case "matchDecks" -> decks(m);
                case "tableMatch" -> tableMatch(m);
                case "tableMatchNext" -> tableMatchNext(m);
                case "tableMatchStop" -> tableMatchStop(m);
                case "aiMatch" -> aiMatch(m);
                case "deckValues" -> deckValues(m);
                default -> throw new IllegalArgumentException("Not a match message: " + t);
            };
        } catch (WebHost.IllegalDeck e) {
            reply = error("illegalDeck", e.getMessage());
        } catch (IllegalArgumentException | IllegalStateException | InterruptedException e) {
            reply = error("matchFailed", e.getMessage());
        }
        if (reply == null) return;
        if (m.has("ref")) reply.add("ref", m.get("ref"));
        host.toChannel(ch, reply);
    }

    private static JsonObject error(String code, String message) {
        JsonObject e = new JsonObject();
        e.addProperty("type", "error");
        e.addProperty("code", code);
        e.addProperty("message", message);
        return e;
    }

    // ---------- Decks as text: Forge's .dck, which the app keeps with its event ----------

    static String dck(Deck d) {
        try {
            File f = File.createTempFile("adapter-deck", ".dck");
            try {
                DeckSerializer.writeDeck(d, f);
                return Files.readString(f.toPath(), StandardCharsets.UTF_8);
            } finally { f.delete(); }
        } catch (IOException e) { throw new IllegalStateException("Could not write the deck " + d.getName() + ": " + e.getMessage()); }
    }

    static Deck deck(String dck) {
        if (dck == null || dck.isBlank()) throw new IllegalArgumentException("A deck is missing.");
        try {
            File f = File.createTempFile("adapter-deck", ".dck");
            try {
                Files.writeString(f.toPath(), dck, StandardCharsets.UTF_8);
                Deck d = DeckSerializer.fromFile(f);
                if (d == null) throw new IllegalArgumentException("Forge couldn't read a deck.");
                return d;
            } finally { f.delete(); }
        } catch (IOException e) { throw new IllegalStateException("Could not read a deck: " + e.getMessage()); }
    }

    private static JsonObject deckJson(Deck d) {
        JsonObject o = new JsonObject();
        o.addProperty("name", d.getName());
        o.addProperty("dck", dck(d));
        return o;
    }

    /** A match's games' type: Forge's Tournament for Constructed decks, Draft for a table draft's, CommanderDraft for a Commander draft's. */
    static GameType gameType(String format) {
        if ("commanderDraft".equals(format)) return GameType.CommanderDraft;
        return "draft".equals(format) ? GameType.Draft : GameType.Tournament;
    }

    /** A match's deck keeps to its game type's deck rules (Constructed's, or a draft's). */
    private static void check(Deck d, String format) {
        String p = gameType(format).getDeckFormat().getDeckConformanceProblem(d);
        if (p != null) throw new WebHost.IllegalDeck("Not legal for " + ("commanderDraft".equals(format) ? "a Commander draft" : "draft".equals(format) ? "a draft" : "Constructed") + ". " + d.getName() + ": " + p);
    }

    /**
     * matchDecks: the players' decks for a new event, as .dck text. For `seats` (a lobby's, as
     * start has them: a deck id, a guest's own, or random), `decks` (deck ids) and `random` (that many
     * random precons legal in Constructed, a deck twice only when there are no others), each checked
     * against Constructed's deck rules; with each seat's default name. With `draft`, the last table
     * draft's pod instead: its players and the decks they built.
     */
    private JsonObject decks(JsonObject m) {
        JsonObject out = new JsonObject();
        out.addProperty("type", "matchDecks");
        out.addProperty("you", GamePlayerUtil.getGuiPlayer().getName());
        if (m.has("draft") && m.get("draft").isJsonPrimitive() && m.get("draft").getAsBoolean()) { draft(out); return out; }
        JsonArray seats = new JsonArray();
        List<String> used = new ArrayList<>();
        if (m.has("seats") && m.get("seats").isJsonArray()) {
            var in = m.getAsJsonArray("seats");
            if (in.size() > SeatPlan.MAX_SEATS) throw new IllegalArgumentException("A table has at most " + SeatPlan.MAX_SEATS + " seats.");
            for (var e : in) {
                JsonObject s = e.getAsJsonObject();
                String id = WebHost.text(s, "deck"), player = WebHost.text(s, "player");
                // A person's brought deck comes as a list (the app's lobby).
                JsonObject list = s.has("deck") && s.get("deck").isJsonObject() ? s.getAsJsonObject("deck") : null;
                if (id == null && list == null) throw new IllegalArgumentException("Every seat needs a deck.");
                Deck d = list != null ? DeckEditing.build(new Deck(list.has("name") ? list.get("name").getAsString() : "Deck"), DeckSections.parse(list))
                    : host.seatDeck(id, "constructed", "random".equals(id) ? "constructed" : null, null, "ai".equals(player) || player == null);
                check(d, "constructed");
                JsonObject o = deckJson(d);
                seats.add(o);
                used.add(d.getName());
            }
        }
        out.add("seats", seats);
        JsonArray more = new JsonArray();
        if (m.has("decks") && m.get("decks").isJsonArray()) for (var e : m.getAsJsonArray("decks")) {
            Deck d = host.catalog().get(e.getAsString(), "constructed", null);
            check(d, "constructed");
            more.add(deckJson(d));
            used.add(d.getName());
        }
        int random = m.has("random") && !m.get("random").isJsonNull() ? m.get("random").getAsInt() : 0;
        if (random < 0 || random > 16) throw new IllegalArgumentException("At most 16 players.");
        for (int i = 0; i < random; i++) {
            Deck d = null;
            for (int tries = 0; tries < 20 && (d == null || used.contains(d.getName())); tries++) d = host.catalog().get("random", "constructed", "constructed");
            check(d, "constructed");
            used.add(d.getName());
            more.add(deckJson(d));
        }
        out.add("decks", more);
        return out;
    }

    /**
     * An event of a draft's decks: the last table draft's pod, each with its drafted deck: `kind`
     * "ai" for Forge's AI drafters, with the decks Forge built them; else `seat`, the lobby seat, with
     * its own build (each must have built one: saveLimited) or the deck Forge built from its picks
     * (`build`), and the app's `data` for a seat that joined later.
     */
    private void draft(JsonObject out) {
        TableDraftRunner.DraftPod pod = host.tableDraft().lastPod;
        if (pod == null) throw new IllegalArgumentException("Draft first: an event of a draft's decks starts after the table draft.");
        String format = pod.commander() ? "commanderDraft" : "draft";
        GameType type = gameType(format);
        out.addProperty("format", format);
        int ai = 0;
        List<String> unbuilt = new ArrayList<>();
        JsonArray players = new JsonArray();
        for (int i = 0; i < pod.seats().length; i++) {
            int lobbySeat = pod.seats()[i];
            JsonObject p = new JsonObject();
            p.addProperty("name", pod.names()[i]);
            Deck d;
            if (lobbySeat < 0) {
                p.addProperty("kind", "ai");
                d = pod.ai().get(ai++);
                // Forge names an AI drafter's deck after an object (LimitedDeckBuilder.generateName at our pin): its colours say more.
                String colors = Limited.colors(d);
                d.setName(pod.names()[i] + (colors == null || colors.isEmpty() ? "" : " (" + colors + ")"));
            } else {
                d = Limited.deckOf(Limited.DECK_PREFIX + "draft/" + pod.events()[i]);
                p.addProperty("kind", "seat");
                p.addProperty("seat", lobbySeat);
                TableDraft.Joining j = pod.joining().get(lobbySeat);
                if (j != null && j.data() != null) p.add("data", j.data().deepCopy());
                // Forge's own reason, which for a built deck says what's wrong (a Commander draft's colour identity...).
                String problem = type.getDeckFormat().getDeckConformanceProblem(d);
                if (problem != null) { unbuilt.add(pod.names()[i] + " (" + problem + ")"); continue; }
            }
            p.add("deck", deckJson(d));
            players.add(p);
        }
        if (!unbuilt.isEmpty()) throw new WebHost.IllegalDeck("Not built yet (" + (pod.commander() ? "a commander and 59 cards or more" : "40 cards or more") + "): " + String.join("; ", unbuilt) + ".");
        out.add("players", players);
    }

    // ---------- A match at a table ----------

    /**
     * tableMatch: a match with a person in it, at a table of its own. `seats` are the table's two seats
     * as start has them, each `deck` .dck text; `people` move pages there: `{ "home": <main table seat>,
     * "at": <0 or 1> }`; `format` gives the games' type, `gamesPerMatch` the match's length. Answered with
     * the table and its first game's number; each game's end is the event tableMatchGame.
     */
    private JsonObject tableMatch(JsonObject m) throws InterruptedException {
        String id = WebHost.text(m, "id");
        if (id == null) throw new IllegalArgumentException("A table match needs an id.");
        var seatsIn = m.getAsJsonArray("seats");
        if (seatsIn == null || seatsIn.size() != 2) throw new IllegalArgumentException("A table match has two seats.");
        List<Deck> decks = new ArrayList<>();
        JsonObject seatsJson = new JsonObject();
        JsonArray seats = new JsonArray();
        List<Integer> portraits = new ArrayList<>();
        for (var e : seatsIn) {
            JsonObject s = e.getAsJsonObject().deepCopy();
            decks.add(deck(WebHost.text(s, "deck")));
            s.addProperty("deck", "match");
            portraits.add(WebHost.intOf(s, "portrait"));
            seats.add(s);
        }
        seatsJson.add("seats", seats);
        SeatPlan seatPlan = SeatPlan.from(seatsJson);
        String format = WebHost.text(m, "format");
        GameType type = gameType(format);
        // A draft's games are Forge's Draft; a Commander draft's CommanderDraft with Commander's rules, as a lobby plays them (Setup.from).
        boolean drafted = type == GameType.Draft || type == GameType.CommanderDraft;
        EnumSet<GameType> variants = type == GameType.CommanderDraft ? EnumSet.of(GameType.Commander) : EnumSet.noneOf(GameType.class);
        WebHost.Setup how = new WebHost.Setup(variants, null, true, null, -1, null, drafted ? type : null).withPortraits(portraits);
        GameRules rules = new GameRules(type);
        int games = m.has("gamesPerMatch") ? m.get("gamesPerMatch").getAsInt() : 1;
        rules.setGamesPerMatch(games);
        Table t = host.openTable();
        TableMatch tm = new TableMatch(id, t, decks, how);
        tables.put(id, tm);
        if (m.has("people") && m.get("people").isJsonArray()) for (var e : m.getAsJsonArray("people")) {
            JsonObject p = e.getAsJsonObject();
            host.seatAt(p.get("home").getAsInt(), t.session(p.get("at").getAsInt()));
        }
        // Copies: Forge's Match changes a player's deck in place when it sideboards between games (Match.prepareAllZones).
        host.replaceGame(t, seatPlan, List.of(new Deck(decks.get(0)), new Deck(decks.get(1))), how, null, rules, null);
        tm.gameNo = host.gameNo();
        watch(tm);
        System.out.printf("Match %s at table %d.%n", id, t.id);
        JsonObject out = new JsonObject();
        out.addProperty("type", "tableMatch");
        out.addProperty("id", id);
        out.addProperty("table", t.id);
        out.addProperty("gameNo", tm.gameNo);
        return out;
    }

    private void watch(TableMatch tm) {
        WebGuiGame first = null;
        for (WebGuiGame g : tm.table.games) if (g != null) { first = g; break; }
        if (first == null) return;
        int gameNo = tm.gameNo;
        first.setAfterFinish(() -> {
            try { gameOver(tm, gameNo); }
            catch (RuntimeException e) { System.err.println("Could not report the match's game:"); e.printStackTrace(); }
        });
    }

    /** The table's match so far, from its seat 0's side: wins for each seat, the rest draws. */
    private static int[] score(TableMatch tm) {
        HostedMatch hm = tm.table.match;
        RegisteredPlayer[] regs = tm.table.registered;
        if (hm == null || hm.getMatch() == null || regs.length < 2) return null;
        var fm = hm.getMatch();
        int w0 = fm.getGamesWonBy(regs[0].getPlayer()), w1 = fm.getGamesWonBy(regs[1].getPlayer());
        return new int[]{w0, w1, fm.getOutcomes().size() - w0 - w1, fm.isMatchOver() ? 1 : 0};
    }

    /**
     * After a game at a match's table: the event tableMatchGame with the match so far and whether it is
     * over. An over match's table closes once every seat's view has finished its game, its people back
     * at their own seats. A game cut off by another start isn't reported.
     */
    private void gameOver(TableMatch tm, int gameNo) {
        if (tables.get(tm.id) != tm || tm.gameNo != gameNo) return;
        int[] s = score(tm);
        if (s == null) return;
        boolean over = s[3] == 1;
        JsonObject e = new JsonObject();
        e.addProperty("type", "tableMatchGame");
        e.addProperty("id", tm.id);
        e.addProperty("table", tm.table.id);
        e.addProperty("gameNo", gameNo);
        e.addProperty("wins0", s[0]);
        e.addProperty("wins1", s[1]);
        e.addProperty("draws", s[2]);
        e.addProperty("over", over);
        if (over) {
            tables.remove(tm.id);
            closeWhenDone(tm.table);
        }
        host.toServer(e);
    }

    /** Closes a match's table once every seat's view has finished its game, so each person's page gets its game's end first. */
    private void closeWhenDone(Table t) {
        WebGuiGame[] guis = t.games;
        Thread closer = new Thread(() -> {
            try {
                for (WebGuiGame g : guis) if (g != null && !g.awaitFinished(5000)) System.err.println("Table " + t.id + ": a seat's game didn't finish within 5 seconds; closing it anyway.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            host.closeTable(t);
        }, "close-table-" + t.id);
        closer.setDaemon(true);
        closer.start();
    }

    /** tableMatchNext: the next game of a match at its table. Answered with its game number. */
    private JsonObject tableMatchNext(JsonObject m) {
        TableMatch tm = tables.get(WebHost.text(m, "id"));
        if (tm == null) throw new IllegalArgumentException("That match has no next game to play.");
        host.onSetupThread(() -> {
            JsonObject e = new JsonObject();
            try {
                host.continueMatch(tm.table, tm.decks.stream().map(Deck::new).toList(), tm.how);
                tm.gameNo = host.gameNo();
                watch(tm);
                e.addProperty("type", "tableMatchStarted");
                e.addProperty("gameNo", tm.gameNo);
            } catch (RuntimeException ex) {
                System.err.println("Could not start the match's next game:");
                ex.printStackTrace();
                e.addProperty("type", "tableMatchFailed");
                e.addProperty("message", ex.getMessage());
            }
            e.addProperty("id", tm.id);
            host.toServer(e);
        });
        return null;
    }

    /** tableMatchStop: stops a match at its table and closes the table; it stays unplayed. */
    private JsonObject tableMatchStop(JsonObject m) {
        TableMatch tm = tables.remove(WebHost.text(m, "id"));
        if (tm == null) return null;
        HostedMatch hm = tm.table.match;
        WebGuiGame[] guis = tm.table.games;
        WebHost.post(() -> {
            for (WebGuiGame g : guis) if (g != null && !g.watchesOnly()) { IGameController c = g.getGameController(); if (c != null) c.concede(); }
            WebHost.endForEveryone(hm, forge.game.GameEndReason.Draw);
        });
        host.closeTable(tm.table);
        System.out.printf("Match %s stopped.%n", tm.id);
        return null;
    }

    // ---------- Off-screen and quick ----------

    /**
     * aiMatch: two of Forge's AIs, off-screen (AiMatches), queued behind the others. Each game's end
     * is the event aiMatchGame; the answer, when the match is over, has its games.
     */
    private JsonObject aiMatch(JsonObject m) {
        String id = WebHost.text(m, "id");
        var d = m.getAsJsonArray("decks");
        var names = m.getAsJsonArray("names");
        Deck a = deck(d.get(0).getAsString()), b = deck(d.get(1).getAsString());
        String na = names.get(0).getAsString(), nb = names.get(1).getAsString();
        int games = m.get("gamesPerMatch").getAsInt();
        boolean needWinner = m.has("needWinner") && m.get("needWinner").getAsBoolean();
        GameType type = gameType(WebHost.text(m, "format"));
        JsonObject ref = new JsonObject();
        if (m.has("ref")) ref.add("ref", m.get("ref"));
        ai.execute(() -> {
            JsonObject out;
            try {
                long t0 = System.currentTimeMillis();
                AiMatches.Result r = AiMatches.aiMatch(type, a, na, b, nb, games, needWinner, soFar -> {
                    JsonObject e = new JsonObject();
                    e.addProperty("type", "aiMatchGame");
                    e.addProperty("id", id);
                    e.addProperty("winsA", soFar.winsA());
                    e.addProperty("winsB", soFar.winsB());
                    e.addProperty("draws", soFar.draws());
                    host.toServer(e);
                });
                System.out.printf("AI match: %s %d-%d-%d %s (%d s).%n", na, r.winsA(), r.winsB(), r.draws(), nb, (System.currentTimeMillis() - t0) / 1000);
                out = new JsonObject();
                out.addProperty("type", "aiMatch");
                out.addProperty("winsA", r.winsA());
                out.addProperty("winsB", r.winsB());
                out.addProperty("draws", r.draws());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                System.err.println("A Forge AI match stopped:");
                e.printStackTrace();
                out = error("matchFailed", "A Forge AI match stopped: " + e.getMessage());
            }
            out.addProperty("id", id);
            if (ref.has("ref")) out.add("ref", ref.get("ref"));
            host.toServer(out);
        });
        return null;
    }

    /** deckValues: each deck's value as Forge rates a limited deck (LimitedDeckEvaluator), for Forge's quick result. */
    private JsonObject deckValues(JsonObject m) {
        JsonArray values = new JsonArray();
        for (var e : m.getAsJsonArray("decks")) values.add(forge.gamemodes.limited.LimitedDeckEvaluator.getDeckDraftValue(deck(e.getAsString())));
        JsonObject out = new JsonObject();
        out.addProperty("type", "deckValues");
        out.add("values", values);
        return out;
    }
}
