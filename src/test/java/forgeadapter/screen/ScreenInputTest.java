package forgeadapter.screen;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import forgeadapter.screen.ScreenInput.Call;
import forgeadapter.screen.ScreenInput.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScreenInputTest {
    private static List<Call> calls(String json) {
        JsonObject m = JsonParser.parseString(json).getAsJsonObject();
        return ScreenInput.calls(m, 1280, 720);
    }

    @Test
    void positionsAreFractionsOfTheWindow() {
        Call c = calls("{\"kind\":\"move\",\"x\":0.5,\"y\":0.25}").get(0);
        assertEquals(Kind.CURSOR, c.kind());
        assertEquals(640, c.x());
        assertEquals(180, c.y());
    }

    @Test
    void positionsOutsideThePictureAreKeptAtItsEdge() {
        Call c = calls("{\"kind\":\"move\",\"x\":-0.2,\"y\":1.5}").get(0);
        assertEquals(0, c.x());
        assertEquals(720, c.y());
    }

    @Test
    void aClickMovesTheCursorThenPresses() {
        List<Call> out = calls("{\"kind\":\"down\",\"x\":0.1,\"y\":0.1,\"button\":0}");
        assertEquals(Kind.CURSOR, out.get(0).kind());
        assertEquals(new Call(Kind.BUTTON, 0, 0, 0, ScreenInput.PRESS, 0), out.get(1));
    }

    @Test
    void theDomsRightAndMiddleButtonsAreGlfwsTheOtherWayRound() {
        assertEquals(1, calls("{\"kind\":\"up\",\"button\":2}").get(1).a());
        assertEquals(2, calls("{\"kind\":\"up\",\"button\":1}").get(1).a());
        assertTrue(calls("{\"kind\":\"up\",\"button\":7}").isEmpty());
    }

    @Test
    void keysUseGlfwCodesAndModifiers() {
        Call c = calls("{\"kind\":\"key\",\"code\":\"KeyW\",\"action\":\"down\",\"mods\":{\"shift\":true,\"ctrl\":true}}").get(0);
        assertEquals(new Call(Kind.KEY, 0, 0, 'W', ScreenInput.PRESS, ScreenInput.MOD_SHIFT | ScreenInput.MOD_CONTROL), c);
        assertEquals(256, calls("{\"kind\":\"key\",\"code\":\"Escape\",\"action\":\"up\"}").get(0).a());
        assertEquals(ScreenInput.RELEASE, calls("{\"kind\":\"key\",\"code\":\"Escape\",\"action\":\"up\"}").get(0).b());
        assertEquals(ScreenInput.REPEAT, calls("{\"kind\":\"key\",\"code\":\"ArrowUp\",\"action\":\"repeat\"}").get(0).b());
        assertTrue(calls("{\"kind\":\"key\",\"code\":\"Lang1\",\"action\":\"down\"}").isEmpty());
    }

    @Test
    void textIsOneCharacterCallPerCodePointWithoutControlCharacters() {
        List<Call> out = calls("{\"kind\":\"text\",\"text\":\"a\\u00e9\\n\"}");
        assertEquals(2, out.size());
        assertEquals('a', out.get(0).a());
        assertEquals(0xe9, out.get(1).a());
    }

    @Test
    void aWheelNotchDownIsOneStepDownInGlfw() {
        Call c = calls("{\"kind\":\"wheel\",\"x\":0.5,\"y\":0.5,\"dy\":100}").get(1);
        assertEquals(Kind.SCROLL, c.kind());
        assertEquals(-1, c.y());
    }

    @Test
    void unknownInputDoesNothing() {
        assertTrue(calls("{\"kind\":\"dance\"}").isEmpty());
    }
}
