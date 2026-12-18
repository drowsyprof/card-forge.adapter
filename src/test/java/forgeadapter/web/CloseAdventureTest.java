package forgeadapter.web;

import com.sun.net.httpserver.HttpServer;
import forgeadapter.campaign.AdventureOpen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Campaign.closeAdventure against a stand-in for our Adventure's /adventure/save-and-quit. */
class CloseAdventureTest {
    /** A stand-in Adventure: answers with `body`, and on success "quits" by removing its marker. */
    private static HttpServer adventure(Path dir, String body, boolean quits) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/adventure/save-and-quit", ex -> {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
            if (quits) Files.deleteIfExists(dir.resolve(AdventureOpen.MARKER));
        });
        server.start();
        Files.writeString(dir.resolve(AdventureOpen.MARKER), ProcessHandle.current().pid() + "\n" + server.getAddress().getPort() + "\n");
        return server;
    }

    @Test
    void nothingToDoWithoutAdventure(@TempDir Path dir) {
        assertDoesNotThrow(() -> new Campaign(dir).closeAdventure());
    }

    @Test
    void adventureSavesAndQuits(@TempDir Path dir) throws Exception {
        HttpServer s = adventure(dir, "{\"ok\":true}", true);
        try {
            Campaign c = new Campaign(dir);
            assertTrue(c.adventureOpen());
            c.closeAdventure();
            assertFalse(c.adventureOpen());
        } finally { s.stop(0); }
    }

    @Test
    void aDuelKeepsAdventureOpenWithItsReason(@TempDir Path dir) throws Exception {
        HttpServer s = adventure(dir, "{\"ok\":false,\"code\":\"adventureBusy\",\"message\":\"Adventure is in a duel.\"}", false);
        try {
            DeckEditing.Refused r = assertThrows(DeckEditing.Refused.class, () -> new Campaign(dir).closeAdventure());
            assertEquals("adventureBusy", r.code);
            assertEquals("Adventure is in a duel.", r.getMessage());
        } finally { s.stop(0); }
    }

    @Test
    void anAdventureThatCantBeAskedIsSaid(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(AdventureOpen.MARKER), Long.toString(ProcessHandle.current().pid()));
        DeckEditing.Refused r = assertThrows(DeckEditing.Refused.class, () -> new Campaign(dir).closeAdventure());
        assertEquals("adventureUnreachable", r.code);
    }
}
