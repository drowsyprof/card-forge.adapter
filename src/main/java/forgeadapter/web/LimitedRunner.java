package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.game.GameType;
import forge.game.GameView;
import io.netty.channel.Channel;
import forgeadapter.web.WebHost.Setup;
import forgeadapter.web.WebHost.IllegalDeck;

import java.util.EnumSet;
import java.util.List;

/**
 * Forge's limited events (Limited): making a Sealed pool or a booster or Winston draft with Forge's
 * own setup, and playing an event's rounds against its AI decks (LimitedRun).
 *
 * <p>Adapter: one of Forge's modes (docs/adapter-protocol.md, Forge's modes).
 */
final class LimitedRunner {
    private final Host host;

    LimitedRunner(Host host) { this.host = host; }

    /** The draft in progress, whose picks the browser answers (draftPick); null when none is. */
    volatile Limited.DraftRun draftRun;
    /** The limited event's run of games being played (LimitedRun); null when none is. */
    private volatile LimitedRun limitedRun;
    /**
     * Makes a limited event with Forge's own setup: a Sealed pool (Forge's SealedCardPoolGenerator),
     * a booster draft (BoosterDraft) or a Winston draft (WinstonDraft), for the pool type the message
     * names (LimitedPoolType: Full, Block, Prerelease, FantasyBlock, Custom, Chaos, Import). Forge's
     * setup questions go to the browser (SetupAsker); a draft's picks too (Limited.DraftRun). The new
     * event is saved in Forge's decks folder and sent as `limitedEvent`.
     */
    private void startLimited(JsonObject m, Session from) {
        String kind = WebHost.str(m, "kind");
        forge.gamemodes.limited.LimitedPoolType pool;
        try {
            pool = Limited.poolType(WebHost.str(m, "pool"));
            if (!List.of("sealed", "booster", "winston").contains(kind)) throw new IllegalArgumentException("Unknown kind of limited event: " + kind);
        } catch (IllegalArgumentException e) { host.error(from, e.getMessage(), "setupFailed"); return; }
        host.setupAsker().cancel();
        Limited.DraftRun old = draftRun;
        if (old != null) old.cancel();
        host.onSetupThread(() -> {
            Limited.DraftRun run = new Limited.DraftRun(kind);
            try {
                // Only Sealed asks for Jumpstart packets; a draft's questions about boosters are the cards' own.
                // `block` answers Forge's question of which block by name (a prerelease, say).
                String block = m.has("block") && !m.get("block").isJsonNull() ? m.get("block").getAsString() : null;
                host.setupAsker().begin(block == null ? List.of() : List.of(block), false, false, kind.equals("sealed"));
                host.setupAsker().begun();
                host.askThrough(host.setupAsker());
                forge.deck.DeckGroup made;
                String storeKind = kind.equals("booster") ? "draft" : kind;
                if (kind.equals("sealed")) {
                    made = Limited.newSealed(pool);
                } else {
                    draftRun = run;
                    if (kind.equals("winston")) {
                        var w = forge.gamemodes.limited.WinstonDraft.createDraft(pool);
                        made = w == null ? null : run.winston(w, from::send);
                    } else {
                        var d = forge.gamemodes.limited.BoosterDraft.createDraft(pool);
                        made = d == null ? null : run.booster(d, from::send);
                    }
                }
                if (made == null) {
                    if (!host.setupAsker().cancelled() && !run.cancelled()) host.error(from, "The setup was cancelled.", "setupCancelled");
                    return;
                }
                from.forget("draft");
                JsonObject done = Limited.eventJson(storeKind, made.getName());
                done.addProperty("new", true);
                from.send(done);
                from.send(Limited.listJson());
            } catch (Exception e) {
                System.err.println("Could not make the limited event:");
                e.printStackTrace();
                host.error(from, "Could not make the event: " + e.getMessage(), "setupFailed");
            } finally {
                host.askThrough(null);
                if (draftRun == run) draftRun = null;
                from.forget("draft");
            }
        });
    }

    /**
     * Starts the run's current round: the event's deck in the first seat against the round's AI deck,
     * as Forge's GauntletMini starts each round (Forge's Draft, Sealed or Winston rules; a commander
     * draft's deck plays as Commander). Without allowIllegal, a deck Forge's limited rules refuse
     * (fewer than 40 cards) gets illegalDeck.
     */
    private void playLimitedRound(LimitedRun run, boolean allowIllegal, Session from) {
        var g = Limited.event(run.kind, run.event);
        forge.deck.Deck mine = g.getHumanDeck();
        forge.deck.Deck ai = g.getAiDecks().get(run.opponent());
        GameType base = Limited.gameType(run.kind, mine);
        if (!allowIllegal) {
            String p = base.getDeckFormat().getDeckConformanceProblem(mine);
            if (p != null) throw new IllegalDeck("Not legal for " + base.name() + ". " + mine.getName() + ": " + p);
        }
        EnumSet<GameType> variants = base == GameType.CommanderDraft ? EnumSet.of(GameType.Commander) : EnumSet.noneOf(GameType.class);
        JsonObject seats = new JsonObject();
        seats.addProperty("deck", "limited:" + run.kind + "/" + run.event);
        com.google.gson.JsonArray opps = new com.google.gson.JsonArray();
        opps.add("limited:" + run.kind + "/" + run.event + "#" + run.opponent());
        seats.add("opponents", opps);
        Setup how = new Setup(variants, null, true, null, -1, null, base);
        host.setupAsker().cancel();
        for (Session x : host.mainTable().sessions) x.send(run.toJson());
        host.onSetupThread(() -> {
            try {
                host.replaceGame(SeatPlan.from(seats), List.of(mine, ai), how);
                run.gameNo = host.gameNo();
            } catch (Exception e) {
                System.err.println("Could not start the round:");
                e.printStackTrace();
                host.error(from, "Could not start the game: " + e.getMessage(), "setupFailed");
            }
        });
    }
    /** Ends the limited run, if one is being played: another game replaces it. */
    void endLimitedRun() {
        limitedRun = null;
        for (Session x : host.mainTable().sessions) x.forget("limitedRun");
    }

    /** Counts a finished game for the limited run it was a round of, and tells every page. */
    void limitedResult(int gameNo, String firstSeat, GameView view) {
        LimitedRun run = limitedRun;
        if (run == null || run.gameNo != gameNo) return;
        Boolean won = null;
        try {
            forge.game.GameOutcome o = view.getOutcome();
            if (o != null && !o.isDraw()) won = firstSeat != null && firstSeat.equals(view.getWinningPlayerName());
        } catch (RuntimeException e) { /* no outcome: neither a win nor a loss */ }
        run.record(won);
        for (Session x : host.mainTable().sessions) x.send(run.toJson());
    }

    /** The messages for Forge's limited events (WebHost.receive, after the host's checks of who may send them). */
    void message(String t, JsonObject m, Session s, Channel ch) {
        switch (t) {
            case "limitedEvents" -> s.send(Limited.listJson());
            case "getLimited" -> {
                try { s.send(Limited.eventJson(WebHost.str(m, "kind"), WebHost.str(m, "name"))); }
                catch (IllegalArgumentException e) { host.error(s, e.getMessage(), "limitedFailed"); }
            }
            case "saveLimited" -> {
                try {
                    Limited.saveDeck(WebHost.str(m, "kind"), WebHost.str(m, "name"), m.has("main") ? m.getAsJsonArray("main") : null, m.has("commander") ? m.getAsJsonArray("commander") : null);
                    JsonObject ev = Limited.eventJson(WebHost.str(m, "kind"), WebHost.str(m, "name"));
                    if (host.tableDraft().tableEvents.containsValue(WebHost.str(m, "name"))) {
                        ev.addProperty("table", true);
                        // The gallery's Table draft decks change with it.
                        host.catalog().setTable(host.tableDraft().tableDecks());
                        host.sendDecks();
                    }
                    s.send(ev);
                    s.send(Limited.listJson());
                } catch (IllegalArgumentException e) { host.error(s, e.getMessage(), "limitedFailed"); }
            }
            case "deleteLimited" -> {
                try { Limited.delete(WebHost.str(m, "kind"), WebHost.str(m, "name")); s.send(Limited.listJson()); }
                catch (IllegalArgumentException e) { host.error(s, e.getMessage(), "limitedFailed"); }
            }
            case "startLimited" -> {
                if (!host.mayStart(s)) return;
                startLimited(m, s);
            }
            case "draftPick" -> { Limited.DraftRun d = draftRun; if (d != null) d.answer(m); }
            case "playLimited" -> {
                if (!host.mayStart(s)) return;
                try {
                    String kind = WebHost.str(m, "kind"), name = WebHost.str(m, "name");
                    var g = Limited.event(kind, name);
                    int rounds = m.has("rounds") ? m.get("rounds").getAsInt() : 1;
                    int opponent = m.has("opponent") ? m.get("opponent").getAsInt() : -1;
                    LimitedRun run = new LimitedRun(kind, g.getName(), rounds, g.getAiDecks().size(), opponent, new java.util.Random());
                    limitedRun = run;
                    playLimitedRound(run, m.has("allowIllegal") && m.get("allowIllegal").getAsBoolean(), s);
                } catch (IllegalArgumentException e) { host.error(s, e.getMessage(), e instanceof IllegalDeck ? "illegalDeck" : "limitedFailed"); }
            }
            case "limitedNext" -> {
                LimitedRun run = limitedRun;
                if (run == null || !run.next()) { host.error(s, "There is no next round to play.", "limitedFailed"); return; }
                try { playLimitedRound(run, true, s); }
                catch (IllegalArgumentException e) { host.error(s, e.getMessage(), "limitedFailed"); }
            }
            case "limitedQuit" -> endLimitedRun();
            default -> throw new IllegalArgumentException("Not a message for LimitedRunner: " + t);
        }
    }

    /** cancelSetup: Forge's draft in progress stops. */
    void cancelDraft() {
        Limited.DraftRun d = draftRun;
        if (d != null) d.cancel();
    }
}
