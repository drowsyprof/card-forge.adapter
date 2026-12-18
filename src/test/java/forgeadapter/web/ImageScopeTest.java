package forgeadapter.web;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ImageScopeTest {
    private static ImageScope read(String json) {
        return ImageScope.from(JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void noScopeIsEverySet() {
        assertEquals(ImageScope.ALL, read("{}"));
        assertEquals(ImageScope.ALL, read("{\"scope\":null}"));
        assertEquals(ImageScope.ALL, read("{\"scope\":{\"kind\":\"all\"}}"));
    }

    @Test
    void aFormatByName() {
        ImageScope s = read("{\"scope\":{\"kind\":\"format\",\"format\":\" Modern \"}}");
        assertEquals("format", s.kind());
        assertEquals("Modern", s.format());
        assertEquals("{\"kind\":\"format\",\"format\":\"Modern\"}", s.toJson().toString());
    }

    @Test
    void chosenSetsWithoutRepeats() {
        ImageScope s = read("{\"scope\":{\"kind\":\"sets\",\"sets\":[\"M11\",\"ZEN\",\"M11\",\"\",3]}}");
        assertEquals(List.of("M11", "ZEN", "3"), s.sets());
        assertEquals("{\"kind\":\"sets\",\"sets\":[\"M11\",\"ZEN\",\"3\"]}", s.toJson().toString());
    }

    @Test
    void badScopesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> read("{\"scope\":{\"kind\":\"format\"}}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"scope\":{\"kind\":\"sets\",\"sets\":[]}}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"scope\":{\"kind\":\"cube\"}}"));
        assertThrows(IllegalArgumentException.class, () -> read("{\"scope\":\"all\"}"));
    }
}
