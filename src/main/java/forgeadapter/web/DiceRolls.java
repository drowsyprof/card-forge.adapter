package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The dice a game rolls, as `dice` messages. Forge fires GameEventRollDice (a numbered roll's
 * sides and natural results) and GameEventRollDie with a PlanarDice (the planar die), the events
 * Forge's mobile client animates in its DiceOverlay. Neither names who rolled, so this works it
 * out from Player.getNumRollsThisTurn, which Forge raises once for each die a player rolls: the
 * roller is the player whose count went up since the last roll. No Forge objects: the seat's GUI
 * passes the players' counts by player id.
 */
final class DiceRolls {
    private Map<Integer, Integer> counts = new HashMap<>();
    private int turn = -1;

    /**
     * Who rolled, from every player's rolls this turn now: the player whose count rose most since
     * the last call. A turn that changed, or a count that went down (Forge resets it each turn),
     * counts from zero. Null when no count rose.
     */
    Integer roller(int turnNow, Map<Integer, Integer> now) {
        Map<Integer, Integer> before = turnNow == turn ? counts : Map.of();
        Integer best = null;
        int most = 0;
        for (Map.Entry<Integer, Integer> e : now.entrySet()) {
            int was = before.getOrDefault(e.getKey(), 0);
            int is = e.getValue();
            int rose = is >= was ? is - was : is;
            if (rose > most) { most = rose; best = e.getKey(); }
        }
        counts = new HashMap<>(now);
        turn = turnNow;
        return best;
    }

    /** A numbered roll: its sides and the natural results, in the order rolled. */
    static JsonObject numbered(Integer player, int sides, List<Integer> results) {
        JsonObject m = message(player);
        m.addProperty("sides", sides);
        JsonArray r = new JsonArray();
        for (Integer i : results) r.add(i);
        m.add("results", r);
        return m;
    }

    /** A roll of the planar die: planeswalk, chaos or blank. */
    static JsonObject planar(Integer player, String face) {
        JsonObject m = message(player);
        m.addProperty("sides", 6);
        m.addProperty("planar", face.toLowerCase(java.util.Locale.ROOT));
        return m;
    }

    private static JsonObject message(Integer player) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "dice");
        if (player != null) m.addProperty("player", player);
        return m;
    }
}
