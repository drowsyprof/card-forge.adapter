package forgeadapter.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardQueryTest {
    @Test
    void alchemyCardsAreKnownByForgeOrByTheirName() {
        java.util.function.Predicate<String> has = java.util.Set.of("Alrund's Epiphany", "Druid Class")::contains;
        assertTrue(CardQuery.rebalanced("A-Druid Class", true, has));
        assertTrue(CardQuery.rebalanced("A-Alrund's Epiphany", false, has), "in no set, but the card it rebalances exists");
        assertFalse(CardQuery.rebalanced("A-Made Up", false, has));
        assertFalse(CardQuery.rebalanced("Alrund's Epiphany", false, has));
        assertFalse(CardQuery.rebalanced("A-", false, has));
    }

    @Test
    void sectionsAreCheckedForShape() {
        JsonObject m = JsonParser.parseString("{\"sections\":{\"Main\":[{\"name\":\" Lightning Bolt \",\"set\":\"M11\",\"count\":4}],"
            + "\"Commander\":[{\"name\":\"Atraxa\",\"set\":\"../x\",\"count\":1}]}}").getAsJsonObject();
        List<DeckSections.Line> lines = DeckSections.parse(m);
        assertEquals(new DeckSections.Line("Main", "Lightning Bolt", "M11", 0, 4), lines.get(0));
        assertNull(lines.get(1).set(), "a set code that isn't one is dropped");
        JsonObject art = JsonParser.parseString("{\"sections\":{\"Main\":[{\"name\":\"Plains\",\"set\":\"UNH\",\"art\":2,\"count\":1},"
            + "{\"name\":\"Plains\",\"art\":3,\"count\":1},{\"name\":\"Plains\",\"set\":\"M10\",\"art\":500,\"count\":1}]}}").getAsJsonObject();
        List<DeckSections.Line> arts = DeckSections.parse(art);
        assertEquals(2, arts.get(0).art(), "a printing's art index");
        assertEquals(0, arts.get(1).art(), "no art index without a set");
        assertEquals(0, arts.get(2).art(), "an art index out of range is dropped");
        assertThrows(IllegalArgumentException.class, () -> DeckSections.parse(JsonParser.parseString("{}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> DeckSections.parse(JsonParser.parseString("{\"sections\":{\"Planes\":[]}}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> DeckSections.parse(JsonParser.parseString("{\"sections\":{\"Main\":[{\"name\":\"X\",\"count\":0}]}}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> DeckSections.parse(JsonParser.parseString("{\"sections\":{\"Main\":[{\"count\":1}]}}").getAsJsonObject()));
    }

    @Test
    void statsCountTheirNumberPart() {
        assertEquals(3, CardQuery.stat("3"));
        assertEquals(0, CardQuery.stat("*"));
        assertEquals(1, CardQuery.stat("1+*"));
        assertEquals(-1, CardQuery.stat("-1"));
        assertNull(CardQuery.stat(""));
        assertNull(CardQuery.stat(null));
    }
}
