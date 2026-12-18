package forgeadapter.web;

import forge.ImageKeys;
import forge.StaticData;
import forge.card.CardEdition;
import forge.gui.download.CdnUuidCache;
import forge.gui.download.HostSetSync;
import forge.gui.download.ScryfallBulkDataSync;
import forge.item.IPaperCard;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgeConstants;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.util.ImageFetcher;
import forge.util.ImageUtil;
import forge.util.ScryfallRateLimiter;
import forge.util.TextUtil;
import forge.gui.interfaces.IGuiBase;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Card images for the client, by Forge image key ("c:Name|SET|art", "t:token|SET|number"), and
 * booster pack pictures ("b:KTK_1.jpg", PackImages).
 *
 * <p>Images live in Forge's own image cache (pics/cards and pics/tokens in Forge's cache folder,
 * shared with every Forge install), with Forge's file names. One missing there is fetched by
 * Forge's own ImageFetcher, as Forge's apps fetch it: Forge picks the URLs in its order (Scryfall's
 * image server through CdnUuidCache, then Scryfall's API, paced by ScryfallRateLimiter) and the
 * file, and follows Forge's preferences (online image fetching, download language). Forge leaves
 * the download itself to each of its apps; ours follows Forge's mobile app (ForgeImageFiles).
 * Like Forge's, the fetcher tries an image once per session (ImageFetcher's static `fetching` set).
 *
 * <p>Before asking Forge, the host fills Forge's CdnUuidCache: one Scryfall bulk-data download on
 * first start (ScryfallBulkDataSync, as Forge offers on its first run) and one Scryfall search
 * per set newer than that (ScryfallSetSync, as Forge's Download Card Images job does), so Forge's
 * fetcher finds image-server addresses instead of falling back to the API.
 */
final class CardImages {
    /** What Forge's fetcher did with a request: a file, nothing found, a failed download, or no fetch at all. */
    private record Outcome(Path file, boolean notFound) {
        static final Outcome DECLINED = new Outcome(null, false);
    }

    private final IGuiBase gui;
    private final Fetcher fetcher = new Fetcher();
    /** Images Scryfall doesn't have; not asked for again this session. */
    private final Set<String> missing = ConcurrentHashMap.newKeySet();
    private final Map<String, CompletableFuture<Path>> running = new ConcurrentHashMap<>();
    private final Map<String, Object> setLocks = new ConcurrentHashMap<>();
    private final Set<String> setsTried = ConcurrentHashMap.newKeySet();
    private final ExecutorService downloads = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "Adapter-Images");
        t.setDaemon(true);
        return t;
    });
    private final HttpClient http = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();

    /** Done when CdnUuidCache has the bulk card index (or the download failed). Downloads wait for it. */
    private final CompletableFuture<Void> index = new CompletableFuture<>();

    CardImages(IGuiBase gui) {
        this.gui = gui;
        Thread t = new Thread(this::loadIndex, "Adapter-CardIndex");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Downloads Scryfall's card index once (default_cards, English, about 75 MB), when no set's
     * addresses are cached yet: Forge's own first-run test (CdnUuidCache.shouldPromptForBulkSync,
     * which the mobile app asks with). Forge's prompt marker is written either way, as its prompt does.
     */
    private void loadIndex() {
        try {
            if (CdnUuidCache.hasAnyCachedSets()) return;
            System.out.println("Downloading Scryfall's card index for card images (about 75 MB, first start only)...");
            long t0 = System.currentTimeMillis();
            int sets = ScryfallBulkDataSync.sync(ScryfallBulkDataSync.BULK_TYPE_DEFAULT_CARDS, Set.of("en"), null, () -> false);
            CdnUuidCache.markBulkSyncPromptAnswered();
            if (sets > 0) {
                System.out.println("Card index ready: " + sets + " sets in " + (System.currentTimeMillis() - t0) / 1000 + " s.");
            } else {
                System.out.println("Couldn't download Scryfall's card index; looking up sets one at a time instead.");
            }
        } catch (Exception e) {
            System.out.println("Couldn't download Scryfall's card index: " + e.getMessage());
        } finally {
            index.complete(null);
        }
    }

    /** The image file for a key, downloading it first if needed. Completes with null when there's none. */
    CompletableFuture<Path> get(String key, boolean crop) {
        String id = key + (crop ? "#crop" : "");
        if (missing.contains(id)) return CompletableFuture.completedFuture(null);
        // Adventure's host serves the page before Forge has loaded its cards: no image yet, and not
        // remembered as missing.
        if (!WhileLoading.cardsLoaded()) return CompletableFuture.completedFuture(null);
        Target t = target(key, crop);
        if (t == null) return CompletableFuture.completedFuture(null);
        if (t.desktopFile != null && Files.isRegularFile(t.desktopFile)) return CompletableFuture.completedFuture(t.desktopFile);
        if (Files.isRegularFile(t.file)) return CompletableFuture.completedFuture(t.file);
        // One fetch per image, however many requests ask for it.
        CompletableFuture<Path> f = running.computeIfAbsent(id, k -> CompletableFuture.supplyAsync(() -> {
            Outcome o = fetch(key, t, crop);
            if (o.notFound()) missing.add(id);
            return o.file();
        }, downloads));
        f.whenComplete((p, e) -> running.remove(id, f));
        return f;
    }


    /** A card name as a file name on any system: without the characters Windows doesn't allow. */
    static String imageFileName(String name) {
        return name.replaceAll("[<>:\"/\\\\|?*]", "");
    }

    /** card is null for tokens. desktopFile is the name Forge's desktop app saves full cards under, or null. */
    private record Target(Path file, Path desktopFile, PaperCard card, String face) { }

    /** Where Forge saves the image for this key (see ImageFetcher.fetchImage). */
    private Target target(String key, boolean crop) {
        if (key == null || key.length() < 3) return null;
        if (key.startsWith(ImageKeys.CARD_PREFIX)) {
            PaperCard pc = ImageUtil.getPaperCardFromImageKey(key);
            if (pc == null) return null;
            boolean back = key.endsWith(ImageKeys.BACKFACE_POSTFIX);
            String name = back ? pc.getCardAltImageKey() : pc.getCardImageKey();
            if (crop) name = TextUtil.fastReplace(name, ".full", ".artcrop");
            Path file = Path.of(ForgeConstants.CACHE_CARD_PICS_DIR, name + ".jpg");
            // Forge's desktop app saves full cards as ".fullborder.jpg"; use one it already has.
            Path desktop = crop ? null : Path.of(ForgeConstants.CACHE_CARD_PICS_DIR, TextUtil.fastReplace(name, ".full", ".fullborder") + ".jpg");
            return new Target(file, desktop, pc, back ? "back" : "");
        }
        if (key.startsWith(ImageKeys.TOKEN_PREFIX)) {
            String k = key;
            String face = "";
            if (k.endsWith(ImageKeys.BACKFACE_POSTFIX)) { face = "back"; k = k.substring(0, k.length() - ImageKeys.BACKFACE_POSTFIX.length()); }
            String[] parts = k.substring(2).split("\\|");
            if (parts.length < 2) return null; // hidden, morph and the like: the client draws those
            StringBuilder sb = new StringBuilder(parts[1]).append('/');
            if (parts.length > 2) sb.append(parts[2]).append('_');
            sb.append(parts[0]);
            if (parts.length <= 2 && !face.isEmpty()) sb.append('_').append(face);
            return new Target(Path.of(ForgeConstants.CACHE_TOKEN_PICS_DIR, sb + ".jpg"), null, null, face);
        }
        // A booster pack's picture ("b:KTK_1.jpg"), one of Forge's list (PackImages); Forge's
        // fetcher saves it under that name in pics/boosters.
        if (key.startsWith(ImageKeys.BOOSTER_PREFIX) && PackImages.listed(key)) {
            return new Target(Path.of(ForgeConstants.CACHE_BOOSTER_PICS_DIR, key.substring(ImageKeys.BOOSTER_PREFIX.length())), null, null, "");
        }
        return null;
    }

    // ---------- Fetching through Forge ----------

    /**
     * Asks Forge's fetcher for the image, on Forge's UI thread as it requires, with Forge's art
     * format set to what was asked for (full card or art crop) for the length of the call.
     */
    private Outcome fetch(String key, Target t, boolean crop) {
        if (t.card != null) {
            try { index.get(5, TimeUnit.MINUTES); } catch (Exception e) { /* go on without it */ }
            String code = scryfallCode(t.card);
            if (code != null && !IPaperCard.NO_COLLECTOR_NUMBER.equals(t.card.getCollectorNumber())) syncSet(code);
        }
        CompletableFuture<Outcome> done = new CompletableFuture<>();
        gui.invokeInEdtLater(() -> {
            var prefs = FModel.getPreferences();
            String format = prefs.getPref(FPref.UI_CARD_ART_FORMAT);
            prefs.setPref(FPref.UI_CARD_ART_FORMAT, crop ? "Crop" : "Full");
            fetcher.asking = done;
            try {
                fetcher.fetchImage(key, () -> { });
            } catch (RuntimeException e) {
                System.err.println("Forge's image fetcher failed for " + key + ": " + e);
            } finally {
                prefs.setPref(FPref.UI_CARD_ART_FORMAT, format);
                // Forge started no download: images off in its preferences, a custom card, no
                // collector number, already tried this session, or Scryfall's cooldown.
                if (fetcher.asking == done) { fetcher.asking = null; done.complete(Outcome.DECLINED); }
            }
        });
        try {
            Outcome o = done.get(3, TimeUnit.MINUTES);
            // Another of Forge's fetchers may have saved it meanwhile.
            if (o.file() == null && t.desktopFile != null && Files.isRegularFile(t.desktopFile)) return new Outcome(t.desktopFile, false);
            if (o.file() == null && Files.isRegularFile(t.file)) return new Outcome(t.file, false);
            return o;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.DECLINED;
        } catch (Exception e) {
            return Outcome.DECLINED;
        }
    }

    private static String scryfallCode(PaperCard pc) {
        CardEdition ed = StaticData.instance().getEditions().get(pc.getEdition());
        String code = ed == null ? null : ed.getScryfallCode();
        return code == null || code.isBlank() ? null : code.toLowerCase(Locale.ROOT);
    }

    /** Fills CdnUuidCache for a set once: one Scryfall search, a page per 175 cards. */
    private void syncSet(String code) {
        if (CdnUuidCache.isSetCached(code) || setsTried.contains(code)) return;
        synchronized (setLocks.computeIfAbsent(code, c -> new Object())) {
            if (CdnUuidCache.isSetCached(code) || setsTried.contains(code)) return;
            try {
                boolean found = HostSetSync.sync(code);
                // A set Scryfall doesn't know isn't asked about again; a rate-limited one is.
                if (found || !ScryfallRateLimiter.isCoolingDown()) setsTried.add(code);
            } catch (Exception e) { /* Forge's fetcher falls back to Scryfall's API */ }
        }
    }

    /**
     * Forge's ImageFetcher with the host's download task. fetchImage runs on Forge's UI thread and
     * asks for the task (getDownloadTask) before it returns, so `asking` hands the task the request
     * it belongs to.
     */
    private final class Fetcher extends ImageFetcher {
        /** The request fetchImage is working on; touched only on Forge's UI thread. */
        CompletableFuture<Outcome> asking;

        @Override protected Runnable getDownloadTask(String[] urls, String destPath, Runnable notifyObservers) {
            CompletableFuture<Outcome> request = asking;
            asking = null;
            return () -> {
                Outcome o = Outcome.DECLINED;
                try {
                    o = download(urls, destPath);
                } finally {
                    if (request != null) request.complete(o);
                    gui.invokeInEdtLater(notifyObservers);
                }
            };
        }
    }

    /** Tries Forge's URLs in order and keeps the first image (LibGDXDownloadTask, see ForgeImageFiles). */
    private Outcome download(String[] urls, String destPath) {
        boolean failed = false;
        for (String url : urls) {
            if (!ForgeImageFiles.tried(url)) continue;
            if (ScryfallRateLimiter.shouldSkip(url)) { failed = true; continue; }
            ScryfallRateLimiter.acquire(url);
            Path dest = Path.of(ForgeImageFiles.destFor(url, destPath));
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url.replace(" ", "%20")))
                    .header("User-Agent", gui.getUserAgent()).header("Accept", "*/*")
                    .timeout(Duration.ofSeconds(30)).build();
                HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
                ScryfallRateLimiter.noteIfRateLimited(res.statusCode(), url, res.headers().firstValue("Retry-After").orElse(null));
                if (res.statusCode() != 200) {
                    res.body().close();
                    if (res.statusCode() != 404) failed = true;
                    continue;
                }
                Files.createDirectories(dest.getParent());
                Path tmp = dest.resolveSibling(dest.getFileName() + "." + Thread.currentThread().getId() + ".tmp");
                try (InputStream in = res.body()) { Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING); }
                // Never leave an empty file: it would count as downloaded and never be fetched again.
                if (Files.size(tmp) == 0) { Files.delete(tmp); failed = true; continue; }
                Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return new Outcome(dest, false);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Outcome.DECLINED;
            } catch (Exception e) {
                failed = true;
            }
        }
        return new Outcome(null, !failed);
    }
}
