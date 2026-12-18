package forgeadapter.web;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WatchedMatchTest {
    /** Forge's own Continue after a drawn AI-only game used to start a game with no view (NullPointerException in HostedMatch.startGame). */
    @Test
    void forgesOwnContinueEndsTheMatch() {
        WatchedMatch m = new WatchedMatch();
        assertDoesNotThrow(m::continueMatch);
        assertTrue(m.isMatchOver());
        assertThrows(IllegalStateException.class, m::nextGame);
    }
}
