package forgeadapter.web;

import java.nio.file.Path;
import java.util.List;
import java.util.Random;

/**
 * A game's backdrop: one of Adventure's location backdrops, the pictures Forge's Adventure duels are
 * fought in (FSkinTexture.ADV_BG_*, files adv_bg_<name>.jpg in Forge's default skin). welcome's
 * `scenes` lists them, and they are served at /backdrop?name=, for an app's own use. No Forge objects.
 */
final class Backdrop {
    private Backdrop() { }

    /** The backdrops, by the name in adv_bg_<name>.jpg. */
    static final List<String> NAMES = List.of("plains", "island", "swamp", "mountain", "forest", "waste", "cave", "dungeon", "castle", "common");

    /** A backdrop's file in Forge's default skin folder, or null for a name we don't have. */
    static Path file(Path skinDir, String name) {
        return name != null && NAMES.contains(name) ? skinDir.resolve("adv_bg_" + name + ".jpg") : null;
    }
}
