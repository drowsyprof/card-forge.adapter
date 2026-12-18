package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LimitedTest {
    @Test
    void aCommanderDraftsFreeCommandersJoinThePoolOnce() {
        Map<String, Integer> pool = Map.of("Faceless One", 1, "Shock", 2);
        var m = LimitedPool.withFree(pool, java.util.List.of("The Prismatic Piper", "Faceless One"));
        assertEquals(1, m.get("The Prismatic Piper"));
        assertEquals(1, m.get("Faceless One"), "already drafted: not doubled");
        assertNull(LimitedPool.problem(m, Map.of("The Prismatic Piper", 1, "Shock", 2)));
        assertEquals(Map.of("Shock", 2), LimitedPool.rest(pool, Map.of("The Prismatic Piper", 1, "Faceless One", 1)), "the sideboard never gets a free one");
    }

    @Test
    void tagsCarryTheirValues() {
        var tags = java.util.Set.of("draftType:Commander", "freeCommander:The Prismatic Piper");
        assertEquals("Commander", LimitedPool.tagValue(tags, "draftType"));
        assertEquals("The Prismatic Piper", LimitedPool.tagValue(tags, "freeCommander"));
        assertNull(LimitedPool.tagValue(tags, "draft"));
        assertNull(LimitedPool.tagValue(null, "draftType"));
    }

    @Test
    void theMostCommonEditionWins() {
        var counts = new java.util.LinkedHashMap<String, Integer>();
        counts.put("CMR", 40); counts.put("CLB", 2);
        assertEquals("CMR", LimitedPool.mostCommon(counts));
        assertNull(LimitedPool.mostCommon(Map.of()));
    }

    @Test
    void draftNotesGoToTheBrowserByCardAndSkipEmptyOnes() {
        var notes = new java.util.LinkedHashMap<String, java.util.List<String>>();
        notes.put("Paliano Vanguard", java.util.List.of("Elf", "Goblin"));
        notes.put("Noble Banneret", java.util.List.of());
        var o = Limited.DraftRun.notesJson(notes);
        assertEquals("{\"Paliano Vanguard\":[\"Elf\",\"Goblin\"]}", o.toString());
        assertEquals(0, Limited.DraftRun.notesJson(null).size());
    }

    @Test
    void theDraftLogKeepsWhatTheCardsDid() {
        var run = new Limited.DraftRun("booster");
        run.addLogEntry("Player 3 revealed Paliano Vanguard and noted Elf.");
        run.addLogEntry("  ");
        assertEquals(java.util.List.of("Player 3 revealed Paliano Vanguard and noted Elf."), run.logLines());
    }

    @Test
    void aLimitedDeckTakesItsCardsFromThePoolAndBasicsFreely() {
        Map<String, Integer> pool = Map.of("Grizzly Bears", 2, "Shock", 1, "Forest", 1);
        assertNull(LimitedPool.problem(pool, Map.of("Grizzly Bears", 2, "Forest", 17, "Mountain", 3)));
        assertEquals("Grizzly Bears: 3 in the deck, 2 in the pool.", LimitedPool.problem(pool, Map.of("Grizzly Bears", 3)));
        assertEquals("Lightning Bolt isn't in the pool.", LimitedPool.problem(pool, Map.of("Lightning Bolt", 1)));
        assertNull(LimitedPool.problem(pool, Map.of("Shock", 0, "Lightning Bolt", 0)), "none of a card is fine");
        assertEquals(Map.of("Grizzly Bears", 1, "Shock", 1), LimitedPool.rest(pool, Map.of("Grizzly Bears", 1, "Forest", 17)));
    }

    @Test
    void aSingleGameFacesOneOpponentAndAGauntletFacesThemInOrder() {
        LimitedRun one = new LimitedRun("draft", "D", 1, 7, -1, new Random(3));
        assertEquals(1, one.rounds());
        assertTrue(one.opponent() >= 0 && one.opponent() < 7);
        LimitedRun chosen = new LimitedRun("draft", "D", 1, 7, 4, new Random());
        assertEquals(4, chosen.opponent());
        assertThrows(IllegalArgumentException.class, () -> new LimitedRun("draft", "D", 1, 7, 7, new Random()));

        LimitedRun g = new LimitedRun("sealed", "S", 9, 3, -1, new Random());
        assertEquals(3, g.rounds(), "never the same opponent twice");
        assertFalse(g.next(), "no next round before a result");
        g.record(true);
        g.record(false); // a second result for the same round doesn't count
        assertEquals(1, g.wins());
        assertEquals(0, g.losses());
        assertTrue(g.next());
        assertEquals(1, g.opponent());
        g.record(false);
        assertTrue(g.next());
        g.record(null); // a draw
        assertTrue(g.over());
        assertFalse(g.next());
        assertEquals(1, g.losses());
        assertEquals(3, g.toJson().get("round").getAsInt());
    }
}
