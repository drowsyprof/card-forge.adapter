package forgeadapter.screen;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Turns the browser's input on a streamed screen (an adventureInput message, in the DOM's terms:
 * KeyboardEvent.code, MouseEvent.button, positions as fractions of the picture) into the GLFW
 * callbacks a libGDX window would have had. See docs/adapter-protocol.md.
 */
public final class ScreenInput {
    private ScreenInput() { }

    public enum Kind { CURSOR, BUTTON, SCROLL, KEY, CHAR, FOCUS }

    /**
     * One GLFW callback. CURSOR: x, y in window points. BUTTON: a = button, b = action, c = mods.
     * SCROLL: x, y offsets. KEY: a = key, b = action, c = mods. CHAR: a = code point. FOCUS: a = 1 or 0.
     */
    public record Call(Kind kind, double x, double y, int a, int b, int c) {
        static Call of(Kind kind, int a, int b, int c) { return new Call(kind, 0, 0, a, b, c); }
    }

    // GLFW's values (glfw3.h).
    static final int RELEASE = 0, PRESS = 1, REPEAT = 2;
    static final int MOD_SHIFT = 1, MOD_CONTROL = 2, MOD_ALT = 4, MOD_SUPER = 8;

    /** The calls for one message, for a window width by height points. Empty for input it doesn't know. */
    public static List<Call> calls(JsonObject m, double width, double height) {
        List<Call> out = new ArrayList<>();
        String kind = str(m, "kind");
        int mods = mods(m);
        switch (kind) {
            case "move" -> out.add(cursor(m, width, height));
            case "down", "up" -> {
                Integer button = button(m.has("button") ? m.get("button").getAsInt() : 0);
                if (button == null) break;
                out.add(cursor(m, width, height));
                out.add(Call.of(Kind.BUTTON, button, kind.equals("down") ? PRESS : RELEASE, mods));
            }
            case "wheel" -> {
                out.add(cursor(m, width, height));
                // A wheel notch is 100 pixels of deltaY in Chromium and 1 in GLFW, which counts up as positive.
                double dx = -num(m, "dx") / 100, dy = -num(m, "dy") / 100;
                out.add(new Call(Kind.SCROLL, clamp(dx, -10, 10), clamp(dy, -10, 10), 0, 0, 0));
            }
            case "key" -> {
                Integer key = KEYS.get(str(m, "code"));
                if (key == null) break;
                int action = switch (str(m, "action")) { case "up" -> RELEASE; case "repeat" -> REPEAT; default -> PRESS; };
                out.add(Call.of(Kind.KEY, key, action, mods));
            }
            case "text" -> str(m, "text").codePoints().filter(cp -> cp >= 32 && cp != 127).forEach(cp -> out.add(Call.of(Kind.CHAR, cp, 0, 0)));
            case "focus" -> out.add(Call.of(Kind.FOCUS, m.has("focused") && m.get("focused").getAsBoolean() ? 1 : 0, 0, 0));
            default -> { }
        }
        return out;
    }

    private static Call cursor(JsonObject m, double width, double height) {
        return new Call(Kind.CURSOR, clamp(num(m, "x"), 0, 1) * width, clamp(num(m, "y"), 0, 1) * height, 0, 0, 0);
    }

    /** GLFW's button for MouseEvent.button: the DOM numbers middle 1 and right 2, GLFW the other way round. */
    static Integer button(int dom) {
        return switch (dom) { case 0 -> 0; case 1 -> 2; case 2 -> 1; case 3 -> 3; case 4 -> 4; default -> null; };
    }

    private static int mods(JsonObject m) {
        if (!m.has("mods") || !m.get("mods").isJsonObject()) return 0;
        JsonObject o = m.getAsJsonObject("mods");
        return (flag(o, "shift") ? MOD_SHIFT : 0) | (flag(o, "ctrl") ? MOD_CONTROL : 0)
            | (flag(o, "alt") ? MOD_ALT : 0) | (flag(o, "meta") ? MOD_SUPER : 0);
    }

    private static boolean flag(JsonObject o, String k) { return o.has(k) && o.get(k).getAsBoolean(); }
    private static String str(JsonObject m, String k) { return m.has(k) && !m.get(k).isJsonNull() ? m.get(k).getAsString() : ""; }
    private static double num(JsonObject m, String k) { return m.has(k) && !m.get(k).isJsonNull() ? m.get(k).getAsDouble() : 0; }
    private static double clamp(double v, double lo, double hi) { return Double.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v)); }

    /** GLFW key codes (glfw3.h) by KeyboardEvent.code. */
    static final Map<String, Integer> KEYS = keys();

    private static Map<String, Integer> keys() {
        Map<String, Integer> k = new java.util.HashMap<>();
        for (char c = 'A'; c <= 'Z'; c++) k.put("Key" + c, (int) c);
        for (char c = '0'; c <= '9'; c++) k.put("Digit" + c, (int) c);
        for (int i = 0; i <= 9; i++) k.put("Numpad" + i, 320 + i);
        for (int i = 1; i <= 12; i++) k.put("F" + i, 289 + i);
        k.putAll(Map.of("Space", 32, "Quote", 39, "Comma", 44, "Minus", 45, "Period", 46, "Slash", 47,
            "Semicolon", 59, "Equal", 61, "BracketLeft", 91, "Backslash", 92));
        k.putAll(Map.of("BracketRight", 93, "Backquote", 96, "Escape", 256, "Enter", 257, "Tab", 258,
            "Backspace", 259, "Insert", 260, "Delete", 261, "ArrowRight", 262, "ArrowLeft", 263));
        k.putAll(Map.of("ArrowDown", 264, "ArrowUp", 265, "PageUp", 266, "PageDown", 267, "Home", 268,
            "End", 269, "NumpadEnter", 335, "ShiftLeft", 340, "ControlLeft", 341, "AltLeft", 342));
        k.putAll(Map.of("MetaLeft", 343, "ShiftRight", 344, "ControlRight", 345, "AltRight", 346, "MetaRight", 347,
            "NumpadDecimal", 330, "NumpadDivide", 331, "NumpadMultiply", 332, "NumpadSubtract", 333, "NumpadAdd", 334));
        return Map.copyOf(k);
    }
}
