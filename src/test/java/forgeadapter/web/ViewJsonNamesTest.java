package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Names for flavor-named printings: a card's name is its flavor name, and oracleName the real card's. */
class ViewJsonNamesTest {
    @Test
    void flavorNamedCardSendsItsOracleName() {
        assertEquals("Biovisionary", ViewJson.oracleNameIfFlavored("Exodia the Forbidden One", "Biovisionary"));
    }

    @Test
    void ordinaryCardSendsNone() {
        assertNull(ViewJson.oracleNameIfFlavored("Biovisionary", "Biovisionary"));
        assertNull(ViewJson.oracleNameIfFlavored("Biovisionary", null));
        assertNull(ViewJson.oracleNameIfFlavored("Biovisionary", ""));
    }
}
