package forgeadapter.web;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where the player's own decks live: Forge's decks folder, as Forge's deck editor keeps them, one
 * folder per kind of deck (ForgeConstants.DECK_CONSTRUCTED_DIR, DECK_COMMANDER_DIR...). A deck's id
 * is "mine:" and its path under the decks folder without ".dck" ("mine:commander/Atraxa"). No Forge
 * objects: takes the decks folder as a path.
 */
final class DeckFiles {
    private DeckFiles() { }

    static final String PREFIX = "mine:";

    /** The kinds of deck the editor makes, each with Forge's folder for it, in the order the client lists them. */
    static final Map<String, String> FOLDERS = new LinkedHashMap<>();
    static {
        FOLDERS.put("constructed", "constructed");
        FOLDERS.put("commander", "commander");
        FOLDERS.put("brawl", "brawl");
        FOLDERS.put("oathbreaker", "oathbreaker");
        FOLDERS.put("tinyleaders", "tiny_leaders");
    }

    static final int MAX_NAME = 100;

    /** Whether a kind of deck the editor makes has commanders (Forge's kinds but Constructed). */
    static boolean isCommanderKind(String kind) {
        return FOLDERS.containsKey(kind) && !kind.equals("constructed");
    }

    static String folderOf(String kind) {
        String f = kind == null ? null : FOLDERS.get(kind);
        if (f == null) throw new IllegalArgumentException("Unknown kind of deck: " + kind);
        return f;
    }

    /** The kind of deck a folder holds, or null for a folder the editor doesn't use. */
    static String kindOfFolder(String folder) {
        for (var e : FOLDERS.entrySet()) if (e.getValue().equals(folder)) return e.getKey();
        return null;
    }

    /**
     * The card names a deck file lists under [Commander]. Forge's reader moves a card there that
     * can't be a commander by Forge's rules into the main deck (Deck.validateDeferredSections): a
     * legendary Equipment an app's format lets lead. DeckCatalog moves those back.
     * Lines are "count name|set|art" as Forge writes them; a name ends at the first "|".
     */
    static java.util.List<String> commanderNames(java.util.List<String> lines) {
        java.util.List<String> names = new java.util.ArrayList<>();
        boolean in = false;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("[") && line.endsWith("]")) { in = line.equalsIgnoreCase("[Commander]"); continue; }
            if (!in || line.isEmpty() || line.startsWith("#")) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+\\s+)?([^|]+)").matcher(line);
            if (m.find()) names.add(m.group(2).trim());
        }
        return names;
    }

    static boolean isMine(String id) { return id != null && id.startsWith(PREFIX); }

    /**
     * A deck's file name for its name, as Forge's DeckStorage makes it (DeckBase.getBestFileName:
     * the name without the characters file names can't have), with ".dck". A name that leaves
     * nothing, or is too long, is refused rather than named by the clock as Forge does.
     */
    static String fileName(String deckName) {
        String name = deckName == null ? "" : deckName.trim();
        if (name.length() > MAX_NAME) throw new IllegalArgumentException("A deck's name can be at most " + MAX_NAME + " characters.");
        String file = name.replaceAll("[\\\\/:*?\"<>|]", "").trim();
        if (file.isEmpty() || file.startsWith(".")) throw new IllegalArgumentException("A deck needs a name.");
        return file + ".dck";
    }

    /** The id of a deck file under the decks folder. */
    static String id(Path decks, Path file) {
        String rel = decks.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
        return PREFIX + rel.replaceFirst("\\.dck$", "");
    }

    /** The file of one of the player's decks, from its id. Refuses ids outside the editor's folders. */
    static Path file(Path decks, String id) {
        if (!isMine(id)) throw new IllegalArgumentException("Not one of your decks: " + id);
        String rel = id.substring(PREFIX.length());
        Path root = decks.toAbsolutePath().normalize();
        Path f = root.resolve(rel + ".dck").normalize();
        if (!f.startsWith(root) || root.relativize(f).getNameCount() < 2 || kindOfFolder(root.relativize(f).getName(0).toString()) == null) {
            throw new IllegalArgumentException("Not one of your decks: " + id);
        }
        return f;
    }

    /** The kind of one of the player's decks, from the folder its id names. */
    static String kindOf(String id) {
        if (!isMine(id)) return null;
        String rel = id.substring(PREFIX.length());
        int slash = rel.indexOf('/');
        return slash < 0 ? null : kindOfFolder(rel.substring(0, slash));
    }

    /**
     * Where a deck is saved: in the folder for its kind, named for its name. A deck saved again
     * (`oldId`, one of the player's) stays in its subfolder while its kind is unchanged.
     */
    static Path target(Path decks, String oldId, String kind, String name) {
        Path root = decks.toAbsolutePath().normalize();
        Path dir = root.resolve(folderOf(kind));
        if (oldId != null) {
            Path old = file(decks, oldId);
            if (kind.equals(kindOf(oldId))) dir = old.getParent();
        }
        return dir.resolve(fileName(name));
    }
}
