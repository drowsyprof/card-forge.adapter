package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HostPrefsTest {
    /** Forge's preferences in memory, and what was last saved to the file. */
    static final class Fake implements HostPrefs.Store {
        final Map<String, String> memory = new HashMap<>(), file = new HashMap<>();
        @Override public String get(String p) { return memory.get(p); }
        @Override public void set(String p, String v) { memory.put(p, v); }
        @Override public void save() { file.clear(); file.putAll(memory); }
    }

    @Test
    void anOverrideIsReadButNeverSaved() {
        Fake f = new Fake();
        f.memory.put("UI_UNDO_MODE", "Free");
        HostPrefs p = new HostPrefs(f);
        p.override("UI_UNDO_MODE", "Off");
        assertEquals("Off", p.get("UI_UNDO_MODE"));
        p.save();
        assertEquals("Free", f.file.get("UI_UNDO_MODE"), "the file keeps its value");
        assertEquals("Off", f.memory.get("UI_UNDO_MODE"), "and Forge still reads the override");
        p.clear("UI_UNDO_MODE");
        assertEquals("Free", p.get("UI_UNDO_MODE"));
    }

    @Test
    void optionsChangeTheFileUnderAnOverride() {
        Fake f = new Fake();
        f.memory.put("UI_UNDO_MODE", "Free");
        f.memory.put("FILTERED_HANDS", "false");
        HostPrefs p = new HostPrefs(f);
        p.override("UI_UNDO_MODE", "Off");
        p.set(Map.of("UI_UNDO_MODE", "Single step", "FILTERED_HANDS", "true"));
        assertEquals("Single step", f.file.get("UI_UNDO_MODE"));
        assertEquals("true", f.file.get("FILTERED_HANDS"));
        assertEquals("Off", p.get("UI_UNDO_MODE"), "the game being played keeps its rule");
        assertEquals("Single step", p.saved("UI_UNDO_MODE"));
        p.clear("UI_UNDO_MODE");
        assertEquals("Single step", p.get("UI_UNDO_MODE"));
    }

    @Test
    void overridingTwiceKeepsTheFilesValue() {
        Fake f = new Fake();
        f.memory.put("MATCH_AI_TIMEOUT", "5");
        HostPrefs p = new HostPrefs(f);
        p.override("MATCH_AI_TIMEOUT", "60");
        p.override("MATCH_AI_TIMEOUT", "600");
        p.save();
        assertEquals("5", f.file.get("MATCH_AI_TIMEOUT"));
    }
}
