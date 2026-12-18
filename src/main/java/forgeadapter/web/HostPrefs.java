package forgeadapter.web;

import java.util.HashMap;
import java.util.Map;

/**
 * Forge's preferences as the host changes them. Forge's preferences file is the player's own,
 * shared with their other Forge installs. The host changes some preferences in memory only, for
 * the game being played (the lobby's rules: GameRulesChoice) or for the whole time it runs (where
 * the host does a check itself, per seat: Forge's graveyard order and lost mana prompts). Those are
 * overrides: Forge reads them, but save() writes the file's own values in their place. Options'
 * changes are the file's values: set() writes them, and a preference with an override keeps the
 * override in memory until it is cleared.
 *
 * <p>Forge sometimes saves its preferences itself, which would write an override. The host keeps
 * them few, and puts the file's values back in memory as soon as none is needed (clear()).
 * No Forge objects: Store reads and writes preferences by their FPref names.
 */
final class HostPrefs {
    /** Forge's preferences by FPref name: ForgePreferences in the host, a map in tests. */
    interface Store {
        String get(String pref);
        void set(String pref, String value);
        void save();
    }

    private final Store store;
    /** The file's value of each preference with an override. */
    private final Map<String, String> saved = new HashMap<>();

    HostPrefs(Store store) { this.store = store; }

    /** The value Forge reads now. */
    synchronized String get(String pref) { return store.get(pref); }

    /** The value in the file (Options' value), whatever the override. */
    synchronized String saved(String pref) { return saved.containsKey(pref) ? saved.get(pref) : store.get(pref); }

    /** Overrides a preference in memory; the file keeps its value. */
    synchronized void override(String pref, String value) {
        if (!saved.containsKey(pref)) saved.put(pref, store.get(pref));
        store.set(pref, value);
    }

    /** Puts the file's value back in memory. */
    synchronized void clear(String pref) {
        if (saved.containsKey(pref)) store.set(pref, saved.remove(pref));
    }

    /** Sets the file's value of each preference, keeping any override in memory, and saves the file. */
    synchronized void set(Map<String, String> values) {
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (saved.containsKey(e.getKey())) saved.put(e.getKey(), e.getValue());
            else store.set(e.getKey(), e.getValue());
        }
        save();
    }

    /** Saves Forge's preferences with the file's values in place of the overrides. */
    synchronized void save() {
        Map<String, String> now = new HashMap<>();
        for (String p : saved.keySet()) { now.put(p, store.get(p)); store.set(p, saved.get(p)); }
        try { store.save(); }
        finally { for (Map.Entry<String, String> e : now.entrySet()) store.set(e.getKey(), e.getValue()); }
    }
}
