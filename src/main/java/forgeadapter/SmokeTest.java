package forgeadapter;

import forge.deck.Deck;
import forge.deck.io.DeckSerializer;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.player.RegisteredPlayer;
import forge.localinstance.properties.ForgeConstants;
import forge.player.GamePlayerUtil;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * Starts Forge headless and plays one AI-vs-AI game with two of Forge's precon decks.
 * Usage: mvn -q exec:java [-Dexec.args="deckA.dck deckB.dck"]
 */
public final class SmokeTest {
    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        Path res = ForgeRuntime.defaultRes();
        AppDirs dirs = ForgeRuntime.start(res);
        long t1 = System.currentTimeMillis();
        System.out.printf("Forge %s started in %d ms.%n", forge.util.BuildInfo.getVersionString(), t1 - t0);
        System.out.println("  res:   " + res);
        System.out.println("  install: " + dirs.assets);
        System.out.println("  user:  " + ForgeConstants.USER_DIR);
        System.out.println("  cache: " + ForgeConstants.CACHE_DIR);

        File precons = res.resolve("quest/precons").toFile();
        String a = args.length > 0 ? args[0] : "Abzan Siege.dck";
        String b = args.length > 1 ? args[1] : "Air Forces.dck";
        Deck deckA = DeckSerializer.fromFile(new File(precons, a));
        Deck deckB = DeckSerializer.fromFile(new File(precons, b));

        GameRules rules = new GameRules(GameType.Constructed);
        RegisteredPlayer pa = new RegisteredPlayer(deckA);
        pa.setPlayer(GamePlayerUtil.createAiPlayer("AI 1 (" + deckA.getName() + ")"));
        RegisteredPlayer pb = new RegisteredPlayer(deckB);
        pb.setPlayer(GamePlayerUtil.createAiPlayer("AI 2 (" + deckB.getName() + ")"));
        Match match = new Match(rules, List.of(pa, pb), "Smoke test");

        Game game = match.createGame();
        game.setNoGUIUser();
        match.startGame(game);
        long t2 = System.currentTimeMillis();

        if (game.getOutcome() == null) {
            System.out.println("Game did not finish.");
            System.exit(1);
        }
        String result = game.getOutcome().isDraw() ? "Draw" : game.getOutcome().getWinningLobbyPlayer().getName() + " won";
        System.out.printf("%s on turn %d (%s). Game took %d ms.%n", result, game.getPhaseHandler().getTurn(), game.getOutcome().getWinCondition(), t2 - t1);
        System.exit(0);
    }
}
