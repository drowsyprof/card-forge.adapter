package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DraftPassTest {
    @Test
    void passesLeftThenRightThenLeft() {
        assertEquals("left", DraftPass.direction(1));
        assertEquals("right", DraftPass.direction(2));
        assertEquals("left", DraftPass.direction(3));
        assertEquals("right", DraftPass.direction(4));
    }
}
