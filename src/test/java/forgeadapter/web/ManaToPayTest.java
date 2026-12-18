package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManaToPayTest {
    @Test
    void aListOfNumbersMayEndWithForgesOther() {
        assertTrue(ManaToPay.isNumberList(List.of(0, 1, 2)));
        assertTrue(ManaToPay.isNumberList(List.<Object>of(0, 1, 2, "Other...")));
        assertFalse(ManaToPay.isNumberList(List.<Object>of("Other...", 1)), "text only as the last option");
        assertFalse(ManaToPay.isNumberList(List.of("Destroy", "Exile")));
        assertFalse(ManaToPay.isNumberList(List.of()));
        assertFalse(ManaToPay.isNumberList(List.<Object>of("Other...")), "no number at all");
    }

    @Test
    void aSpellCastWhileSomethingResolvesIsTheOneAsked() {
        // Miracle: the trigger resolves and casts the card, which then asks for X.
        assertEquals(ManaToPay.Look.CASTING, ManaToPay.lookAt(true, false));
        assertEquals(ManaToPay.Look.CASTING, ManaToPay.lookAt(false, false));
        assertEquals(ManaToPay.Look.RESOLVING, ManaToPay.lookAt(true, true), "Well of Lost Dreams");
    }

    @Test
    void anAbilitysXIsFoundAlongTheResolvingAbilitysChain() {
        // Halo Forager: the trigger's own ability pays {X}; a sub-ability further down may be the one instead.
        java.util.Map<String, String> next = java.util.Map.of("trigger", "draw", "draw", "pay X");
        assertEquals("trigger", ManaToPay.firstWithX("trigger", next::get, a -> a.equals("trigger")));
        assertEquals("pay X", ManaToPay.firstWithX("trigger", next::get, a -> a.equals("pay X")));
        assertEquals(null, ManaToPay.firstWithX("trigger", next::get, a -> false));
        assertEquals(null, ManaToPay.firstWithX(null, next::get, a -> true));
    }
}
