package forgeadapter.web;

/**
 * The URLs of an Adventure duel's pictures (/adventure/art). The browser caches each one, so a URL
 * must name one picture for good: it carries the duel number and the run of the host, because the
 * duel number starts again at 1 each time Adventure starts and the browser's cache outlives the run.
 */
public final class DuelPictureUrls {
    private final String run;

    public DuelPictureUrls(String run) { this.run = run; }

    /** For this run of the host: its start time. */
    public static DuelPictureUrls forThisRun() { return new DuelPictureUrls(Long.toString(System.currentTimeMillis(), 36)); }

    public String url(int duel, String name) { return "/adventure/art?run=" + run + "&duel=" + duel + "&name=" + name; }
}
