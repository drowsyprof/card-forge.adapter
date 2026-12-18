package forge.gui.download;

/**
 * The app bridge to Forge's package-private ScryfallSetSync, which fills CdnUuidCache for one
 * set with a Scryfall search. Forge's own "download images for these cards" job calls it the same way.
 */
public final class HostSetSync {
    private HostSetSync() { }

    /** Fetches every print of a set (Scryfall code) into CdnUuidCache. True if anything was found. */
    public static boolean sync(String scryfallCode) throws java.io.UnsupportedEncodingException {
        return ScryfallSetSync.sync(scryfallCode);
    }
}
