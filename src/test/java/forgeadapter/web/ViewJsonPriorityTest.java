package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A player who lost keeps Forge's priority flag; the client must not wait on them. */
class ViewJsonPriorityTest {
    @Test
    void playerInTheGameHoldsPriorityAsForgeSays() {
        assertTrue(ViewJson.holdsPriority(true, false));
        assertFalse(ViewJson.holdsPriority(false, false));
    }

    @Test
    void playerWhoLostNeverHoldsPriority() {
        assertFalse(ViewJson.holdsPriority(true, true));
    }
}
