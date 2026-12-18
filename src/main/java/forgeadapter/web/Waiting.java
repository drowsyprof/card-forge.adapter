package forgeadapter.web;

import com.google.gson.JsonObject;

/**
 * What Forge is waiting on a seat for, as the other players may see it: a code for the kind of
 * decision and how long it has taken. The code says only what everyone at a table would see a
 * player doing (choosing blockers, paying a cost, answering a yes-or-no question), never the
 * prompt's text, options or cards, which can name hidden cards. No Forge objects: the seat's GUI
 * passes Forge's input class name, or the question's kind and purpose.
 *
 * <p>Codes: priority, mulligan, pay, targets, attack, block, choose, confirm, order, assign,
 * scry, surveil, look, decide (any other decision).
 */
final class Waiting {
    private Object token;
    private String code;
    private long since;

    /** The code for one of Forge's inputs by its class name; null when it waits on nothing. */
    static String forInput(String input) {
        if (input == null) return null;
        return switch (input) {
            case "InputLockUI", "InputPlaybackControl" -> null;
            case "InputPassPriority" -> "priority";
            case "InputConfirmMulligan", "InputLondonMulligan", "InputChooseStartingHand" -> "mulligan";
            case "InputPayMana", "InputPayManaOfCostPayment", "InputSelectCardsForConvokeOrImprovise" -> "pay";
            case "InputSelectTargets" -> "targets";
            case "InputAttack" -> "attack";
            case "InputBlock" -> "block";
            case "InputSelectCardsFromList", "InputSelectEntitiesFromList", "InputSelectStackItems" -> "choose";
            case "InputConfirm" -> "confirm";
            default -> "decide";
        };
    }

    /** The code for a question (WebGuiGame's ask kinds and purposes). */
    static String forAsk(String kind, String purpose) {
        if ("scry".equals(purpose) || "surveil".equals(purpose)) return purpose;
        if ("libraryTop".equals(purpose)) return "order";
        if (kind == null) return "decide";
        return switch (kind) {
            case "choose", "option" -> "choose";
            case "confirm" -> "confirm";
            case "order" -> "order";
            case "assign" -> "assign";
            case "reveal" -> "look";
            default -> "decide";
        };
    }

    /**
     * The seat's waiting entry at {@code now}: { for, ms }, or null when Forge waits on nothing.
     * {@code token} is the decision itself (Forge's input or the question); the clock restarts when
     * it changes, so a new decision of the same kind starts again from zero.
     */
    synchronized JsonObject at(Object token, String code, long now) {
        if (code == null) {
            this.token = null;
            this.code = null;
            return null;
        }
        if (token != this.token || !code.equals(this.code)) {
            this.token = token;
            this.code = code;
            since = now;
        }
        JsonObject o = new JsonObject();
        o.addProperty("for", code);
        o.addProperty("ms", Math.max(0, now - since));
        return o;
    }
}
