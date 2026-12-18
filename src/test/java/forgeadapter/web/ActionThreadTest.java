package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionThreadTest {
    @Test
    void inAdventureAClickOnACardOrPlayerLeavesForgesLoopFree() {
        // A card click can ask which ability to play; waiting for it on libGDX's loop stopped the music.
        assertTrue(ActionThread.gameThread("card", true));
        assertTrue(ActionThread.gameThread("player", true));
        // Forge's Adventure screen presses its buttons and pays mana on its UI thread.
        assertFalse(ActionThread.gameThread("ok", true));
        assertFalse(ActionThread.gameThread("cancel", true));
        assertFalse(ActionThread.gameThread("mana", true));
        assertFalse(ActionThread.gameThread("stack", true));
    }

    @Test
    void ourOwnHostKeepsEveryActionOnItsUiThread() {
        for (String t : new String[] { "card", "player", "ok", "cancel", "mana", "stack", "alphaStrike", "undo", "concede" }) {
            assertFalse(ActionThread.gameThread(t, false), t);
        }
    }
}
