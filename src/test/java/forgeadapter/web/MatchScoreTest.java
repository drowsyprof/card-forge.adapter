package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MatchScoreTest {
    @Test
    void theFirstToWinMoreThanHalfWinsTheMatch() {
        assertEquals("{\"games\":3,\"played\":1,\"won\":0,\"lost\":1,\"over\":false}", MatchScore.of(3, List.of("Forge"), "You").toString());
        assertEquals("{\"games\":3,\"played\":2,\"won\":2,\"lost\":0,\"over\":true}", MatchScore.of(3, List.of("You", "You"), "You").toString());
        assertTrue(MatchScore.of(5, List.of("You", "Forge", "You", "You"), "You").get("over").getAsBoolean());
        assertFalse(MatchScore.of(5, List.of("You", "Forge", "You"), "You").get("over").getAsBoolean());
    }

    @Test
    void aDrawIsPlayedButWonByNoOne() {
        var s = MatchScore.of(3, Arrays.asList("You", null), "You");
        assertEquals(2, s.get("played").getAsInt());
        assertEquals(1, s.get("draws").getAsInt());
        assertFalse(s.get("over").getAsBoolean());
    }

    @Test
    void inMultiplayerAnyoneElsesWinIsALoss() {
        var s = MatchScore.of(3, List.of("Ann", "Bob"), "You");
        assertEquals(0, s.get("won").getAsInt());
        assertEquals(2, s.get("lost").getAsInt());
        assertFalse(s.get("over").getAsBoolean());
    }
}
