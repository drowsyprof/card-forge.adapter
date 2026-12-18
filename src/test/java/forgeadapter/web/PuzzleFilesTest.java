package forgeadapter.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PuzzleFilesTest {
    private static final List<String> MTGP_01 = List.of(
        "[metadata]",
        "Name:MTG Puzzles #01 - Gaining Experience",
        "URL:https://mtgpuzzles.com/puzzle/1",
        "Goal:Win",
        "Turns:1",
        "Difficulty:Uncommon",
        "Description:Defeat your opponent before their next turn.\\nCan you find 4 damage to win?",
        "[state]",
        "turn=1",
        "p0life=5",
        "Name:not metadata");

    @Test
    void readsTheMetadataAsForgeDoes() {
        PuzzleFiles.Info p = PuzzleFiles.parse("MTGP_01", MTGP_01, false);
        assertEquals("MTGP_01", p.id());
        assertEquals("MTG Puzzles #01 - Gaining Experience", p.name());
        assertEquals("win", p.goal());
        assertEquals("Win", p.goalText());
        assertEquals(1, p.turns());
        assertEquals("Uncommon", p.difficulty());
        assertEquals("Defeat your opponent before their next turn.\nCan you find 4 damage to win?", p.description());
        assertEquals("https://mtgpuzzles.com/puzzle/1", p.url());
        assertFalse(p.humanControl());
        assertFalse(p.completed());
    }

    @Test
    void missingFieldsGetForgesDefaults() {
        PuzzleFiles.Info p = PuzzleFiles.parse("X", List.of("[metadata]", "HumanControl:true", "Turns: x"), true);
        assertEquals("Unnamed Puzzle", p.name());
        assertEquals("(Unspecified)", p.goalText());
        assertEquals("win", p.goal());
        assertEquals(0, p.turns());
        assertNull(p.difficulty());
        assertNull(p.description());
        assertTrue(p.humanControl());
        assertTrue(p.completed());
        assertFalse(p.toJson().has("difficulty"));
    }

    @Test
    void goalCodesFollowForgesGoalCases() {
        assertEquals("win", PuzzleFiles.goalCode("Win"));
        assertEquals("survive", PuzzleFiles.goalCode("Survive"));
        assertEquals("destroy", PuzzleFiles.goalCode("Destroy Specified Creatures"));
        assertEquals("destroy", PuzzleFiles.goalCode("Remove specified permanents from the battlefield"));
        assertEquals("play", PuzzleFiles.goalCode("Play the Specified Permanent"));
        assertEquals("play", PuzzleFiles.goalCode("Put the specified permanent on the battlefield"));
        assertEquals("control", PuzzleFiles.goalCode("Gain Control of Specified Permanents"));
        assertEquals("winBeforeOpponentsTurn", PuzzleFiles.goalCode("Win before opponent's next turn"));
        assertEquals("winBeforeOpponentsTurn", PuzzleFiles.goalCode("Win Before Opponent's Next Turn"));
        // Forge plays a goal it has no case for as its default, win.
        assertEquals("win", PuzzleFiles.goalCode("Something new"));
    }

    @Test
    void listsUnsolvedFirstThenByName(@TempDir Path tmp) throws Exception {
        Path dir = Files.createDirectory(tmp.resolve("puzzle")), user = Files.createDirectory(tmp.resolve("user"));
        Files.write(dir.resolve("B.pzl"), List.of("[metadata]", "Name:Bravo"));
        Files.write(dir.resolve("A.pzl"), List.of("[metadata]", "Name:Alpha"));
        Files.write(dir.resolve("C.pzl"), List.of("[metadata]", "Name:Charlie"));
        Files.write(dir.resolve("notes.txt"), List.of("Name:Not a puzzle"));
        Files.createFile(user.resolve("A.complete"));
        List<PuzzleFiles.Info> all = PuzzleFiles.list(dir, user);
        assertEquals(List.of("Bravo", "Charlie", "Alpha"), all.stream().map(PuzzleFiles.Info::name).toList());
        assertTrue(all.get(2).completed());
        assertEquals(3, PuzzleFiles.message(all).getAsJsonArray("puzzles").size());
    }

    @Test
    void findsOnlyPuzzlesInTheFolder(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("PS_GRN1.pzl"), List.of("[metadata]"));
        assertEquals(dir.resolve("PS_GRN1.pzl"), PuzzleFiles.file(dir, "PS_GRN1"));
        assertThrows(IllegalArgumentException.class, () -> PuzzleFiles.file(dir, "PS_GRN2"));
        assertThrows(IllegalArgumentException.class, () -> PuzzleFiles.file(dir, "../PS_GRN1"));
        assertThrows(IllegalArgumentException.class, () -> PuzzleFiles.file(dir, null));
    }

    @Test
    void boardCardsAreTheHandThenTheBoardWithoutTokensOrBasics() {
        List<PuzzleFiles.Card> cards = PuzzleFiles.boardCards(List.of(
            "[metadata]",
            "humanhand=Not state",
            "[state]",
            "aibattlefield=Rekindling Phoenix;Aurelia, Exemplar of Justice",
            "humanbattlefield=Roc Charger|Id:1;Glaive of the Guildpact|AttachedTo:1;Boros Guildgate|Set:GRN;Mountain;Snow-Covered Forest",
            "humanhand=Justice Strike; t:Servo,P:1,T:1|Tapped; Forest; Justice Strike",
            "aihand=Hidden Card",
            "humangraveyard=Gone",
            "[other]",
            "humanhand=Not state either"));
        assertEquals(List.of(
            new PuzzleFiles.Card("Justice Strike", null),
            new PuzzleFiles.Card("Roc Charger", null),
            new PuzzleFiles.Card("Glaive of the Guildpact", null),
            new PuzzleFiles.Card("Boros Guildgate", "GRN"),
            new PuzzleFiles.Card("Rekindling Phoenix", null),
            new PuzzleFiles.Card("Aurelia, Exemplar of Justice", null)), cards);
    }

    @Test
    void boardCardsReadForgesOtherKeysAndStopAtTheLimit() {
        List<PuzzleFiles.Card> cards = PuzzleFiles.boardCards(List.of(
            "[state]",
            "HumanPlay=Juggernaut|Tapped",
            "p1battlefield=A;B;C;D;E;F;G",
            "p0hand=Lightning Strike|Set:M19"));
        assertEquals(PuzzleFiles.MAX_CARDS, cards.size());
        assertEquals(new PuzzleFiles.Card("Lightning Strike", "M19"), cards.get(0));
        assertEquals(new PuzzleFiles.Card("Juggernaut", null), cards.get(1));
        assertEquals("A", cards.get(2).name());
    }

    @Test
    void cardsGoInTheJsonOnlyWhenThereAreAny() {
        PuzzleFiles.Info p = PuzzleFiles.parse("X", List.of("[metadata]", "Name:X", "[state]", "humanhand=Opt|Set:XLN"), false);
        var cards = p.toJson().getAsJsonArray("cards");
        assertEquals(1, cards.size());
        assertEquals("Opt", cards.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("XLN", cards.get(0).getAsJsonObject().get("set").getAsString());
        assertFalse(PuzzleFiles.parse("Y", List.of("[metadata]", "Name:Y"), false).toJson().has("cards"));
    }
}
