package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class DeckLegalityTest {
    @Test
    void anOpenMatchTurnsEnforcementOffAndOtherMatchesGetThePlayersSettingBack() {
        AtomicBoolean pref = new AtomicBoolean(true);
        DeckLegality d = new DeckLegality(pref::get, pref::set);
        d.forMatch(true);
        assertFalse(pref.get(), "Open: Forge's sideboarding doesn't hold the deck to 60 and 15");
        d.forMatch(true);
        assertFalse(pref.get());
        d.forMatch(false);
        assertTrue(pref.get(), "the player's own setting for any other match");
    }

    @Test
    void aPlayerWithEnforcementOffKeepsItOff() {
        AtomicBoolean pref = new AtomicBoolean(false);
        DeckLegality d = new DeckLegality(pref::get, pref::set);
        d.forMatch(false);
        assertFalse(pref.get());
        d.forMatch(true);
        d.forMatch(false);
        assertFalse(pref.get());
    }
}
