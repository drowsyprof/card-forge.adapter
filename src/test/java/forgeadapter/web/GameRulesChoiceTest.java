package forgeadapter.web;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GameRulesChoiceTest {
    @Test
    void readsForgesPreferences() {
        Map<String, String> prefs = new HashMap<>(Map.of("MULLIGAN_RULE", "Houston", "UI_UNDO_MODE", "Single step", "FILTERED_HANDS", "true",
            "MATCH_AI_SIDEBOARDING_MODE", "HumanForAI", "UI_ENABLE_AI_CHEATS", "true", "MATCH_AI_TIMEOUT", "60"));
        GameRulesChoice r = GameRulesChoice.fromPrefs(prefs::get);
        assertEquals(new GameRulesChoice("Houston", "Single step", true, "Human For AI", true, 60), r);
        assertEquals("Human For AI", r.prefs().get("MATCH_AI_SIDEBOARDING_MODE"), "written as Forge's settings write it");
    }

    @Test
    void anUnknownPreferenceIsForgesDefault() {
        Map<String, String> prefs = Map.of("MULLIGAN_RULE", "Mystery", "MATCH_AI_TIMEOUT", "7", "UI_UNDO_MODE", "");
        assertEquals(GameRulesChoice.FORGE, GameRulesChoice.fromPrefs(prefs::get));
    }

    @Test
    void theLobbyChangesOnlyWhatItSets() {
        GameRulesChoice r = GameRulesChoice.FORGE.with(JsonParser.parseString("{\"mulligan\":\"Vancouver\",\"aiTimeout\":120}"));
        assertEquals(new GameRulesChoice("Vancouver", "Free", false, "AI", false, 120), r);
        assertSame(r, r.with(null));
        assertEquals(r, GameRulesChoice.fromPrefs(r.prefs()::get), "the preferences read back as the same rules");
    }

    @Test
    void refusesValuesForgeHasNot() {
        assertThrows(IllegalArgumentException.class, () -> GameRulesChoice.FORGE.with(JsonParser.parseString("{\"mulligan\":\"Free\"}")));
        assertThrows(IllegalArgumentException.class, () -> GameRulesChoice.FORGE.with(JsonParser.parseString("{\"aiTimeout\":7}")));
        assertThrows(IllegalArgumentException.class, () -> GameRulesChoice.FORGE.with(JsonParser.parseString("{\"aiCheats\":{}}")));
        assertThrows(IllegalArgumentException.class, () -> GameRulesChoice.FORGE.with(JsonParser.parseString("[]")));
    }
}
