package forgeadapter.web;

import forge.gamemodes.match.DeclineScope;
import forge.gamemodes.match.YieldController;
import forge.localinstance.properties.ForgePreferences.FPref;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeatYieldPrefsTest {
    /**
     * Forge's own YieldController, as InputPassPriority reads it. With these overrides it shows no
     * yield offer, so OK on a priority prompt always passes once, whatever the player's Forge
     * preferences say. (The overrides are read before Forge's global preferences, which aren't
     * loaded in this test.)
     */
    @Test
    void aSeatGetsNoYieldOffersAndNoForgeAutoPass() {
        YieldController yields = new YieldController(null);
        SeatYieldPrefs.apply(yields);
        assertEquals(DeclineScope.NEVER, yields.getDeclineScope(FPref.YIELD_DECLINE_SCOPE_NO_ACTIONS));
        assertEquals(DeclineScope.NEVER, yields.getDeclineScope(FPref.YIELD_DECLINE_SCOPE_STACK_YIELD));
        assertFalse(yields.getBoolPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS));
    }

    /**
     * The scan for playable cards and Auto's lands, which the client's highlights and auto-pass use,
     * runs only with these on. They are set per seat so the player's Forge preferences file is not
     * changed.
     */
    @Test
    void aSeatGetsHighlightsAndTheAutotapPreview() {
        YieldController yields = new YieldController(null);
        SeatYieldPrefs.apply(yields);
        assertTrue(yields.getBoolPref(FPref.UI_SHOW_ACTIONABLE_HIGHLIGHTS));
        assertTrue(yields.getBoolPref(FPref.UI_SHOW_AUTOTAP_PREVIEW));
    }
}
