package forgeadapter.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Each person's own prompt settings, sent by their page
 * with the `prompts` message and applied to their seat:
 *
 * <ul>
 * <li>What ends a yield: Forge's YIELD_INTERRUPT_* preferences, set on the seat's YieldController
 * (YieldController.setPref), which Forge reads before its preferences file. Forge's defaults where a
 * page sends none. Forge's other yield preferences (YIELD_AUTO_PASS_RESPECTS_INTERRUPTS,
 * YIELD_SUPPRESS_*) only shape its own auto-pass and yield offers, which the host turns off
 * (SeatYieldPrefs), so they aren't settings here.</li>
 * <li>When Forge asks the order of cards going to the graveyard: never, only when a card that cares
 * is in play ("relevant", Forge's GRAVEYARD_ORDERING_OWN_CARDS and Game.isGraveyardOrdered), or
 * always. Forge reads its one preference for everyone (PlayerControllerHuman.orderMoveToZoneList),
 * so the host overrides it to Always (HostPrefs) and WebGuiGame answers each seat's questions by
 * its person's setting (asksGraveyardOrder). An effect that reorders a graveyard (Forge's ReorderZone)
 * always asks, as in Forge.</li>
 * </ul>
 *
 * The warning before mana empties is the client's own (the prompt's `manaLost`). No Forge objects.
 */
record SeatPrompts(Map<String, Boolean> interrupts, String graveyardOrder) {
    /** The interrupts by their names in the message, and Forge's preference for each. */
    static final Map<String, String> INTERRUPTS = new LinkedHashMap<>();
    static {
        INTERRUPTS.put("attackers", "YIELD_INTERRUPT_ON_ATTACKERS");
        INTERRUPTS.put("opponentSpell", "YIELD_INTERRUPT_ON_OPPONENT_SPELL");
        INTERRUPTS.put("targeting", "YIELD_INTERRUPT_ON_TARGETING");
        INTERRUPTS.put("triggers", "YIELD_INTERRUPT_ON_TRIGGERS");
        INTERRUPTS.put("reveal", "YIELD_INTERRUPT_ON_REVEAL");
        INTERRUPTS.put("massRemoval", "YIELD_INTERRUPT_ON_MASS_REMOVAL");
    }
    static final List<String> GRAVEYARD_ORDERS = List.of("never", "relevant", "always");

    /** Forge's defaults (ForgePreferences), but the graveyard order, which is ours. */
    static final SeatPrompts DEFAULT = new SeatPrompts(Map.of("attackers", true, "opponentSpell", true, "targeting", false,
        "triggers", false, "reveal", false, "massRemoval", false), "relevant");

    SeatPrompts {
        if (!GRAVEYARD_ORDERS.contains(graveyardOrder)) throw new IllegalArgumentException("graveyardOrder is one of " + GRAVEYARD_ORDERS + ".");
        Map<String, Boolean> all = new LinkedHashMap<>();
        for (String k : INTERRUPTS.keySet()) all.put(k, interrupts != null && interrupts.containsKey(k) ? interrupts.get(k) : defaultInterrupt(k));
        interrupts = java.util.Collections.unmodifiableMap(all);
    }

    private static boolean defaultInterrupt(String k) { return k.equals("attackers") || k.equals("opponentSpell"); }

    /** A page's `prompts` message: what it leaves out is the default. */
    static SeatPrompts from(JsonObject m) {
        if (m == null) return DEFAULT;
        try {
            Map<String, Boolean> in = new LinkedHashMap<>();
            if (m.has("interrupts")) {
                JsonElement e = m.get("interrupts");
                if (!e.isJsonObject()) throw new IllegalArgumentException("interrupts is an object.");
                for (String k : e.getAsJsonObject().keySet()) {
                    if (!INTERRUPTS.containsKey(k)) throw new IllegalArgumentException("Unknown interrupt: " + k);
                    in.put(k, e.getAsJsonObject().get(k).getAsBoolean());
                }
            }
            return new SeatPrompts(in, m.has("graveyardOrder") ? m.get("graveyardOrder").getAsString() : DEFAULT.graveyardOrder);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("prompts has a value of the wrong kind: " + e.getMessage());
        }
    }

    /** The seat's yield preferences, by FPref name, for its YieldController. */
    Map<String, String> yieldPrefs() {
        Map<String, String> p = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : INTERRUPTS.entrySet()) p.put(e.getValue(), String.valueOf(interrupts.get(e.getKey())));
        return p;
    }

    /**
     * Whether the seat is asked the order of cards going to its graveyard. reorderEffect: an effect
     * that reorders the zone is resolving (it always asks); graveyardMatters: a card that cares
     * about the order is in play (Game.isGraveyardOrdered).
     */
    boolean asksGraveyardOrder(boolean reorderEffect, boolean graveyardMatters) {
        if (reorderEffect) return true;
        return switch (graveyardOrder) {
            case "always" -> true;
            case "relevant" -> graveyardMatters;
            default -> false;
        };
    }
}
