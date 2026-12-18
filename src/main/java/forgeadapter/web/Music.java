package forgeadapter.web;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A game's music: Adventure's own tracks (Forge's MusicPlaylist, files
 * res/adventure/common/music/<playlist>/<track>.mp3), by "<playlist>/<track>". welcome's `scenes`
 * lists the playlists and their tracks, served at /music?name=<playlist>/<track> for an app's own use.
 * No Forge objects.
 */
final class Music {
    private Music() { }

    /** The tracks by playlist, as MusicPlaylist names the folders (Forge 2.0.17 (ef8103c8f1)). */
    static final Map<String, List<String>> PLAYLISTS = playlists();

    private static Map<String, List<String>> playlists() {
        Map<String, List<String>> m = new LinkedHashMap<>();
        m.put("match", List.of("match1", "match2", "match3", "match4", "match5"));
        m.put("boss", List.of("boss1", "boss2"));
        m.put("white", List.of("white1", "white2"));
        m.put("blue", List.of("blue1", "blue2"));
        m.put("black", List.of("black1", "black2"));
        m.put("red", List.of("red1", "red2"));
        m.put("green", List.of("green1", "green2"));
        m.put("colorless", List.of("waste1", "waste2"));
        m.put("cave", List.of("cave1", "cave2", "cave3"));
        m.put("castle", List.of("castle1"));
        m.put("town", List.of("town1", "town2", "town3", "town4", "town5", "town6", "town7"));
        m.put("menus", List.of("menu1", "menu2"));
        return Collections.unmodifiableMap(m);
    }

    /** Every track, by "<playlist>/<track>". */
    static List<String> all() {
        List<String> out = new ArrayList<>();
        PLAYLISTS.forEach((p, tracks) -> tracks.forEach(t -> out.add(p + "/" + t)));
        return out;
    }

    /** The backdrops and the playlists with their tracks, for welcome's `scenes`. */
    static com.google.gson.JsonObject scenesJson() {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        com.google.gson.JsonArray b = new com.google.gson.JsonArray();
        Backdrop.NAMES.forEach(b::add);
        o.add("backdrops", b);
        com.google.gson.JsonObject m = new com.google.gson.JsonObject();
        PLAYLISTS.forEach((p, tracks) -> { com.google.gson.JsonArray a2 = new com.google.gson.JsonArray(); tracks.forEach(t -> a2.add(p + "/" + t)); m.add(p, a2); });
        o.add("music", m);
        return o;
    }

    /** A track's file in Adventure's music folder, or null for a name we don't have. */
    static Path file(Path musicDir, String name) {
        return name != null && all().contains(name) ? musicDir.resolve(name + ".mp3") : null;
    }
}
