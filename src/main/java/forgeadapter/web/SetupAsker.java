package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.util.FSerializableFunction;
import forgeadapter.HeadlessGui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends Forge's setup dialogs (outside a game) to the browser as questions.
 *
 * <p>Some answers are known before Forge asks, such as the block the player picked on the Home
 * screen. Those are given as preselected names and answered without asking. For packet choices,
 * packets already chosen in this setup are left out, so a player gets two different packets.
 * Setup questions use negative ids, so they never collide with in-game questions.
 */
final class SetupAsker implements HeadlessGui.Chooser {
    private final Session session;
    private final AtomicInteger ids = new AtomicInteger();
    private final Map<Integer, CompletableFuture<JsonElement>> pending = new ConcurrentHashMap<>();
    private final Set<String> preselected = new HashSet<>();
    private final Set<String> chosenPackets = new HashSet<>();
    private volatile boolean distinctPackets = true;
    private volatile boolean auto = false;
    private final List<String> packetOrder = new ArrayList<>();
    private final java.util.Random random = new java.util.Random();

    SetupAsker(Session session) {
        this.session = session;
    }

    /** Starts choices for one player. Names are matched against the start of each option's label. */
    synchronized void begin(Collection<String> preselectedNames, boolean distinct, boolean automatic) {
        begin(preselectedNames, distinct, automatic, true);
    }

    /** Whether Forge's choices that mention boosters are packet choices (Jumpstart setup); false for Quest's own booster prizes. */
    private volatile boolean packetSetup = true;

    /** As begin, saying whether choices mentioning boosters are packet choices. */
    synchronized void begin(Collection<String> preselectedNames, boolean distinct, boolean automatic, boolean packets) {
        packetSetup = packets;
        preselected.clear();
        preselected.addAll(preselectedNames);
        chosenPackets.clear();
        packetOrder.clear();
        distinctPackets = distinct;
        auto = automatic;
        script = null;
        scriptMiss = null;
    }

    /**
     * Answers for this setup's questions, known before Forge asks (a table draft's lobby, DraftPlan):
     * each choice takes the next answer, matched to an option's label, and each text prompt takes
     * it as typed. Nothing goes to the page. A question with no answer left, or an answer Forge
     * doesn't offer, ends the setup (scriptMiss says why); Forge's message dialogs are passed.
     * Null goes back to asking the page.
     */
    synchronized void script(List<String> answers) {
        script = answers == null ? null : new java.util.ArrayDeque<>(answers);
        scriptMiss = null;
    }

    /** Why the scripted answers didn't do (a question they didn't answer, Forge's message), or null. */
    String scriptMiss() { return scriptMiss; }

    private volatile java.util.ArrayDeque<String> script;
    private volatile String scriptMiss;

    /** The option whose label is the answer, or -1. */
    static int scripted(List<String> labels, String answer) {
        return answer == null ? -1 : labels.indexOf(answer);
    }

    /** The next scripted answer, or null (with scriptMiss set) when there is none. */
    private synchronized String nextScripted(String message) {
        String a = script.poll();
        if (a == null && scriptMiss == null) scriptMiss = "Forge asked something the draft's lobby didn't answer: " + message;
        return a;
    }

    /** Packets chosen since begin(), in order. */
    synchronized List<String> packets() { return new ArrayList<>(packetOrder); }

    void answer(int id, JsonElement value) {
        CompletableFuture<JsonElement> f = pending.get(id);
        if (f != null) f.complete(value);
    }

    private volatile boolean cancelled;

    /** Drops any open question; the setup it belongs to ends without a deck. */
    void cancel() {
        cancelled = true;
        for (CompletableFuture<JsonElement> f : pending.values()) f.cancel(true);
    }

    /** Call when a setup starts, before its first question. */
    void begun() { cancelled = false; }

    /** True if the setup running now was cancelled. */
    boolean cancelled() { return cancelled; }

    /** True if Forge can open this packet. */
    static boolean usable(forge.model.MetaSet ms) {
        // A special booster that Forge's data doesn't define only fails when the pack is opened,
        // so look it up directly. MetaSet keeps its type and booster name private.
        try {
            java.lang.reflect.Field type = forge.model.MetaSet.class.getDeclaredField("type");
            java.lang.reflect.Field data = forge.model.MetaSet.class.getDeclaredField("data");
            type.setAccessible(true);
            data.setAccessible(true);
            if (!"SpecialBooster".equals(String.valueOf(type.get(ms)))) return true;
            return forge.StaticData.instance().getSpecialBoosters().contains((String) data.get(ms));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true; // can't tell
        }
    }

    /**
     * Whether a choice is a Jumpstart packet choice: setups that pick packets say so (begin), and
     * Forge's packet questions mention boosters. A draft's questions that mention boosters (Whispergear
     * Sneak's peek, Lore Seeker's pack) are not.
     */
    static boolean packetChoice(boolean packetSetup, String message) {
        return packetSetup && message != null && message.toLowerCase().contains("booster");
    }

    /** Whether Forge is only showing the items (SGuiChoose.reveal asks for -1 to -1 of them). */
    static boolean isReveal(int min, int max) { return min < 0 && max < 0; }

    /** Forge's labels carry a type suffix such as "(Special Booster)" or "(set)"; drop it for display. */
    static String clean(String label) {
        return label.replaceAll("[\\u00A0 ]\\((Special Booster|Booster|set|block|empty)\\)$", "");
    }

    @Override
    public <T> List<T> getChoices(String message, int min, int max, Collection<T> choices, Collection<T> selected, FSerializableFunction<T, String> display) {
        List<T> items = new ArrayList<>(choices);
        // Some of Forge's Jumpstart products list packets its data doesn't define; leave those out.
        items.removeIf(t -> t instanceof forge.model.MetaSet ms && !usable(ms));
        List<String> labels = new ArrayList<>();
        for (T t : items) labels.add(clean(display != null ? display.apply(t) : String.valueOf(t)));

        synchronized (this) {
            for (int i = 0; i < items.size(); i++) {
                if (preselected.contains(labels.get(i))) return List.of(items.get(i));
            }
        }
        if (script != null) {
            String a = nextScripted(message);
            int i = scripted(labels, a);
            if (i >= 0) return List.of(items.get(i));
            if (a != null && scriptMiss == null) scriptMiss = "Forge has no " + a + " to choose here (" + message + ").";
            return new ArrayList<>();
        }
        boolean packetChoice = packetChoice(packetSetup, message);
        if (packetChoice && distinctPackets) {
            for (int i = items.size() - 1; i >= 0; i--) {
                if (chosenPackets.contains(labels.get(i))) { items.remove(i); labels.remove(i); }
            }
        }

        if (items.isEmpty()) return new ArrayList<>();
        boolean reveal = isReveal(min, max);
        if (auto && reveal) return new ArrayList<>();
        if (auto) {
            // A computer player: pick at random, as Forge does for AI, but still through Forge's flow.
            int i = random.nextInt(items.size());
            if (packetChoice) synchronized (this) { chosenPackets.add(labels.get(i)); packetOrder.add(labels.get(i)); }
            return List.of(items.get(i));
        }
        int lo = reveal ? 0 : Math.max(1, min), hi = reveal ? 0 : Math.max(1, max);
        JsonObject m = new JsonObject();
        m.addProperty("type", "ask");
        m.addProperty("kind", reveal ? "reveal" : "choose");
        m.addProperty("setup", true);
        m.addProperty("message", packetChoice ? "Choose a packet" : message);
        // Forge's "one or none" dialogs allow cancelling; setup always needs an answer.
        m.addProperty("min", lo);
        m.addProperty("max", hi);
        JsonArray opts = new JsonArray();
        for (int i = 0; i < items.size(); i++) {
            JsonObject o = new JsonObject();
            o.addProperty("i", i);
            o.addProperty("label", labels.get(i));
            // A card (a draft's peeked pack, a pick to guess): its image, as the client shows ask cards.
            if (items.get(i) instanceof forge.item.PaperCard pc) {
                o.addProperty("ref", "card:" + (-1 - i));
                o.add("card", DeckEditing.card(pc, null));
            }
            opts.add(o);
        }
        m.add("options", opts);
        // Ask again after an answer that isn't allowed; after three, give up on this setup.
        for (int attempt = 1; attempt <= 3; attempt++) {
            JsonElement a = ask(m.deepCopy());
            if (a == null) return new ArrayList<>(); // cancelled
            if (reveal) return new ArrayList<>(); // seen
            List<Integer> picked = Answers.indexes(a, items.size(), lo, hi);
            if (picked == null) {
                System.err.println("Rejected a setup answer: " + a);
                m.addProperty("error", lo == hi ? "Choose " + lo + "." : "Choose between " + lo + " and " + hi + ".");
                continue;
            }
            List<T> out = new ArrayList<>();
            for (int i : picked) {
                out.add(items.get(i));
                if (packetChoice) synchronized (this) { chosenPackets.add(labels.get(i)); packetOrder.add(labels.get(i)); }
            }
            return out;
        }
        return new ArrayList<>();
    }

    @Override
    public String input(String message, String initial, List<String> options, boolean numeric) {
        if (auto) return initial;
        if (script != null) return nextScripted(message);
        JsonObject m = new JsonObject();
        m.addProperty("type", "ask");
        m.addProperty("kind", "input");
        m.addProperty("setup", true);
        m.addProperty("message", message);
        if (initial != null) m.addProperty("initial", initial);
        if (options != null && !options.isEmpty()) {
            JsonArray opts = new JsonArray();
            for (int i = 0; i < options.size(); i++) {
                JsonObject o = new JsonObject();
                o.addProperty("i", i);
                o.addProperty("label", options.get(i));
                opts.add(o);
            }
            m.add("options", opts);
        }
        JsonElement a = ask(m);
        if (a == null || !a.isJsonPrimitive()) return null;
        String text = a.getAsString().trim();
        return text.isEmpty() ? null : text;
    }

    @Override
    public int option(String message, List<String> options, int defaultOption) {
        if (auto || options == null || options.isEmpty()) return defaultOption;
        // Scripted: Forge's message dialogs ("no custom drafts", an import that failed) say why it stops.
        if (script != null) { if (scriptMiss == null && message != null) scriptMiss = message; return defaultOption; }
        JsonObject m = new JsonObject();
        m.addProperty("type", "ask");
        m.addProperty("kind", "option");
        m.addProperty("setup", true);
        m.addProperty("message", message);
        m.addProperty("min", 1);
        m.addProperty("max", 1);
        JsonArray opts = new JsonArray();
        for (int i = 0; i < options.size(); i++) {
            JsonObject o = new JsonObject();
            o.addProperty("i", i);
            o.addProperty("label", options.get(i));
            opts.add(o);
        }
        m.add("options", opts);
        JsonElement a = ask(m);
        if (a == null) return -1;
        List<Integer> picked = Answers.indexes(a, options.size(), 1, 1);
        return picked == null ? defaultOption : picked.get(0);
    }

    /** Sends one question and waits for its answer. Null if it was cancelled. */
    private JsonElement ask(JsonObject m) {
        int id = -ids.incrementAndGet();
        CompletableFuture<JsonElement> f = new CompletableFuture<>();
        pending.put(id, f);
        m.addProperty("key", "ask:" + id);
        m.addProperty("id", id);
        session.send(m);
        try {
            return f.get();
        } catch (Exception e) {
            return null;
        } finally {
            pending.remove(id);
            session.forget("ask:" + id);
            // Other open tabs still show the question; tell them it's settled.
            JsonObject done = new JsonObject();
            done.addProperty("type", "answered");
            done.addProperty("id", id);
            session.send(done);
        }
    }
}
