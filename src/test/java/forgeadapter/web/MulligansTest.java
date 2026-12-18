package forgeadapter.web;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MulligansTest {
    @Test
    void londonKeepsTheHandOnScreen() {
        // After one mulligan Forge has already put a card on the bottom: six cards, keep six.
        JsonObject o = Mulligans.keep("London", 6);
        assertEquals(6, o.get("keep").getAsInt());
        assertEquals(0, o.get("bottom").getAsInt());
    }

    @Test
    void houstonPutsThreeBackAfterKeeping() {
        JsonObject o = Mulligans.keep("Houston", 10);
        assertEquals(7, o.get("keep").getAsInt());
        assertEquals(3, o.get("bottom").getAsInt());
    }

    @Test
    void otherRulesPutNoneBack() {
        assertEquals(6, Mulligans.keep("Paris", 6).get("keep").getAsInt());
        assertEquals(7, Mulligans.keep("Vancouver", 7).get("keep").getAsInt());
        assertEquals(0, Mulligans.keep("Houston", 2).get("keep").getAsInt());
    }
}
