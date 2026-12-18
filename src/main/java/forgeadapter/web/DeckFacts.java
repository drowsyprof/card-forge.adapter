package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.item.PaperCard;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A deck's facts as Forge has them: its kind, its Forge tags, Forge's own checks against its deck
 * rules and formats, and what its cards are (CardFacts). The deck list's `legal` is where Forge's
 * checks pass; an app that has rules of its own reads the facts (the deckFacts event) and applies them.
 */
final class DeckFacts {
    private DeckFacts() { }

    /** The codes Forge checks a deck against: each kind's own deck rules, then DeckFormats' formats. */
    static final List<String> FORGE_CHECKS;
    static {
        List<String> c = new ArrayList<>(List.of("constructed", "commander"));
        for (DeckFormats.Format f : DeckFormats.ALL) c.add(f.code());
        FORGE_CHECKS = List.copyOf(c);
    }

    /**
     * A deck's facts: its kind and folder's kind, its Forge `tags`, `checked` (FORGE_CHECKS) and
     * `forge` (Forge's problem by code, for those it fails), its Commander and Main cards by name with
     * counts, and `facts`, each of those cards' CardFacts with its colour identity. `hash` tells one
     * version of a deck from another.
     * @param folder the kind of the folder the deck is in (DeckFiles), or null
     */
    static JsonObject facts(String id, Deck d, String kind, String folder) {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind);
        if (folder != null) o.addProperty("folder", folder);
        o.add("tags", DeckCatalog.tagsJson(d));
        // Codes Forge checked, and its problems with the deck: a message may leave out nulls, so a pass is a code with no problem.
        JsonObject checks = new JsonObject();
        JsonArray checked = new JsonArray();
        for (String code : FORGE_CHECKS) {
            checked.add(code);
            String p = forgeProblem(code, d);
            if (p != null) checks.addProperty(code, p.trim());
        }
        o.add("checked", checked);
        o.add("forge", checks);
        JsonObject cards = new JsonObject(), facts = new JsonObject();
        for (String s : List.of("Commander", "Main")) {
            forge.deck.DeckSection section = forge.deck.DeckSection.valueOf(s);
            JsonArray list = new JsonArray();
            Map<String, Integer> byName = new java.util.LinkedHashMap<>();
            if (d.has(section)) for (var e : d.get(section)) {
                byName.merge(e.getKey().getName(), e.getValue(), Integer::sum);
                if (!facts.has(e.getKey().getName())) facts.add(e.getKey().getName(), cardFacts(e.getKey()));
            }
            for (var e : byName.entrySet()) {
                JsonObject c = new JsonObject();
                c.addProperty("name", e.getKey());
                c.addProperty("count", e.getValue());
                list.add(c);
            }
            cards.add(s, list);
        }
        o.add("cards", cards);
        o.add("facts", facts);
        o.addProperty("hash", Integer.toHexString(o.toString().hashCode()));
        o.addProperty("id", id);
        return o;
    }

    /** CardFacts of a card, with its colour identity, worked out once per card name (they read every printing). */
    private static final Map<String, JsonObject> CARD_FACTS = new java.util.concurrent.ConcurrentHashMap<>();

    static JsonObject cardFacts(PaperCard c) {
        return CARD_FACTS.computeIfAbsent(c.getName(), n -> {
            JsonObject f = CardFacts.of(c);
            f.addProperty("identity", DeckEditing.letters(c.getRules().getColorIdentity()));
            return f;
        });
    }

    /**
     * Forge's problem with a deck under one of FORGE_CHECKS, or null. "constructed": Forge's
     * Constructed deck rules; "commander": Commander's deck rules and card pool; a DeckFormats code:
     * its GameType's deck rules and card pool, or Constructed's and its GameFormat's card pool.
     */
    static String forgeProblem(String code, Deck d) {
        try {
            if (code.equals("constructed")) return forge.deck.DeckFormat.Constructed.getDeckConformanceProblem(d);
            if (code.equals("commander")) return DeckCatalog.deckRulesProblem(forge.game.GameType.Commander.getDeckFormat(), "Commander", d);
            DeckFormats.Format f = DeckFormats.of(code);
            if (f == null) throw new IllegalArgumentException("Not one of Forge's checks: " + code);
            return DeckCatalog.problem(f, d);
        } catch (RuntimeException e) {
            return "Forge couldn't check it: " + e.getMessage();
        }
    }

    /**
     * The formats a deck is legal in by its facts: "constructed" when it is of that kind and meets
     * Constructed's deck rules, then each of DeckFormats' formats of its kind whose check it passes.
     */
    static List<String> legal(JsonObject facts) {
        String kind = facts.get("kind").getAsString();
        JsonObject checks = facts.getAsJsonObject("forge");
        List<String> checked = new ArrayList<>();
        for (var e : facts.getAsJsonArray("checked")) checked.add(e.getAsString());
        java.util.function.Predicate<String> passes = code -> checked.contains(code) && (!checks.has(code) || checks.get(code).isJsonNull());
        List<String> legal = new ArrayList<>();
        if (kind.equals("constructed") && passes.test("constructed")) legal.add("constructed");
        for (DeckFormats.Format f : DeckFormats.ALL) if (f.kind().equals(kind) && passes.test(f.code())) legal.add(f.code());
        return List.copyOf(legal);
    }

    /** The formats a deck is for by its facts: its folder's kind, else its own. */
    static List<String> formats(JsonObject facts) {
        return List.of(facts.has("folder") ? facts.get("folder").getAsString() : facts.get("kind").getAsString());
    }
}
