package forgeadapter.campaign;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamConstants;
import java.io.OutputStream;

/**
 * Java serialization streams for Adventure saves that put our SaveData and SaveHeader in place of
 * Forge's SaveFileData and WorldSaveHeader, so the host can read and write saves without Forge's
 * Adventure classes or libGDX. Reading takes the stream's class descriptor for Forge's class and
 * uses ours, keeping SaveFileData's serialVersionUID; writing puts Forge's class names and UIDs back,
 * with no fields (both classes write their own data, or HashMap's), as Forge's ObjectInputStream
 * accepts. Depends on the two class names and WorldSaveHeader's pinned UID (Forge 2.0.17 (ef8103c8f1)).
 */
public final class SaveStreams {
    private SaveStreams() { }

    static final String FORGE_DATA = "forge.adventure.util.SaveFileData";
    static final String FORGE_HEADER = "forge.adventure.world.WorldSaveHeader";

    /** Reads our stand-ins for Forge's classes. */
    static final class In extends ObjectInputStream {
        long dataUid = -1;

        In(InputStream in) throws IOException { super(in); }

        @Override
        protected ObjectStreamClass readClassDescriptor() throws IOException, ClassNotFoundException {
            ObjectStreamClass d = super.readClassDescriptor();
            if (FORGE_DATA.equals(d.getName())) {
                if (dataUid == -1) dataUid = d.getSerialVersionUID();
                return ObjectStreamClass.lookup(SaveData.class);
            }
            if (FORGE_HEADER.equals(d.getName())) return ObjectStreamClass.lookup(SaveHeader.class);
            return d;
        }

        /** Reads a SaveData, remembering Forge's UID for it. */
        SaveData readData() throws IOException, ClassNotFoundException {
            SaveData d = (SaveData) readObject();
            d.forgeUid = dataUid;
            return d;
        }
    }

    /** Writes our stand-ins as Forge's classes. */
    static final class Out extends ObjectOutputStream {
        private final long dataUid;

        Out(OutputStream out, long dataUid) throws IOException {
            super(out);
            this.dataUid = dataUid;
        }

        @Override
        protected void writeClassDescriptor(ObjectStreamClass desc) throws IOException {
            if (desc.forClass() == SaveData.class) forge(FORGE_DATA, dataUid, ObjectStreamConstants.SC_SERIALIZABLE);
            else if (desc.forClass() == SaveHeader.class) forge(FORGE_HEADER, SaveHeader.FORGE_UID, (byte) (ObjectStreamConstants.SC_SERIALIZABLE | ObjectStreamConstants.SC_WRITE_METHOD));
            else super.writeClassDescriptor(desc);
        }

        /** A class descriptor as ObjectStreamClass.writeNonProxy writes one, with no fields. */
        private void forge(String name, long uid, byte flags) throws IOException {
            writeUTF(name);
            writeLong(uid);
            writeByte(flags);
            writeShort(0);
        }
    }

    /** A nested map: one value of a SaveData. */
    static SaveData readData(byte[] bytes) throws IOException {
        try (In in = new In(new ByteArrayInputStream(bytes))) { return in.readData(); }
        catch (ClassNotFoundException | ClassCastException e) { throw new IOException("Not a save's data", e); }
    }

    static byte[] writeData(SaveData d) throws IOException {
        if (d.forgeUid == -1) throw new IOException("A save's data needs the UID it was read with");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (Out out = new Out(bytes, d.forgeUid)) { out.writeObject(d); }
        return bytes.toByteArray();
    }
}
