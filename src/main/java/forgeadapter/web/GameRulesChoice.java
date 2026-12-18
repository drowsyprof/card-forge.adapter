package forgeadapter.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A game's rules that Forge keeps as preferences: the
 * mulligan rule, undo, filtered hands, the AI's sideboarding, cheating and time limit. The lobby
 * sets them for one game (`start`'s `rules`); Options sets the defaults, kept in Forge's
 * preferences file, which every game without a lobby plays by. The values are Forge's own:
 * MulliganDefs.MulliganRule's names, ForgeConstants.UNDO_MODE_*, AiProfileUtil.AISideboardingMode
 * as Forge writes it, and the AI time limits Forge's mobile settings offer (SettingsPage).
 * No Forge objects: preferences are read and written by their FPref names.
 */
record GameRulesChoice(String mulligan, String undo, boolean filteredHands, String aiSideboarding, boolean aiCheats, int aiTimeout) {
    static final List<String> MULLIGANS = List.of("London", "Vancouver", "Paris", "Original", "Houston");
    static final List<String> UNDO_MODES = List.of("Free", "Single step", "Off");
    static final List<String> AI_SIDEBOARDING = List.of("AI", "Off", "Human For AI");
    static final List<Integer> AI_TIMEOUTS = List.of(5, 10, 60, 120, 240, 300, 600);

    /** Forge's defaults (ForgePreferences.FPref). */
    static final GameRulesChoice FORGE = new GameRulesChoice("London", "Free", false, "AI", false, 5);

    // The preferences, by their FPref names.
    static final String MULLIGAN_RULE = "MULLIGAN_RULE", UI_UNDO_MODE = "UI_UNDO_MODE", FILTERED_HANDS = "FILTERED_HANDS",
        MATCH_AI_SIDEBOARDING_MODE = "MATCH_AI_SIDEBOARDING_MODE", UI_ENABLE_AI_CHEATS = "UI_ENABLE_AI_CHEATS", MATCH_AI_TIMEOUT = "MATCH_AI_TIMEOUT";

    GameRulesChoice {
        if (!MULLIGANS.contains(mulligan)) throw new IllegalArgumentException("mulligan is one of " + MULLIGANS + ".");
        if (!UNDO_MODES.contains(undo)) throw new IllegalArgumentException("undo is one of " + UNDO_MODES + ".");
        if (!AI_SIDEBOARDING.contains(aiSideboarding)) throw new IllegalArgumentException("aiSideboarding is one of " + AI_SIDEBOARDING + ".");
        if (!AI_TIMEOUTS.contains(aiTimeout)) throw new IllegalArgumentException("aiTimeout is one of " + AI_TIMEOUTS + " seconds.");
    }

    /**
     * The rules as Forge's preferences hold them. A value Forge's file has that isn't one of ours
     * (an old or hand-edited file) is Forge's default. Forge writes the sideboarding mode with or
     * without its spaces (AISideboardingMode.normalizedValueOf).
     */
    static GameRulesChoice fromPrefs(Function<String, String> pref) {
        String side = AI_SIDEBOARDING.stream().filter(v -> v.replace(" ", "").equalsIgnoreCase(String.valueOf(pref.apply(MATCH_AI_SIDEBOARDING_MODE)).replace(" ", ""))).findFirst().orElse(FORGE.aiSideboarding);
        int timeout;
        try { timeout = Integer.parseInt(String.valueOf(pref.apply(MATCH_AI_TIMEOUT)).trim()); }
        catch (NumberFormatException e) { timeout = FORGE.aiTimeout; }
        return new GameRulesChoice(
            oneOf(MULLIGANS, pref.apply(MULLIGAN_RULE), FORGE.mulligan),
            oneOf(UNDO_MODES, pref.apply(UI_UNDO_MODE), FORGE.undo),
            "true".equalsIgnoreCase(pref.apply(FILTERED_HANDS)),
            side,
            "true".equalsIgnoreCase(pref.apply(UI_ENABLE_AI_CHEATS)),
            AI_TIMEOUTS.contains(timeout) ? timeout : FORGE.aiTimeout);
    }

    /** The preferences these rules are, by FPref name, for Forge's preferences file. */
    Map<String, String> prefs() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(MULLIGAN_RULE, mulligan);
        m.put(UI_UNDO_MODE, undo);
        m.put(FILTERED_HANDS, String.valueOf(filteredHands));
        m.put(MATCH_AI_SIDEBOARDING_MODE, aiSideboarding);
        m.put(UI_ENABLE_AI_CHEATS, String.valueOf(aiCheats));
        m.put(MATCH_AI_TIMEOUT, String.valueOf(aiTimeout));
        return m;
    }

    /**
     * These rules with the fields of `o` changed (the lobby's `rules`, or Options' new defaults).
     * A field left out keeps its value here; one that isn't allowed is an IllegalArgumentException.
     */
    GameRulesChoice with(JsonElement o) {
        if (o == null || o.isJsonNull()) return this;
        if (!o.isJsonObject()) throw new IllegalArgumentException("rules is an object.");
        JsonObject j = o.getAsJsonObject();
        try {
            return new GameRulesChoice(
                j.has("mulligan") ? j.get("mulligan").getAsString() : mulligan,
                j.has("undo") ? j.get("undo").getAsString() : undo,
                j.has("filteredHands") ? j.get("filteredHands").getAsBoolean() : filteredHands,
                j.has("aiSideboarding") ? j.get("aiSideboarding").getAsString() : aiSideboarding,
                j.has("aiCheats") ? j.get("aiCheats").getAsBoolean() : aiCheats,
                j.has("aiTimeout") ? j.get("aiTimeout").getAsInt() : aiTimeout);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("rules has a value of the wrong kind: " + e.getMessage());
        }
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("mulligan", mulligan);
        o.addProperty("undo", undo);
        o.addProperty("filteredHands", filteredHands);
        o.addProperty("aiSideboarding", aiSideboarding);
        o.addProperty("aiCheats", aiCheats);
        o.addProperty("aiTimeout", aiTimeout);
        return o;
    }

    /** The choices each rule can take, for the client's lists. */
    static JsonObject choicesJson() {
        JsonObject o = new JsonObject();
        o.add("mulligan", strings(MULLIGANS));
        o.add("undo", strings(UNDO_MODES));
        o.add("aiSideboarding", strings(AI_SIDEBOARDING));
        com.google.gson.JsonArray t = new com.google.gson.JsonArray();
        AI_TIMEOUTS.forEach(t::add);
        o.add("aiTimeout", t);
        return o;
    }

    private static com.google.gson.JsonArray strings(List<String> l) {
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        l.forEach(a::add);
        return a;
    }

    private static String oneOf(List<String> allowed, String v, String fallback) {
        return v != null && allowed.contains(v) ? v : fallback;
    }
}
