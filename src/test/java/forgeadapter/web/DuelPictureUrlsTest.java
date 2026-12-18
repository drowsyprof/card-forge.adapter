package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class DuelPictureUrlsTest {
    @Test
    void theFirstDuelOfTwoRunsHasDifferentUrls() {
        // A browser that cached the last run's duel 1 portrait must not show it for this run's duel 1.
        assertNotEquals(new DuelPictureUrls("a").url(1, "avatar-90001"), new DuelPictureUrls("b").url(1, "avatar-90001"));
    }

    @Test
    void namesThePicture() {
        assertEquals("/adventure/art?run=a&duel=2&name=background", new DuelPictureUrls("a").url(2, "background"));
    }
}
