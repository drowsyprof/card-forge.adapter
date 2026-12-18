package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A booster draft with people at the table: the pod's shape ({@link Pod}, which ForgePod implements
 * over Forge's BoosterDraft) and the setup's checks (seatPlan, joining, podSizes, seconds). The table
 * itself (its seats, pick clock, grace and messages) is the app's
 *, driving the pod through TableDraftRunner.serverCall.
 * No Forge objects.
 */
final class TableDraft {
    /** The draft's seats and packs (ForgePod: Forge's BoosterDraft). */
    interface Pod {
        int size();
        boolean ai(int seat);
        /** Cards in the pack at the head of a seat's queue; 0 when it has none. */
        int headSize(int seat);
        /** Packs waiting in a seat's queue. */
        int queue(int seat);
        /** A person's pick from their head pack: draft it, and pass the pack on unless the rules keep it (double picks). */
        void pick(int seat, int index);
        /** Lets one AI seat with a pack pick (or skip, as Forge's AI may); false when none could. */
        boolean aiStep();
        boolean roundOver();
        /** Opens the next round's packs; false when the draft is over. */
        boolean startRound();
        int round();
        int rounds();
        /** The head pack's cards for the browser, each with its index `i`. */
        JsonArray pack(int seat);
        /** A seat's picks so far, by deck section. */
        JsonObject picked(int seat);
        /** Ends the draft (Forge's postDraftActions). */
        void finish();
    }

    /**
     * The Forge GameType a game with drafted decks plays as, by the start message's mode: `draft` as
     * Draft, `commanderDraft` as CommanderDraft (with Commander's rules); null for any other mode.
     */
    static String gameType(String mode) {
        return switch (mode == null ? "" : mode) {
            case "draft" -> "Draft";
            case "commanderDraft" -> "CommanderDraft";
            default -> null;
        };
    }

    /**
     * The table the host laid out (startTableDraft's `seats`), in passing order: each place's lobby
     * seat, or -1 for Forge's AI. Two to eight places (Forge's BoosterDraft.N_PLAYERS); the first is
     * the host's own seat 0; each lobby seat at most once, and only one that has someone on it
     * (`here`), unless its connection joins once the draft starts (`joinsLater: true`). Throws
     * IllegalArgumentException with the reason otherwise.
     */
    static int[] seatPlan(JsonArray seats, java.util.Collection<Integer> here) {
        if (seats == null || seats.size() < 2 || seats.size() > 8) throw new IllegalArgumentException("A draft has two to eight seats.");
        int[] out = new int[seats.size()];
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int i = 0; i < out.length; i++) {
            JsonObject s = seats.get(i).isJsonObject() ? seats.get(i).getAsJsonObject() : null;
            if (s == null) throw new IllegalArgumentException("Seat " + (i + 1) + " isn't a seat.");
            if (s.has("ai") && s.get("ai").getAsBoolean()) { out[i] = -1; continue; }
            int seat;
            try { seat = s.get("seat").getAsInt(); } catch (RuntimeException e) { throw new IllegalArgumentException("Seat " + (i + 1) + " is neither a person nor Forge AI."); }
            if (!seen.add(seat)) throw new IllegalArgumentException("Seat " + (i + 1) + " repeats a person.");
            boolean later = s.has("joinsLater") && s.get("joinsLater").getAsBoolean();
            if (later && (seat <= 0 || seat >= SeatPlan.MAX_SEATS)) throw new IllegalArgumentException("Seat " + (i + 1) + " can't be joined later.");
            if (seat != 0 && !later && !here.contains(seat)) throw new IllegalArgumentException("No one has joined seat " + (i + 1) + " yet.");
            out[i] = seat;
        }
        if (out[0] != 0) throw new IllegalArgumentException("The first seat is the host's.");
        return out;
    }

    /**
     * A laid-out table's seat whose connection joins once the draft starts (startTableDraft's seat with
     * `joinsLater: true`): whether Forge's deck builder builds its deck from its picks (`build`), and
     * the app's `data` for it, repeated in tableDraftReady and the pod's players; null for none.
     */
    record Joining(boolean build, JsonObject data) { }

    /** The seats of a laid-out table that join once the draft starts, by lobby seat. */
    static Map<Integer, Joining> joining(JsonArray seats) {
        Map<Integer, Joining> out = new java.util.TreeMap<>();
        if (seats == null) return out;
        for (var e : seats) {
            if (!e.isJsonObject()) continue;
            JsonObject s = e.getAsJsonObject();
            if (!(s.has("joinsLater") && s.get("joinsLater").getAsBoolean()) || !s.has("seat")) continue;
            boolean build = s.has("build") && s.get("build").getAsBoolean();
            JsonObject data = s.has("data") && s.get("data").isJsonObject() ? s.getAsJsonObject("data").deepCopy() : null;
            if (data != null && data.toString().length() > SeatPlan.MAX_DATA) throw new IllegalArgumentException("A seat's data is at most " + SeatPlan.MAX_DATA + " characters of JSON.");
            out.put(s.get("seat").getAsInt(), new Joining(build, data));
        }
        return out;
    }

    /** Removes the cards a predicate names from a pack; how many went. */
    static <T> int strip(List<T> pack, java.util.function.Predicate<T> drop) {
        int before = pack.size();
        pack.removeIf(drop);
        return before - pack.size();
    }

    /** The draft's options: pod sizes a host may choose (Forge's OnlineLobbyScreen: people..8). */
    static List<Integer> podSizes(int people) {
        List<Integer> out = new ArrayList<>();
        for (int n = Math.max(2, people); n <= 8; n++) out.add(n);
        return out;
    }

    /** Seconds typed in setup (Forge's parseSecondsOrDefault): a whole number from 0, else the default. */
    static int seconds(String text, int otherwise) {
        if (text == null) return otherwise;
        try {
            int n = Integer.parseInt(text.trim());
            return n < 0 ? otherwise : Math.min(n, 3600);
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }
}
