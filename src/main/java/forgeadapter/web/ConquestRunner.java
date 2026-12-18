package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.game.GameType;
import forge.game.GameView;
import forge.gamemodes.match.HostedMatch;
import forgeadapter.HeadlessGui;
import forgeadapter.web.WebHost.Setup;

import java.util.EnumSet;
import java.util.List;

/**
 * Forge's Planar Conquest (Conquest): its messages, and its battles played at the host's main table.
 *
 * <p>Adapter: one of Forge's modes (docs/adapter-protocol.md, Forge's modes).
 */
final class ConquestRunner {
    private final Host host;

    ConquestRunner(Host host) { this.host = host; }

    /** Forge's Planar Conquest (Conquest), whose battles play at this host's table. */
    private final Conquest conquest = new Conquest(new Conquest.Table() {
        @Override
        public void startBattle(forge.gamemodes.planarconquest.ConquestBattle battle, Deck mine, Deck theirs,
                                java.util.function.Consumer<GameView> ended, Runnable failed) {
            host.limited().endLimitedRun();
            host.setupAsker().cancel();
            // You in the first seat, the event's opponent in the second, named as Forge names it.
            JsonObject spec = new JsonObject();
            com.google.gson.JsonArray seatList = new com.google.gson.JsonArray();
            JsonObject me = new JsonObject();
            me.addProperty("deck", "conquest:" + mine.getName());
            me.addProperty("player", "human");
            seatList.add(me);
            JsonObject them = new JsonObject();
            them.addProperty("deck", "conquest:" + battle.getEventName());
            them.addProperty("player", "ai");
            them.addProperty("name", battle.getOpponentName());
            seatList.add(them);
            spec.add("seats", seatList);
            EnumSet<GameType> variants = EnumSet.noneOf(GameType.class);
            variants.addAll(battle.getVariants());
            Setup how = new Setup(variants, null, true, null, -1, null, GameType.PlanarConquest);
            try {
                host.replaceGame(SeatPlan.from(spec), List.of(mine, theirs), how, null, null, view -> {
                    view.setAfterFinish(() -> { GameView gv = view.getGameView(); host.onSetupThread(() -> ended.accept(gv)); });
                    // Forge sets the battle up and starts its match (ConquestController.startBattle), with
                    // this seat's view as the game's GUI (GuiBase.getNewGuiGame) and a match from HeadlessGui.
                    HostedMatch before = HeadlessGui.lastHostedMatch();
                    HeadlessGui.setNextGuiGame(view);
                    try {
                        forge.model.FModel.getConquest().startBattle(battle);
                        HostedMatch hm = HeadlessGui.lastHostedMatch();
                        if (hm == before) throw new IllegalStateException("Forge is still playing another conquest battle.");
                        return hm;
                    } catch (RuntimeException e) {
                        System.err.println("Could not start the battle:");
                        e.printStackTrace();
                        host.error(host.session(0), "Could not start the battle: " + e.getMessage(), "setupFailed");
                        host.onSetupThread(failed);
                        return null;
                    } finally {
                        HeadlessGui.setNextGuiGame(null);
                    }
                });
            } catch (Exception e) {
                System.err.println("Could not start the battle:");
                e.printStackTrace();
                host.error(host.session(0), "Could not start the battle: " + e.getMessage(), "setupFailed");
                failed.run();
            }
        }

        @Override
        public void continueMatch() {
            // The match's next game, on the same seat view: the pages start the board afresh.
            HostedMatch hm = host.mainTable().match;
            if (hm == null) return;
            host.forgetGame();
            JsonObject started = new JsonObject();
            started.addProperty("type", "started");
            started.addProperty("gameNo", host.gameNo());
            if (host.mainTable().lastGameId != null) started.addProperty("gameId", host.mainTable().lastGameId);
            host.sendAll(started);
            WebHost.post(hm::continueMatch);
        }
    });

    /** The messages Conquest handles. */
    static final java.util.Set<String> CONQUEST = java.util.Set.of("conquests", "conquest", "loadConquest", "deleteConquest", "conquestPlanes",
        "conquestStartCommanders", "conquestStartPlaneswalkers", "newConquest", "conquestMove", "conquestBattle", "conquestEnd", "conquestCommander",
        "conquestPlaneswalker", "conquestPlaneswalk", "conquestAether", "conquestPull", "conquestCollection", "conquestExile", "conquestRetrieve",
        "conquestDeck", "saveConquestDeck", "conquestStats");

    /** Runs a conquest message on the setup thread, where Forge's dialogs can wait for the browser's answers. */
    void message(String t, JsonObject m, Session from) {
        if (!host.mayStart(from)) return;
        host.onSetupThread(() -> {
            try {
                host.setupAsker().begun();
                host.askThrough(host.setupAsker());
                conquest.handle(t, m, from::send);
            } catch (Exception e) {
                System.err.println("Conquest message " + t + " failed:");
                e.printStackTrace();
                host.error(from, "Planar Conquest: " + e.getMessage(), "conquestFailed");
            } finally {
                host.askThrough(null);
            }
        });
    }
}
