package forgeadapter.web;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.net.ServerSocket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class AdventureLauncherTest {
    @Test
    void readsTheCommandAndPortThatPlayMjsSets() {
        AdventureLauncher a = AdventureLauncher.fromEnv(Map.of(
            "FORGE_ADAPTER_ADVENTURE_COMMAND", "[\"/usr/bin/node\", \"/adapter/scripts/adventure.mjs\"]",
            "FORGE_ADAPTER_ADVENTURE_PORT", "7181"));
        assertNotNull(a);
        assertEquals(7181, a.port());
    }

    @Test
    void offersNothingWithoutBoth() {
        assertNull(AdventureLauncher.fromEnv(Map.of()));
        assertNull(AdventureLauncher.fromEnv(Map.of("FORGE_ADAPTER_ADVENTURE_PORT", "7181")));
        assertNull(AdventureLauncher.fromEnv(Map.of("FORGE_ADAPTER_ADVENTURE_COMMAND", "[\"node\"]")));
        assertNull(AdventureLauncher.parseCommand("[]"));
        assertNull(AdventureLauncher.parseCommand("node adventure.mjs"));
        assertEquals(List.of("node", "a b.mjs"), AdventureLauncher.parseCommand("[\"node\", \"a b.mjs\"]"));
    }

    @Test
    void anAdventureAlreadyListeningIsUsedAsItIs() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            // A command that would fail if it ran.
            AdventureLauncher a = new AdventureLauncher(List.of("/nonexistent/adventure"), s.getLocalPort());
            List<JsonObject> sent = new CopyOnWriteArrayList<>();
            a.start(sent::add);
            assertEquals(1, sent.size());
            assertEquals("ready", sent.get(0).get("state").getAsString());
            assertEquals(s.getLocalPort(), sent.get(0).get("port").getAsInt());
        }
    }

    @Test
    void anAdventureThatStopsEarlyIsReported() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        String java = ProcessHandle.current().info().command().orElse("java");
        AdventureLauncher a = new AdventureLauncher(List.of(java, "-version"), port);
        List<JsonObject> sent = new CopyOnWriteArrayList<>();
        a.start(sent::add);
        for (int i = 0; i < 100 && sent.size() < 2; i++) Thread.sleep(100);
        assertEquals("starting", sent.get(0).get("state").getAsString());
        assertEquals("failed", sent.get(1).get("state").getAsString());
        assertTrue(sent.get(1).get("message").getAsString().contains("stopped before it was ready"));
    }

    @Test
    void aMissingCommandIsReported() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        AdventureLauncher a = new AdventureLauncher(List.of("/nonexistent/adventure"), port);
        List<JsonObject> sent = new CopyOnWriteArrayList<>();
        a.start(sent::add);
        assertEquals("failed", sent.get(sent.size() - 1).get("state").getAsString());
    }
}
