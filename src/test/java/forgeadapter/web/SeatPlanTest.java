package forgeadapter.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeatPlanTest {
    private static SeatPlan plan(String json) { return SeatPlan.from(JsonParser.parseString(json).getAsJsonObject()).named(List.of()); }

    private static List<String> names(SeatPlan p) { return p.seats().stream().map(SeatPlan.Seat::name).toList(); }

    @Test
    void theOlderFormIsYouAgainstForgesAi() {
        SeatPlan p = plan("{\"deck\":\"mine:Swarm\",\"opponents\":[\"random\",\"precon:Air Forces\"]}");
        assertEquals(3, p.size());
        assertEquals(SeatPlan.Player.HUMAN, p.get(0).player());
        assertEquals("mine:Swarm", p.get(0).deck());
        assertEquals(SeatPlan.Player.AI, p.get(1).player());
        assertEquals("precon:Air Forces", p.get(2).deck());
        assertEquals(List.of("You", "Forge", "Forge 2"), names(p));
    }

    /** A connection's seat with a default name, as an app gives one a program plays. */
    private static final String PROG = "{\"deck\":\"b\",\"player\":\"human\",\"nameDefault\":\"Bot\",\"avatar\":\"Sage of Lat-Nam\",\"sideboarding\":false}";

    @Test
    void aFirstSeatForgesAiPlaysIsWatched() {
        assertEquals(SeatPlan.FirstSeatView.FORGE, plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"ai\"},{\"deck\":\"b\",\"player\":\"ai\"}]}").firstSeatView(),
            "no human seat: Forge plays AI against AI and asks for a view to watch with");
        assertEquals(SeatPlan.FirstSeatView.SPECTATOR, plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"ai\"},{\"deck\":\"b\",\"player\":\"human\"}]}").firstSeatView(),
            "a connection elsewhere: the first seat's page is added as a spectator");
        assertEquals(SeatPlan.FirstSeatView.NONE, plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\",\"player\":\"ai\"}]}").firstSeatView());
    }

    @Test
    void seatsSayWhoPlaysEach() {
        SeatPlan p = plan("{\"seats\":[" + PROG + ",{\"deck\":\"b\",\"player\":\"human\"},{\"deck\":\"c\",\"player\":\"ai\"}," + PROG + "]}");
        assertEquals(List.of(SeatPlan.Player.HUMAN, SeatPlan.Player.HUMAN, SeatPlan.Player.AI, SeatPlan.Player.HUMAN),
            p.seats().stream().map(SeatPlan.Seat::player).toList());
        assertEquals(List.of("Bot", "You", "Forge", "Bot 2"), names(p), "a seat with a default name doesn't count as You");
        assertTrue(p.get(0).connected());
        assertFalse(p.get(2).connected(), "Forge's AI needs no connection");
    }

    @Test
    void aSeatWithNoPlayerIsForgesAi() {
        assertEquals(SeatPlan.Player.AI, plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\"}]}").get(1).player());
    }

    @Test
    void humansAreNumberedBySeatWhenThereIsMoreThanOne() {
        SeatPlan p = plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\",\"player\":\"ai\"},{\"deck\":\"c\",\"player\":\"human\"}]}");
        assertEquals(List.of("Player 1", "Forge", "Player 3"), names(p));
    }

    @Test
    void givenNamesAreKeptAndDefaultsSkipThem() {
        SeatPlan p = plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\",\"name\":\"Forge\"},{\"deck\":\"b\",\"player\":\"ai\"},{\"deck\":\"c\",\"player\":\"human\",\"nameDefault\":\"Bot\",\"name\":\" Ada \"}]}");
        assertEquals(List.of("Forge", "Forge 2", "Ada"), names(p));
    }

    @Test
    void aMadeUpNameThatClashesWithAGivenOneGetsANumber() {
        SeatPlan p = plan("{\"seats\":[" + PROG + ",{\"deck\":\"b\",\"player\":\"human\",\"name\":\"Bot\"}]}");
        assertEquals(List.of("Bot 2", "Bot"), names(p));
    }

    @Test
    void twoSeatsMayNotBeGivenTheSameName() {
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\",\"name\":\"Jo\"},{\"deck\":\"b\",\"player\":\"human\",\"name\":\"Jo\"}]}"));
    }

    @Test
    void refusesTooFewOrTooManySeatsAndUnknownPlayers() {
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"}]}"));
        assertThrows(IllegalArgumentException.class, () -> plan("{\"deck\":\"a\",\"opponents\":[]}"));
        StringBuilder seven = new StringBuilder("{\"seats\":[");
        for (int i = 0; i < 7; i++) seven.append(i == 0 ? "" : ",").append("{\"deck\":\"d\"}");
        assertThrows(IllegalArgumentException.class, () -> plan(seven + "]}"));
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"open\"},{\"deck\":\"b\"}]}"));
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"player\":\"human\"},{\"deck\":\"b\"}]}"));
    }

    @Test
    void theSeatsMessageSaysWhoIsConnectedAndRepeatsEachSeatsData() {
        SeatPlan p = plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\",\"player\":\"human\",\"data\":{\"kind\":\"bot\",\"n\":2}},{\"deck\":\"c\",\"player\":\"ai\"}]}");
        JsonObject m = p.toJson(i -> i == 0);
        assertEquals("seats", m.get("type").getAsString());
        assertEquals("seats", m.get("key").getAsString());
        var seats = m.getAsJsonArray("seats");
        assertEquals(3, seats.size());
        assertEquals(1, seats.get(1).getAsJsonObject().get("seat").getAsInt());
        assertEquals("human", seats.get(1).getAsJsonObject().get("player").getAsString());
        assertTrue(seats.get(0).getAsJsonObject().get("connected").getAsBoolean());
        assertFalse(seats.get(1).getAsJsonObject().get("connected").getAsBoolean());
        assertFalse(seats.get(2).getAsJsonObject().has("connected"), "Forge's AI seats have no connection to report");
        assertEquals(json("{\"kind\":\"bot\",\"n\":2}"), seats.get(1).getAsJsonObject().get("data"));
        assertFalse(seats.get(0).getAsJsonObject().has("data"));
    }

    @Test
    void aSeatsDataIsAnObjectOfLimitedSize() {
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\",\"data\":\"x\"},{\"deck\":\"b\"}]}"));
        String big = "x".repeat(SeatPlan.MAX_DATA);
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\",\"data\":{\"x\":\"" + big + "\"}},{\"deck\":\"b\"}]}"));
    }

    @Test
    void forgesAiAndSeatsWithADefaultNameTakeTheirCommandersNameUpToTheComma() {
        SeatPlan p = SeatPlan.from(JsonParser.parseString("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\",\"player\":\"ai\"},"
            + PROG.replace("\"b\"", "\"c\"") + ",{\"deck\":\"d\",\"player\":\"ai\"},{\"deck\":\"e\",\"player\":\"ai\",\"name\":\"Bob\"}]}").getAsJsonObject());
        assertEquals(java.util.Arrays.asList(null, null, null, null, "Bob"), names(p), "unnamed until the decks are known");
        SeatPlan named = p.named(java.util.Arrays.asList("Atraxa, Praetors' Voice", "Fred Butts, Lord of Farts", "Esika, God of the Tree // The Prismatic Bridge", null, "Krenko, Mob Boss"));
        assertEquals(List.of("You", "Fred Butts", "Esika", "Forge", "Bob"), names(named), "a person keeps You; no commander falls back; a given name wins");
        assertEquals("Bot", p.named(List.of()).get(2).name(), "no commander: the default name");
        assertEquals(List.of("Atraxa", "Atraxa 2"), names(plan2AiWith("Atraxa, Praetors' Voice", "Atraxa, Grand Unifier")));
    }

    private static SeatPlan plan2AiWith(String a, String b) {
        return SeatPlan.from(JsonParser.parseString("{\"seats\":[{\"deck\":\"a\",\"player\":\"ai\"},{\"deck\":\"b\",\"player\":\"ai\"}]}").getAsJsonObject()).named(List.of(a, b));
    }

    @Test
    void aShortNameIsTheFrontFaceUpToTheFirstComma() {
        assertEquals("Fred Butts", SeatPlan.shortName("Fred Butts, Lord of Farts"));
        assertEquals("Krenko", SeatPlan.shortName("Krenko, Tin Street Kingpin"));
        assertEquals("Prossh", SeatPlan.shortName("Prossh, Skyraider of Kher"));
        assertEquals("Esika", SeatPlan.shortName("Esika, God of the Tree // The Prismatic Bridge"));
        assertEquals("Omnath", SeatPlan.shortName("Omnath"));
        assertEquals(null, SeatPlan.shortName(null));
        assertEquals(null, SeatPlan.shortName(" "));
    }

    @Test
    void withoutACommanderASeatsAvatarIsTheCardItGivesElseForgesAisOwn() {
        SeatPlan p = plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"}," + PROG + ",{\"deck\":\"c\",\"player\":\"ai\"},{\"deck\":\"d\",\"player\":\"ai\",\"avatar\":\"Mind Stone\"}]}");
        assertNull(p.artCard(0), "a person's seat has none; the client draws its initial");
        assertEquals("Sage of Lat-Nam", p.artCard(1));
        assertEquals("Darksteel Forge", p.artCard(2));
        assertEquals("Mind Stone", p.artCard(3));
    }

    @Test
    void aConnectionsSeatHasItsOptions() {
        SeatPlan p = plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\",\"player\":\"human\",\"sideboarding\":false},{\"deck\":\"c\"}]}");
        assertTrue(p.get(0).sideboarding());
        assertFalse(p.get(1).sideboarding());
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\",\"sideboarding\":\"no\"},{\"deck\":\"b\"}]}"));
    }

    private static JsonObject json(String s) { return com.google.gson.JsonParser.parseString(s).getAsJsonObject(); }

    private static SeatPlan table() {
        return plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\",\"player\":\"human\",\"nameDefault\":\"Bot\",\"data\":{\"v\":1}},{\"deck\":\"c\"}]}").named(List.of());
    }

    @Test
    void midGameASeatCanBeRenamedOrChangedButKeepsItsDeckAndWhatIsLeftOut() {
        SeatPlan p = table();
        SeatPlan renamed = p.changed(1, json("{\"name\":\"Gemma\"}"));
        assertEquals("Gemma", renamed.get(1).name());
        assertEquals("Bot", renamed.get(1).nameDefault(), "options left out are kept");
        assertEquals(json("{\"v\":1}"), renamed.get(1).data());
        SeatPlan changed = p.changed(1, json("{\"nameDefault\":null,\"data\":{\"v\":2}}"));
        assertNull(changed.get(1).nameDefault());
        assertEquals(json("{\"v\":2}"), changed.get(1).data());
        assertEquals("b", changed.get(1).deck());
        assertThrows(IllegalArgumentException.class, () -> p.changed(1, json("{\"deck\":\"x\"}")));
    }

    @Test
    void aConnectionsSeatCanBeHandedToForgesAiButNotBack() {
        SeatPlan toAi = table().changed(1, json("{\"player\":\"ai\"}"));
        assertEquals(SeatPlan.Player.AI, toAi.get(1).player());
        assertThrows(IllegalArgumentException.class, () -> table().changed(2, json("{\"player\":\"human\"}")));
    }

    @Test
    void aChangedSeatIsCheckedAsAStartingOneIs() {
        assertThrows(IllegalArgumentException.class, () -> table().changed(1, json("{\"name\":\"Forge\"}")), "the name is another seat's");
        assertThrows(IllegalArgumentException.class, () -> table().changed(5, json("{}")));
        assertThrows(IllegalArgumentException.class, () -> table().changed(1, json("{\"name\":\"" + "x".repeat(41) + "\"}")));
    }

    @Test
    void aForgeAiSeatMayHaveAnAiProfileThatItKeeps() {
        SeatPlan p = plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\"},{\"deck\":\"b\",\"player\":\"ai\",\"aiProfile\":\"Hardest\"},{\"deck\":\"c\"}]}");
        assertEquals("Hardest", p.get(1).aiProfile());
        assertNull(p.get(2).aiProfile(), "Forge's own preference");
        assertEquals("Hardest", p.toJson(i -> false).getAsJsonArray("seats").get(1).getAsJsonObject().get("aiProfile").getAsString());
        assertEquals("Hardest", p.changed(1, json("{\"name\":\"Big Al\"}")).get(1).aiProfile(), "renaming keeps it");
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"player\":\"human\",\"aiProfile\":\"Hard\"},{\"deck\":\"b\"}]}"), "only Forge's AI");
        assertThrows(IllegalArgumentException.class, () -> plan("{\"seats\":[{\"deck\":\"a\",\"aiProfile\":\"../x\"},{\"deck\":\"b\"}]}"));
    }

    @Test
    void aSeatPlayingACampaignDeckIsNamedForItsCharacter() {
        SeatPlan p = SeatPlan.from(JsonParser.parseString("{\"seats\":[{\"deck\":\"campaign:S/1/0\",\"player\":\"human\"},{\"deck\":\"random\",\"player\":\"ai\"}]}").getAsJsonObject());
        SeatPlan named = p.named(java.util.Arrays.asList(null, null), java.util.Arrays.asList("Thorgi", null));
        assertEquals("Thorgi", named.get(0).name());
        assertEquals("Forge", named.get(1).name());
        SeatPlan given = SeatPlan.from(JsonParser.parseString("{\"seats\":[{\"deck\":\"campaign:S/1/0\",\"player\":\"human\",\"name\":\"Sam\"},{\"deck\":\"random\",\"player\":\"ai\"}]}").getAsJsonObject())
            .named(List.of(), List.of("Thorgi"));
        assertEquals("Sam", given.get(0).name(), "a name given in the start message is kept");
    }
}
