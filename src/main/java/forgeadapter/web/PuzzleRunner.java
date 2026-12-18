package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.game.GameType;
import forge.localinstance.properties.ForgeConstants;
import io.netty.channel.Channel;
import forgeadapter.web.WebHost.Setup;
import forgeadapter.web.WebHost.PuzzleStart;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;

/**
 * Forge's puzzles (PuzzleFiles), started as Forge's PuzzleScreen starts them.
 *
 * <p>Adapter: one of Forge's modes (docs/adapter-protocol.md, Forge's modes).
 */
final class PuzzleRunner {
    private final Host host;

    PuzzleRunner(Host host) { this.host = host; }

    /**
     * Starts one of Forge's puzzles as Forge's PuzzleScreen does: you in seat 0 and Forge's AI in
     * seat 1, both with empty decks and no opening hand, in a one-game match of GameType.Puzzle. When
     * the game starts, Forge's Puzzle puts its board in place and adds its goal (Puzzle.applyToGame);
     * a win is saved as Forge saves it (Puzzle.savePuzzleSolve).
     */
    private void startPuzzle(String id, Session from) {
        host.setupAsker().cancel();
        Path dir = Path.of(ForgeConstants.PUZZLE_DIR), userDir = Path.of(ForgeConstants.USER_PUZZLE_DIR);
        Path file = PuzzleFiles.file(dir, id);
        host.onSetupThread(() -> {
            try {
                List<String> lines = PuzzleFiles.lines(file);
                boolean completed = PuzzleFiles.completed(userDir, id);
                var puzzle = new forge.gamemodes.puzzle.Puzzle(forge.util.FileSection.parseSections(lines), id, completed);
                PuzzleFiles.Info info = PuzzleFiles.parse(id, lines, completed);
                JsonObject seats = new JsonObject();
                seats.addProperty("deck", info.name());
                com.google.gson.JsonArray opps = new com.google.gson.JsonArray();
                opps.add(info.name());
                seats.add("opponents", opps);
                List<Deck> decks = List.of(new Deck(info.name()), new Deck(info.name()));
                host.replaceGame(SeatPlan.from(seats), decks, new Setup(EnumSet.noneOf(GameType.class), null, false, null, -1, null, null), new PuzzleStart(puzzle, info), null, null);
            } catch (Exception e) {
                System.err.println("Could not start a puzzle:");
                e.printStackTrace();
                host.error(from, "Could not start the puzzle: " + e.getMessage(), "setupFailed");
            }
        });
    }

    /** The messages for Forge's puzzles (WebHost.receive, after the host's checks of who may send them). */
    void message(String t, JsonObject m, Session s, Channel ch) {
        switch (t) {
            case "listPuzzles" -> {
                try { s.sendTo(ch, PuzzleFiles.message(PuzzleFiles.list(Path.of(ForgeConstants.PUZZLE_DIR), Path.of(ForgeConstants.USER_PUZZLE_DIR)))); }
                catch (java.io.IOException e) { host.error(s, "Could not read Forge's puzzles: " + e.getMessage(), "setupFailed"); }
            }
            case "startPuzzle" -> {
                if (!host.mayStart(s)) return;
                try { startPuzzle(m.has("puzzle") ? m.get("puzzle").getAsString() : null, s); }
                catch (IllegalArgumentException e) { host.error(s, e.getMessage(), "setupFailed"); }
            }
            default -> throw new IllegalArgumentException("Not a message for PuzzleRunner: " + t);
        }
    }
}
