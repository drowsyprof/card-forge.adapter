package forgeadapter.web;

import forge.gamemodes.match.YieldController;
import forge.localinstance.properties.ForgePreferences.FPref;

import java.util.EnumMap;
import java.util.Map;

/**
 * Forge yield and highlight settings the host fixes for every seat it plays, whatever the player's
 * own Forge preferences say. The app decides when a seat passes; these
 * settings belong to Forge's desktop UI and would pass in its place.
 *
 * <ul>
 * <li>Yield offers off (YIELD_DECLINE_SCOPE_* = NEVER, Forge's default). With them on, Forge's
 * InputPassPriority shows "Yield until your turn?" or "Yield until stack clears?" in place of the
 * priority prompt, and its OK button accepts the offer instead of passing once. A client that
 * presses OK to pass would yield until its next upkeep and skip its phase stops.</li>
 * <li>Forge's own "pass when nothing to do" off (YIELD_AUTO_PASS_NO_ACTIONS). The client's
 * auto-pass does that, and its Full control setting must be able to stop at every priority.</li>
 * <li>Actionable highlights and the autotap preview on (UI_SHOW_ACTIONABLE_HIGHLIGHTS,
 * UI_SHOW_AUTOTAP_PREVIEW). PlayerControllerHuman scans for playable cards and the lands Auto would
 * tap only with these on, and reads them through the yield controller. The client's highlights and
 * its auto-pass test (selection.actionable) come from that scan. Forge seeds these two per seat for
 * its own network host for the same reason (YieldController's synced prefs).</li>
 * </ul>
 *
 * <p>They go in the seat's YieldController as overrides (YieldController.setPref), which Forge
 * reads before the global preferences, so the player's Forge preferences file is not changed.
 * Depends on Forge's YieldController, InputPassPriority and PlayerControllerHuman (2.0.16); recheck on an upgrade.
 */
final class SeatYieldPrefs {
    private SeatYieldPrefs() {}

    static final Map<FPref, String> OVERRIDES = new EnumMap<>(FPref.class);
    static {
        OVERRIDES.put(FPref.YIELD_DECLINE_SCOPE_STACK_YIELD, "NEVER");
        OVERRIDES.put(FPref.YIELD_DECLINE_SCOPE_NO_ACTIONS, "NEVER");
        OVERRIDES.put(FPref.YIELD_AUTO_PASS_NO_ACTIONS, "false");
        OVERRIDES.put(FPref.UI_SHOW_ACTIONABLE_HIGHLIGHTS, "true");
        OVERRIDES.put(FPref.UI_SHOW_AUTOTAP_PREVIEW, "true");
    }

    /** Sets the overrides on one seat's yield controller. */
    static void apply(YieldController yields) {
        for (Map.Entry<FPref, String> e : OVERRIDES.entrySet()) yields.setPref(e.getKey(), e.getValue());
    }
}
