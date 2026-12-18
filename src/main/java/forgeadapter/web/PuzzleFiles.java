package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Forge's puzzles as the puzzles message lists them (docs/adapter-protocol.md, Puzzles): the [metadata] of
 * each .pzl file in Forge's puzzle folder, read the way Forge's Puzzle.loadMetaData reads it, and
 * whether Forge has saved it as solved (PuzzleIO: a .complete file of the same name in the user's
 * puzzle folder). Forge's Puzzle keeps these fields private, so the host reads the file itself;
 * the keys (Name, Goal, Turns, Difficulty, Description, Targets, URL, HumanControl) are Forge's,
 * as are the [state] keys and card texts boardCards reads (Forge's GameState).
 * Forge's own Puzzle object still starts the game and enforces its goal.
 */
final class PuzzleFiles {
    private PuzzleFiles() { }

    static final String SUFFIX_DATA = ".pzl";
    static final String SUFFIX_COMPLETE = ".complete";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_\\- ]{1,80}");

    /**
     * One puzzle. goal is a code for Forge's goal (goalCode), goalText Forge's own words for it;
     * turns Forge's turn limit, the turn number on which the goal's deadline falls.
     */
    record Info(String id, String name, String goal, String goalText, int turns, String difficulty, String description,
                String url, boolean humanControl, boolean completed, List<Card> cards) {
        Info {
            cards = cards == null ? List.of() : List.copyOf(cards);
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            o.addProperty("name", name);
            o.addProperty("goal", goal);
            o.addProperty("goalText", goalText);
            o.addProperty("turns", turns);
            if (difficulty != null) o.addProperty("difficulty", difficulty);
            if (description != null) o.addProperty("description", description);
            if (url != null) o.addProperty("url", url);
            if (humanControl) o.addProperty("humanControl", true);
            o.addProperty("completed", completed);
            if (!cards.isEmpty()) {
                JsonArray a = new JsonArray();
                for (Card c : cards) {
                    JsonObject j = new JsonObject();
                    j.addProperty("name", c.name());
                    if (c.set() != null) j.addProperty("set", c.set());
                    a.add(j);
                }
                o.add("cards", a);
            }
            return o;
        }
    }

    /** A card the puzzle's board names, with the edition its file asks for (Set:), if any. */
    record Card(String name, String set) { }

    /** How many board cards a puzzle lists: enough to show its art, not its whole board. */
    static final int MAX_CARDS = 6;

    /**
     * The zones board cards are taken from, in order: your hand, your battlefield, your command
     * zone, then the opponent's battlefield and command zone. Keys as Forge's GameState.parseLine
     * reads them: a player prefix (human or p0, ai or p1) and a zone suffix (battlefield or play).
     */
    private static final List<String> CARD_ZONES = List.of("hand", "battlefield", "command");

    /** The zone a [state] key names for board cards, as an index into the order above, or -1. */
    static int cardZone(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        int player;
        if (k.startsWith("human") || k.startsWith("p0")) player = 0;
        else if (k.startsWith("ai") || k.startsWith("p1")) player = 1;
        else return -1;
        String zone = k.endsWith("play") ? "battlefield" : CARD_ZONES.stream().filter(k::endsWith).findFirst().orElse(null);
        if (zone == null || (player == 1 && zone.equals("hand"))) return -1;
        return player * CARD_ZONES.size() + CARD_ZONES.indexOf(zone);
    }

    private static final java.util.Set<String> BASICS = java.util.Set.of("Plains", "Island", "Swamp", "Mountain", "Forest", "Wastes");

    /**
     * The cards a puzzle's [state] puts in play or in hand, in CARD_ZONES order and each name once,
     * up to MAX_CARDS: what the client shows as the puzzle's art. Card texts are split as Forge's
     * GameState.processCardsForZone splits them (";" between cards, "|" before options, Set: for
     * the edition). Tokens (t:, T:) and basic lands are left out.
     */
    static List<Card> boardCards(List<String> lines) {
        java.util.Map<Integer, String> byZone = new java.util.TreeMap<>();
        boolean inState = false;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("[") && line.endsWith("]")) { inState = line.equalsIgnoreCase("[state]"); continue; }
            if (!inState) continue;
            int eq = line.indexOf('=');
            if (eq < 0) continue;
            int zone = cardZone(line.substring(0, eq).trim());
            if (zone >= 0) byZone.put(zone, line.substring(eq + 1));
        }
        List<Card> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String texts : byZone.values()) {
            for (String text : texts.split(";")) {
                String[] parts = text.trim().split("\\|");
                String name = parts[0].trim();
                if (name.isEmpty() || name.startsWith("t:") || name.startsWith("T:")) continue;
                if (BASICS.contains(name.replaceFirst("^Snow-Covered ", ""))) continue;
                if (!seen.add(name.toLowerCase(Locale.ROOT))) continue;
                String set = null;
                for (String part : parts) if (part.trim().startsWith("Set:")) { set = part.trim().substring(4).trim(); break; }
                out.add(new Card(name, set == null || set.isEmpty() ? null : set));
                if (out.size() == MAX_CARDS) return out;
            }
        }
        return out;
    }

    /**
     * The code for a Goal line, by the cases of Forge's Puzzle.addGoalEnforcement. A goal Forge has
     * no case for plays as "win" there (its default), and is "win" here too.
     */
    static String goalCode(String goal) {
        if (goal == null) return "win";
        return switch (goal.trim().toLowerCase(Locale.ROOT)) {
            case "survive" -> "survive";
            case "destroy specified permanents", "destroy specified creatures",
                 "remove specified permanents from the battlefield", "kill specified creatures" -> "destroy";
            case "put the specified permanent on the battlefield", "play the specified permanent" -> "play";
            case "gain control of specified permanents" -> "control";
            case "win before opponent's next turn" -> "winBeforeOpponentsTurn";
            default -> "win";
        };
    }

    /** A puzzle from its file's lines: the [metadata] section's Key:Value lines, as Forge's Puzzle reads them. */
    static Info parse(String id, List<String> lines, boolean completed) {
        String name = null, goal = null, url = null, difficulty = null, description = null;
        int turns = 0;
        boolean humanControl = false;
        boolean inMeta = false;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("[") && line.endsWith("]")) { inMeta = line.equalsIgnoreCase("[metadata]"); continue; }
            if (!inMeta) continue;
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String key = line.substring(0, colon).trim(), value = line.substring(colon + 1).trim();
            switch (key.toLowerCase(Locale.ROOT)) {
                case "name" -> name = value;
                case "goal" -> goal = value;
                case "url" -> url = value.isEmpty() ? null : value;
                case "turns" -> { try { turns = Integer.parseInt(value); } catch (NumberFormatException e) { turns = 0; } }
                case "difficulty" -> difficulty = value.isEmpty() ? null : value;
                // Forge writes line breaks in a description as \n and shows them as breaks.
                case "description" -> description = value.isEmpty() ? null : value.replace("\\n", "\n");
                case "humancontrol" -> humanControl = value.equalsIgnoreCase("true");
                default -> { }
            }
        }
        return new Info(id, name == null ? "Unnamed Puzzle" : name, goalCode(goal), goal == null ? "(Unspecified)" : goal,
            turns, difficulty, description, url, humanControl, completed, boardCards(lines));
    }

    /** Forge's order (Puzzle.compareTo): unsolved puzzles first, then by name. */
    static final Comparator<Info> ORDER = Comparator.comparing(Info::completed).thenComparing(Info::name);

    /** Every puzzle in Forge's puzzle folder, in Forge's order. userDir holds Forge's .complete files. */
    static List<Info> list(Path dir, Path userDir) throws IOException {
        List<Info> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : (Iterable<Path>) files::iterator) {
                String file = f.getFileName().toString();
                if (!file.endsWith(SUFFIX_DATA)) continue;
                String id = file.substring(0, file.length() - SUFFIX_DATA.length());
                out.add(parse(id, lines(f), completed(userDir, id)));
            }
        }
        out.sort(ORDER);
        return out;
    }

    /** A file's lines, with any bytes that aren't UTF-8 replaced rather than refused. */
    static List<String> lines(Path f) throws IOException {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8).lines().toList();
    }

    /** Whether Forge has saved this puzzle as solved. */
    static boolean completed(Path userDir, String id) {
        return userDir != null && Files.exists(userDir.resolve(id + SUFFIX_COMPLETE));
    }

    /** The file for a puzzle id (its file name without .pzl), or an IllegalArgumentException for none. */
    static Path file(Path dir, String id) {
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("No puzzle named " + id + ".");
        Path f = dir.resolve(id + SUFFIX_DATA);
        if (!Files.isRegularFile(f)) throw new IllegalArgumentException("Forge has no puzzle " + id + ".");
        return f;
    }

    /** The puzzles message. */
    static JsonObject message(List<Info> puzzles) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "puzzles");
        JsonArray a = new JsonArray();
        for (Info p : puzzles) a.add(p.toJson());
        m.add("puzzles", a);
        return m;
    }
}
