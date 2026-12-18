package forgeadapter.web;

import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where a match of several games stands, for the end screen (gameover's `match`). Forge's
 * GameView carries the match's counts, but sets them before the game that just ended is counted,
 * so the host counts the match's outcomes itself, with the finished game added when Forge hasn't
 * yet. A match is over when someone has won more than half its games (Match.isMatchOver,
 * GameRules.getGamesToWinMatch: games / 2 + 1).
 */
final class MatchScore {
    private MatchScore() { }

    /**
     * @param games   the games the match is the best of
     * @param winners each game's winner, in order (null for a draw)
     * @param me      this seat's player
     */
    static JsonObject of(int games, List<String> winners, String me) {
        Map<String, Integer> wins = new HashMap<>();
        int won = 0, lost = 0, draws = 0;
        for (String w : winners) {
            if (w == null) { draws++; continue; }
            wins.merge(w, 1, Integer::sum);
            if (w.equals(me)) won++; else lost++;
        }
        int toWin = games / 2 + 1;
        boolean over = wins.values().stream().anyMatch(n -> n >= toWin);
        JsonObject o = new JsonObject();
        o.addProperty("games", games);
        o.addProperty("played", winners.size());
        o.addProperty("won", won);
        o.addProperty("lost", lost);
        if (draws > 0) o.addProperty("draws", draws);
        o.addProperty("over", over);
        return o;
    }
}
