package forgeadapter.web;

import forge.gamemodes.match.HostedMatch;

/**
 * A match with no human seat, which Forge plays AI against AI while one view watches
 * (HostedMatch.startGame, humanCount == 0).
 *
 * Forge starts such a match's next game by itself when a game ends without ending the match
 * (HostedMatch.startGame, "let AI decide next game"), and asks the interface for a new view to
 * watch it with (getNewGuiGame). A drawn game never ends a match, because Match.isMatchOver counts
 * only wins, so an ended game (WebHost "endGame") or a natural draw would start a game no one asked
 * for and no view watches. The adapter starts every game itself, so here Forge's own Continue ends
 * the match instead, as the spectator's Quit does (AbstractGuiGame, NextGameDecision.QUIT).
 * The adapter's own next game goes through {@link #nextGame}.
 *
 * Depends on HostedMatch.continueMatch being the method Forge's next-game decision calls
 * (HostedMatch.tallyNextGameDecisions); WatchedMatchTest fails if it stops being overridable.
 */
public class WatchedMatch extends HostedMatch {
    private volatile boolean ended;

    /** Forge's own Continue: ends the match. */
    @Override public void continueMatch() {
        ended = true;
        endCurrentGame();
    }

    /** The next game of the match, started by the adapter. */
    public void nextGame() {
        if (ended) throw new IllegalStateException("The match has ended.");
        super.continueMatch();
    }

    @Override public boolean isMatchOver() { return ended || super.isMatchOver(); }
}
