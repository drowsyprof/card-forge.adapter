package forgeadapter.web;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WaitingTest {
    @Test
    void inputsBecomeCodesAndIdleInputsWaitOnNothing() {
        assertEquals("priority", Waiting.forInput("InputPassPriority"));
        assertEquals("block", Waiting.forInput("InputBlock"));
        assertEquals("mulligan", Waiting.forInput("InputLondonMulligan"));
        assertEquals("pay", Waiting.forInput("InputPayManaOfCostPayment"));
        assertEquals("decide", Waiting.forInput("InputSomethingNew"), "an input we don't know is still a decision");
        assertNull(Waiting.forInput("InputLockUI"));
        assertNull(Waiting.forInput(null));
    }

    @Test
    void questionsBecomeCodesWithoutTheirText() {
        assertEquals("scry", Waiting.forAsk("choose", "scry"));
        assertEquals("order", Waiting.forAsk("order", "libraryTop"));
        assertEquals("confirm", Waiting.forAsk("confirm", null));
        assertEquals("assign", Waiting.forAsk("assign", null));
        assertEquals("look", Waiting.forAsk("reveal", null));
        assertEquals("decide", Waiting.forAsk("somethingNew", null));
    }

    @Test
    void theClockRunsPerDecisionAndRestartsOnANewOne() {
        Waiting w = new Waiting();
        Object first = new Object(), second = new Object();
        assertEquals(0, w.at(first, "priority", 1000).get("ms").getAsLong());
        JsonObject later = w.at(first, "priority", 4500);
        assertEquals("priority", later.get("for").getAsString());
        assertEquals(3500, later.get("ms").getAsLong());
        assertEquals(0, w.at(second, "priority", 5000).get("ms").getAsLong(), "a new priority prompt starts again");
        assertNull(w.at(null, null, 6000));
        assertEquals(0, w.at(second, "priority", 7000).get("ms").getAsLong(), "after waiting on nothing, the clock starts over");
        assertEquals(2, later.size(), "only the code and the time: never the prompt's text or options");
    }
}
