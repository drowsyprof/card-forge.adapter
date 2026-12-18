package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PackImagesTest {
    @Test
    void groupsForgesBoosterPicturesBySetWithTheWrappersInOrder() {
        Map<String, List<String>> sets = PackImages.parse(List.of(
            "KTK_2.jpg", "KTK_10.jpg", "KTK_1.jpg",
            "LEA.jpg",
            "",
            "https://example.org/boosters/m21_1.png",
            "10E_1.jpg"));
        assertEquals(List.of("KTK_1.jpg", "KTK_2.jpg", "KTK_10.jpg"), sets.get("KTK"));
        assertEquals(List.of("LEA.jpg"), sets.get("LEA"));
        // A whole URL is listed by its file name, under the set code in upper case.
        assertEquals(List.of("m21_1.png"), sets.get("M21"));
        // A set code that starts with a digit is still a set code.
        assertEquals(List.of("10E_1.jpg"), sets.get("10E"));
        assertNull(sets.get(""));
    }

    @Test
    void theUrlCarriesForgesBoosterKeyWithTheFilesExtension() {
        assertEquals("/img?key=b%3AKTK_1.jpg", PackImages.url("KTK_1.jpg"));
    }
}
