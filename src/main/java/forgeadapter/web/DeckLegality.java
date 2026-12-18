package forgeadapter.web;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Forge's "enforce deck legality" preference (FPref.ENFORCE_DECK_LEGALITY) for the match being
 * started. Forge's own sideboarding between games (PlayerControllerHuman.sideboard) asks again
 * while the main deck is under its minimum or the sideboard over 15 cards, when that preference is
 * on. A match with no deck rules (Open, or a game started with illegal decks allowed) shouldn't
 * be held to them, so the host turns the preference off for such a match, in memory only (never
 * saved to Forge's preferences file), and puts back the player's own setting for any other match.
 */
final class DeckLegality {
    private final BooleanSupplier read;
    private final Consumer<Boolean> write;
    /** The player's own setting, read before the host first changed it; null until then. */
    private Boolean own;

    DeckLegality(BooleanSupplier read, Consumer<Boolean> write) {
        this.read = read;
        this.write = write;
    }

    /** Sets the preference for a match starting now: off when it has no deck rules, else the player's own. */
    synchronized void forMatch(boolean noDeckRules) {
        if (own == null) own = read.getAsBoolean();
        write.accept(noDeckRules ? false : own);
    }
}
