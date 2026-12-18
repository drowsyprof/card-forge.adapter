package forgeadapter.web;

/**
 * Where Forge's own download task saves an image, and which of the URLs Forge's ImageFetcher
 * lists it actually tries. Forge's fetcher (forge.util.ImageFetcher) picks the URLs and the file;
 * each Forge app supplies the task that downloads them. CardImages' task follows Forge's mobile
 * one (forge-gui-mobile LibGDXImageFetcher.LibGDXDownloadTask, Forge 2.0.17 (ef8103c8f1)), so the files are
 * the ones Forge's own apps write and read.
 */
final class ForgeImageFiles {
    private ForgeImageFiles() { }

    /** Forge's own image server, which Forge no longer uses (ImageFetcher.disableHostedDownload). */
    static final String CARDFORGE = "https://downloads.cardforge.org";
    static final String SCRYFALL_API = "https://api.scryfall.com/cards/";
    static final String SCRYFALL_CDN = "https://cards.scryfall.io/";

    /** False for a URL Forge's task skips: its old image server (LibGDXDownloadTask.doFetch). */
    static boolean tried(String url) {
        return url != null && !url.startsWith(CARDFORGE);
    }

    /**
     * The file a downloaded image goes to. Forge's fetcher names the file ".full.jpg"; its task
     * saves a Scryfall image of a whole card as ".fullborder.jpg", since Scryfall's images have
     * the black border (LibGDXDownloadTask.doFetch). Art crops and tokens keep their names.
     * Forge's task also renames a Scryfall plane or phenomenon to ".fullborder"; the host doesn't
     * fetch those, so that rule is left out.
     */
    static String destFor(String url, String destPath) {
        boolean scryfall = url.startsWith(SCRYFALL_API) || url.startsWith(SCRYFALL_CDN);
        if (url.contains(".fullborder.") || scryfall) return destPath.replace(".full.", ".fullborder.");
        return destPath;
    }
}
