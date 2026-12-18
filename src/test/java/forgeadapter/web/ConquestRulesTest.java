package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConquestRulesTest {
    private static final ConquestRules.Grid PLANE = new ConquestRules.Grid(5, 3, 3);

    @Test
    void eventsAreNumberedByColumnWithinEachRegion() {
        assertEquals(0, PLANE.index(0, 0, 0));
        assertEquals(1, PLANE.index(0, 1, 0));
        assertEquals(3, PLANE.index(0, 0, 1));
        assertEquals(9, PLANE.index(1, 0, 0));
        assertEquals(44, PLANE.index(4, 2, 2));
        assertEquals(45, PLANE.events());
    }

    @Test
    void aSquaresNeighboursCrossIntoTheNextRegion() {
        assertEquals(List.of("1,0,1", "0,1,1", "0,2,0", "0,2,2"), names(PLANE.neighbors(0, 2, 1)));
        assertEquals(List.of("0,1,0", "0,0,1"), names(PLANE.neighbors(0, 0, 0)));
        assertEquals(List.of("1,1,0", "0,2,0", "1,0,1"), names(PLANE.neighbors(1, 0, 0)));
        assertEquals(List.of("4,1,2", "4,2,1"), names(PLANE.neighbors(4, 2, 2)));
    }

    @Test
    void theMapOpensNextToWhatIsConquered() {
        boolean[] conquered = new boolean[PLANE.events()];
        assertEquals("open", PLANE.status(conquered, 0, 0, 0), "the starting square");
        assertEquals("fog", PLANE.status(conquered, 0, 1, 0));
        conquered[PLANE.index(0, 0, 0)] = true;
        assertEquals("conquered", PLANE.status(conquered, 0, 0, 0));
        assertEquals("open", PLANE.status(conquered, 0, 1, 0));
        assertEquals("open", PLANE.status(conquered, 0, 0, 1));
        assertEquals("fog", PLANE.status(conquered, 0, 1, 1));
        conquered[PLANE.index(0, 2, 0)] = true;
        assertEquals("open", PLANE.status(conquered, 1, 0, 0), "across the region's edge");
    }

    @Test
    void theWheelStopsWhereItsSpeedRunsOut() {
        // From 22.5 degrees at 360 a second, slowing by 100: it turns 648 more, to 670.5, which is 310.5 in one turn.
        assertEquals(-310.5f, ConquestRules.wheelRotation(22.5f, 360, -100), 0.001f);
        assertEquals(-90f, ConquestRules.wheelRotation(45f, 300, -1000), 0.001f);
        Random r = new Random(7);
        for (int i = 0; i < 200; i++) {
            float rot = ConquestRules.spinWheel(r);
            assertTrue(rot < 0 && rot >= -360, "within one turn: " + rot);
        }
    }

    @Test
    void aWinBringsTheBadgeOnceThenTheWheel() {
        assertEquals(List.of(), ConquestRules.afterBattle(false, false, true));
        assertEquals(List.of("badge", "commander", "wheel"), ConquestRules.afterBattle(true, false, true));
        assertEquals(List.of("wheel"), ConquestRules.afterBattle(true, false, false));
        assertEquals(List.of("chaosBoosters"), ConquestRules.afterBattle(true, true, false));
        assertEquals(List.of(), ConquestRules.afterBattle(false, true, false));
    }

    @Test
    void theWheelsOutcomes() {
        assertEquals(List.of("booster"), ConquestRules.wheelGives("BOOSTER", false));
        assertEquals(List.of("booster2"), ConquestRules.wheelGives("DOUBLE_BOOSTER", false));
        assertEquals(List.of("shards"), ConquestRules.wheelGives("SHARDS", false));
        assertEquals(List.of("shards2"), ConquestRules.wheelGives("DOUBLE_SHARDS", false));
        assertEquals(List.of("emblems"), ConquestRules.wheelGives("PLANESWALK", false));
        assertEquals(List.of("allPlanes", "chaos"), ConquestRules.wheelGives("PLANESWALK", true));
        assertEquals(List.of("chaos"), ConquestRules.wheelGives("CHAOS", false));
        assertThrows(IllegalArgumentException.class, () -> ConquestRules.wheelGives("NOPE", false));
    }

    @Test
    void eachPlaneUnlockedCostsMoreEmblems() {
        assertEquals(5, ConquestRules.unlockCost(5, 5, 1));
        assertEquals(10, ConquestRules.unlockCost(5, 5, 2));
        assertEquals(20, ConquestRules.unlockCost(5, 5, 4));
    }

    @Test
    void aPullFallsBackToTheFiltersRarity() {
        assertEquals(List.of("MythicRare", "Rare", "Uncommon"), ConquestRules.pullRarities("MythicRare", "Uncommon"));
        assertEquals(List.of("Common"), ConquestRules.pullRarities("Common", "Common"));
        assertEquals(List.of("Rare"), ConquestRules.pullRarities("Rare", "Rare"));
    }

    private static List<String> names(List<int[]> cells) {
        return cells.stream().map(c -> c[0] + "," + c[1] + "," + c[2]).toList();
    }
}
