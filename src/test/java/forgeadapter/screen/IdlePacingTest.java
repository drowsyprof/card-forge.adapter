package forgeadapter.screen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IdlePacingTest {
    @Test
    void waitsForLibGdxGraphics() {
        // The idle thread used to read Gdx.graphics before libGDX had set it, and died.
        assertFalse(IdlePacing.turnOff(false, null));
    }

    @Test
    void turnsOffOnlyWhenUnwatchedAndOn() {
        assertTrue(IdlePacing.turnOff(false, true));
        assertFalse(IdlePacing.turnOff(false, false));
        assertFalse(IdlePacing.turnOff(true, true));
    }
}
