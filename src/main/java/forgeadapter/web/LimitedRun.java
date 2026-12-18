package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A run of games with a limited event's deck against its AI decks, as Forge's GauntletMini plays
 * them: one game against a random opponent, or several against the opponents in order, never the
 * same one twice. Every round is played whatever the results; wins and losses are counted.
 */
final class LimitedRun {
    final String kind, event;
    private final List<Integer> opponents = new ArrayList<>();
    private int round = 1, wins, losses;
    private boolean recorded;
    /** The game number the current round is played as, so a result from another game isn't counted. */
    volatile int gameNo = -1;

    /**
     * @param rounds    how many opponents to face; at most aiDecks
     * @param aiDecks   how many AI decks the event has
     * @param opponent  for a single game, the AI deck to face (0-based), or -1 for a random one
     */
    LimitedRun(String kind, String event, int rounds, int aiDecks, int opponent, Random random) {
        if (aiDecks < 1) throw new IllegalArgumentException("The event has no opponents.");
        this.kind = kind;
        this.event = event;
        if (opponent >= 0) {
            if (opponent >= aiDecks) throw new IllegalArgumentException("The event has " + aiDecks + " opponents.");
            opponents.add(opponent);
        } else if (rounds <= 1) {
            opponents.add(random.nextInt(aiDecks));
        } else {
            for (int i = 0; i < Math.min(rounds, aiDecks); i++) opponents.add(i);
        }
    }

    int rounds() { return opponents.size(); }
    int round() { return round; }
    int wins() { return wins; }
    int losses() { return losses; }
    /** The AI deck (0-based) the current round is against. */
    int opponent() { return opponents.get(round - 1); }
    boolean over() { return recorded && round >= rounds(); }

    /** Counts the current round's result; a draw counts as neither. Only the first result of a round counts. */
    void record(Boolean won) {
        if (recorded) return;
        recorded = true;
        if (Boolean.TRUE.equals(won)) wins++;
        else if (Boolean.FALSE.equals(won)) losses++;
    }

    /** Moves on to the next round once this one has a result. False when there is none to move to. */
    boolean next() {
        if (!recorded || round >= rounds()) return false;
        round++;
        recorded = false;
        return true;
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("type", "limitedRun");
        o.addProperty("key", "limitedRun");
        o.addProperty("kind", kind);
        o.addProperty("event", event);
        o.addProperty("round", round);
        o.addProperty("rounds", rounds());
        o.addProperty("wins", wins);
        o.addProperty("losses", losses);
        o.addProperty("opponent", opponent());
        o.addProperty("played", recorded);
        o.addProperty("over", over());
        JsonArray order = new JsonArray();
        opponents.forEach(order::add);
        o.add("opponents", order);
        return o;
    }
}
