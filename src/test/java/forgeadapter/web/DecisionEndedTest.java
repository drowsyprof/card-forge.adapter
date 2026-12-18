package forgeadapter.web;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecisionEndedTest {
    private final Object attack = new Object(), block = new Object();

    @Test
    void anEndedDecisionWithNoNextOneIsCleared() {
        // A seat declared its attackers; Forge now asks its teammate and has nothing for it.
        assertTrue(DecisionEnded.due(attack, null));
    }

    @Test
    void aPromptAlreadyUpToDateIsLeftAlone() {
        assertFalse(DecisionEnded.due(attack, block), "Forge asks the seat something else");
        assertFalse(DecisionEnded.due(attack, attack), "the decision is still open");
        assertFalse(DecisionEnded.due(null, null), "the prompt already shows no decision");
    }

    @Test
    void theButtonsGoOff() {
        JsonObject p = new JsonObject();
        p.addProperty("message", "Select creatures to attack.");
        p.addProperty("ok", "OK");
        p.addProperty("cancel", "Alpha Strike");
        p.addProperty("okEnabled", true);
        p.addProperty("cancelEnabled", true);
        p.add("card", new JsonObject());
        DecisionEnded.clear(p);
        assertFalse(p.get("okEnabled").getAsBoolean());
        assertFalse(p.get("cancelEnabled").getAsBoolean());
        assertEquals("", p.get("message").getAsString());
        assertFalse(p.has("card"));
    }
}
