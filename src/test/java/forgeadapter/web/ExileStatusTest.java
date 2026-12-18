package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ExileStatusTest {
    @Test
    void namesEachReason() {
        assertEquals("suspend", ExileStatus.code(true, false, false, false, false, false));
        assertEquals("adventure", ExileStatus.code(false, true, false, false, false, false));
        assertEquals("foretold", ExileStatus.code(false, false, true, false, false, false));
        assertEquals("plotted", ExileStatus.code(false, false, false, true, false, false));
        assertEquals("warp", ExileStatus.code(false, false, false, false, true, false));
        assertEquals("playable", ExileStatus.code(false, false, false, false, false, true));
    }

    @Test
    void aCardExiledForGoodHasNoCode() {
        assertNull(ExileStatus.code(false, false, false, false, false, false));
    }

    @Test
    void theKeywordWinsOverAPlayPermission() {
        // A plotted or foretold card is also one its owner may cast: name it for the keyword.
        assertEquals("plotted", ExileStatus.code(false, false, false, true, false, true));
        assertEquals("suspend", ExileStatus.code(true, false, false, false, false, true));
        assertEquals("adventure", ExileStatus.code(false, true, false, false, false, true));
    }

    @Test
    void noCardHasNoCode() {
        assertNull(ExileStatus.of(null));
    }
}
