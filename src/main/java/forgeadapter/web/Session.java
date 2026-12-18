package forgeadapter.web;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.netty.channel.Channel;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * The connections for one seat. Every connection on the seat (browser tabs, a program) sees
 * it: messages go to all of them, and any of them can act. A connection that joins (or a tab that
 * reloads) gets the latest state, prompt and open questions again.
 */
final class Session {
    private static final Gson GSON = new Gson();
    private final Set<Channel> channels = new CopyOnWriteArraySet<>();
    private final List<JsonObject> replay = new ArrayList<>();
    /** The table this session is a seat of (null in tests), and the seat: its place in that table's game's seat list. */
    final Table table;
    /**
     * The person's own prompt settings (SeatPrompts) from the seat's page, kept for the seat's next
     * games: a page sends them as a game starts, which can be before the new game's seat view exists.
     */
    volatile SeatPrompts prompts = SeatPrompts.DEFAULT;
    final int seat;
    long bytesSent;
    int messagesSent;
    Session(int seat) { this(null, seat); }

    Session(Table table, int seat) { this.table = table; this.seat = seat; }


    /** Sends a message to one connection only, without keeping it for others. */
    void sendTo(Channel ch, JsonObject msg) {
        write(ch, msg);
    }

    /** The connections on this seat now, watching ones included. */
    java.util.List<Channel> channels() { return java.util.List.copyOf(channels); }

    synchronized void attach(Channel ch) {
        channels.add(ch);
        for (JsonObject m : replay) write(ch, m);
    }

    synchronized void detach(Channel ch) {
        channels.remove(ch);
    }



    /** True when a connection is open on the seat (the app knows which of them only watch, and says so in `seats`). */
    synchronized boolean connected() { return channels.stream().anyMatch(Channel::isActive); }

    /** The game this seat is in now (WebHost.replaceGame); messages from an earlier one are dropped. */
    private int game;
    synchronized void setGame(int gameNo) { game = gameNo; }

    /**
     * Sends a message to every tab. Messages with a "key" are kept and resent on reconnect, newest
     * per key. A message from a game another has replaced goes nowhere: Forge can finish an old game
     * after the new one started, and its end would otherwise be kept and shown with the new game.
     */
    synchronized void send(JsonObject msg) {
        if (msg.has("gameNo") && msg.get("gameNo").isJsonPrimitive() && msg.get("gameNo").getAsInt() < game) return;
        if (msg.has("key")) {
            String key = msg.get("key").getAsString();
            replay.removeIf(m -> m.get("key").getAsString().equals(key));
            replay.add(msg);
        }
        for (Channel ch : channels) write(ch, msg);
    }

    /** Sends a message, not kept, to this seat's connections that the test picks. */
    void sendWhere(JsonObject msg, java.util.function.Predicate<Channel> to) {
        for (Channel ch : channels) if (to.test(ch)) sendTo(ch, msg);
    }

    /** Closes this seat's connections that the test picks (the table door's guests, when it shuts). */
    void closeGuests(java.util.function.Predicate<Channel> guest) {
        for (Channel ch : channels) if (guest.test(ch)) ch.close();
    }

    /** The kept message with this key, or null (for tests). */
    synchronized JsonObject kept(String key) {
        for (JsonObject m : replay) if (m.get("key").getAsString().equals(key)) return m;
        return null;
    }

    synchronized void forget(String key) {
        replay.removeIf(m -> m.get("key").getAsString().equals(key));
    }

    synchronized void forgetPrefix(String prefix) {
        replay.removeIf(m -> m.get("key").getAsString().startsWith(prefix));
    }

    private void write(Channel ch, JsonObject msg) {
        if (!ch.isActive()) return;
        String text = GSON.toJson(msg);
        bytesSent += text.length();
        messagesSent++;
        ch.writeAndFlush(new TextWebSocketFrame(text));
    }
}
