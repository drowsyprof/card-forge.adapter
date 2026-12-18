package forgeadapter.web;

import forge.card.MagicColor;
import forge.card.mana.ManaAtom;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ViewJsonManaTest {
    @Test
    void floatingColorlessManaIsSent() {
        // PlayerView keys its pool as ManaPool does, by ManaAtom's types: colorless is 1 << 5, not MagicColor.COLORLESS.
        Map<Byte, Integer> pool = Map.of((byte) ManaAtom.COLORLESS, 1, (byte) ManaAtom.RED, 2, MagicColor.COLORLESS, 7);
        assertEquals("{\"R\":2,\"C\":1}", ViewJson.mana(b -> pool.getOrDefault(b, 0)).toString());
    }

    @Test
    void poolLettersNameManaTypes() {
        // The letters the client sends back to spend from the pool are those the pool is sent with.
        assertEquals((byte) ManaAtom.WHITE, ViewJson.manaType("W"));
        assertEquals((byte) ManaAtom.BLUE, ViewJson.manaType("U"));
        assertEquals((byte) ManaAtom.BLACK, ViewJson.manaType("B"));
        assertEquals((byte) ManaAtom.RED, ViewJson.manaType("R"));
        assertEquals((byte) ManaAtom.GREEN, ViewJson.manaType("G"));
        assertEquals((byte) ManaAtom.COLORLESS, ViewJson.manaType("C"));
        for (String bad : new String[] {null, "", "r", "X", "S", "WU"}) assertNull(ViewJson.manaType(bad));
        Map<Byte, Integer> pool = Map.of(ViewJson.manaType("G"), 3);
        assertEquals("{\"G\":3}", ViewJson.mana(b -> pool.getOrDefault(b, 0)).toString());
    }
}
