package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The host's own Forge settings in Options, kept in Forge's
 * preferences file: ante, for Quest and Adventure (UI_ANTE, UI_ANTE_MATCH_RARITY,
 * UI_ANTE_INCLUDE_BASIC_LANDS); the printing chosen for a card no deck names one of
 * (UI_PREFERRED_ART, CardDb.CardArtPreference's names, and UI_SMART_CARD_ART); the language card
 * pictures are downloaded in (UI_CARD_DOWNLOAD_LANG, a Scryfall code from
 * ForgeConstants.getScryfallCardLanguageMapping); and whether a random deck for an AI seat skips
 * decks with cards the AI plays badly (UI_AUTO_AIDECK_SELECTION); and whether Forge records each game
 * with one human player as a replay in its replays folder (UI_RECORD_REPLAYS). No Forge objects: the host passes
 * the art preferences and languages Forge has.
 */
record HostOptions(boolean ante, boolean anteMatchRarity, boolean anteBasicLands, String art, boolean smartArt,
                   String imageLanguage, boolean autoAiDecks, boolean recordReplays) {
    /** Forge's art preferences (CardDb.CardArtPreference) in plain words. */
    static final Map<String, String> ART = new LinkedHashMap<>();
    static {
        ART.put("LATEST_ART_ALL_EDITIONS", "Latest art, any set");
        ART.put("LATEST_ART_CORE_EXPANSIONS_REPRINT_ONLY", "Latest art, core sets and expansions");
        ART.put("ORIGINAL_ART_ALL_EDITIONS", "Original art, any set");
        ART.put("ORIGINAL_ART_CORE_EXPANSIONS_REPRINT_ONLY", "Original art, core sets and expansions");
        ART.put("ORIGINAL_ART_BLACK_BORDER_ALL_EDITIONS", "Original black-border art, any set");
        ART.put("ORIGINAL_ART_BLACK_BORDER_CORE_EXPANSIONS_REPRINT_ONLY", "Original black-border art, core sets and expansions");
    }

    /**
     * Reads the settings from Forge's preferences. Forge's mobile settings write the art preference
     * in words ("Latest Art All Editions"), Forge's default and desktop as the constant's name; both
     * read as the name. An unknown value is Forge's default.
     */
    static HostOptions fromPrefs(Function<String, String> pref, List<String> languages) {
        String art = String.valueOf(pref.apply("UI_PREFERRED_ART")).trim().toUpperCase().replace(' ', '_');
        String lang = pref.apply("UI_CARD_DOWNLOAD_LANG");
        return new HostOptions(
            "true".equalsIgnoreCase(pref.apply("UI_ANTE")),
            "true".equalsIgnoreCase(pref.apply("UI_ANTE_MATCH_RARITY")),
            "true".equalsIgnoreCase(pref.apply("UI_ANTE_INCLUDE_BASIC_LANDS")),
            ART.containsKey(art) ? art : "LATEST_ART_ALL_EDITIONS",
            "true".equalsIgnoreCase(pref.apply("UI_SMART_CARD_ART")),
            lang != null && languages.contains(lang) ? lang : "en",
            !"false".equalsIgnoreCase(pref.apply("UI_AUTO_AIDECK_SELECTION")),
            !"false".equalsIgnoreCase(pref.apply("UI_RECORD_REPLAYS")));
    }

    /**
     * These settings with the fields of a `setForgePrefs` message changed: `ante` {on, matchRarity,
     * basicLands}, `art` {preferred, smart}, `imageLanguage`, `autoAiDecks`, `recordReplays`. A field left out keeps its value.
     */
    HostOptions with(JsonObject m, List<String> languages) {
        try {
            boolean a = ante, ar = anteMatchRarity, ab = anteBasicLands, sm = smartArt, auto = autoAiDecks, rec = recordReplays;
            String pa = art, lang = imageLanguage;
            if (m.has("ante")) {
                JsonObject o = object(m.get("ante"), "ante");
                if (o.has("on")) a = o.get("on").getAsBoolean();
                if (o.has("matchRarity")) ar = o.get("matchRarity").getAsBoolean();
                if (o.has("basicLands")) ab = o.get("basicLands").getAsBoolean();
            }
            if (m.has("art")) {
                JsonObject o = object(m.get("art"), "art");
                if (o.has("preferred")) pa = o.get("preferred").getAsString();
                if (o.has("smart")) sm = o.get("smart").getAsBoolean();
            }
            if (m.has("imageLanguage")) lang = m.get("imageLanguage").getAsString();
            if (m.has("autoAiDecks")) auto = m.get("autoAiDecks").getAsBoolean();
            if (m.has("recordReplays")) rec = m.get("recordReplays").getAsBoolean();
            if (!ART.containsKey(pa)) throw new IllegalArgumentException("art.preferred is one of " + ART.keySet() + ".");
            if (!languages.contains(lang)) throw new IllegalArgumentException("imageLanguage is one of " + languages + ".");
            return new HostOptions(a, ar, ab, pa, sm, lang, auto, rec);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("A setting has a value of the wrong kind: " + e.getMessage());
        }
    }

    private static JsonObject object(JsonElement e, String name) {
        if (!e.isJsonObject()) throw new IllegalArgumentException(name + " is an object.");
        return e.getAsJsonObject();
    }

    /** The preferences, by FPref name, for Forge's preferences file. */
    Map<String, String> prefs() {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("UI_ANTE", String.valueOf(ante));
        p.put("UI_ANTE_MATCH_RARITY", String.valueOf(anteMatchRarity));
        p.put("UI_ANTE_INCLUDE_BASIC_LANDS", String.valueOf(anteBasicLands));
        p.put("UI_PREFERRED_ART", art);
        p.put("UI_SMART_CARD_ART", String.valueOf(smartArt));
        p.put("UI_CARD_DOWNLOAD_LANG", imageLanguage);
        p.put("UI_AUTO_AIDECK_SELECTION", String.valueOf(autoAiDecks));
        p.put("UI_RECORD_REPLAYS", String.valueOf(recordReplays));
        return p;
    }

    /** The settings for `forgePrefs`, with the choices: languages are {code, name}. */
    JsonObject toJson(Map<String, String> languageNames) {
        JsonObject o = new JsonObject();
        JsonObject a = new JsonObject();
        a.addProperty("on", ante);
        a.addProperty("matchRarity", anteMatchRarity);
        a.addProperty("basicLands", anteBasicLands);
        o.add("ante", a);
        JsonObject art = new JsonObject();
        art.addProperty("preferred", this.art);
        art.addProperty("smart", smartArt);
        JsonArray choices = new JsonArray();
        for (Map.Entry<String, String> e : ART.entrySet()) {
            JsonObject c = new JsonObject();
            c.addProperty("value", e.getKey());
            c.addProperty("label", e.getValue());
            choices.add(c);
        }
        art.add("choices", choices);
        o.add("art", art);
        JsonObject lang = new JsonObject();
        lang.addProperty("value", imageLanguage);
        JsonArray langs = new JsonArray();
        for (Map.Entry<String, String> e : languageNames.entrySet()) {
            JsonObject c = new JsonObject();
            c.addProperty("code", e.getKey());
            c.addProperty("name", e.getValue());
            langs.add(c);
        }
        lang.add("choices", langs);
        o.add("imageLanguage", lang);
        o.addProperty("autoAiDecks", autoAiDecks);
        o.addProperty("recordReplays", recordReplays);
        return o;
    }
}
