package forgeadapter.web;

import java.util.Set;

/**
 * What the card list (DeckEditing.cardList) says of each card for the client's search
 *, and the parts of working it out that need no Forge objects.
 */
final class CardQuery {
    private CardQuery() { }

    /**
     * A card's facts for matching. colors and identity are letters from WUBRG, "" for colourless.
     * power, toughness and loyalty are null when the card has none, and a "*" counts as 0.
     * keywords: the keyword names of its faces, lower case ("flying", "protection from red").
     * sets: Forge's edition codes of every printing; rarities: Forge's CardRarity names of every printing.
     */
    record Facts(String name, String typeLine, String text, String colors, String identity, int mv, String group,
                 Integer power, Integer toughness, Integer loyalty, Set<String> keywords, Set<String> sets, Set<String> rarities) { }

    /** A printed power, toughness or loyalty as a number: "3" is 3, "*" and "1+*" count their number part, "" or null is none. */
    static Integer stat(String s) {
        if (s == null || s.isBlank()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^[+-]?\\d+").matcher(s.trim());
        return m.find() ? Integer.parseInt(m.group()) : 0;
    }

    /**
     * Whether a card is one of Alchemy's rebalanced cards: Forge lists it in a set's rebalanced
     * section (PaperCard.isRebalanced), or, for those Forge puts in no set (its UNKNOWN set), its
     * name is "A-" and the name of another card Forge has ("A-Alrund's Epiphany").
     */
    static boolean rebalanced(String name, boolean forgeSays, java.util.function.Predicate<String> hasCard) {
        if (forgeSays) return true;
        return name != null && name.startsWith("A-") && name.length() > 2 && hasCard.test(name.substring(2));
    }
}
