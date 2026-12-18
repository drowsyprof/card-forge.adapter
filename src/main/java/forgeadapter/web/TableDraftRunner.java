package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import io.netty.channel.Channel;

import java.util.ArrayList;
import java.util.List;

/**
 * Forge's side of a table draft: the draft's setup (Forge's own questions), Forge's
 * BoosterDraft as the table's pod (ForgePod: the packs, the picks and Forge's AI drafters), and
 * the events and decks it saves. The table itself (its seats, the pick clock, grace for a dropped
 * connection and the draft messages) is the app's, which drives the pod with podAdvance and podPick.
 */
final class TableDraftRunner {
    private final Host host;

    TableDraftRunner(Host host) { this.host = host; }

    /** A table draft being drafted: its id, Forge's draft as the pod, each pod seat's lobby seat (-1 for Forge's AI), names and the seats that join later. */
    private record Running(String id, forge.gamemodes.limited.BoosterDraft draft, ForgePod pod, int[] seats, String[] names, java.util.Map<Integer, TableDraft.Joining> joining) { }
    private volatile Running running;
    /** The latest table draft's events, by lobby seat: its people's decks in the gallery (DeckCatalog "Table draft"). */
    final java.util.Map<Integer, String> tableEvents = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Starts a booster draft with the people in the lobby (TableDraft), as Forge's network lobby
     * sets one up (OnlineLobbyScreen): the pool (Forge's own questions), then how many drafters,
     * how many picks from each pack, the pick timer and the grace for someone whose page drops.
     * The lobby chooses these (DraftPlan: `product`, `packs`, `picks`, `pickSeconds`,
     * `graceSeconds`), and the host answers Forge's questions with them without asking the page;
     * a message without `product` has the page asked, as before.
     * The table comes laid out (`seats`: each place a person's lobby seat or Forge's AI, in passing
     * order), the host alone with Forge's AI included; or, in the older form, the people here, with
     * the pod size asked. Forge's network draft leaves Conspiracy's sets out
     * (createDraftForNetwork), and ForgePod takes its draft-matters cards out of any other pack:
     * we don't play them.
     */
    private void startTableDraft(JsonObject m, Session from) {
        forge.gamemodes.limited.LimitedPoolType pool;
        try { pool = Limited.poolType(WebHost.str(m, "pool")); }
        catch (IllegalArgumentException e) { host.error(from, e.getMessage(), "setupFailed"); return; }
        if (pool == forge.gamemodes.limited.LimitedPoolType.Prerelease) { host.error(from, "A prerelease is Sealed, not a draft.", "setupFailed"); return; }
        // The lobby's choices (`setup`, DraftPlan): Forge's questions answered from them. Without, the page is asked.
        final DraftPlan lobbyPlan;
        final List<String> script;
        try {
            lobbyPlan = m.has("setup") && m.get("setup").isJsonObject() ? DraftPlan.of(m.getAsJsonObject("setup")) : null;
            script = lobbyPlan == null ? null : lobbyPlan.answers(pool.name(), lobbyPlan.product() == null ? null : DraftChoices.block(pool.name(), lobbyPlan.product()));
        } catch (IllegalArgumentException e) { host.error(from, e.getMessage(), "setupFailed"); return; }
        List<Integer> here = new ArrayList<>();
        // The people here for the draft: the lobby's person seats with someone on them (the app adds `here`).
        if (m.has("here") && m.get("here").isJsonArray()) for (var e : m.getAsJsonArray("here")) if (e.isJsonPrimitive()) here.add(e.getAsInt());
        // The table as laid out (`seats`, in passing order), or the older form: the people here, with
        // the pod's size asked and the people spread at random among Forge's AI.
        final int[] laidOut;
        if (m.has("seats") && m.get("seats").isJsonArray()) {
            try { laidOut = TableDraft.seatPlan(m.getAsJsonArray("seats"), here); }
            catch (IllegalArgumentException e) { host.error(from, e.getMessage(), "setupFailed"); return; }
        } else {
            laidOut = null;
            if (here.isEmpty()) { host.error(from, "No one has joined a person seat yet.", "setupFailed"); return; }
        }
        List<Integer> people = new ArrayList<>(List.of(0));
        if (laidOut != null) { for (int ls : laidOut) if (ls > 0) people.add(ls); }
        else people.addAll(here);
        // The seats that join once the draft starts: the app may let their connections come now, while Forge asks its questions.
        java.util.Map<Integer, TableDraft.Joining> joining;
        try { joining = laidOut != null ? TableDraft.joining(m.getAsJsonArray("seats")) : java.util.Map.of(); }
        catch (IllegalArgumentException e) { host.error(from, e.getMessage(), "setupFailed"); return; }
        final String tableId = Long.toString(System.currentTimeMillis(), 36);
        for (int ls : joining.keySet()) host.session(ls).forget("limitedEvent");
        java.util.Map<Integer, String> given = new java.util.HashMap<>();
        if (m.has("names") && m.get("names").isJsonObject()) {
            for (var e : m.getAsJsonObject("names").entrySet()) {
                try { given.put(Integer.parseInt(e.getKey()), e.getValue().getAsString().trim()); } catch (RuntimeException ignored) { }
            }
        }
        host.setupAsker().cancel();
        running = null;
        host.onSetupThread(() -> {
            try {
                host.setupAsker().begin(List.of(), false, false, false);
                host.setupAsker().begun();
                if (script != null) host.setupAsker().script(script);
                host.askThrough(host.setupAsker());
                var d = forge.gamemodes.limited.BoosterDraft.createDraftForNetwork(pool);
                String miss = script != null ? host.setupAsker().scriptMiss() : null;
                host.setupAsker().script(null); // the host's own questions after Forge's (the older form's pod size) go to the page
                if (d == null || miss != null) {
                    if (miss != null) host.error(from, "Could not set up the draft: " + miss, "setupFailed");
                    else if (!host.setupAsker().cancelled()) host.error(from, "The setup was cancelled.", "setupCancelled");
                    return;
                }
                int podSize;
                if (laidOut != null) podSize = laidOut.length;
                else {
                    // How many drafters: the people, up to Forge's eight; the set's own number first.
                    List<Integer> sizes = TableDraft.podSizes(people.size());
                    int recommended = d.getPodSize();
                    List<String> sizeLabels = new ArrayList<>();
                    for (int n : sizes) sizeLabels.add(n + " drafters" + (n == recommended ? " (the set's)" : ""));
                    int at = sizes.indexOf(recommended);
                    if (at > 0) { sizes.add(0, sizes.remove(at)); sizeLabels.add(0, sizeLabels.remove(at)); }
                    List<String> sizePick = host.setupAsker().getChoices("How many drafters? Forge's AI fills the seats people don't.", 1, 1, sizeLabels, null, null);
                    if (sizePick.isEmpty()) { host.error(from, "The setup was cancelled.", "setupCancelled"); return; }
                    podSize = sizes.get(sizeLabels.indexOf(sizePick.get(0)));
                }
                d.setPodSize(podSize);
                // Picks from each pack: the set's rule at this pod size first (NetworkEvent.defaultPicksFor).
                var rules = new ArrayList<>(List.of(forge.card.DraftOptions.DoublePick.NEVER, forge.card.DraftOptions.DoublePick.FIRST_PICK, forge.card.DraftOptions.DoublePick.ALWAYS));
                var setRule = d.getDoublePick() == null ? forge.card.DraftOptions.DoublePick.NEVER : d.getDoublePick().resolve(podSize);
                rules.remove(setRule);
                rules.add(0, setRule);
                if (script != null) {
                    // The lobby's choice, or the set's own rule.
                    d.setDoublePick(lobbyPlan.picks() == null ? setRule : forge.card.DraftOptions.DoublePick.valueOf(lobbyPlan.picks()));
                } else {
                    List<String> ruleLabels = new ArrayList<>();
                    for (var r : rules) ruleLabels.add(switch (r) {
                        case FIRST_PICK -> "Two cards from your first pack of each round";
                        case ALWAYS -> "Two cards from every pack";
                        default -> "One card from each pack";
                    } + (r == setRule ? " (the set's)" : ""));
                    List<String> rulePick = host.setupAsker().getChoices("How many cards from each pack?", 1, 1, ruleLabels, null, null);
                    if (rulePick.isEmpty()) { host.error(from, "The setup was cancelled.", "setupCancelled"); return; }
                    d.setDoublePick(rules.get(ruleLabels.indexOf(rulePick.get(0))));
                }
                // Timers only matter with someone else to wait for: alone, no timer and no grace.
                boolean alone = people.size() == 1;
                int pickSeconds = alone ? 0 : lobbyPlan != null ? (lobbyPlan.pickSeconds() != null ? lobbyPlan.pickSeconds() : 60)
                    : TableDraft.seconds(host.setupAsker().input("Pick timer (seconds for each pick, 0 for none):", "60", null, true), 60);
                int graceSeconds = alone ? 0 : lobbyPlan != null ? (lobbyPlan.graceSeconds() != null ? lobbyPlan.graceSeconds() : 120)
                    : TableDraft.seconds(host.setupAsker().input("Grace when someone's page drops (seconds before Forge picks for them, 0 for none):", "120", null, true), 120);
                if (host.setupAsker().cancelled()) return;
                int[] seats = new int[podSize];
                java.util.Set<Integer> humans = new java.util.HashSet<>();
                if (laidOut != null) {
                    // Seats in passing order, as the host laid them out.
                    for (int i = 0; i < podSize; i++) { seats[i] = laidOut[i]; if (laidOut[i] >= 0) humans.add(i); }
                } else {
                    // The people spread at random among Forge's AI, as Forge shuffles them.
                    List<Integer> order = new ArrayList<>();
                    for (int i = 0; i < podSize; i++) order.add(i);
                    java.util.Collections.shuffle(order);
                    java.util.Arrays.fill(seats, -1);
                    for (int k = 0; k < people.size(); k++) { seats[order.get(k)] = people.get(k); humans.add(order.get(k)); }
                }
                d.setHumanSeats(humans);
                d.initializeBoosters();
                String[] names = new String[podSize];
                for (int i = 0; i < podSize; i++) {
                    int ls = seats[i];
                    String g = ls >= 0 ? given.get(ls) : null;
                    // A person with no name typed: their place at a laid-out table, else their lobby seat.
                    names[i] = ls < 0 ? "Forge AI " + (i + 1) : g != null && !g.isEmpty() ? g : ls == 0 ? "Host" : "Seat " + ((laidOut != null ? i : ls) + 1);
                }
                tableEvents.clear();
                Running r = new Running(tableId, d, new ForgePod(d), seats, names, java.util.Map.copyOf(joining));
                running = r;
                // The app seats the table and drives the pod.
                JsonObject ready = new JsonObject();
                ready.addProperty("type", "tableDraftReady");
                ready.addProperty("id", tableId);
                if (d.getProductName() != null) ready.addProperty("product", d.getProductName());
                JsonArray ss = new JsonArray(), ns = new JsonArray();
                for (int i = 0; i < seats.length; i++) { ss.add(seats[i]); ns.add(names[i]); }
                ready.add("seats", ss);
                ready.add("names", ns);
                ready.addProperty("pickSeconds", pickSeconds);
                ready.addProperty("graceSeconds", graceSeconds);
                // The seats that join later, by lobby seat, each with the app's data for it ({} for none).
                JsonObject later = new JsonObject();
                for (var e : joining.entrySet()) later.add(Integer.toString(e.getKey()), e.getValue().data() == null ? new JsonObject() : e.getValue().data().deepCopy());
                ready.add("joining", later);
                synchronized (this) { ready.add("view", view(r)); }
                host.toServer(ready);
            } catch (Exception e) {
                System.err.println("Could not start the table draft:");
                e.printStackTrace();
                host.error(from, "Could not start the draft: " + e.getMessage(), "setupFailed");
            } finally {
                host.askThrough(null);
            }
        });
    }

    /** The table draft is over: each person's event is saved and opens in their builder. */
    private void finishTableDraft(forge.gamemodes.limited.BoosterDraft d, int[] seats, String[] names, String tableId, java.util.Map<Integer, TableDraft.Joining> joining) {
        try {
            // A seat that asked for it (`build`) has its deck built from its picks by Forge's deck builder (Limited.buildFromPicks).
            boolean[] build = new boolean[seats.length];
            for (int i = 0; i < seats.length; i++) build[i] = seats[i] > 0 && joining.containsKey(seats[i]) && joining.get(seats[i]).build();
            List<Deck> aiDecks = new ArrayList<>();
            String[] events = Limited.saveTable(d, seats, names, tableId, build, aiDecks);
            // The pod, for an event of its decks (matchDecks with draft): each seat's player and its deck's event.
            lastPod = new DraftPod(tableId, d.isCommanderDraft(), seats.clone(), names.clone(), events.clone(), List.copyOf(aiDecks), java.util.Map.copyOf(joining));
            tableEvents.clear();
            for (int i = 0; i < seats.length; i++) if (seats[i] >= 0 && events[i] != null) tableEvents.put(seats[i], events[i]);
            host.catalog().setTable(tableDecks());
            // Each lobby seat's event, for the server (which may open them) and their builders.
            JsonObject byLobbySeat = new JsonObject();
            for (var e : tableEvents.entrySet()) byLobbySeat.addProperty(Integer.toString(e.getKey()), e.getValue());
            JsonObject doneEv = new JsonObject();
            doneEv.addProperty("type", "tableDraftDone");
            doneEv.addProperty("id", tableId);
            doneEv.add("events", byLobbySeat);
            host.toServer(doneEv);
            for (int i = 0; i < seats.length; i++) {
                if (seats[i] < 0 || events[i] == null) continue;
                Session s = host.session(seats[i]);
                JsonObject done = Limited.eventJson("draft", events[i]);
                done.addProperty("new", true);
                done.addProperty("table", true);
                s.send(done);
            }
            host.session(0).send(Limited.listJson());
            host.sendDecks();
        } catch (Exception e) {
            System.err.println("Could not save the table draft:");
            e.printStackTrace();
            host.error(host.session(0), "Could not save the draft: " + e.getMessage(), "setupFailed");
        }
    }

    /**
     * The last table draft's pod: for each pod seat its lobby seat (-1 for Forge's AI), name and saved
     * event (null for Forge's AI); the AI drafters' built decks in pod order; the seats that joined
     * later (TableDraft.Joining) by lobby seat.
     */
    record DraftPod(String id, boolean commander, int[] seats, String[] names, String[] events, List<Deck> ai, java.util.Map<Integer, TableDraft.Joining> joining) { }
    volatile DraftPod lastPod;

    /** The latest table draft's decks for the deck gallery (DeckCatalog "Table draft"), by lobby seat. */
    java.util.Map<Integer, forge.deck.Deck> tableDecks() {
        java.util.Map<Integer, forge.deck.Deck> out = new java.util.TreeMap<>();
        for (var e : tableEvents.entrySet()) {
            try { out.put(e.getKey(), Limited.event("draft", e.getValue()).getHumanDeck()); }
            catch (RuntimeException ignored) { } // deleted since
        }
        return out;
    }

    /** The messages for the table draft (WebHost.receive, after the host's checks of who may send them). */
    void message(String t, JsonObject m, Session s) {
        switch (t) {
            case "startTableDraft" -> {
                if (!host.mayStart(s)) return;
                startTableDraft(m, s);
            }
            default -> throw new IllegalArgumentException("Not a message for TableDraftRunner: " + t);
        }
    }

    /** The view of the pod the app keeps: the round, and each seat's AI flag, head pack size, queue, and a person's head pack and picks. */
    private static JsonObject view(Running r) {
        ForgePod p = r.pod();
        JsonObject v = new JsonObject();
        v.addProperty("size", p.size());
        v.addProperty("round", p.round());
        v.addProperty("rounds", p.rounds());
        JsonArray seats = new JsonArray();
        for (int i = 0; i < p.size(); i++) {
            JsonObject s = new JsonObject();
            boolean ai = p.ai(i);
            s.addProperty("ai", ai);
            int head = p.headSize(i);
            s.addProperty("head", head);
            s.addProperty("queue", p.queue(i));
            if (!ai) {
                if (head > 0) s.add("pack", p.pack(i));
                s.add("picked", p.picked(i));
            }
            seats.add(s);
        }
        v.add("seats", seats);
        return v;
    }

    /**
     * The app's calls on the pod: podAdvance opens the next round when
     * every queue is empty and lets Forge's AI pick (`over` when the draft is done: its events are
     * saved and tableDraftDone follows); podPick makes a person's pick (`seat`, `index`) and passes the
     * pack on; podStop drops the draft. Each answers with the pod's `view`.
     */
    synchronized JsonObject serverCall(String t, JsonObject m) {
        Running r = running;
        String id = WebHost.str(m, "id");
        if (r == null || !r.id().equals(id)) throw new IllegalArgumentException("There is no such table draft.");
        JsonObject o = new JsonObject();
        o.addProperty("type", t);
        switch (t) {
            case "podStop" -> { running = null; return o; }
            case "podPick" -> {
                int seat = m.get("seat").getAsInt(), index = m.get("index").getAsInt();
                if (seat < 0 || seat >= r.pod().size() || r.pod().ai(seat)) throw new IllegalArgumentException("Not a person's seat.");
                r.pod().pick(seat, index);
            }
            case "podAdvance" -> {
                while (true) {
                    if (r.pod().roundOver() && !r.pod().startRound()) {
                        running = null;
                        r.pod().finish();
                        host.onSetupThread(() -> finishTableDraft(r.draft(), r.seats(), r.names(), r.id(), r.joining()));
                        o.addProperty("over", true);
                        return o;
                    }
                    if (!r.pod().aiStep()) break;
                }
            }
            default -> throw new IllegalArgumentException("Not a table draft call: " + t);
        }
        o.add("view", view(r));
        return o;
    }

    /** cancelSetup: the host stops the table draft (the server tells its people). */
    void cancel() { running = null; }
}
