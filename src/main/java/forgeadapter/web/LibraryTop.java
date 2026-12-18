package forgeadapter.web;

import java.util.List;
import java.util.function.Predicate;

/**
 * The library cards a seat is sent (adapter-protocol.md, Player): the top card, when the seat may see it.
 * Realmwalker, Future Sight, Courser of Kruphix and the like let a player look at or play the top
 * card; Forge says who may see it (CardView.canBeShownTo, through mayView), and its own client shows
 * that card when the library is opened. The rest of a library stays a count, whoever may see it, so
 * a view that sees every card (a game record, a watcher) isn't sent whole libraries.
 */
final class LibraryTop {
    private LibraryTop() { }

    /** The top of the library, first in Forge's order, if the viewer may see it; else nothing. */
    static <T> List<T> shown(Iterable<T> library, Predicate<T> mayView) {
        if (library == null) return List.of();
        var cards = library.iterator();
        if (!cards.hasNext()) return List.of();
        T top = cards.next();
        return mayView.test(top) ? List.of(top) : List.of();
    }
}
