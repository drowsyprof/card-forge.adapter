package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.game.GameRules;

import java.util.Set;

/**
 * A lobby game played as a match: the best of `games` (Forge's GameRules.setGamesPerMatch), and
 * whether the people at the table sideboard between games (Forge's Match.startGame asks each
 * player's controller when the game type allows it). Read from the `start` message's `games`
 * (1, 3 or 5; default 1) and `sideboarding` (default true).
 */
record LobbyMatch(int games, boolean sideboarding) implements MatchTuning {
    static final Set<Integer> LENGTHS = Set.of(1, 3, 5);
    static final LobbyMatch SINGLE = new LobbyMatch(1, true);

    static LobbyMatch from(JsonObject start) {
        int games = 1;
        if (start != null && start.has("games") && !start.get("games").isJsonNull()) {
            try { games = start.get("games").getAsInt(); }
            catch (RuntimeException e) { throw new IllegalArgumentException("games is 1, 3 or 5."); }
            if (!LENGTHS.contains(games)) throw new IllegalArgumentException("games is 1, 3 or 5.");
        }
        boolean side = start == null || !start.has("sideboarding") || start.get("sideboarding").isJsonNull()
            || start.get("sideboarding").getAsBoolean();
        return new LobbyMatch(games, side);
    }

    @Override public void rules(GameRules rules) { rules.setGamesPerMatch(games); }
}
