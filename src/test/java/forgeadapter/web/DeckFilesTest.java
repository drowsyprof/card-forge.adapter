package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeckFilesTest {
    private static final Path DECKS = Path.of("/forge/decks");

    @Test
    void namesFilesAsForgeDoes() {
        assertEquals("Elves.dck", DeckFiles.fileName("Elves"));
        assertEquals("Fire  Ice.dck", DeckFiles.fileName("Fire // Ice"));
        assertEquals("What now.dck", DeckFiles.fileName("  What now?  "));
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.fileName("  "));
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.fileName("???"));
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.fileName(".."));
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.fileName("x".repeat(101)));
    }

    @Test
    void idsAreThePathUnderTheDecksFolder() {
        assertEquals("mine:commander/Atraxa", DeckFiles.id(DECKS, DECKS.resolve("commander/Atraxa.dck")));
        assertEquals("mine:constructed/Old/Elves", DeckFiles.id(DECKS, DECKS.resolve("constructed/Old/Elves.dck")));
        assertEquals(DECKS.resolve("constructed/Old/Elves.dck"), DeckFiles.file(DECKS, "mine:constructed/Old/Elves"));
        assertEquals("tinyleaders", DeckFiles.kindOf("mine:tiny_leaders/Small"));
        assertNull(DeckFiles.kindOf("precon:Air Forces"));
    }

    @Test
    void refusesFilesOutsideTheEditorsFolders() {
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.file(DECKS, "precon:Air Forces"));
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.file(DECKS, "mine:../../etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.file(DECKS, "mine:constructed/../../x"));
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.file(DECKS, "mine:draft/Pool"), "Forge's draft folder holds deck groups");
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.file(DECKS, "mine:Loose"), "not in a kind's folder");
        assertTrue(DeckFiles.isMine("mine:constructed/x"));
        assertFalse(DeckFiles.isMine("precon:Air Forces"));
    }

    @Test
    void savesInTheKindsFolderAndKeepsASubfolder() {
        assertEquals(DECKS.resolve("constructed/Elves.dck"), DeckFiles.target(DECKS, null, "constructed", "Elves"));
        assertEquals(DECKS.resolve("tiny_leaders/Elves.dck"), DeckFiles.target(DECKS, null, "tinyleaders", "Elves"));
        assertEquals(DECKS.resolve("constructed/Old/Elves 2.dck"), DeckFiles.target(DECKS, "mine:constructed/Old/Elves", "constructed", "Elves 2"));
        assertEquals(DECKS.resolve("commander/Elves.dck"), DeckFiles.target(DECKS, "mine:constructed/Old/Elves", "commander", "Elves"), "a new kind moves it");
        assertThrows(IllegalArgumentException.class, () -> DeckFiles.target(DECKS, null, "vintage", "Elves"));
    }

    @org.junit.jupiter.api.Test
    void theCommanderSectionsCardNames() {
        java.util.List<String> lines = java.util.List.of("[metadata]", "Name=Knights", "[Main]", "90 Forest|MDD|[301]",
            "[Commander]", "1 Excalibur, Sword of Eden|SLD|[1]", "1 Llanowar Elves", "", "[Sideboard]", "1 Rancor|MAR");
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of("Excalibur, Sword of Eden", "Llanowar Elves"), DeckFiles.commanderNames(lines));
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(), DeckFiles.commanderNames(java.util.List.of("[Main]", "1 Forest")));
    }

    @Test
    void everyKindButConstructedHasCommanders() {
        org.junit.jupiter.api.Assertions.assertTrue(DeckFiles.isCommanderKind("commander"));
        org.junit.jupiter.api.Assertions.assertTrue(DeckFiles.isCommanderKind("tinyleaders"));
        org.junit.jupiter.api.Assertions.assertFalse(DeckFiles.isCommanderKind("constructed"));
        org.junit.jupiter.api.Assertions.assertFalse(DeckFiles.isCommanderKind("nope"));
    }
}
