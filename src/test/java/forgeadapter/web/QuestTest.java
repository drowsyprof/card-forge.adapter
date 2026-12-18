package forgeadapter.web;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestTest {
    private static QuestOptions options(String json) { return QuestOptions.from(JsonParser.parseString(json).getAsJsonObject()); }

    @Test
    void aNewQuestTakesForgesDefaults() {
        QuestOptions o = options("{\"name\":\"the app test\"}");
        assertEquals("the app test", o.name());
        assertEquals(0, o.difficulty());
        assertFalse(o.fantasy());
        assertFalse(o.commander());
        assertEquals("Complete", o.pool());
        assertEquals("balanced", o.distribution());
        assertTrue(o.artifacts());
        assertTrue(o.unlocks());
        assertNull(o.prizes(), "prizes from the starting pool");
    }

    @Test
    void aNewQuestReadsEveryOption() {
        QuestOptions o = options("{\"name\":\"Q\",\"difficulty\":3,\"mode\":\"fantasy\",\"commander\":true,\"world\":\"Shandalar\","
            + "\"pool\":\"Casual\",\"sets\":[\"M20\",\" ELD \"],\"distribution\":\"boosters\",\"boosters\":6,\"colors\":[\"R\",\"G\"],"
            + "\"prizes\":\"Sanctioned\",\"prizeFormat\":\"Modern\",\"unlocks\":false}");
        assertEquals(3, o.difficulty());
        assertTrue(o.fantasy());
        assertTrue(o.commander());
        assertEquals("Shandalar", o.world());
        assertEquals(List.of("M20", "ELD"), o.sets());
        assertEquals(6, o.boosters());
        assertEquals(List.of("R", "G"), o.colors());
        assertEquals("Modern", o.prizeFormat());
        assertFalse(o.unlocks());
    }

    @Test
    void aNewQuestRefusesWhatForgeDoesNotOffer() {
        assertThrows(IllegalArgumentException.class, () -> options("{}"), "a quest needs a name");
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"difficulty\":4}"));
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"mode\":\"story\"}"));
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"pool\":\"Everything\"}"));
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"pool\":\"Sanctioned\"}"), "Sanctioned needs a format");
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"pool\":\"Precon\"}"), "Precon needs a deck");
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"pool\":\"Cube\"}"), "Cube needs a cube");
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"colors\":[\"P\"]}"));
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"boosters\":0,\"distribution\":\"boosters\"}"));
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"prizes\":\"Sanctioned\"}"));
        assertThrows(IllegalArgumentException.class, () -> options("{\"name\":\"Q\",\"pool\":\"Casual\",\"sets\":[\"../x\"]}"));
    }

    @Test
    void aQuestMatchPlaysOnUntilItIsOverOrQuit() {
        QuestMatch m = new QuestMatch("duel", "Bob", 7);
        assertFalse(m.canContinue(), "the first game is still being played");
        assertFalse(m.finished(6, false), "another game's end doesn't count");
        assertTrue(m.finished(7, false));
        assertFalse(m.finished(7, false), "one report per game");
        assertTrue(m.canContinue());
        assertTrue(m.nextGame());
        assertFalse(m.quit(), "no quitting while a game is being played");
        assertTrue(m.finished(7, true));
        assertEquals(2, m.games());
        assertFalse(m.canContinue(), "the match is over");
        assertFalse(m.quit());
        assertTrue(m.ended());

        QuestMatch q = new QuestMatch("draft", "Ann", 3);
        q.finished(3, false);
        assertTrue(q.quit());
        assertFalse(q.nextGame(), "a quit match has no next game");
        assertTrue(q.ended());
    }

    @Test
    void theBracketFindsTheNextMatchAsForgeDoes() {
        String H = "human", U = "?";
        String[] s = {"1", H, "2", "3", "4", "5", "6", "7", U, U, U, U, U, U, U};
        assertEquals(8, QuestBracket.nextPlace(s, U));
        assertArrayEquals(new int[]{0, 1}, QuestBracket.feeders(8));
        assertArrayEquals(new int[]{12, 13}, QuestBracket.feeders(14));
        assertEquals(0, QuestBracket.humanOpponent(s, 8, H));
        assertEquals(0, QuestBracket.aiIndex(s, 0));
        s[8] = H;
        assertEquals(9, QuestBracket.nextPlace(s, U));
        assertEquals(-1, QuestBracket.humanOpponent(s, 9, H), "two AI players");
        s[9] = "3"; s[10] = "4"; s[11] = "6";
        assertEquals(12, QuestBracket.nextPlace(s, U));
        assertEquals(9, QuestBracket.humanOpponent(s, 12, H));
        assertEquals(2, QuestBracket.aiIndex(s, 9));
        assertEquals(2, QuestBracket.round(12));
        assertThrows(IllegalArgumentException.class, () -> QuestBracket.feeders(3));
        for (int i = 12; i < 15; i++) s[i] = "4";
        assertEquals(-1, QuestBracket.nextPlace(s, U), "the tournament is over");
    }

    @Test
    void aQuestDeckTakesItsCardsFromTheCollection() {
        assertEquals("Shock: 3 in the deck, 2 in your collection.",
            LimitedPool.problem(Map.of("Shock", 2), Map.of("Shock", 3), "your collection"));
        assertNull(LimitedPool.problem(Map.of("Shock", 2), Map.of("Shock", 2, "Mountain", 18), "your collection"));
    }
}
