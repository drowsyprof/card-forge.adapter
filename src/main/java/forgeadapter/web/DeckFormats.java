package forgeadapter.web;

import java.util.List;

/**
 * Forge's formats a deck can be legal in, beyond its kind (constructed or commander), and how the
 * adapter plays each: the Forge GameType and the GameFormat whose card pool Forge checks. Each has a
 * code: the deck list's `legal`, a picker's `filter` and a start's `mode` use it. No Forge objects:
 * Forge's names are strings here.
 */
final class DeckFormats {
    private DeckFormats() { }

    /**
     * @param kind       the decks' kind: "commander" or "constructed" (DeckCatalog.formatOf)
     * @param gameType   the Forge GameType the game is played as, or null for plain Constructed
     * @param gameFormat the Forge GameFormat whose card pool the deck must keep to, or null
     */
    record Format(String code, String name, String kind, String gameType, String gameFormat) { }

    /** Forge's formats. */
    static final List<Format> ALL = List.of(
        new Format("brawl", "Brawl", "commander", "Brawl", null),
        new Format("oathbreaker", "Oathbreaker", "commander", "Oathbreaker", null),
        new Format("tinyleaders", "Tiny Leaders", "commander", "TinyLeaders", null),
        // Forge's Duel Commander GameType: its deck rules and ban list (DeckFormat.DuelCommander), 20 life, no
        // commander damage, and its rule for two commanders. Its GameFormat (res/formats/Casual) is the deck editor's card pool.
        new Format("duelcommander", "Duel Commander", "commander", "DuelCommander", "Duel Commander"),
        // Commander with a card pool of Forge's (res/formats/Casual): played as Commander.
        new Format("predh", "PreDH", "commander", "Commander", "PreDH"),
        new Format("standard", "Standard", "constructed", null, "Standard"),
        new Format("pioneer", "Pioneer", "constructed", null, "Pioneer"),
        new Format("historic", "Historic", "constructed", null, "Historic"),
        new Format("modern", "Modern", "constructed", null, "Modern"),
        new Format("premodern", "Premodern", "constructed", null, "Premodern"),
        new Format("legacy", "Legacy", "constructed", null, "Legacy"),
        new Format("vintage", "Vintage", "constructed", null, "Vintage"),
        new Format("pauper", "Pauper", "constructed", null, "Pauper"));

    /** The format with this code, or null. */
    static Format of(String code) {
        for (Format f : ALL) if (f.code().equals(code)) return f;
        return null;
    }
}
