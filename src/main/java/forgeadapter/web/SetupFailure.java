package forgeadapter.web;

import java.util.function.Consumer;

/**
 * A game that fails as Forge starts it. The host tells every page `started` and then starts the match
 * on Forge's UI thread, which only logs what goes wrong there (HeadlessGui.wrap): without this, a
 * failure (a card Forge doesn't have, a seat Forge refuses) left every page waiting on a game that
 * never came. guard runs the start and hands a failure to report, which tells the pages.
 */
final class SetupFailure {
    private SetupFailure() { }

    /** Runs start; a failure is logged and its message goes to report. */
    static void guard(Runnable start, Consumer<String> report) {
        try {
            start.run();
        } catch (RuntimeException e) {
            System.err.println("Could not start the game:");
            e.printStackTrace();
            report.accept(message(e));
        }
    }

    /** What the page shows: the failure's message, or its kind when it has none. */
    static String message(Throwable e) {
        String m = e.getMessage();
        return "Could not start the game: " + (m == null || m.isBlank() ? e.getClass().getSimpleName() : m);
    }
}
