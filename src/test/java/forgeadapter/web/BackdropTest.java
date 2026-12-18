package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackdropTest {
    @Test
    void onlyOurNamesBecomeFiles() {
        Path skin = Path.of("/res/skins/default");
        assertEquals(skin.resolve("adv_bg_forest.jpg"), Backdrop.file(skin, "forest"));
        assertNull(Backdrop.file(skin, "../secret"));
        assertTrue(Backdrop.NAMES.size() == 10);
    }
}
