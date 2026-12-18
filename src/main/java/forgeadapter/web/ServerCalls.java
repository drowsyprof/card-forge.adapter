package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import io.netty.channel.Channel;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;

import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * The app's own connections to this host (hello with `server`), and the calls it makes
 * on them (docs/adapter-protocol.md): its matches (DeckMatches),
 * the listed decks' facts (DeckFacts), the lobby's calls (the deck list, a lobby's rules, a
 * brought deck checked with Forge) and a table draft's pod (TableDraftRunner). WebHost only routes
 * these connections here.
 */
final class ServerCalls {
    private final DeckCatalog catalog;
    private final TableDraftRunner tableDraft;
    private final DeckMatches deckMatches;
    private final IntFunction<Table> tables;
    /** The HTTP routes this host serves. */
    private final Supplier<List<String>> routes;
    private final Set<Channel> channels = java.util.concurrent.ConcurrentHashMap.newKeySet();

    ServerCalls(DeckCatalog catalog, TableDraftRunner tableDraft, DeckMatches deckMatches,
                IntFunction<Table> tables, Supplier<List<String>> routes) {
        this.catalog = catalog;
        this.tableDraft = tableDraft;
        this.deckMatches = deckMatches;
        this.tables = tables;
        this.routes = routes;
    }

    /** Whether a connection is the server's own. */
    boolean has(Channel ch) { return channels.contains(ch); }

    void closed(Channel ch) { channels.remove(ch); Session s = sessions.remove(ch); if (s != null) s.detach(ch); }

    /** The messages this class answers itself. Any other message on an app connection is taken as a seat connection takes it, answered to that connection. */
    static final Set<String> TAKES = Set.of("listDecks", "unknownCards", "lobbyRules", "broughtDeck", "podAdvance", "podPick", "podStop");

    /** Whether this class answers a message itself (TAKES, and the app's matches). */
    static boolean takes(String t) { return TAKES.contains(t) || DeckMatches.MESSAGES.contains(t); }

    /** Each app connection's own session, at no table: where the answers to its other messages go. */
    private final java.util.Map<Channel, Session> sessions = new java.util.concurrent.ConcurrentHashMap<>();

    /** An app connection's session. */
    Session session(Channel ch) { return sessions.get(ch); }

    /** Every app connection's session, for the adapter's messages to every connection (decks, card images). */
    List<Session> sessions() { return List.copyOf(sessions.values()); }

    /** An event to every server connection. */
    void send(JsonObject m) {
        String text = m.toString();
        for (Channel ch : channels) ch.writeAndFlush(new TextWebSocketFrame(text));
    }

    /** The server's hello: its welcome says what this host serves over HTTP, then every listed deck's facts go to it. */
    void hello(Channel ch, JsonObject forgeInfo) {
        JsonObject w = forgeInfo;
        w.addProperty("type", "welcome");
        w.addProperty("server", true);
        w.addProperty("protocol", WebHost.PROTOCOL);
        // The HTTP routes this host serves, so an app can tell its own paths from the host's.
        JsonArray rs = new JsonArray();
        for (String r : new java.util.TreeSet<>(routes.get())) rs.add(r);
        w.add("routes", rs);
        // Forge's own data and cache folders, where an app may keep files beside Forge's.
        w.addProperty("forgeUserDir", forge.localinstance.properties.ForgeConstants.USER_DIR);
        w.addProperty("forgeCacheDir", forge.localinstance.properties.ForgeConstants.CACHE_DIR);
        channels.add(ch);
        Session s = new Session(-1);
        s.attach(ch);
        sessions.put(ch, s);
        ch.writeAndFlush(new TextWebSocketFrame(w.toString()));
        // Reading every deck can take seconds: not on the connection's thread.
        Thread t = new Thread(() -> sendFacts(catalog.allFacts(), ch), "Adapter-deckFacts");
        t.setDaemon(true);
        t.start();
    }

    /** deckFacts to the server (to `ch`, or every server connection): the listed decks' facts it hasn't had. */
    void sendFacts(List<JsonObject> facts, Channel ch) {
        if (facts.isEmpty() || channels.isEmpty()) return;
        JsonObject m = new JsonObject();
        m.addProperty("type", "deckFacts");
        JsonArray a = new JsonArray();
        for (JsonObject f : facts) a.add(f);
        m.add("decks", a);
        String text = m.toString();
        for (Channel c : ch != null ? List.of(ch) : List.copyOf(channels)) c.writeAndFlush(new TextWebSocketFrame(text));
    }

    /** A call from a server connection. */
    void message(Channel ch, String t, JsonObject m) {
        if (DeckMatches.MESSAGES.contains(t)) { deckMatches.message(t, m, ch); return; }
        JsonObject reply;
        try {
            reply = switch (t) {
                case "listDecks" -> catalog.toJson();
                case "unknownCards" -> unknownCards(m);
                case "lobbyRules" -> lobbyRules(m);
                case "broughtDeck" -> broughtDeck(m);
                case "podAdvance", "podPick", "podStop" -> tableDraft.serverCall(t, m);
                default -> throw new UnsupportedOperationException("Not a call the host takes from the app: " + t);
            };
        } catch (DeckEditing.Refused e) {
            reply = WebHost.errorMessage(e.getMessage(), e.code);
        } catch (IllegalArgumentException | UnsupportedOperationException | NullPointerException e) {
            reply = WebHost.errorMessage(String.valueOf(e.getMessage()), t.equals("broughtDeck") ? "deckFailed" : "badMessage");
        }
        if (m.has("ref")) reply.add("ref", m.get("ref"));
        ch.writeAndFlush(new TextWebSocketFrame(reply.toString()));
    }

    /** unknownCards: which of `names` Forge has no card of, as `unknown`. */
    private static JsonObject unknownCards(JsonObject m) {
        JsonArray unknown = new JsonArray();
        if (m.has("names") && m.get("names").isJsonArray()) for (var e : m.getAsJsonArray("names")) {
            String n = e.getAsString();
            if (forge.StaticData.instance().getCommonCards().getCard(n) == null && forge.StaticData.instance().getVariantCards().getCard(n) == null) unknown.add(n);
        }
        JsonObject o = new JsonObject();
        o.addProperty("type", "unknownCards");
        o.add("unknown", unknown);
        return o;
    }

    /** lobbyRules: the rules a lobby shows, Forge's Options' with its changes; only rules Forge has. */
    private static JsonObject lobbyRules(JsonObject m) {
        JsonObject reply = new JsonObject();
        reply.addProperty("type", "lobbyRules");
        try { if (m.has("rules") && m.get("rules").isJsonObject()) reply.add("rules", WebHost.defaultRules().with(m.get("rules")).toJson()); }
        catch (IllegalArgumentException e) { /* none: the guests' screens show Options' rules */ }
        return reply;
    }

    /**
     * broughtDeck: a person's own deck for the app's lobby, checked with Forge: each card
     * must be one of Forge's, and the deck must keep to Forge's rules for its kind and the lobby's filter
     * (DeckCatalog.broughtProblem), unless the lobby has no deck rules. Answers with its name, kind,
     * `problem` (Forge's, when it has one), `look` (DeckCatalog.addLook) and `deck`, its facts
     * (DeckFacts.facts). The server keeps the deck.
     */
    static JsonObject broughtDeck(JsonObject m) {
        int seat = m.has("seat") && m.get("seat").isJsonPrimitive() ? m.get("seat").getAsInt() : 1;
        String name = WebHost.str(m, "name");
        name = name == null || name.isBlank() ? "Seat " + (seat + 1) + "'s deck" : name.trim();
        if (name.length() > 100) name = name.substring(0, 100);
        Deck d = DeckEditing.build(new Deck(name), DeckSections.parse(m));
        String kind = DeckCatalog.formatOf(d);
        boolean anyDeck = m.has("anyDeck") && m.get("anyDeck").isJsonPrimitive() && m.get("anyDeck").getAsBoolean();
        JsonObject o = new JsonObject();
        o.addProperty("type", "broughtDeck");
        o.addProperty("name", d.getName());
        o.addProperty("kind", kind);
        String problem = DeckCatalog.broughtProblem(d, kind, WebHost.str(m, "filter"), anyDeck);
        if (problem != null) o.addProperty("problem", problem);
        JsonObject look = new JsonObject();
        DeckCatalog.addLook(look, d, kind);
        o.add("look", look);
        o.add("deck", DeckFacts.facts("guest:" + seat, d, kind, null));
        return o;
    }
}
