package forgeadapter.web;

import java.util.function.Supplier;

/**
 * Parts of a message that read Forge's loaded data. Adventure's host takes the page's hello while
 * Forge is still loading (Adventure loads Forge itself, after the host is listening), when Forge's
 * AI profiles and Vanguard avatars aren't there yet: such a part is left out rather than failing
 * the whole message.
 */
final class WhileLoading {
    private WhileLoading() { }

    /** The value, or null when Forge's data isn't loaded yet and reading it throws. */
    static <T> T orNone(Supplier<T> read) {
        try {
            return read.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Whether Forge's card database is loaded (forge.StaticData.instance(), set by FModel.initialize). */
    static boolean cardsLoaded() {
        return forge.StaticData.instance() != null;
    }
}
