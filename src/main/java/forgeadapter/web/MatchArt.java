package forgeadapter.web;

import java.util.Map;

/**
 * Pictures for the current match, which the game state carries as game.background and
 * player.avatar (docs/adapter-protocol.md). In Adventure, the backdrop and the portraits Forge's DuelScene
 * gives the players, by Forge avatar index: pixel art. In our own games, each player's card art by
 * name (WebHost.replaceGame): the commander's, or a card for the kind of player. Also the match's
 * Forge variants (Variants codes), which the game state carries as game.variants; and the puzzle
 * being played (PuzzleFiles.Info), which it carries as game.puzzle.
 */
public final class MatchArt {
    private MatchArt() { }

    /**
     * One table's pictures (Table.art). The main table's is MAIN, which this class's static methods
     * set and read, as Adventure and the host's own modes always have; a match's tables have their own.
     */
    static final class Art {
        private volatile String background;
        private volatile Map<Integer, String> avatars = Map.of();
        private volatile Map<String, String> byName = Map.of();
        private volatile java.util.List<String> variants = java.util.List.of();
        private volatile com.google.gson.JsonObject puzzle;
        private volatile java.util.Set<String> pixelNames = java.util.Set.of();

        void set(String backgroundUrl, Map<Integer, String> avatarUrls) {
            background = backgroundUrl;
            avatars = Map.copyOf(avatarUrls);
            variants = java.util.List.of();
            puzzle = null;
        }
        void setBackground(String url) { background = url; }
        void setPlayers(Map<String, String> urlsByName, java.util.Set<String> pixel) {
            byName = Map.copyOf(urlsByName);
            pixelNames = java.util.Set.copyOf(pixel);
        }
        boolean pixelArt(String name) { return name != null && pixelNames.contains(name); }
        synchronized void rename(String from, String to) {
            if (from == null || to == null || from.equals(to) || !byName.containsKey(from)) return;
            Map<String, String> m = new java.util.HashMap<>(byName);
            m.put(to, m.remove(from));
            byName = Map.copyOf(m);
            if (pixelNames.contains(from)) {
                java.util.Set<String> p = new java.util.HashSet<>(pixelNames);
                p.remove(from);
                p.add(to);
                pixelNames = java.util.Set.copyOf(p);
            }
        }
        String background() { return background; }
        void setVariants(java.util.List<String> codes) { variants = java.util.List.copyOf(codes); }
        java.util.List<String> variants() { return variants; }
        void setPuzzle(com.google.gson.JsonObject p) { puzzle = p == null ? null : p.deepCopy(); }
        com.google.gson.JsonObject puzzle() { return puzzle; }
        String avatar(int index) { return avatars.get(index); }
        String avatar(String name) { return name == null ? null : byName.get(name); }
    }

    /** The main table's pictures. */
    static final Art MAIN = new Art();

    /** Sets the pictures for the match about to start: a backdrop URL, and portrait URLs by Forge avatar index. */
    public static void set(String backgroundUrl, Map<Integer, String> avatarUrls) { MAIN.set(backgroundUrl, avatarUrls); }

    public static void clear() { set(null, Map.of()); }

    /** Sets our own game's avatars: card art URLs by player name. */
    static void setPlayers(Map<String, String> urlsByName) { MAIN.setPlayers(urlsByName, java.util.Set.of()); }

    /** Sets our own game's avatars, and which of them are pixel art (an Adventure character's portrait). */
    static void setPlayers(Map<String, String> urlsByName, java.util.Set<String> pixel) { MAIN.setPlayers(urlsByName, pixel); }

    /** Whether a player's avatar in our own game is pixel art. */
    static boolean pixelArt(String name) { return MAIN.pixelArt(name); }

    /** A player renamed during the game keeps their picture. */
    static void rename(String from, String to) { MAIN.rename(from, to); }

    static String background() { return MAIN.background(); }

    /** Our own game's Forge variants, by Variants code ("archenemy", "planechase"...). */
    static void setVariants(java.util.List<String> codes) { MAIN.setVariants(codes); }

    static java.util.List<String> variants() { return MAIN.variants(); }

    /** The puzzle our game plays (PuzzleFiles.Info.toJson), or null for a game that isn't one. */
    static void setPuzzle(com.google.gson.JsonObject p) { MAIN.setPuzzle(p); }

    static com.google.gson.JsonObject puzzle() { return MAIN.puzzle(); }

    /** The portrait URL for a player's avatar index (PlayerView.getAvatarIndex), or null. */
    static String avatar(int index) { return MAIN.avatar(index); }

    /** The card art URL for a player in our own game, by name, or null. */
    static String avatar(String name) { return MAIN.avatar(name); }
}
