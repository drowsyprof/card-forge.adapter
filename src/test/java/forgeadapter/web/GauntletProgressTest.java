package forgeadapter.web;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GauntletProgressTest {
    @Test
    void aGameThatDoesNotEndTheMatchLeavesTheRoundOpen() {
        // Lost the first game of a best of three: 0 - 1, and the round goes on.
        var a = GauntletProgress.afterGame("Quick_1", 0, 3, 0, 0, false, false);
        assertEquals(0, a.completed());
        assertEquals("0 - 1", a.record());
        assertEquals(GauntletProgress.Outcome.NEXT_GAME, a.outcome());
        assertFalse(a.deleteSave());
    }

    @Test
    void winningARoundWithRoundsLeftGoesOn() {
        // Won games two and three after losing the first: 2 - 1.
        var a = GauntletProgress.afterGame("Quick_1", 0, 3, 2, 2, true, true);
        assertEquals(1, a.completed());
        assertEquals("2 - 1", a.record());
        assertEquals(GauntletProgress.Outcome.NEXT_ROUND, a.outcome());
        assertFalse(a.deleteSave());
    }

    @Test
    void theLastRoundWonCompletesTheGauntlet() {
        var quick = GauntletProgress.afterGame("Quick_2", 2, 3, 1, 0, true, true);
        assertEquals(GauntletProgress.Outcome.COMPLETE, quick.outcome());
        assertEquals(3, quick.completed());
        assertTrue(quick.deleteSave(), "a quick gauntlet's save goes when it ends");
        var contest = GauntletProgress.afterGame("DotP Preconstructed_1", 2, 3, 1, 0, true, true);
        assertEquals(GauntletProgress.Outcome.COMPLETE, contest.outcome());
        assertFalse(contest.deleteSave(), "other gauntlets are reset instead");
    }

    @Test
    void aLostMatchFailsTheGauntlet() {
        var a = GauntletProgress.afterGame("Commander_1", 1, 4, 0, 1, true, false);
        assertEquals(GauntletProgress.Outcome.FAILED, a.outcome());
        assertEquals("0 - 2", a.record());
        assertFalse(a.deleteSave());
        assertTrue(GauntletProgress.afterGame("Quick_1", 1, 4, 0, 1, true, false).deleteSave());
    }

    @Test
    void recordsParseAsForgeWritesThem() {
        assertArrayEquals(new int[]{2, 1}, GauntletProgress.parseRecord("2 - 1"));
        assertNull(GauntletProgress.parseRecord(""));
        assertNull(GauntletProgress.parseRecord("Ongoing"));
        assertNull(GauntletProgress.parseRecord(null));
    }

    @Test
    void newNamesTakeTheFirstFreeNumber() {
        assertEquals("Quick_1", GauntletProgress.defaultName("Quick_", Set.of()));
        assertEquals("Quick_3", GauntletProgress.defaultName("Quick_", Set.of("Quick_1.dat", "Quick_2.dat", "Quick_4.dat")));
        assertEquals("Swimming With Sharks_1", GauntletProgress.defaultName("Swimming With Sharks_", Set.of("Quick_1.dat")));
    }

    @Test
    void contestsShowWithoutTheirPrefix() {
        assertEquals("DotP Preconstructed", GauntletProgress.displayName("LOCKED_DotP Preconstructed"));
        assertEquals("Quick_1", GauntletProgress.displayName("Quick_1"));
    }

    @Test
    void onlyPlainNamesAreSafeToOpen() {
        assertTrue(GauntletProgress.safeName("Quick_1"));
        assertFalse(GauntletProgress.safeName("../preferences/forge"));
        assertFalse(GauntletProgress.safeName("LOCKED_DotP Preconstructed"), "contests are copied, never played in place");
        assertFalse(GauntletProgress.safeName(""));
        assertFalse(GauntletProgress.safeName(null));
    }

    @Test
    void quickGauntletsOfferForgesDeckTypes() {
        assertTrue(GauntletProgress.deckTypes(false, true).contains("MODERN_CARDGEN_DECK"));
        assertFalse(GauntletProgress.deckTypes(false, false).contains("MODERN_CARDGEN_DECK"), "needs the deck generation matrix");
        assertTrue(GauntletProgress.deckTypes(false, false).contains("PRECONSTRUCTED_DECK"));
        assertEquals(List.of("COMMANDER_DECK", "PRECON_COMMANDER_DECK", "RANDOM_COMMANDER_DECK"), GauntletProgress.deckTypes(true, false));
    }

    @Test
    void quickChoicesAreChecked() {
        List<String> offered = GauntletProgress.deckTypes(false, false);
        GauntletProgress.checkQuick(3, List.of("PRECONSTRUCTED_DECK"), offered);
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.checkQuick(2, List.of("PRECONSTRUCTED_DECK"), offered));
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.checkQuick(51, List.of("PRECONSTRUCTED_DECK"), offered));
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.checkQuick(3, List.of(), offered));
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.checkQuick(3, List.of("NET_DECK"), offered));
    }

    @Test
    void summaryListsEachRoundsRecord() {
        JsonObject o = GauntletProgress.summary("Quick_1", false, "Swarm", 1, "11-26-26, 21:5",
            List.of("Abzan Siege", "Random colors deck", "Air Forces"), List.of("2 - 0", "Ongoing", ""));
        assertEquals("gauntlet", o.get("kind").getAsString());
        assertEquals(3, o.get("rounds").getAsInt());
        var first = o.getAsJsonArray("events").get(0).getAsJsonObject();
        assertEquals(2, first.get("won").getAsInt());
        assertEquals(0, first.get("lost").getAsInt());
        assertFalse(o.getAsJsonArray("events").get(1).getAsJsonObject().has("won"));
        assertEquals("commander", GauntletProgress.summary("Commander_1", true, null, 0, null, List.of(), List.of()).get("kind").getAsString());
    }

    @Test
    void aCustomGauntletHasThreeToFiftyOpponents() {
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.checkCustom(2));
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.checkCustom(51));
        GauntletProgress.checkCustom(3);
        GauntletProgress.checkCustom(50);
    }

    @Test
    void aNewNameKeepsOnlyWhatForgeKeeps() {
        // QuestUtil.cleanString: letters, digits, '-', '_' and spaces.
        assertEquals("My run 2-b_c", GauntletProgress.cleanName("My run! 2-b_c/.."));
    }

    @Test
    void renamingChecksTheNameAsForgeDoes() {
        List<String> saved = List.of("Quick_1", "Custom_1", "Mono red");
        assertEquals("Burn tour", GauntletProgress.renameTo("Quick_1", "  Burn tour! ", saved));
        // The same name changes nothing.
        assertNull(GauntletProgress.renameTo("Quick_1", "Quick_1", saved));
        // Another gauntlet's name, in any case, is taken.
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.renameTo("Quick_1", "MONO RED", saved));
        // Nothing left after cleaning.
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.renameTo("Quick_1", "!!!", saved));
        // Contests' prefix is Forge's own.
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.renameTo("Quick_1", "LOCKED_mine", saved));
        // Forge checks its own name too: a change of case alone is refused.
        assertThrows(IllegalArgumentException.class, () -> GauntletProgress.renameTo("Quick_1", "quick_1", saved));
    }
}
