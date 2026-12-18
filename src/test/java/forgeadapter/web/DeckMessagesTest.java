package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The host routes every message in DeckEditing.MESSAGES to the deck editor; writing ones are among them. */
class DeckMessagesTest {
    @Test
    void campaignDecksAreDeckMessages() {
        assertTrue(DeckEditing.MESSAGES.contains("saveCampaignDeck"));
        assertTrue(DeckEditing.MESSAGES.containsAll(DeckEditing.WRITES));
    }
}
