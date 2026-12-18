package forgeadapter.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** After a table draft: its decks in the gallery and the lobby, and their games under Forge's Draft rules. */
class TableDraftGameTest {
    private static JsonObject msg(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    @Test
    void draftedDecksPlayByForgesDraftRules() {
        assertEquals("Draft", TableDraft.gameType("draft"));
        assertEquals("CommanderDraft", TableDraft.gameType("commanderDraft"));
        assertNull(TableDraft.gameType("constructed"));
        assertNull(TableDraft.gameType(null));
    }

    @Test
    void theGalleryListsEachPersonsDraftedDeck() {
        DeckCatalog c = new DeckCatalog().setTable(Map.of(0, new forge.deck.Deck("M20 · Host"), 2, new forge.deck.Deck("M20 · Sam")));
        var e = c.entries().get("table:2");
        assertEquals("M20 · Sam", e.name());
        assertEquals("Table draft", e.source());
        assertEquals("draft", e.format());
        assertEquals(List.of("table:0", "table:2"), c.entries().keySet().stream().filter(k -> k.startsWith("table:")).toList());
    }
}
