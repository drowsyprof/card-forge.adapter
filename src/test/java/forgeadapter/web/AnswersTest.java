package forgeadapter.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class AnswersTest {
    private static JsonElement json(String s) { return JsonParser.parseString(s); }

    // ---------- Sideboarding ----------

    @org.junit.jupiter.api.Test
    void sideboardingMovesOnlyThePlayersOwnCards() {
        int[] owned = {4, 2, 17};
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[]{3, 2, 17}, Answers.sideboardMain(json("[3, 2, 17]"), owned));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[]{0, 0, 0}, Answers.sideboardMain(json("[0, 0, 0]"), owned), "sizes are Forge's to check");
        org.junit.jupiter.api.Assertions.assertNull(Answers.sideboardMain(json("[5, 2, 17]"), owned), "more copies than the player has");
        org.junit.jupiter.api.Assertions.assertNull(Answers.sideboardMain(json("[4, 2]"), owned), "one count per card");
        org.junit.jupiter.api.Assertions.assertNull(Answers.sideboardMain(json("[-1, 2, 17]"), owned));
        org.junit.jupiter.api.Assertions.assertNull(Answers.sideboardMain(json("{}"), owned));
    }

    // ---------- Picking options ----------

    @Test
    void indexesAcceptsADistinctSelectionWithinTheLimits() {
        assertEquals(List.of(2, 0), Answers.indexes(json("[2,0]"), 3, 1, 2));
        assertEquals(List.of(), Answers.indexes(json("[]"), 3, 0, 1));
    }

    @Test
    void indexesRejectsTooFewTooManyRepeatsAndOutOfRange() {
        assertNull(Answers.indexes(json("[]"), 3, 1, 1), "too few");
        assertNull(Answers.indexes(json("[0,1]"), 3, 1, 1), "too many");
        assertNull(Answers.indexes(json("[1,1]"), 3, 1, 2), "the same option twice");
        assertNull(Answers.indexes(json("[3]"), 3, 1, 1), "past the end");
        assertNull(Answers.indexes(json("[-1]"), 3, 1, 1), "negative");
    }

    @Test
    void indexesRejectsAnythingThatIsNotAListOfWholeNumbers() {
        assertNull(Answers.indexes(null, 3, 0, 1));
        assertNull(Answers.indexes(json("null"), 3, 0, 1));
        assertNull(Answers.indexes(json("0"), 3, 0, 1));
        assertNull(Answers.indexes(json("[\"0\"]"), 3, 0, 1));
        assertNull(Answers.indexes(json("[0.5]"), 3, 0, 1));
        assertNull(Answers.indexes(json("[[0]]"), 3, 0, 1));
    }

    @Test
    void indexesAllowsFewerThanMinWhenThereAreNotEnoughOptions() {
        // Forge sometimes asks for more than exist; every option is then the most that can be chosen.
        assertEquals(List.of(0), Answers.indexes(json("[0]"), 1, 2, 2));
    }

    @Test
    void amountsNeedsOneNonNegativeWholeNumberPerOption() {
        assertArrayEquals(new int[]{2, 0, 1}, Answers.amounts(json("[2,0,1]"), 3));
        assertNull(Answers.amounts(json("[2,0]"), 3), "too short");
        assertNull(Answers.amounts(json("[2,0,1,0]"), 3), "too long");
        assertNull(Answers.amounts(json("[2,-1,2]"), 3), "negative");
        assertNull(Answers.amounts(json("[2,0.5,1]"), 3), "fraction");
        assertNull(Answers.amounts(json("\"skip\""), 3), "not a list");
    }

    // ---------- Combat damage ----------

    /** Two 2/2 blockers, no defender offered: a creature without trample. */
    private static final Answers.CombatRules NO_TRAMPLE = new Answers.CombatRules(new int[]{2, 2}, false, false, false);
    /** Two 2/2 blockers and the defending player: a creature with trample. */
    private static final Answers.CombatRules TRAMPLE = new Answers.CombatRules(new int[]{2, 2, 20}, true, false, false);

    @Test
    void theDefaultSplitIsAlwaysAllowed() {
        for (Answers.CombatRules rules : List.of(NO_TRAMPLE, TRAMPLE, new Answers.CombatRules(new int[]{2, 2}, false, true, false))) {
            for (int total = 0; total <= 30; total++) assertEquals(total, java.util.Arrays.stream(Answers.defaultCombatDamage(total, rules)).sum(), "all of it assigned");
        }
        // Lethal to each blocker, the rest to the player.
        assertArrayEquals(new int[]{2, 2, 1}, Answers.defaultCombatDamage(5, TRAMPLE));
        // No player to take the rest: it goes to the last blocker.
        assertArrayEquals(new int[]{2, 3}, Answers.defaultCombatDamage(5, NO_TRAMPLE));
    }

    // ---------- Dividing an amount ----------

    @Test
    void atLeastOneMeansEveryTargetGetsSome() {
        int[] max = {3, 3};
        assertArrayEquals(new int[]{2, 1}, Answers.defaultGenericAmount(max, 3, true));
        assertArrayEquals(new int[]{3, 0}, Answers.defaultGenericAmount(max, 3, false));
    }

    @Test
    void aNumberNamedOutrightMustBeWithinTheBounds() {
        // An X of 12 past Forge's list of 0 to 9, with X allowed up to 99.
        assertEquals(12, Answers.number(JsonParser.parseString("{\"number\": 12}"), 0, 99));
        assertNull(Answers.number(JsonParser.parseString("{\"number\": 100}"), 0, 99), "above the bounds");
        assertNull(Answers.number(JsonParser.parseString("{\"number\": 0}"), 1, 99), "below the bounds");
        assertNull(Answers.number(JsonParser.parseString("{\"number\": 2.5}"), 0, 99), "not whole");
        assertNull(Answers.number(JsonParser.parseString("{\"number\": \"3\"}"), 0, 99), "not a number");
        assertNull(Answers.number(JsonParser.parseString("[3]"), 0, 99), "an index answer");
    }
}
