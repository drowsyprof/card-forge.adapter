package forgeadapter.web;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SeatPromptsTest {
    private static SeatPrompts read(String json) { return SeatPrompts.from(JsonParser.parseString(json).getAsJsonObject()); }

    @Test
    void forgesDefaultsWhereThePageSendsNone() {
        SeatPrompts p = read("{}");
        assertEquals(SeatPrompts.DEFAULT, p);
        assertEquals("true", p.yieldPrefs().get("YIELD_INTERRUPT_ON_ATTACKERS"));
        assertEquals("true", p.yieldPrefs().get("YIELD_INTERRUPT_ON_OPPONENT_SPELL"));
        assertEquals("false", p.yieldPrefs().get("YIELD_INTERRUPT_ON_TARGETING"));
        assertEquals(6, p.yieldPrefs().size());
    }

    @Test
    void aPersonsInterrupts() {
        SeatPrompts p = read("{\"interrupts\":{\"attackers\":false,\"massRemoval\":true},\"graveyardOrder\":\"always\"}");
        assertEquals("false", p.yieldPrefs().get("YIELD_INTERRUPT_ON_ATTACKERS"));
        assertEquals("true", p.yieldPrefs().get("YIELD_INTERRUPT_ON_OPPONENT_SPELL"), "left out: the default");
        assertEquals("true", p.yieldPrefs().get("YIELD_INTERRUPT_ON_MASS_REMOVAL"));
    }

    @Test
    void graveyardOrderByThePersonsSetting() {
        SeatPrompts never = read("{\"graveyardOrder\":\"never\"}"), relevant = read("{}"), always = read("{\"graveyardOrder\":\"always\"}");
        assertFalse(never.asksGraveyardOrder(false, true));
        assertTrue(never.asksGraveyardOrder(true, false), "an effect that reorders the graveyard always asks");
        assertFalse(relevant.asksGraveyardOrder(false, false));
        assertTrue(relevant.asksGraveyardOrder(false, true));
        assertTrue(always.asksGraveyardOrder(false, false));
    }

    @Test
    void refusesWhatIsntASetting() {
        assertThrows(IllegalArgumentException.class, () -> read("{\"graveyardOrder\":\"sometimes\"}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"interrupts\":{\"lifeLoss\":true}}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"interrupts\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"interrupts\":{\"attackers\":{}}}"));
    }
}
