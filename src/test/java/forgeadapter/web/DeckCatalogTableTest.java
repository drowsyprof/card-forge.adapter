package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeckCatalogTableTest {
    @Test
    void aDeckIsLegalWhereForgesOwnChecksPass() {
        com.google.gson.JsonObject facts = com.google.gson.JsonParser.parseString("{\"kind\":\"constructed\",\"folder\":\"constructed\",\"tags\":[],"
            + "\"checked\":[\"constructed\",\"commander\",\"modern\",\"standard\",\"brawl\"],\"forge\":{\"commander\":\"x\",\"standard\":\"Not legal\"}}").getAsJsonObject();
        assertEquals(java.util.List.of("constructed", "modern"), DeckFacts.legal(facts), "Open, then Forge's own constructed formats; a commander format isn't this kind's");
        assertEquals(java.util.List.of("constructed"), DeckFacts.formats(facts), "its folder's format");
        facts.add("forge", com.google.gson.JsonParser.parseString("{\"constructed\":\"Too few cards\"}"));
        facts.add("checked", com.google.gson.JsonParser.parseString("[\"constructed\"]"));
        facts.add("tags", com.google.gson.JsonParser.parseString("[\"format:modern\"]"));
        assertEquals(java.util.List.of(), DeckFacts.legal(facts));
        assertEquals(java.util.List.of("constructed"), DeckFacts.formats(facts), "its tags don't change it");
        facts.remove("folder");
        facts.addProperty("kind", "commander");
        assertEquals(java.util.List.of("commander"), DeckFacts.formats(facts), "outside a kind's folder: its own kind");
    }

    @Test
    void forgeChecksTheKindsAndItsOwnFormats() {
        assertEquals(java.util.List.of("constructed", "commander", "brawl", "oathbreaker", "tinyleaders", "duelcommander", "predh",
            "standard", "pioneer", "historic", "modern", "premodern", "legacy", "vintage", "pauper"), DeckFacts.FORGE_CHECKS,
            "Forge's own formats");
    }

    @Test
    void aDeckOutsideTheKindsFoldersIsOfItsCardsKind() {
        assertEquals("constructed", DeckCatalog.kindOf("table:1", new forge.deck.Deck("Deck")));
        assertEquals("commander", DeckCatalog.kindOf("mine:brawl/Deck", new forge.deck.Deck("Deck")), "a commander kind's folder");
    }
}
