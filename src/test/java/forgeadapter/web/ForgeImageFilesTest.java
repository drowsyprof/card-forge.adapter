package forgeadapter.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ForgeImageFilesTest {
    private static final String PICS = "/cache/pics/cards/";

    @Test
    void scryfallImagesOfWholeCardsAreSavedAsFullborder() {
        assertEquals(PICS + "M11/Lightning Bolt.fullborder.jpg",
            ForgeImageFiles.destFor("https://cards.scryfall.io/normal/front/a/b/ab.jpg?1", PICS + "M11/Lightning Bolt.full.jpg"));
        assertEquals(PICS + "M11/Lightning Bolt.fullborder.jpg",
            ForgeImageFiles.destFor("https://api.scryfall.com/cards/m11/149?format=image&version=normal", PICS + "M11/Lightning Bolt.full.jpg"));
    }

    @Test
    void artCropsAndTokensKeepTheirNames() {
        assertEquals(PICS + "M11/Lightning Bolt.artcrop.jpg",
            ForgeImageFiles.destFor("https://cards.scryfall.io/art_crop/front/a/b/ab.jpg", PICS + "M11/Lightning Bolt.artcrop.jpg"));
        assertEquals("/cache/pics/tokens/M11/w_1_1_soldier.jpg",
            ForgeImageFiles.destFor("https://api.scryfall.com/cards/tm11/1?format=image", "/cache/pics/tokens/M11/w_1_1_soldier.jpg"));
    }

    @Test
    void otherSourcesKeepForgesName() {
        assertEquals(PICS + "X/Card.full.jpg", ForgeImageFiles.destFor("https://example.org/Card.full.jpg", PICS + "X/Card.full.jpg"));
        assertEquals(PICS + "X/Card.fullborder.jpg", ForgeImageFiles.destFor("https://example.org/Card.fullborder.jpg", PICS + "X/Card.full.jpg"));
    }

    @Test
    void forgesOldImageServerIsSkipped() {
        assertFalse(ForgeImageFiles.tried("https://downloads.cardforge.org/images/cards/AFR/Card.full.jpg"));
        assertTrue(ForgeImageFiles.tried("https://cards.scryfall.io/normal/front/a/b/ab.jpg"));
        assertFalse(ForgeImageFiles.tried(null));
    }
}
