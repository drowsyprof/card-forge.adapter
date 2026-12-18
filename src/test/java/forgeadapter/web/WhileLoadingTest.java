package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A welcome part that reads Forge's data is left out while Forge is loading, not fatal to the hello. */
class WhileLoadingTest {
    @Test
    void readsWhenLoaded() {
        assertEquals("Default", WhileLoading.orNone(() -> "Default"));
    }

    @Test
    void leavesOutWhatIsNotLoadedYet() {
        // As forge.ai.AiProfileUtil.getAvailableProfiles does before Forge has loaded: new File(null).
        assertNull(WhileLoading.orNone(() -> new java.io.File((String) null).getName()));
    }
}
