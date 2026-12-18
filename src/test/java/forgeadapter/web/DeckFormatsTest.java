package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DeckFormatsTest {
    @Test
    void codesNameForgesGameTypesAndFormats() {
        assertEquals("Brawl", DeckFormats.of("brawl").gameType());
        assertEquals("TinyLeaders", DeckFormats.of("tinyleaders").gameType());
        assertEquals("Modern", DeckFormats.of("modern").gameFormat());
        assertNull(DeckFormats.of("modern").gameType(), "a constructed format plays as Constructed");
        assertNull(DeckFormats.of("commander"), "Commander itself is a deck kind, not a filter");
    }

    @Test
    void commanderFormatsWithForgesCardPoolPlayAsCommander() {
        assertEquals("DuelCommander", DeckFormats.of("duelcommander").gameType(), "Forge's own Duel Commander rules");
        assertEquals("Duel Commander", DeckFormats.of("duelcommander").gameFormat());
        assertEquals("PreDH", DeckFormats.of("predh").gameFormat());
        assertEquals("Premodern", DeckFormats.of("premodern").gameFormat());
    }

    @Test
    void onlyForgesOwnFormats() {
        assertNull(DeckFormats.of("theme"));
        assertEquals(13, DeckFormats.ALL.size());
    }
}
