package forgeadapter.web;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LobbyMatchTest {
    private static LobbyMatch read(String json) { return LobbyMatch.from(JsonParser.parseString(json).getAsJsonObject()); }

    @Test
    void oneGameUnlessAsked() {
        assertEquals(new LobbyMatch(1, true), read("{}"));
        assertEquals(new LobbyMatch(3, true), read("{\"games\":3}"));
        assertEquals(new LobbyMatch(5, false), read("{\"games\":5,\"sideboarding\":false}"));
    }

    @Test
    void onlyOneThreeOrFive() {
        assertThrows(IllegalArgumentException.class, () -> read("{\"games\":2}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"games\":\"three\"}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"games\":0}"));
    }
}
