package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A stack item's kind, which the client uses to hold each spell cast mid-board. */
class ViewJsonStackTest {
    @Test
    void aSpellIsNeitherAbilityNorTrigger() { assertEquals("spell", ViewJson.stackKind(false, false)); }

    @Test
    void anActivatedAbility() { assertEquals("activated", ViewJson.stackKind(true, false)); }

    @Test
    void aTriggerIsTriggeredWhateverItsAbilityFlag() {
        assertEquals("triggered", ViewJson.stackKind(true, true));
        assertEquals("triggered", ViewJson.stackKind(false, true));
    }
}
