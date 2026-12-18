package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Who sits where in a game, read from a start message. Each seat has a deck and a player: "human"
 * (a seat Forge gives a human controller, which a connection answers for: a person at a page, or a
 * program) or "ai" (Forge's AI). A connection's seat may carry options for how the adapter treats it:
 * a default name, an avatar, time limits, whether Forge asks it to sideboard and whether it takes part
 * in its team's shared priority prompt. Any seat may carry `data`, the app's own object, which the
 * adapter keeps with the seat and repeats in `seats`. No Forge objects, so it can be tested on its own.
 */
record SeatPlan(List<Seat> seats) {
    static final int MAX_SEATS = 6;

    /** The card whose art is Forge's AI's avatar when it has no commander and no avatar is given. */
    private static final String AI_ART = "Darksteel Forge";

    enum Player {
        HUMAN, AI;

        String code() { return name().toLowerCase(); }

        static Player of(String code) {
            return switch (code) {
                case "human" -> HUMAN;
                case "ai" -> AI;
                default -> throw new IllegalArgumentException("Unknown player: " + code + ". Use human or ai.");
            };
        }
    }


    /**
     * One seat.
     *
     * @param name as given in the start message, or null until {@link #named} gives the default
     * @param nameDefault a connection's seat's name when it has no commander and no name: with it, the
     *     seat is named as Forge's AI is (its commander, else this); without it, "You" or "Player n"
     * @param avatar the card whose art is the seat's avatar when it has no commander; null for the
     *     default (Forge's AI has one, a connection's seat none)
     * @param sideboarding whether Forge asks the seat to sideboard between a match's games
     * @param aiProfile Forge's AI profile for a Forge AI seat (res/ai/<name>.ai, or "random"), or null
     *     for Forge's own preference (UI_CURRENT_AI_PROFILE)
     * @param data the app's own object for the seat, repeated in `seats`; null for none
     * @param start how the seat starts the game beyond its deck (SeatStart)
     */
    record Seat(String deck, Player player, String name, String nameDefault, String avatar,
                boolean sideboarding, String aiProfile, JsonObject data, SeatStart start) {
        Seat(String deck, Player player, String name) { this(deck, player, name, null, null, true, null, null, SeatStart.NONE); }
        /** A seat Forge plays with a human controller, which a connection answers for. */
        boolean connected() { return player != Player.AI; }
        Seat withName(String n) { return new Seat(deck, player, n, nameDefault, avatar, sideboarding, aiProfile, data, start); }
    }

    int size() { return seats.size(); }

    Seat get(int i) { return seats.get(i); }

    /**
     * How the first seat's page sees a game whose first seat Forge's AI plays (the host's own page
     * watches): NONE when a connection plays the first seat; FORGE when no seat is a human
     * seat to Forge, which then plays AI against AI and asks for a view to watch with; SPECTATOR when
     * other seats are human seats, and the host adds the page as a spectator itself.
     */
    enum FirstSeatView { NONE, FORGE, SPECTATOR }

    FirstSeatView firstSeatView() {
        if (seats.isEmpty() || seats.get(0).player() != Player.AI) return FirstSeatView.NONE;
        return seats.stream().anyMatch(Seat::connected) ? FirstSeatView.SPECTATOR : FirstSeatView.FORGE;
    }

    /**
     * The seats of a start message: its "seats" list, or the older form, "deck" for a human in the
     * first seat and "opponents" for Forge's AI.
     */
    static SeatPlan from(JsonObject m) { return from(m, 2); }

    /**
     * @param minSeats the fewest seats the message may give: 2, or 1 where the host adds a seat of
     *     its own
     */
    static SeatPlan from(JsonObject m, int minSeats) {
        List<Seat> seats = new ArrayList<>();
        if (m.has("seats")) {
            for (JsonElement e : m.getAsJsonArray("seats")) seats.add(seat(e.getAsJsonObject()));
        } else {
            seats.add(new Seat(m.get("deck").getAsString(), Player.HUMAN, null));
            if (m.has("opponents")) for (JsonElement e : m.getAsJsonArray("opponents")) seats.add(new Seat(e.getAsString(), Player.AI, null));
        }
        if (seats.size() < minSeats) throw new IllegalArgumentException(minSeats > 1 ? "A game needs at least two seats." : "A game needs at least one seat.");
        if (seats.size() > MAX_SEATS) throw new IllegalArgumentException("A game has at most " + MAX_SEATS + " seats.");
        Set<String> taken = new HashSet<>();
        for (Seat s : seats) if (s.name() != null && !taken.add(s.name())) throw new IllegalArgumentException("Two seats are named " + s.name() + ".");
        return new SeatPlan(seats);
    }

    /** One seat of a start message, checked. */
    private static Seat seat(JsonObject s) {
        if (!s.has("deck")) throw new IllegalArgumentException("Every seat needs a deck.");
        String deck = s.get("deck").getAsString();
        Player p = s.has("player") ? Player.of(s.get("player").getAsString()) : Player.AI;
        String name = text(s, "name");
        String nameDefault = text(s, "nameDefault"), avatar = text(s, "avatar");
        if (nameDefault != null && nameDefault.length() > 40) throw new IllegalArgumentException("A name is at most 40 characters.");
        if (avatar != null && avatar.length() > 200) throw new IllegalArgumentException("Unknown avatar card: " + avatar + ".");
        boolean sideboarding = flag(s, "sideboarding", true);
        String profile = text(s, "aiProfile");
        if (profile != null) {
            if (p != Player.AI) throw new IllegalArgumentException("Only a Forge AI seat has an AI profile.");
            if (!profile.matches("[A-Za-z0-9 _-]{1,40}")) throw new IllegalArgumentException("Unknown AI profile: " + profile + ".");
        }
        return new Seat(deck, p, name, nameDefault, avatar, sideboarding, profile, data(s), SeatStart.of(s));
    }

    /** The largest `data` a seat may carry, as JSON text. */
    static final int MAX_DATA = 4096;

    private static JsonObject data(JsonObject s) {
        if (!s.has("data") || s.get("data").isJsonNull()) return null;
        if (!s.get("data").isJsonObject()) throw new IllegalArgumentException("A seat's data is an object.");
        JsonObject d = s.getAsJsonObject("data");
        if (d.toString().length() > MAX_DATA) throw new IllegalArgumentException("A seat's data is at most " + MAX_DATA + " characters of JSON.");
        return d.deepCopy();
    }

    private static boolean flag(JsonObject s, String key, boolean otherwise) {
        if (!s.has(key) || s.get(key).isJsonNull()) return otherwise;
        JsonElement v = s.get(key);
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException(key + " is true or false.");
        return v.getAsBoolean();
    }

    /**
     * This plan with every seat named, unique in the game, once the decks are known. A name given in
     * the start message is kept. Otherwise:
     * - a connection's seat with no nameDefault is "You" when it is the only one, else "Player 1",
     *   "Player 2"... by seat;
     * - Forge's AI and a connection's seat with a nameDefault take their commander's name, up to the
     *   first comma ("Fred Butts, Lord of Farts" is "Fred Butts");
     * - without a commander, Forge's AI is "Forge", and a connection's seat its nameDefault.
     * A default another seat already has gets a number: "Forge", "Forge 2".
     *
     * @param commanders each seat's first commander's card name, or null; may be shorter than the plan
     */
    SeatPlan named(List<String> commanders) { return named(commanders, null); }

    /**
     * As named(commanders), but a seat playing an Adventure character's deck (Campaign) is named for
     * the character, whoever plays it.
     *
     * @param characters each seat's character name, or null; may be shorter than the plan, or null
     */
    SeatPlan named(List<String> commanders, List<String> characters) {
        long humans = seats.stream().filter(s -> s.player() == Player.HUMAN && s.nameDefault() == null).count();
        Set<String> taken = new HashSet<>();
        for (Seat s : seats) if (s.name() != null) taken.add(s.name());
        List<Seat> out = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            String name = s.name();
            if (name == null) {
                String commander = commanders != null && i < commanders.size() ? shortName(commanders.get(i)) : null;
                String character = characters != null && i < characters.size() ? characters.get(i) : null;
                name = character != null && !character.isBlank() ? character.trim() : switch (s.player()) {
                    case HUMAN -> s.nameDefault() != null ? (commander != null ? commander : s.nameDefault()) : humans == 1 ? "You" : "Player " + (i + 1);
                    case AI -> commander != null ? commander : "Forge";
                };
                if (!taken.add(name)) name = uniquify(name, taken);
            }
            out.add(s.withName(name));
        }
        return new SeatPlan(out);
    }

    /**
     * A card's name as a player's name: the front face only, up to the first comma, so "Fred
     * Butts, Lord of Farts" is "Fred Butts". Null for no card.
     */
    static String shortName(String card) {
        if (card == null) return null;
        String name = card.split(" // ", 2)[0];
        int comma = name.indexOf(',');
        if (comma > 0) name = name.substring(0, comma);
        name = name.trim();
        return name.isEmpty() ? null : name;
    }

    /** The card whose art is seat i's avatar when it has no commander: its avatar, else Forge's AI's own. Null for none. */
    String artCard(int i) {
        Seat s = seats.get(i);
        return s.avatar() != null ? s.avatar() : s.player() == Player.AI ? AI_ART : null;
    }

    /**
     * This plan with one seat's settings changed during the game (the changeSeat message): its name,
     * who plays it, and a connection's seat's options, checked as a start message's seat is. A name
     * left out or blank is kept, and so is an option left out. The deck can't change. A connection's
     * seat may go to Forge's AI; Forge's AI keeps its seat, since Forge hands a seat to its AI
     * (FServerManager.convertToAI) but never back.
     */
    SeatPlan changed(int seat, JsonObject m) {
        if (seat < 0 || seat >= seats.size()) throw new IllegalArgumentException("There is no seat " + seat + ".");
        if (m.has("deck")) throw new IllegalArgumentException("A seat's deck can't change during a game.");
        for (String k : SeatStart.KEYS) if (m.has(k)) throw new IllegalArgumentException("How a seat starts can't change during a game.");
        Seat old = seats.get(seat);
        JsonObject one = new JsonObject();
        one.addProperty("deck", old.deck());
        one.addProperty("player", m.has("player") ? m.get("player").getAsString() : old.player().code());
        boolean toAi = "ai".equals(one.get("player").getAsString());
        if (!toAi) {
            if (old.nameDefault() != null) one.addProperty("nameDefault", old.nameDefault());
            if (old.avatar() != null) one.addProperty("avatar", old.avatar());
            one.addProperty("sideboarding", old.sideboarding());
        }
        if (old.data() != null) one.add("data", old.data());
        for (String key : new String[]{"nameDefault", "avatar", "sideboarding", "data"}) if (m.has(key)) one.add(key, m.get(key));
        Seat n = seat(one);
        if (old.player() == Player.AI && n.player() != Player.AI) {
            throw new IllegalArgumentException("Forge's AI keeps its seat for the rest of the game: Forge hands a seat to its AI, never back.");
        }
        String name = text(m, "name");
        if (name == null) name = old.name();
        if (name != null && name.length() > 40) throw new IllegalArgumentException("A name is at most 40 characters.");
        for (int i = 0; i < seats.size(); i++) {
            if (i != seat && name != null && name.equals(seats.get(i).name())) throw new IllegalArgumentException("Two seats are named " + name + ".");
        }
        List<Seat> out = new ArrayList<>(seats);
        // Forge's AI keeps the profile it started with: a profile is set when the player is made.
        out.set(seat, new Seat(old.deck(), n.player(), name, n.nameDefault(), n.avatar(), n.sideboarding(),
            n.player() == Player.AI && old.player() == Player.AI ? old.aiProfile() : null, n.data(), old.start()));
        return new SeatPlan(out);
    }

    private static String text(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) return null;
        String v = o.get(key).getAsString().trim();
        return v.isEmpty() ? null : v;
    }

    private static String uniquify(String name, Set<String> taken) {
        for (int n = 2; ; n++) if (taken.add(name + " " + n)) return name + " " + n;
    }

    /** The "seats" message without claims: who sits where, and which seats have a connection. */
    JsonObject toJson(java.util.function.IntPredicate connected) {
        return toJson(connected, null);
    }

    /**
     * The "seats" message: who sits where, each seat's deck name when known, whether a playing
     * connection is on each connection's seat, and its time limits.
     */
    JsonObject toJson(java.util.function.IntPredicate connected, String[] deckNames) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "seats");
        m.addProperty("key", "seats");
        JsonArray arr = new JsonArray();
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            JsonObject o = new JsonObject();
            o.addProperty("seat", i);
            o.addProperty("name", s.name());
            o.addProperty("player", s.player().code());
            if (deckNames != null && i < deckNames.length && deckNames[i] != null) o.addProperty("deck", deckNames[i]);
            if (s.connected()) o.addProperty("connected", connected.test(i));
            if (s.aiProfile() != null) o.addProperty("aiProfile", s.aiProfile());
            if (s.data() != null) o.add("data", s.data().deepCopy());
            arr.add(o);
        }
        m.add("seats", arr);
        return m;
    }
}
