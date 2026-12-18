package forgeadapter.campaign;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * One Adventure save file, as Forge's WorldSave writes it: a deflated object stream holding the
 * header (SaveHeader) and the main data (SaveData), whose "player" value holds the character, the
 * collection and the decks. Only "player" is decoded; every other value is written back byte for
 * byte. Writing goes to a temporary file that is read back before it replaces the save, as Forge's
 * own writeSaveSnapshot does. Depends on WorldSave.load and writeSaveSnapshot (Forge 2.0.17 (ef8103c8f1)).
 */
public final class AdventureSaveFile {
    private final SaveHeader header;
    private final SaveData main;
    private SaveData player;

    private AdventureSaveFile(SaveHeader header, SaveData main) {
        this.header = header;
        this.main = main;
    }

    public static AdventureSaveFile read(Path file) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) { return read(in); }
    }

    static AdventureSaveFile read(InputStream raw) throws IOException {
        try (SaveStreams.In in = new SaveStreams.In(new InflaterInputStream(raw))) {
            SaveHeader h = (SaveHeader) in.readObject();
            return new AdventureSaveFile(h, in.readData());
        } catch (ClassNotFoundException | ClassCastException e) {
            throw new IOException("Not an Adventure save", e);
        }
    }

    public SaveHeader header() { return header; }

    /** The character, collection and decks (AdventurePlayer.load's data). */
    public SaveData player() {
        if (player == null) {
            player = main.getData("player");
            if (player == null) throw new IllegalStateException("The save has no player");
        }
        return player;
    }

    /** Writes the save to file: to a temporary file first, read back, then moved over the old one. */
    public void write(Path file) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Path temp = Files.createTempFile(dir, "forge-adapter-save-", ".tmp");
        try {
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(temp))) { write(out); }
            read(temp).player();
            // A temporary file is the owner's alone: give the save back the permissions it had.
            if (Files.exists(file)) {
                try { Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(file)); }
                catch (UnsupportedOperationException e) { /* not a POSIX file system */ }
            }
            try { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void write(OutputStream raw) throws IOException {
        if (player != null) main.putData("player", player);
        DeflaterOutputStream def = new DeflaterOutputStream(raw);
        SaveStreams.Out out = new SaveStreams.Out(def, main.forgeUid);
        out.writeObject(header);
        out.writeObject(main);
        out.flush();
        def.finish();
        def.flush();
    }
}
