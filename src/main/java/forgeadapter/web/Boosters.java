package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.StaticData;
import forge.card.CardEdition;
import forge.card.CardRules;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.game.player.RegisteredPlayer;
import forge.item.IPaperCard;
import forge.item.PaperCard;
import forge.item.generation.BoosterGenerator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Forge's boosters, for an app: the sets Forge opens draft boosters for (boosterSets), and boosters
 * opened as Forge's Booster Draft opens them (openBoosters: CardEdition's "Draft" template).
 */
final class Boosters {
    private Boosters() { }

    /**
     * The sets Forge opens draft boosters for, newest first: `{ code, name, date, type, icon, pack }`.
     * icon is the set's Scryfall code, for its symbol; pack the /img URL of its booster's picture,
     * where Forge has one (PackImages).
     */
    static JsonObject setsJson() {
        List<CardEdition> sets = new ArrayList<>();
        for (CardEdition e : StaticData.instance().getEditions()) if (e.hasBoosterTemplate()) sets.add(e);
        sets.sort(Comparator.comparing(CardEdition::getDate, Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(CardEdition::getName));
        JsonArray a = new JsonArray();
        for (CardEdition e : sets) {
            JsonObject o = new JsonObject();
            o.addProperty("code", e.getCode());
            o.addProperty("name", e.getName());
            if (e.getDate() != null) o.addProperty("date", new java.text.SimpleDateFormat("yyyy-MM-dd").format(e.getDate()));
            o.addProperty("type", e.getType().name());
            String icon = e.getScryfallCode();
            if (icon != null && !icon.isBlank()) o.addProperty("icon", icon.toLowerCase(java.util.Locale.ROOT));
            String pack = PackImages.forSet(e.getCode());
            if (pack != null) o.addProperty("pack", pack);
            a.add(o);
        }
        JsonObject m = new JsonObject();
        m.addProperty("type", "boosterSets");
        m.add("sets", a);
        return m;
    }

    /** A set Forge opens draft boosters for. */
    static CardEdition edition(String code) {
        CardEdition e = code == null ? null : StaticData.instance().getEditions().get(code);
        if (e == null || !e.hasBoosterTemplate()) throw new IllegalArgumentException("Forge has no boosters for " + code + ".");
        return e;
    }

    /** One draft booster of the set, as Forge opens it. */
    static List<PaperCard> open(CardEdition e) {
        return new ArrayList<>(BoosterGenerator.getBoosterPack(e.getBoosterTemplate("Draft")));
    }

    /** Several boosters of the set, one after another, as one pile of cards. */
    static List<PaperCard> open(CardEdition e, int packs) {
        List<PaperCard> cards = new ArrayList<>();
        for (int i = 0; i < packs; i++) cards.addAll(open(e));
        return cards;
    }

    /**
     * openBoosters: `count` draft boosters of `set`, as Forge opens them, one after another as one list
     * of cards (cardsJson). The answer echoes the request's `ref`.
     */
    static JsonObject boosters(JsonObject m) {
        JsonObject out = new JsonObject();
        if (m.has("ref")) out.add("ref", m.get("ref"));
        try {
            CardEdition e = edition(m.has("set") && m.get("set").isJsonPrimitive() ? m.get("set").getAsString() : null);
            int count = m.has("count") && m.get("count").isJsonPrimitive() ? m.get("count").getAsInt() : 1;
            if (count < 1 || count > 24) throw new IllegalArgumentException("Open 1 to 24 boosters.");
            out.addProperty("type", "boosters");
            out.addProperty("set", e.getCode());
            out.addProperty("setName", e.getName());
            out.add("cards", cardsJson(open(e, count)));
        } catch (IllegalArgumentException ex) {
            out.addProperty("type", "error");
            out.addProperty("code", "setupFailed");
            out.addProperty("message", ex.getMessage());
        }
        return out;
    }

    /** Cards for the client (DeckEditing.card), each with its index in the pack (`i`). */
    static JsonArray cardsJson(List<PaperCard> cards) {
        JsonArray a = new JsonArray();
        for (int i = 0; i < cards.size(); i++) {
            JsonObject c = DeckEditing.card(cards.get(i), null);
            c.addProperty("i", i);
            a.add(c);
        }
        return a;
    }
}
