package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.item.PaperCard;
import forge.item.PaperToken;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Token printings and pictures, from Forge's token database (TokenDb): the tokens a deck makes and a
 * token's printings. Forge gives every token of a kind one printing per game (TokenInfo.getProtoType).
 */
final class TokenImages {
    private TokenImages() { }

    private static forge.token.TokenDb tokens() { return forge.StaticData.instance().getAllTokens(); }

    /** The scripts of the tokens a deck's cards make (Forge's CardRules.getTokens). */
    static Set<String> scriptsOf(forge.deck.Deck d) {
        Set<String> out = new LinkedHashSet<>();
        for (var section : d) for (var e : section.getValue()) {
            PaperCard c = e.getKey();
            if (c.getRules() != null) out.addAll(c.getRules().getTokens());
        }
        out.removeIf(s -> tokens().getToken(s) == null);
        return out;
    }

    /** The image key of a token's default printing, or null. */
    static String imageKey(String script) {
        PaperToken t = tokens().getToken(script);
        return t == null ? null : t.getImageKey(0);
    }
    /** A token's name for the deck editor ("Zombie"). */
    static String name(String script) {
        PaperToken t = tokens().getToken(script);
        if (t == null) return script;
        String n = t.getName();
        return n.endsWith(" Token") ? n.substring(0, n.length() - " Token".length()) : n;
    }

    /** Every printing of a token, newest set first: set, collector number, image key, set name and release date. */
    static JsonArray printings(String script) {
        List<forge.card.CardEdition> eds = new ArrayList<>();
        for (forge.card.CardEdition e : forge.StaticData.instance().getEditions()) if (e.getTokens().containsKey(script)) eds.add(e);
        eds.sort(java.util.Comparator.comparing((forge.card.CardEdition e) -> e.getDate() == null ? new java.util.Date(0) : e.getDate()).reversed()
            .thenComparing(forge.card.CardEdition::getCode));
        JsonArray out = new JsonArray();
        for (forge.card.CardEdition e : eds) {
            int n = e.getTokens().get(script).size();
            Set<String> seen = new java.util.HashSet<>();
            for (int i = 1; i <= n; i++) {
                PaperToken t = tokens().getToken(script, e.getCode(), i);
                if (t == null || !seen.add(t.getCollectorNumber())) continue;
                JsonObject o = new JsonObject();
                o.addProperty("set", e.getCode());
                o.addProperty("number", t.getCollectorNumber());
                o.addProperty("img", t.getImageKey(0));
                o.addProperty("setName", e.getName());
                if (e.getDate() != null) o.addProperty("released", new java.text.SimpleDateFormat("yyyy-MM-dd").format(e.getDate()));
                out.add(o);
            }
        }
        return out;
    }

    /** A deck's tokens for the deck editor: each token's script, name and its default printing's picture. */
    static JsonArray deckTokens(forge.deck.Deck d) {
        JsonArray out = new JsonArray();
        for (String script : scriptsOf(d)) {
            JsonObject o = new JsonObject();
            o.addProperty("script", script);
            o.addProperty("name", name(script));
            String img = imageKey(script);
            if (img != null) o.addProperty("img", img);
            out.add(o);
        }
        return out;
    }
}
