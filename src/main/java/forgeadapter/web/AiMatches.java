package forgeadapter.web;

import forge.LobbyPlayer;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameEndReason;
import forge.game.GameOutcome;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.player.RegisteredPlayer;
import forge.player.GamePlayerUtil;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A match between two of Forge's AIs, played off-screen as Forge's own simulator plays
 * one (forge-gui-desktop SimulateMatch.simulateSingleMatch): a Match of headless games
 * (Game.setNoGUIUser), each given GameRules' sim timeout and ended as a draw past it. The match
 * runs until matchOver says so, since Forge's Match counts only wins.
 */
final class AiMatches {
    private AiMatches() { }

    /** Each game runs on this thread, so a game past its time can be left to stop on its own. */
    private static final ExecutorService GAMES = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "ai-match-game");
        t.setDaemon(true);
        return t;
    });

    /**
     * Whether a match off the table is over: someone has won most of its games, or it has run its games
     * and two more for draws (Forge's own match counts only wins, so a drawn game is replayed). A bracket
     * match needs a winner: it goes on to four games past its length (the app's
     * the app, which then decides it).
     */
    static boolean matchOver(int winsA, int winsB, int draws, int gamesPerMatch, boolean needWinner) {
        int toWin = gamesPerMatch / 2 + 1, played = winsA + winsB + draws;
        if (winsA >= toWin || winsB >= toWin) return true;
        if (!needWinner) return played >= gamesPerMatch + 2;
        return played >= gamesPerMatch + 4 || (played >= gamesPerMatch + 2 && winsA != winsB);
    }

    /** What a match came to: a's wins, b's wins, draws. */
    record Result(int winsA, int winsB, int draws) { }

    /** Called after each game with the match so far. */
    interface Progress { void game(Result soFar); }

    static Result aiMatch(Deck a, String nameA, Deck b, String nameB, int gamesPerMatch, boolean needWinner, Progress progress)
            throws InterruptedException {
        return aiMatch(GameType.Tournament, a, nameA, b, nameB, gamesPerMatch, needWinner, progress);
    }

    /** A player of an off-screen match, with the variants' setup where there are any. */
    private static RegisteredPlayer seat(Deck deck, java.util.Set<GameType> variants) {
        if (variants.isEmpty()) return new RegisteredPlayer(deck);
        return RegisteredPlayer.forVariants(2, variants, deck, null, false, null, null);
    }

    /** As above, under a game type: Forge's Tournament for Constructed decks, Draft for a table draft's, CommanderDraft for a Commander draft's. */
    static Result aiMatch(GameType type, Deck a, String nameA, Deck b, String nameB, int gamesPerMatch, boolean needWinner, Progress progress)
            throws InterruptedException {
        GameRules rules = new GameRules(type);
        rules.setGamesPerMatch(gamesPerMatch);
        // A Commander draft's games have Commander's rules: the commanders in the command zone, 40 life
        // (RegisteredPlayer.forVariants), as HostedMatch applies the variant for a game at a table.
        java.util.EnumSet<GameType> variants = type == GameType.CommanderDraft ? java.util.EnumSet.of(GameType.Commander) : java.util.EnumSet.noneOf(GameType.class);
        rules.setAppliedVariants(variants);
        // Copies: Forge's Match changes a player's deck in place when it sideboards between games (Match.prepareAllZones).
        RegisteredPlayer pa = seat(new Deck(a), variants), pb = seat(new Deck(b), variants);
        pa.setPlayer(GamePlayerUtil.createAiPlayer(nameA));
        pb.setPlayer(GamePlayerUtil.createAiPlayer(nameB));
        Match match = new Match(rules, List.of(pa, pb), nameA + " vs " + nameB);
        LobbyPlayer first = pa.getPlayer();
        int wa = 0, wb = 0, d = 0;
        while (!matchOver(wa, wb, d, gamesPerMatch, needWinner)) {
            Game g = match.createGame();
            g.setNoGUIUser();
            Future<?> f = GAMES.submit(() -> match.startGame(g));
            try {
                f.get(rules.getSimTimeout(), TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                System.out.printf("AI match: %s vs %s ran past %d s, a draw.%n", nameA, nameB, rules.getSimTimeout());
                g.setGameOver(GameEndReason.Draw);
                try { f.get(30, TimeUnit.SECONDS); } catch (TimeoutException | java.util.concurrent.ExecutionException ignored) { f.cancel(true); }
            } catch (java.util.concurrent.ExecutionException e) {
                System.err.println("AI match: a game of " + nameA + " vs " + nameB + " failed, a draw:");
                e.getCause().printStackTrace();
                g.setGameOver(GameEndReason.Draw);
            }
            GameOutcome o = g.getOutcome();
            LobbyPlayer winner = o == null || o.isDraw() ? null : o.getWinningLobbyPlayer();
            System.out.printf("AI match: %s vs %s, game %d: %s, turn %d, %s.%n", nameA, nameB, wa + wb + d + 1,
                winner == null ? "a draw" : winner.getName() + " won", o == null ? 0 : o.getLastTurnNumber(), o == null ? "no outcome" : o.getWinCondition());
            if (winner == null) d++;
            else if (winner.equals(first)) wa++;
            else wb++;
            if (progress != null) progress.game(new Result(wa, wb, d));
        }
        return new Result(wa, wb, d);
    }
}
