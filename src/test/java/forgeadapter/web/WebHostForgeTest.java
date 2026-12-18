package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the host reads or sets in Forge's private fields, so a Forge upgrade that changes them fails here. */
class WebHostForgeTest {
    @Test
    void hostedMatchKeepsItsViewsInGuis() throws Exception {
        // WebHost.setMatchGuis gives a match's next game its views through this field.
        var f = forge.gamemodes.match.HostedMatch.class.getDeclaredField("guis");
        assertTrue(Map.class.isAssignableFrom(f.getType()));
    }
}
