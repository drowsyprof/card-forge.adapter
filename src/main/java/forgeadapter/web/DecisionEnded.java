package forgeadapter.web;

import com.google.gson.JsonObject;

/**
 * A seat's decision ended and Forge asks it nothing next: the prompt the browser shows must say so,
 * or its buttons stay live on a decision that is over. No Forge objects; WebGuiGame passes the
 * input its last prompt showed and Forge's current one.
 *
 * <p>Forge tells its own screens about this only for some decisions. A priority prompt or a
 * mulligan calls AbstractGuiGame.awaitNextInput when it ends, which shows "Waiting for…" with the
 * buttons off after a moment. Declaring attackers or blockers doesn't (InputBase.allowAwaitNextInput
 * is false for them), and the InputLockUI that Forge's InputProxy shows in its place never updates
 * the screen (its isActive is never true, since InputQueue.getInput gives null rather than the lock).
 * So after a seat declared its attackers or blockers while Forge asks a teammate for theirs (CR
 * 805.10), its page would show its old prompt until the next one. Depends on Forge 2.0.17 (ef8103c8f1);
 * recheck on an upgrade.
 */
final class DecisionEnded {
    /** How long a seat may have no input before its prompt says so, as AbstractGuiGame.awaitNextInput waits. */
    static final long DELAY_MS = 250;

    private DecisionEnded() {}

    /**
     * True when the prompt must say the decision is over: the browser's prompt still shows one of
     * Forge's inputs, and Forge now has none for the seat.
     */
    static boolean due(Object shown, Object current) {
        return shown != null && current == null;
    }

    /** Clears the prompt's decision: no input, no message, both buttons off. */
    static void clear(JsonObject prompt) {
        prompt.addProperty("message", "");
        prompt.remove("card");
        prompt.addProperty("ok", "");
        prompt.addProperty("cancel", "");
        prompt.addProperty("okEnabled", false);
        prompt.addProperty("cancelEnabled", false);
    }
}
