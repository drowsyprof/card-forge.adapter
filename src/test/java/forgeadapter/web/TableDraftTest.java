package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableDraftTest {
    // The table itself (seats, pick clock, grace) is tested with the app (tableDraft.test.mjs).

    @Test
    void optionsAsForgesNetworkLobbyOffersThem() {
        assertEquals(List.of(3, 4, 5, 6, 7, 8), TableDraft.podSizes(3));
        assertEquals(List.of(2, 3, 4, 5, 6, 7, 8), TableDraft.podSizes(1));
        assertEquals(45, TableDraft.seconds(" 45 ", 60));
        assertEquals(0, TableDraft.seconds("0", 60));
        assertEquals(60, TableDraft.seconds("soon", 60));
        assertEquals(60, TableDraft.seconds("-5", 60));
        assertEquals(3600, TableDraft.seconds("99999", 60));
    }

    private static JsonArray seats(String json) { return com.google.gson.JsonParser.parseString(json).getAsJsonArray(); }

    @Test
    void theTableIsSeatedAsLaidOut() {
        int[] plan = TableDraft.seatPlan(seats("[{\"seat\":0},{\"ai\":true},{\"seat\":2},{\"ai\":true}]"), List.of(2));
        assertEquals(List.of(0, -1, 2, -1), java.util.Arrays.stream(plan).boxed().toList());
        // The host alone with Forge's AI.
        assertEquals(3, TableDraft.seatPlan(seats("[{\"seat\":0},{\"ai\":true},{\"ai\":true}]"), List.of()).length);
    }

    @Test
    void aTableThatCantBeSeatedIsRefused() {
        String[] bad = {
            "[{\"seat\":0}]",                                   // one seat
            "[{\"seat\":0},{\"ai\":true},{\"ai\":true},{\"ai\":true},{\"ai\":true},{\"ai\":true},{\"ai\":true},{\"ai\":true},{\"ai\":true}]", // nine
            "[{\"ai\":true},{\"seat\":0}]",                   // the host not first
            "[{\"seat\":0},{\"seat\":3}]",                    // no one on seat 3
            "[{\"seat\":0},{\"seat\":2},{\"seat\":2}]",     // a person twice
            "[{\"seat\":0},{}]",                                // neither
        };
        for (String b : bad) {
            try { TableDraft.seatPlan(seats(b), List.of(2)); throw new AssertionError("accepted " + b); }
            catch (IllegalArgumentException expected) { }
        }
    }

    @Test
    void draftMattersCardsComeOutOfThePack() {
        List<String> pack = new ArrayList<>(List.of("Shock", "Cogwork Librarian", "Bog Wraith", "Whispergear Sneak"));
        assertEquals(2, TableDraft.strip(pack, c -> c.equals("Cogwork Librarian") || c.equals("Whispergear Sneak")));
        assertEquals(List.of("Shock", "Bog Wraith"), pack);
    }

    @Test
    void aSeatThatJoinsLaterNeedsNoOneOnItYetAndKeepsItsData() {
        JsonArray table = seats("[{\"seat\":0},{\"seat\":1,\"joinsLater\":true,\"build\":true,\"data\":{\"bot\":\"x\"}},{\"seat\":2,\"joinsLater\":true},{\"ai\":true}]");
        assertEquals(List.of(0, 1, 2, -1), java.util.Arrays.stream(TableDraft.seatPlan(table, List.of())).boxed().toList());
        var joining = TableDraft.joining(table);
        assertEquals(java.util.Set.of(1, 2), joining.keySet());
        assertTrue(joining.get(1).build());
        assertEquals("x", joining.get(1).data().get("bot").getAsString());
        assertFalse(joining.get(2).build(), "its connection builds its own deck");
        assertNull(joining.get(2).data());
        try { TableDraft.seatPlan(seats("[{\"seat\":0},{\"seat\":9,\"joinsLater\":true}]"), List.of()); throw new AssertionError("seat 9 accepted"); }
        catch (IllegalArgumentException expected) { }
        try { TableDraft.seatPlan(seats("[{\"seat\":0},{\"seat\":1}]"), List.of()); throw new AssertionError("an empty seat accepted"); }
        catch (IllegalArgumentException expected) { }
    }
}
