package forgeadapter.web;

import forge.deck.Deck;
import forge.deck.io.DeckSerializer;
import forgeadapter.ForgeRuntime;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes the cards of every deck in a folder and its subfolders, line by line with Forge's card data
 * (DeckCatalog.deckLines), as one JSON array on standard output: each with `path`, its file under the
 * folder, or `unreadable` for a file Forge can't read. Its argument is the folder.
 * Usage: mvn -q exec:java -Dexec.mainClass=forgeadapter.web.DeckLines -Dexec.args=<folder>
 */
public final class DeckLines {
    private DeckLines() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("Usage: DeckLines <folder of decks>");
            System.exit(2);
        }
        Path folder = Path.of(args[0]).toAbsolutePath();
        // Forge's own messages go to standard error, so standard output is the JSON alone.
        java.io.PrintStream out = System.out;
        System.setOut(System.err);
        ForgeRuntime.start(ForgeRuntime.defaultRes());
        com.google.gson.JsonArray all = new com.google.gson.JsonArray();
        for (File f : DeckCatalog.deckFiles(folder, true)) {
            Path rel = folder.relativize(f.toPath());
            String sub = rel.getNameCount() > 1 ? rel.getName(0).toString() : "";
            Deck d = DeckSerializer.fromFile(f);
            com.google.gson.JsonObject o;
            if (d == null) {
                o = new com.google.gson.JsonObject();
                o.addProperty("unreadable", true);
            } else {
                DeckCatalog.restoreCommanders(d, f.toPath());
                o = DeckCatalog.deckLines(f.getName().replaceFirst("\\.dck$", ""), sub, d);
            }
            o.addProperty("path", rel.toString());
            all.add(o);
        }
        out.println(all);
        out.flush();
        System.exit(0);
    }
}
