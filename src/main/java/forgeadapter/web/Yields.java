package forgeadapter.web;

import com.google.gson.JsonObject;

import java.util.Set;

/**
 * The `yield` action and the seat's `yield` state field (adapter-protocol.md, Yields). No Forge objects:
 * WebHost.yieldAction sets the request on the seat's Forge YieldController, and WebGuiGame reads the
 * controller back into describe.
 *
 * <p>Forge has three yields a seat can hold, one at a time (YieldController): until the end of the
 * turn, until the stack is empty, and until a step of a player's turn (its yield marker). Forge's
 * own clients set a marker by long-pressing a step label (forge-gui-mobile MatchController).
 */
final class Yields {
    private Yields() { }

    enum Until { STACK, STEP, NONE }

    /** A yield to set: `player` and `phase` only for STEP. */
    record Request(Until until, Integer player, String phase) { }

    /**
     * The steps a marker may name: those where players get priority. Forge never gives priority in
     * the untap step, and in cleanup only when something happens there, so a marker on either would
     * pass the whole of the next turn too (Forge's own "yield to my turn" uses upkeep for this reason,
     * InputPassPriority.onOk).
     */
    static final Set<String> STEPS = Set.of("UPKEEP", "DRAW", "MAIN1", "COMBAT_BEGIN", "COMBAT_DECLARE_ATTACKERS",
        "COMBAT_DECLARE_BLOCKERS", "COMBAT_FIRST_STRIKE_DAMAGE", "COMBAT_DAMAGE", "COMBAT_END", "MAIN2", "END_OF_TURN");

    /** Reads a `yield` action. Throws IllegalArgumentException for one the host can't use. */
    static Request parse(JsonObject m) {
        String until = m.has("until") && m.get("until").isJsonPrimitive() ? m.get("until").getAsString() : "";
        switch (until) {
            case "stack": return new Request(Until.STACK, null, null);
            case "none": return new Request(Until.NONE, null, null);
            case "step": {
                if (!m.has("player") || !m.get("player").isJsonPrimitive()) throw new IllegalArgumentException("A step yield needs a player.");
                String phase = m.has("phase") && m.get("phase").isJsonPrimitive() ? m.get("phase").getAsString() : "";
                if (!STEPS.contains(phase)) throw new IllegalArgumentException("Can't yield until \"" + phase + "\".");
                return new Request(Until.STEP, m.get("player").getAsInt(), phase);
            }
            default: throw new IllegalArgumentException("Unknown yield \"" + until + "\".");
        }
    }

    /**
     * The seat's yield for its state: null when none. Forge holds one at a time; were it to hold more,
     * the end of the turn wins, then the stack, as Forge's own prompt names them in the other order
     * (AbstractGuiGame.currentYieldMessage) but passes while any is set.
     */
    static JsonObject describe(boolean endOfTurn, boolean stack, Integer markerPlayer, String markerPhase) {
        JsonObject o = new JsonObject();
        if (endOfTurn) o.addProperty("until", "turn");
        else if (stack) o.addProperty("until", "stack");
        else if (markerPlayer != null && markerPhase != null) {
            o.addProperty("until", "step");
            o.addProperty("player", markerPlayer);
            o.addProperty("phase", markerPhase);
        } else return null;
        return o;
    }
}
