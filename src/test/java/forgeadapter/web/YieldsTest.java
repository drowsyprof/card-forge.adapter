package forgeadapter.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class YieldsTest {
    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    @Test
    void readsEachKind() {
        assertEquals(Yields.Until.STACK, Yields.parse(json("{\"until\":\"stack\"}")).until());
        assertEquals(Yields.Until.NONE, Yields.parse(json("{\"until\":\"none\"}")).until());
        Yields.Request r = Yields.parse(json("{\"until\":\"step\",\"player\":3,\"phase\":\"END_OF_TURN\"}"));
        assertEquals(Yields.Until.STEP, r.until());
        assertEquals(3, r.player());
        assertEquals("END_OF_TURN", r.phase());
    }

    @Test
    void refusesStepsWithoutPriority() {
        // Forge never gives priority in untap, so a marker there would pass the next turn as well.
        assertThrows(IllegalArgumentException.class, () -> Yields.parse(json("{\"until\":\"step\",\"player\":1,\"phase\":\"UNTAP\"}")));
        assertThrows(IllegalArgumentException.class, () -> Yields.parse(json("{\"until\":\"step\",\"player\":1,\"phase\":\"CLEANUP\"}")));
        assertThrows(IllegalArgumentException.class, () -> Yields.parse(json("{\"until\":\"step\",\"phase\":\"MAIN1\"}")));
        assertThrows(IllegalArgumentException.class, () -> Yields.parse(json("{\"until\":\"forever\"}")));
        assertThrows(IllegalArgumentException.class, () -> Yields.parse(json("{}")));
    }

    @Test
    void describesTheYieldHeld() {
        assertNull(Yields.describe(false, false, null, null));
        assertEquals("turn", Yields.describe(true, false, null, null).get("until").getAsString());
        assertEquals("stack", Yields.describe(false, true, null, null).get("until").getAsString());
        JsonObject step = Yields.describe(false, false, 2, "UPKEEP");
        assertEquals("step", step.get("until").getAsString());
        assertEquals(2, step.get("player").getAsInt());
        assertEquals("UPKEEP", step.get("phase").getAsString());
    }
}
