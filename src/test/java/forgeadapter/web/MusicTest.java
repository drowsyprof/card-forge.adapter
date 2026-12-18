package forgeadapter.web;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicTest {
    @Test
    void welcomeListsBackdropsAndPlaylists() {
        var scenes = Music.scenesJson();
        assertEquals(Backdrop.NAMES.size(), scenes.getAsJsonArray("backdrops").size());
        assertEquals("match/match1", scenes.getAsJsonObject("music").getAsJsonArray("match").get(0).getAsString());
    }

    @Test
    void onlyOurTracksBecomeFiles() {
        Path dir = Path.of("/res/adventure/common/music");
        assertEquals(dir.resolve("colorless/waste1.mp3"), Music.file(dir, "colorless/waste1"));
        assertNull(Music.file(dir, "../../../etc/passwd"));
        assertNull(Music.file(dir, null));
    }

    @Test
    void theTracksAreForgesOwn() throws Exception {
        Path dir = Path.of("vendor/forge/forge-gui/res/adventure/common/music");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(dir), "needs vendor/forge");
        Set<String> files = new HashSet<>();
        try (Stream<Path> s = Files.walk(dir)) {
            s.filter(p -> p.toString().endsWith(".mp3")).forEach(p -> {
                String rel = dir.relativize(p).toString().replace('\\', '/');
                files.add(rel.substring(0, rel.length() - 4));
            });
        }
        assertEquals(files, Set.copyOf(Music.all()), "Music.PLAYLISTS lists Adventure's tracks; update it with the Forge pin");
    }
}
