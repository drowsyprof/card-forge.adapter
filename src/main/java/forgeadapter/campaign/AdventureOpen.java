package forgeadapter.campaign;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Whether the Adventure the adapter started is running, for writing its saves safely: Adventure keeps the whole save in
 * memory and writes it at every autosave, which would undo a change made to the file meanwhile.
 * The adapter's Adventure (AdventureMain) writes its process id, and its web host's port, to a marker in
 * Forge's Adventure folder while it runs; a marker whose process has gone is stale and ignored.
 * The port is where the main host asks it to save and quit (/adventure/save-and-quit). Forge's own
 * Adventure app, started outside the app, leaves no marker.
 */
public final class AdventureOpen {
    private AdventureOpen() { }

    public static final String MARKER = ".forge-adapter-adventure-open";

    /** Marks Adventure open for this process, until it exits, with its web host's port (0 for none). */
    public static void mark(Path adventureDir, int port) {
        try {
            Files.createDirectories(adventureDir);
            Path marker = adventureDir.resolve(MARKER);
            Files.writeString(marker, ProcessHandle.current().pid() + "\n" + port + "\n");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { Files.deleteIfExists(marker); } catch (IOException e) { /* left stale; isOpen ignores it */ }
            }, "Adapter-AdventureOpenMarker"));
        } catch (IOException e) {
            System.err.println("Couldn't mark Adventure open: " + e);
        }
    }

    /** True when the marker names a process that is still running. */
    public static boolean isOpen(Path adventureDir) {
        String[] m = read(adventureDir);
        if (m == null) return false;
        try { return ProcessHandle.of(Long.parseLong(m[0])).map(ProcessHandle::isAlive).orElse(false); }
        catch (NumberFormatException e) { return false; }
    }

    /** The running Adventure's web host port, or 0 when it isn't running or didn't say. */
    public static int port(Path adventureDir) {
        String[] m = read(adventureDir);
        if (m == null || m.length < 2 || !isOpen(adventureDir)) return 0;
        try { return Integer.parseInt(m[1]); }
        catch (NumberFormatException e) { return 0; }
    }

    private static String[] read(Path adventureDir) {
        Path marker = adventureDir.resolve(MARKER);
        if (!Files.exists(marker)) return null;
        try { return Files.readString(marker).trim().split("\\s+"); }
        catch (IOException e) { return null; }
    }
}
