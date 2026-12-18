package forgeadapter.web;

import forge.game.GameRules;
import forge.game.player.RegisteredPlayer;

/**
 * What a mode changes in a match the host starts, beyond the seats and decks: Forge's rules for the
 * match (games per match, ante) and each seat's starting life and cards in play. Quest matches use
 * it to start as Forge's QuestUtil.finishStartingGame and QuestDraftUtils start theirs.
 */
interface MatchTuning {
    /** Changes the match's rules before it starts. */
    default void rules(GameRules rules) { }

    /** Changes a seat's player as Forge registered it (seat 0 is the first seat). */
    default void seat(int seat, RegisteredPlayer player) { }

    /**
     * Runs on the game thread as the game's first turn starts, after the mulligans (Forge's start
     * game hook, PhaseHandler.startFirstTurn): the libraries are in place.
     */
    default void started(forge.game.Game game) { }

    /**
     * One game: a lobby start that isn't a match. Forge's GameRules default to a match of three, and
     * the end screen would offer a next game the host has no setup for.
     */
    MatchTuning ONE_GAME = new MatchTuning() {
        @Override public void rules(GameRules rules) { rules.setGamesPerMatch(1); }
    };
}
