package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupAskerTest {
    @Test
    void onlyAPacketSetupTreatsBoosterQuestionsAsPackets() {
        assertTrue(SetupAsker.packetChoice(true, "Choose booster 1"));
        assertFalse(SetupAsker.packetChoice(false, "Peek at a booster pack with Whispergear Sneak?"), "a draft's question");
        assertFalse(SetupAsker.packetChoice(true, "Choose Block"));
        assertFalse(SetupAsker.packetChoice(true, null));
    }

    @Test
    void forgesRevealAsksForNoneOfTheItems() {
        assertTrue(SetupAsker.isReveal(-1, -1));
        assertFalse(SetupAsker.isReveal(1, 1));
        assertFalse(SetupAsker.isReveal(0, 1));
    }

    @Test
    void scriptedAnswersNeverAskThePage() {
        Session page = new Session(0);
        SetupAsker a = new SetupAsker(page);
        a.begin(List.of(), false, false, false);
        a.script(List.of("Innistrad", "AVR/DKA/ISD", "cube-id"));
        assertEquals(List.of("Innistrad (block)"), a.getChoices("Choose Block", 0, 1, List.of("Bloomburrow (set)", "Innistrad (block)"), null, null), "matched to the label without Forge's suffix");
        assertEquals(List.of("AVR/DKA/ISD"), a.getChoices("Choose set combination", 0, 1, List.of("AVR/AVR/AVR", "AVR/DKA/ISD"), null, null));
        assertEquals("cube-id", a.input("CubeCobra id:", "", null, false));
        assertNull(a.scriptMiss());
        assertEquals(List.of(), a.getChoices("Choose a set for pack 1", 0, 1, List.of("A"), null, null), "nothing left to answer with");
        assertTrue(a.scriptMiss().contains("Choose a set for pack 1"));
    }

    @Test
    void aScriptedAnswerForgeDoesntOfferEndsTheSetup() {
        SetupAsker a = new SetupAsker(new Session(0));
        a.begin(List.of(), false, false, false);
        a.script(List.of("Nowhere"));
        assertEquals(List.of(), a.getChoices("Choose Block", 0, 1, List.of("Bloomburrow (set)"), null, null));
        assertTrue(a.scriptMiss().contains("Nowhere"));
        a.begin(List.of(), false, false, false);
        assertNull(a.scriptMiss(), "a new setup starts clean");
    }

    @Test
    void forgesMessageSaysWhyAScriptedSetupStopped() {
        SetupAsker a = new SetupAsker(new Session(0));
        a.begin(List.of(), false, false, false);
        a.script(List.of());
        assertEquals(0, a.option("No custom draft files found.", List.of("OK"), 0));
        assertEquals("No custom draft files found.", a.scriptMiss());
    }
}
