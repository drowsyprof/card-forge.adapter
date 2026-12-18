package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Locale;

/**
 * A card's facts in Forge's words, for an app's own deck rules: its types, the keywords and abilities
 * commander rules name, Forge's Commander card legality, and every printing's set, rarity and whether
 * the set is online-only (CardEdition.Type.ONLINE). The card list (DeckEditing.cardList) gives each
 * card's as `f`, and a deck's facts each of its cards'. What they decide is the app's.
 */
final class CardFacts {
    private CardFacts() { }

    /**
     * A card's facts, true ones only: creatureTypes (a creature card's printed creature types); creature
     * (a face can be one), land, legendary, basic, equipment (a face is Equipment), reconfigure,
     * background, partner, partnerWith (the name it names), chooseBackground, anyNumber (a deck may have
     * any number of it), conspiracy, ante (its text mentions ante), legalInCommander (Forge's Commander
     * card legality: DeckFormat.Commander.isLegalCard); and printings, [set code, rarity (Forge's short
     * name: L, C, U, R, M, S), 1 when the set is online-only], each set and rarity once.
     */
    static JsonObject of(forge.item.PaperCard pc) {
        forge.card.CardRules r = pc.getRules();
        forge.card.CardType type = r.getType();
        var editions = forge.StaticData.instance().getEditions();
        JsonArray printings = new JsonArray();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (forge.item.PaperCard p : forge.StaticData.instance().getCommonCards().getAllCards(pc.getName())) {
            forge.card.CardEdition ed = editions.get(p.getEdition());
            if (ed == null || p.getRarity() == null) continue;
            String rarity = p.getRarity().toString();
            if (!seen.add(ed.getCode() + "|" + rarity)) continue;
            JsonArray x = new JsonArray();
            x.add(ed.getCode());
            x.add(rarity);
            x.add(ed.getType() == forge.card.CardEdition.Type.ONLINE ? 1 : 0);
            printings.add(x);
        }
        boolean equipment = false;
        for (forge.card.ICardFace face : r.getAllFaces()) if (face != null && face.getType().hasSubtype("Equipment")) equipment = true;
        String oracle = r.getOracleText() == null ? "" : r.getOracleText();
        JsonObject o = new JsonObject();
        if (type.isCreature()) {
            JsonArray types = new JsonArray();
            for (String t : new java.util.TreeSet<>(type.getCreatureTypes())) types.add(t);
            o.add("creatureTypes", types);
        }
        flag(o, "creature", r.canBeCreature());
        flag(o, "land", type.isLand());
        flag(o, "legendary", type.isLegendary());
        flag(o, "basic", type.isBasicLand());
        flag(o, "equipment", equipment);
        flag(o, "reconfigure", r.hasStartOfKeyword("Reconfigure"));
        flag(o, "background", r.canBeBackground());
        flag(o, "partner", r.hasKeyword("Partner"));
        if (r.getPartnerWith() != null && !r.getPartnerWith().isEmpty()) o.addProperty("partnerWith", r.getPartnerWith());
        flag(o, "chooseBackground", r.hasKeyword("Choose a Background"));
        flag(o, "anyNumber", oracle.contains("A deck can have any number of cards named"));
        flag(o, "conspiracy", type.isConspiracy());
        flag(o, "ante", oracle.toLowerCase(Locale.ROOT).matches("(?s).*\\bante\\b.*"));
        flag(o, "legalInCommander", forge.deck.DeckFormat.Commander.isLegalCard(pc));
        o.add("printings", printings);
        return o;
    }

    private static void flag(JsonObject o, String key, boolean on) { if (on) o.addProperty(key, true); }
}
