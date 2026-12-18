package forgeadapter.campaign;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;

/**
 * Stands in for Forge's forge.adventure.util.SaveFileData when reading and writing an Adventure
 * save (SaveStreams): a map of names to values, each value its own serialized stream, so a value
 * can be read or replaced without touching the others. Forge writes a string with writeUTF, an
 * int with writeInt, an object (a card list is a String[]) with writeObject, and a nested map as
 * another SaveFileData. Depends on SaveFileData's store and read methods (Forge 2.0.17 (ef8103c8f1)).
 */
public final class SaveData extends HashMap<String, byte[]> {
    private static final long serialVersionUID = 1L;

    /** The serialVersionUID of Forge's SaveFileData in the stream this was read from, written back as it was. */
    transient long forgeUid = -1;

    public String getString(String key) {
        return read(key, in -> in.readUTF());
    }

    public Integer getInt(String key) {
        return read(key, in -> in.readInt());
    }

    public Boolean getBool(String key) {
        return read(key, in -> in.readBoolean());
    }

    public Float getFloat(String key) {
        return read(key, in -> in.readFloat());
    }

    public String[] getStrings(String key) {
        return read(key, in -> {
            try { return (String[]) in.readObject(); }
            catch (ClassNotFoundException | ClassCastException e) { throw new IOException("Not a list of strings: " + key, e); }
        });
    }

    /** A nested map (Forge's readSubData), or null. */
    public SaveData getData(String key) {
        byte[] b = get(key);
        if (b == null) return null;
        try { return SaveStreams.readData(b); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public void putString(String key, String value) { write(key, out -> out.writeUTF(value)); }

    public void putStrings(String key, String[] value) { write(key, out -> out.writeObject(value)); }

    public void putData(String key, SaveData value) {
        try { put(key, SaveStreams.writeData(value)); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private interface Reader<T> { T read(ObjectInputStream in) throws IOException; }
    private interface Writer { void write(ObjectOutputStream out) throws IOException; }

    private <T> T read(String key, Reader<T> r) {
        byte[] b = get(key);
        if (b == null) return null;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(b))) { return r.read(in); }
        catch (IOException e) { throw new UncheckedIOException("Couldn't read " + key + " from the save", e); }
    }

    private void write(String key, Writer w) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) { w.write(out); }
        catch (IOException e) { throw new UncheckedIOException(e); }
        put(key, bytes.toByteArray());
    }
}
