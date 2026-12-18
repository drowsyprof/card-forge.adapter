package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DeckTextTest {
    @Test
    void forgesProblemTokensGetCodes() {
        assertEquals("unknownCard", DeckText.problemCode("UNKNOWN_CARD"));
        assertEquals("unsupportedCard", DeckText.problemCode("UNSUPPORTED_CARD"));
        assertEquals("unsupportedSection", DeckText.problemCode("UNSUPPORTED_DECK_SECTION"));
        assertEquals("notAllowed", DeckText.problemCode("CARD_FROM_NOT_ALLOWED_SET"));
        assertEquals("notAllowed", DeckText.problemCode("CARD_FROM_INVALID_SET"));
        assertEquals("limited", DeckText.problemCode("LIMITED_CARD"));
        assertEquals("warning", DeckText.problemCode("WARNING_MESSAGE"));
        assertEquals("unknownText", DeckText.problemCode("UNKNOWN_TEXT"));
    }

    @Test
    void cardsHeadingsAndCommentsAreNotProblems() {
        for (String t : new String[] { "LEGAL_CARD", "DECK_NAME", "DECK_SECTION_NAME", "COMMENT", "CARD_TYPE", "CARD_RARITY", "CARD_CMC", "MANA_COLOUR" }) {
            assertNull(DeckText.problemCode(t), t);
        }
    }

    @Test
    void cardLinesWithPrintingsAreArenasForm() {
        assertEquals("4 Lightning Bolt (M11) 149", DeckText.line(4, "Lightning Bolt", "M11", "149"));
        assertEquals("1 Fire // Ice (APC)", DeckText.line(1, "Fire // Ice", "APC", null));
        assertEquals("2 Forest", DeckText.line(2, "Forest", null, "1"));
    }
}
