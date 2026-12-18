package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandPieceTest {
    // piece(commander, planarDie, emblem, effect, plane, phenomenon, scheme, ongoing, vanguard, dungeon)
    @Test
    void eachCommandZoneCardSaysWhatItIs() {
        assertEquals("commander", ViewJson.piece(true, false, false, false, false, false, false, false, false, false));
        assertEquals("planarDie", ViewJson.piece(false, true, false, true, false, false, false, false, false, false), "the die is an effect, but its own kind");
        assertEquals("emblem", ViewJson.piece(false, false, true, true, false, false, false, false, false, false));
        assertEquals("plane", ViewJson.piece(false, false, false, false, true, false, false, false, false, false));
        assertEquals("phenomenon", ViewJson.piece(false, false, false, false, false, true, false, false, false, false));
        assertEquals("scheme", ViewJson.piece(false, false, false, false, false, false, true, false, false, false));
        assertEquals("ongoingScheme", ViewJson.piece(false, false, false, false, false, false, true, true, false, false));
        assertEquals("avatar", ViewJson.piece(false, false, false, false, false, false, false, false, true, false));
        assertEquals("dungeon", ViewJson.piece(false, false, false, false, false, false, false, false, false, true));
        assertEquals("effect", ViewJson.piece(false, false, false, true, false, false, false, false, false, false));
        assertEquals("card", ViewJson.piece(false, false, false, false, false, false, false, false, false, false));
    }
}
