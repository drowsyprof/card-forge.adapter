package forgeadapter.web;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class DiceRollsTest {
    @Test
    void theRollerIsThePlayerWhoseCountRose() {
        DiceRolls d = new DiceRolls();
        assertEquals(2, d.roller(1, Map.of(1, 0, 2, 1)));
        assertEquals(1, d.roller(1, Map.of(1, 2, 2, 1)), "two dice for player 1");
        assertEquals(2, d.roller(1, Map.of(1, 2, 2, 2)));
    }

    @Test
    void aNewTurnCountsFromZero() {
        DiceRolls d = new DiceRolls();
        d.roller(1, Map.of(1, 1, 2, 0));
        // Turn 2: player 1 rolls once; its count reads 1 again, the same as last turn's.
        assertEquals(1, d.roller(2, Map.of(1, 1, 2, 0)));
    }

    @Test
    void aResetCountStillNamesTheRoller() {
        DiceRolls d = new DiceRolls();
        d.roller(3, Map.of(1, 4, 2, 0));
        assertEquals(1, d.roller(3, Map.of(1, 1, 2, 0)));
    }

    @Test
    void noCountRoseNamesNoOne() {
        DiceRolls d = new DiceRolls();
        d.roller(1, Map.of(1, 1));
        assertNull(d.roller(1, Map.of(1, 1)));
    }

    @Test
    void messages() {
        JsonObject n = DiceRolls.numbered(7, 20, List.of(13, 2));
        assertEquals("dice", n.get("type").getAsString());
        assertEquals(7, n.get("player").getAsInt());
        assertEquals(20, n.get("sides").getAsInt());
        assertEquals(13, n.getAsJsonArray("results").get(0).getAsInt());
        assertFalse(n.has("planar"));
        JsonObject p = DiceRolls.planar(null, "Planeswalk");
        assertEquals("planeswalk", p.get("planar").getAsString());
        assertFalse(p.has("player"));
    }
}
