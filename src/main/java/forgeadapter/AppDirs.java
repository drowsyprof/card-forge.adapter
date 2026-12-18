package forgeadapter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Forge's install folder for this process. Forge keeps its data (preferences, decks, Adventure
 * saves) and its cache (card images) in its own folders, shared with every Forge install on the
 * machine, and we use those as they are: no forge.profile.properties, so Forge picks its defaults.
 *
 * <p>Forge also needs an install folder holding its res. The adapter makes one of links to Forge's
 * res (FORGE_RES), so Forge's own files are never changed.
 *
 * <p>Each process gets its own install folder (FORGE_ADAPTER_ASSETS_DIR, or one per process under
 * the adapter's cache folder), because building it replaces the old one.
 *
 * <p>An app that adds its own cards, editions or block data to Forge's res makes its own install
 * folder and names it in FORGE_ADAPTER_FORGE_INSTALL. That folder is used as it is: no mirror, no
 * links, nothing written.
 */
public final class AppDirs {
    public static final String APP_NAME = "Forge Adapter";

    /** What Forge sees as its install folder: res/ and nothing else. */
    public final Path assets;
    /** True for a ready install folder (FORGE_ADAPTER_FORGE_INSTALL), which prepare leaves alone. */
    public final boolean ready;

    private AppDirs(Path assets) {
        this(assets, false);
    }

    private AppDirs(Path assets, boolean ready) {
        this.assets = assets;
        this.ready = ready;
    }

    /** A ready install folder: one whose res already holds our files. */
    public static Path readyInstall() {
        String env = System.getenv("FORGE_ADAPTER_FORGE_INSTALL");
        return env == null || env.isBlank() ? null : Path.of(env);
    }

    /**
     * FORGE_ADAPTER_FORGE_INSTALL if set, else FORGE_ADAPTER_ASSETS_DIR, else a folder for this process
     * under the adapter's cache folder.
     */
    public static AppDirs forProcess() {
        Path install = readyInstall();
        if (install != null) return new AppDirs(install, true);
        String env = System.getenv("FORGE_ADAPTER_ASSETS_DIR");
        if (env != null && !env.isBlank()) return new AppDirs(Path.of(env));
        Path root = cacheRoot().resolve("forge-assets");
        removeStale(root);
        return new AppDirs(root.resolve(Long.toString(ProcessHandle.current().pid())));
    }

    /** The adapter's own cache folder for this platform. Only its install folders live there. */
    static Path cacheRoot() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home"));
        if (os.contains("mac")) return home.resolve("Library/Caches").resolve(APP_NAME);
        if (os.contains("win")) {
            String local = System.getenv().getOrDefault("LOCALAPPDATA", System.getenv().getOrDefault("APPDATA", home.toString()));
            return Path.of(local, APP_NAME, "Cache");
        }
        return Path.of(System.getenv().getOrDefault("XDG_CACHE_HOME", home.resolve(".cache").toString()), "forge-adapter");
    }

    /** Deletes the install folders of processes that have ended. */
    private static void removeStale(Path root) {
        if (!Files.isDirectory(root)) return;
        try (var dirs = Files.list(root)) {
            for (Path d : (Iterable<Path>) dirs::iterator) {
                long pid;
                try { pid = Long.parseLong(d.getFileName().toString()); } catch (NumberFormatException e) { continue; }
                if (ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) continue;
                try { deleteTree(d); } catch (IOException e) { /* in use or gone: try next time */ }
            }
        } catch (IOException e) { /* nothing to clean */ }
    }

    /** Builds the install folder: res/ of links to Forge's res folder. A ready install folder is only checked. */
    public void prepare(Path forgeRes) throws IOException {
        if (ready) {
            if (!Files.isDirectory(assets.resolve("res/cardsfolder"))) throw new IOException("No Forge res in " + assets);
            return;
        }
        Files.createDirectories(assets);
        // An install folder from before we used Forge's own folders pointed Forge elsewhere.
        Files.deleteIfExists(assets.resolve("forge.profile.properties"));
        Path target = forgeRes.toAbsolutePath().normalize();
        Path res = assets.resolve("res");
        if (Files.isSymbolicLink(res)) Files.delete(res);
        else if (Files.isDirectory(res)) deleteTree(res);
        Files.createDirectories(res);
        try (var children = Files.list(target)) {
            for (Path child : (Iterable<Path>) children::iterator) link(res.resolve(child.getFileName().toString()), child.toAbsolutePath());
        }
    }

    /** Makes a link at its first path to its second. */
    interface LinkMaker { void make(Path link, Path target) throws IOException; }

    static boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    static LinkMaker symlinks = Files::createSymbolicLink;
    static LinkMaker junctions = AppDirs::junction;

    /**
     * A link to one of Forge's files or folders. Windows allows symbolic links only to
     * administrators and in Developer Mode; elsewhere there it makes a junction for a folder and a
     * hard link for a file, or copies the file when the two are on different drives.
     */
    static void link(Path link, Path target) throws IOException {
        try {
            symlinks.make(link, target);
            return;
        } catch (IOException | UnsupportedOperationException e) {
            if (!windows) throw e;
        }
        if (Files.isDirectory(target)) {
            junctions.make(link, target);
            return;
        }
        try { Files.createLink(link, target); }
        catch (IOException | UnsupportedOperationException e) { Files.copy(target, link); }
    }

    /** A Windows directory junction, which needs no privilege. Java has no call for one. */
    private static void junction(Path link, Path target) throws IOException {
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        try {
            if (p.waitFor() != 0) throw new IOException("mklink /J " + link + " failed: " + out);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted making the junction " + link, e);
        }
    }

    /**
     * Deletes a folder and what is in it. Links are deleted, never followed. Java reports a Windows
     * junction as a folder that is also "other", and would walk into it: into Forge's own res.
     */
    static void deleteTree(Path dir) throws IOException {
        Files.walkFileTree(dir, new java.nio.file.SimpleFileVisitor<>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path d, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                if (!d.equals(dir) && isLink(d, attrs)) {
                    Files.delete(d);
                    return java.nio.file.FileVisitResult.SKIP_SUBTREE;
                }
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                Files.delete(f);
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(d);
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    /** A symbolic link, or a Windows junction (a folder Java also calls "other"). */
    static boolean isLink(Path p, java.nio.file.attribute.BasicFileAttributes attrs) {
        return attrs.isSymbolicLink() || (attrs.isDirectory() && attrs.isOther());
    }
}
