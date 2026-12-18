package forgeadapter.web;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DraftPlanTest {
    static DraftPlan plan(String json) { return DraftPlan.of(JsonParser.parseString(json).getAsJsonObject()); }

    static final DraftPlan.Block ONE_SET = new DraftPlan.Block("Bloomburrow", List.of("BLB"), 3, null);
    static final DraftPlan.Block THREE_SETS = new DraftPlan.Block("Innistrad", List.of("AVR", "DKA", "ISD"), 3,
        List.of("AVR/AVR/AVR", "AVR/AVR/DKA", "AVR/DKA/DKA", "AVR/DKA/ISD", "AVR/ISD/ISD", "DKA/AVR/AVR"));
    static final DraftPlan.Block FOUR_SETS = new DraftPlan.Block("Big block", List.of("A", "B", "C", "D"), 3, null);

    @Test
    void readsTheLobbysChoices() {
        DraftPlan p = plan("{\"product\":\" Innistrad \",\"packs\":[\"ISD\",\"DKA\",\"AVR\"],\"picks\":\"FIRST_PICK\",\"pickSeconds\":45,\"graceSeconds\":0}");
        assertEquals("Innistrad", p.product());
        assertEquals(List.of("ISD", "DKA", "AVR"), p.packs());
        assertEquals("FIRST_PICK", p.picks());
        assertEquals(45, p.pickSeconds());
        assertEquals(0, p.graceSeconds());
    }

    @Test
    void leavesOutWhatTheLobbyDidntChoose() {
        DraftPlan p = plan("{\"picks\":\"SET\"}");
        assertNull(p.product());
        assertEquals(List.of(), p.packs());
        assertNull(p.picks(), "the set's own rule");
        assertNull(p.pickSeconds());
        assertNull(p.graceSeconds());
    }

    @Test
    void refusesValuesTheHostCantUse() {
        assertThrows(IllegalArgumentException.class, () -> plan("{\"picks\":\"THREE\"}"));
        assertThrows(IllegalArgumentException.class, () -> plan("{\"pickSeconds\":-1}"));
        assertThrows(IllegalArgumentException.class, () -> plan("{\"pickSeconds\":\"soon\"}"));
        assertThrows(IllegalArgumentException.class, () -> plan("{\"packs\":[{}]}"));
        assertEquals(3600, plan("{\"graceSeconds\":99999}").graceSeconds(), "an hour at most");
    }

    @Test
    void aSingleSetIsJustItsName() {
        assertEquals(List.of("Bloomburrow"), plan("{\"product\":\"Bloomburrow\"}").answers("Block", ONE_SET));
    }

    @Test
    void aBlockWithCombinationsAnswersWithOne() {
        assertEquals(List.of("Innistrad", "AVR/DKA/ISD"), plan("{\"product\":\"Innistrad\",\"packs\":[\"AVR\",\"DKA\",\"ISD\"]}").answers("Block", THREE_SETS));
        assertEquals(List.of("Innistrad", "AVR/AVR/AVR"), plan("{\"product\":\"Innistrad\"}").answers("FantasyBlock", THREE_SETS), "Forge's first combination");
        assertThrows(IllegalArgumentException.class, () -> plan("{\"product\":\"Innistrad\",\"packs\":[\"ISD\",\"ISD\",\"AVR\"]}").answers("Block", THREE_SETS), "Forge doesn't offer it");
        assertThrows(IllegalArgumentException.class, () -> plan("{\"product\":\"Innistrad\",\"packs\":[\"AVR\",\"AVR\"]}").answers("Block", THREE_SETS), "three packs");
    }

    @Test
    void aBlockWithoutCombinationsAnswersEachPack() {
        assertEquals(List.of("Big block", "D", "A", "A"), plan("{\"product\":\"Big block\",\"packs\":[\"D\",\"A\",\"A\"]}").answers("Block", FOUR_SETS));
        assertEquals(List.of("Big block", "A", "A", "A"), plan("{\"product\":\"Big block\"}").answers("Block", FOUR_SETS));
        assertThrows(IllegalArgumentException.class, () -> plan("{\"product\":\"Big block\",\"packs\":[\"D\",\"A\",\"Z\"]}").answers("Block", FOUR_SETS));
    }

    @Test
    void otherPoolsAnswerWithTheirNameOrNothing() {
        assertEquals(List.of(), plan("{}").answers("Full", null));
        assertEquals(List.of("Vintage Cube"), plan("{\"product\":\"Vintage Cube\"}").answers("Custom", null));
        assertEquals(List.of("Ravnica"), plan("{\"product\":\"Ravnica\"}").answers("Chaos", null));
        assertEquals(List.of("thepaupercube"), plan("{\"product\":\"thepaupercube\"}").answers("Import", null));
        assertThrows(IllegalArgumentException.class, () -> plan("{}").answers("Custom", null), "a cube to choose");
        assertThrows(IllegalArgumentException.class, () -> plan("{\"product\":\"Nowhere\"}").answers("Block", null), "no such block");
    }
}
