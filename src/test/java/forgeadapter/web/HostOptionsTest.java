package forgeadapter.web;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HostOptionsTest {
    static final List<String> LANGS = List.of("en", "ja", "de");

    @Test
    void readsForgesPreferencesInEitherSpelling() {
        HostOptions o = HostOptions.fromPrefs(Map.of("UI_ANTE", "true", "UI_PREFERRED_ART", "Original Art Black Border All Editions",
            "UI_CARD_DOWNLOAD_LANG", "ja", "UI_AUTO_AIDECK_SELECTION", "false", "UI_RECORD_REPLAYS", "false")::get, LANGS);
        assertTrue(o.ante());
        assertEquals("ORIGINAL_ART_BLACK_BORDER_ALL_EDITIONS", o.art());
        assertEquals("ja", o.imageLanguage());
        assertFalse(o.autoAiDecks());
        assertFalse(o.recordReplays());
    }

    @Test
    void forgesDefaultsForWhatIsMissingOrUnknown() {
        HostOptions o = HostOptions.fromPrefs(Map.of("UI_PREFERRED_ART", "PRETTIEST", "UI_CARD_DOWNLOAD_LANG", "xx")::get, LANGS);
        assertEquals(new HostOptions(false, false, false, "LATEST_ART_ALL_EDITIONS", false, "en", true, true), o);
    }

    @Test
    void aMessageChangesOnlyWhatItSets() {
        HostOptions o = HostOptions.fromPrefs(Map.<String, String>of()::get, LANGS)
            .with(JsonParser.parseString("{\"ante\":{\"on\":true,\"basicLands\":true},\"art\":{\"smart\":true},\"imageLanguage\":\"de\",\"recordReplays\":false}").getAsJsonObject(), LANGS);
        assertEquals(new HostOptions(true, false, true, "LATEST_ART_ALL_EDITIONS", true, "de", true, false), o);
        assertEquals("false", o.prefs().get("UI_RECORD_REPLAYS"));
        assertEquals("true", o.prefs().get("UI_ANTE_INCLUDE_BASIC_LANDS"));
        assertEquals(o, HostOptions.fromPrefs(o.prefs()::get, LANGS), "the preferences read back as the same settings");
    }

    @Test
    void refusesWhatForgeHasNot() {
        HostOptions o = HostOptions.fromPrefs(Map.<String, String>of()::get, LANGS);
        assertThrows(IllegalArgumentException.class, () -> o.with(JsonParser.parseString("{\"imageLanguage\":\"tlh\"}").getAsJsonObject(), LANGS));
        assertThrows(IllegalArgumentException.class, () -> o.with(JsonParser.parseString("{\"art\":{\"preferred\":\"NEWEST\"}}").getAsJsonObject(), LANGS));
        assertThrows(IllegalArgumentException.class, () -> o.with(JsonParser.parseString("{\"ante\":true}").getAsJsonObject(), LANGS));
    }
}
