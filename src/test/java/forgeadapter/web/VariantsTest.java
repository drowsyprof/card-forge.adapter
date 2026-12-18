package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VariantsTest {
    @Test
    void codesNameForgesVariants() {
        assertEquals(Set.of("Archenemy", "Planechase"), Variants.parse(List.of("archenemy", "planechase")));
        assertEquals(Set.of("MoJhoSto"), Variants.parse(List.of("mojhosto")));
        assertThrows(IllegalArgumentException.class, () -> Variants.parse(List.of("commander")), "the format isn't a variant code");
        for (var e : Variants.CODES.entrySet()) assertEquals(e.getKey(), Variants.code(e.getValue()));
        assertNull(Variants.code("Commander"));
    }

    @Test
    void forgesGameTypesHaveTheseNames() {
        // Variants names GameTypes by name; these must be Forge's (GameType.valueOf in WebHost).
        Set<String> forge = new java.util.HashSet<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("vendor/forge/forge-game/src/main/java/forge/game/GameType.java"))) {
                var m = java.util.regex.Pattern.compile("^\\s{4}([A-Z][A-Za-z]+)\\s*\\(").matcher(line);
                if (m.find()) forge.add(m.group(1));
            }
        } catch (java.io.IOException e) { return; } // no Forge checkout: nothing to check against
        for (String t : Variants.CODES.values()) assertTrue(forge.contains(t), t);
    }

    @Test
    void forgesLobbyPairsCantBePlayedTogether() {
        // GameLobby.applyVariant unticks these.
        assertNotNull(Variants.conflict(Set.of("Archenemy", "ArchenemyRumble")));
        assertNotNull(Variants.conflict(Set.of("TwoHeadedGiant", "Planechase")));
        assertNotNull(Variants.conflict(Set.of("TwoHeadedGiant", "Archenemy")));
        assertNotNull(Variants.conflict(Set.of("Vanguard", "MomirBasic")));
        assertNotNull(Variants.conflict(Set.of("MomirBasic", "MoJhoSto")));
        assertNotNull(Variants.conflict(Set.of("Commander", "MomirBasic")));
        assertNotNull(Variants.conflict(Set.of("Commander", "Brawl")));
        assertNotNull(Variants.conflict(Set.of("DuelCommander", "Commander")));
        assertNotNull(Variants.conflict(Set.of("TwoHeadedGiant", "DuelCommander")));
        assertNotNull(Variants.conflict(Set.of("DuelCommander", "MomirBasic")));
        // And these it leaves ticked together.
        assertNull(Variants.conflict(Set.of("Archenemy", "Commander")));
        assertNull(Variants.conflict(Set.of("TwoHeadedGiant", "Commander")), "Two-Headed Giant Commander");
        assertNull(Variants.conflict(Set.of("ArchenemyRumble", "Commander", "Planechase")));
        assertNull(Variants.conflict(Set.of("Vanguard", "Planechase", "Archenemy")));
        assertNull(Variants.conflict(Set.of("MomirBasic", "Planechase")));
        assertNull(Variants.conflict(Set.of()));
    }

    @Test
    void theArchenemyFacesEveryoneElseAsOneTeam() {
        assertArrayEquals(new int[]{1, 0, 1, 1}, Variants.archenemyTeams(4, 1));
        assertArrayEquals(new int[]{0, 1}, Variants.archenemyTeams(2, 0));
        assertThrows(IllegalArgumentException.class, () -> Variants.archenemyTeams(3, 3));
        assertTrue(Variants.hasSchemes(Set.of("Archenemy"), 1, 1));
        assertFalse(Variants.hasSchemes(Set.of("Archenemy"), 0, 1));
        assertTrue(Variants.hasSchemes(Set.of("ArchenemyRumble"), 0, -1), "everyone schemes in a rumble");
        assertFalse(Variants.hasSchemes(Set.of("Planechase"), 0, 0));
    }

    @Test
    void momirAndMoJhoStoDealTheDecks() {
        assertEquals("MomirBasic", Variants.dealer(Set.of("MomirBasic", "Planechase")));
        assertEquals("MoJhoSto", Variants.dealer(Set.of("MoJhoSto")));
        assertNull(Variants.dealer(Set.of("Vanguard")));
    }
}
