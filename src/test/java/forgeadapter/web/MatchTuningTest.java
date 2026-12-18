package forgeadapter.web;

import forge.game.GameRules;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A game's length: Forge's GameRules default to a match of three, which a single game must not keep. */
class MatchTuningTest {
    /** GameRules loads Forge's GameType, whose names come from Forge's localizer: its English files, nothing else of Forge. */
    @BeforeAll
    static void english() {
        // Forge's res is in vendor/forge once build-forge.mjs has run; a checkout without it skips these tests.
        java.nio.file.Path languages = java.nio.file.Path.of("vendor/forge/forge-gui/res/languages").toAbsolutePath().normalize();
        assumeTrue(java.nio.file.Files.isDirectory(languages), "Forge's res isn't built (node scripts/build-forge.mjs)");
        forge.util.Localizer.getInstance().initialize("en-US", languages + "/");
    }

    private static int games(MatchTuning t) {
        GameRules r = new GameRules(null);
        t.rules(r);
        return r.getGamesPerMatch();
    }

    @Test
    void aLobbyStartThatIsNoMatchPlaysOneGame() {
        assertEquals(3, new GameRules(null).getGamesPerMatch(), "Forge's default, which a single game must not keep");
        assertEquals(1, games(MatchTuning.ONE_GAME));
    }

    @Test
    void aLobbyMatchPlaysItsGames() {
        assertEquals(3, games(new LobbyMatch(3, true)));
    }
}
