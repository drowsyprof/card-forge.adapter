package forgeadapter.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeckCatalogPreconsTest {
    @Test
    void ourPreconsAreReadFromEachFormatsFolder(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("theme"));
        Files.writeString(dir.resolve("theme/Sample Deck.dck"), "[metadata]\nName=Sample Deck\n");
        Files.writeString(dir.resolve("Top.dck"), "[metadata]\nName=Top\n");
        Files.writeString(dir.resolve("theme/README.md"), "not a deck");
        List<String> tree = DeckCatalog.deckFiles(dir, true).stream().map(File::getName).toList();
        assertEquals(List.of("Sample Deck.dck", "Top.dck"), tree);
        List<String> flat = DeckCatalog.deckFiles(dir, false).stream().map(File::getName).toList();
        assertEquals(List.of("Top.dck"), flat, "Forge's precon folders are read without their subfolders");
        assertTrue(DeckCatalog.deckFiles(dir.resolve("missing"), true).isEmpty());
    }
}
