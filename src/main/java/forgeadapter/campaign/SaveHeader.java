package forgeadapter.campaign;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.Date;

/**
 * Stands in for Forge's forge.adventure.world.WorldSaveHeader (SaveStreams): the save's name, its
 * preview picture as PNG bytes, and when it was saved, as Forge's writeObject and readObject put
 * them. Kept as bytes, so reading a save needs none of libGDX. Depends on WorldSaveHeader (Forge 2.0.17 (ef8103c8f1)).
 */
public final class SaveHeader implements Serializable {
    /** WorldSaveHeader's pinned serialVersionUID. */
    static final long FORGE_UID = 7676320057945211217L;
    private static final long serialVersionUID = 1L;

    transient String name;
    transient byte[] preview = new byte[0];
    transient Date saveDate;

    public String name() { return name; }
    public Date saveDate() { return saveDate; }

    private void writeObject(ObjectOutputStream out) throws IOException {
        out.writeUTF(name == null ? "" : name);
        out.writeInt(preview.length);
        out.write(preview);
        out.writeObject(saveDate);
    }

    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        name = in.readUTF();
        int n = in.readInt();
        preview = new byte[n];
        in.readFully(preview);
        saveDate = (Date) in.readObject();
    }
}
