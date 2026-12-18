package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The presses the host drops when the prompt they name has gone. */
class PressesTest {
    @Test
    void passingTheTurnNamesItsPrompt() {
        // A late "pass until end of turn" on the next turn's prompt would give that turn away.
        assertTrue(WebHost.PRESSES.contains("passUntilEndOfTurn"));
        assertTrue(WebHost.PRESSES.contains("ok"));
        assertTrue(WebHost.PRESSES.contains("cancel"));
        assertFalse(WebHost.PRESSES.contains("card"));
    }
}
