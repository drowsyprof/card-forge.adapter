package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.LobbyPlayer;
import forge.deck.CardPool;
import forge.game.GameEntityView;
import forge.game.GameView;
import forge.game.card.CardView;
import forge.game.event.GameEvent;
import forge.game.phase.PhaseType;
import forge.game.player.DelayedReveal;
import forge.game.player.IHasIcon;
import forge.game.player.PlayerView;
import forge.game.spellability.SpellAbilityView;
import forge.gamemodes.match.AbstractGuiGame;
import forge.item.PaperCard;
import forge.localinstance.skin.FSkinProp;
import forge.player.PlayerZoneUpdate;
import forge.trackable.TrackableCollection;
import forge.util.FSerializableFunction;
import forge.util.ITriggerEvent;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Forge's UI interface for one human seat, backed by a browser.
 *
 * <p>Two kinds of traffic. State and prompt updates go out without waiting. Questions
 * (getChoices, confirm, damage assignment and so on) are sent as "ask" messages, and the calling
 * thread blocks until the browser answers. Answers complete the waiting call directly from the
 * network thread, so a question asked on the UI thread can't deadlock.
 *
 * <p>Forge applies what this class returns without checking it, because the rules for these
 * questions live in the dialogs this class replaces. Every answer is checked against the question
 * ({@link Answers}) and asked again if it isn't allowed.
 */
public final class WebGuiGame extends AbstractGuiGame {
    // This seat as ViewJson sees it: the cards it may see, the face-down cards it may look at, and
    // why each exiled card waits there.
    private final ViewJson.Viewer seatView = new ViewJson.Viewer(this::mayView, this::mayLookUnder, this::exiledFor);
    // The game this seat plays, for what its views don't carry (exiledFor). Null for a seat that only watches.
    private volatile forge.game.Game game;
    private final Session session;
    private final AtomicInteger askIds = new AtomicInteger();
    private final Map<Integer, CompletableFuture<JsonElement>> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Adapter-StatePush");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean pushScheduled = new AtomicBoolean();
    private final JsonObject prompt = new JsonObject();
    private long statePushes, stateBytes;
    private final AtomicInteger pushFailures = new AtomicInteger();
    /** Counts prompt messages. Each state says which prompt it is at least as new as. */
    private final AtomicInteger promptSeq = new AtomicInteger();
    /** Forge's input object the last prompt was for, and a number that changes with it. Guarded by prompt. */
    private Object promptInput;
    private int decision;
    /** What Forge waits on this seat for, as everyone's board shows it (Waiting). */
    private final Waiting waiting = new Waiting();
    /** The question Forge is waiting on this seat to answer, or null. */
    private record Asked(String kind, String purpose) { }
    /** A spell's X question: the spell and the X Forge allows. */
    private record XAsk(forge.game.spellability.SpellAbility spell, int min, int max) { }
    /** The bounds of the number Forge's getInteger is asking, while it asks. */
    private volatile int[] integerRange;
    private volatile Asked asked;
    /** The answer that gives a question Forge's default (the game ends, Forge's AI takes the seat, or the app asks for it). Compared by identity. */
    private static final JsonElement TIMED_OUT = new com.google.gson.JsonPrimitive("timed out");
    /** Every seat's GUI in this game, so each board shows what every seat is deciding. */
    private volatile WebGuiGame[] table;
    /** The seat's team number, or -1 when there are no teams. */
    private final int seatTeam;
    /** How often a question is asked again after an answer that isn't allowed, before Forge's default is used. */
    private static final int MAX_ASKS = 3;

    /** Phases where the seat gets priority with an empty stack. Everywhere else Forge passes for it. */
    private volatile Set<PhaseType> stopsMine = EnumSet.of(PhaseType.MAIN1, PhaseType.COMBAT_DECLARE_ATTACKERS, PhaseType.MAIN2);
    private volatile Set<PhaseType> stopsTheirs = EnumSet.of(PhaseType.COMBAT_DECLARE_BLOCKERS, PhaseType.END_OF_TURN);

    void setStops(Set<PhaseType> mine, Set<PhaseType> theirs) {
        stopsMine = mine;
        stopsTheirs = theirs;
    }

    /** The person's own prompt settings (SeatPrompts), from their page's `prompts` message. */
    private volatile SeatPrompts prompts = SeatPrompts.DEFAULT;

    /** Sets the seat's prompt settings, and its yield interrupts on Forge's controller for it. */
    void setPrompts(SeatPrompts p) {
        prompts = p;
        if (getGameController() instanceof forge.player.PlayerControllerHuman h) applyYieldPrefs(h.getYieldController());
    }

    /** The person's yield interrupts on the seat's YieldController, after the host's own (SeatYieldPrefs). */
    private void applyYieldPrefs(forge.gamemodes.match.YieldController yields) {
        SeatYieldPrefs.apply(yields);
        for (var e : prompts.yieldPrefs().entrySet())
            yields.setPref(forge.localinstance.properties.ForgePreferences.FPref.valueOf(e.getKey()), e.getValue());
    }

    private final int gameNo;
    private volatile java.util.concurrent.CountDownLatch finished = new java.util.concurrent.CountDownLatch(1);

    /** The match goes on to its next game with this GUI (a quest match's Continue): its end is waited for again. */
    void nextGameOfMatch() { finished = new java.util.concurrent.CountDownLatch(1); }

    /** The lobby player Forge plays this seat for, to tell whether it won. */
    private final LobbyPlayer seatPlayer;

    /**
     * @param seatPlayer the seat's lobby player, or null for Forge's own GUI player (Adventure's duels)
     */
    WebGuiGame(Session session, int gameNo, int seatTeam, LobbyPlayer seatPlayer) {
        this.session = session;
        this.gameNo = gameNo;
        this.seatTeam = seatTeam;
        this.seatPlayer = seatPlayer != null ? seatPlayer : forge.player.GamePlayerUtil.getGuiPlayer();
        prompt.addProperty("type", "prompt");
        prompt.addProperty("key", "prompt");
    }

    /** Runs after each game's gameover message, for a match someone else started (Adventure's duels). */
    private volatile Runnable afterFinish;
    void setAfterFinish(Runnable r) { afterFinish = r; }

    /** Hears each board this GUI sends and the game's end, for the game record (GameEvents). */
    interface Recording {
        void state(GameView g);
        void finished(GameView g);
    }
    private volatile Recording recording;
    void setRecording(Recording r) { recording = r; }

    void setTable(WebGuiGame[] table) { this.table = table; }

    /**
     * The seat's yields (adapter-protocol.md, Yields): `yield`, the one Forge holds for it (Yields.describe);
     * `autoYields`, the abilities it always passes on, by Forge's key; and on each stack item that is
     * an ability, `autoYield` when the seat passes on it. Reads Forge's YieldController; recheck on an upgrade.
     */
    private void addYields(JsonObject msg, JsonObject game) {
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return;
        // A watching view's controller has no lobby player, and Forge's YieldController.activeStore
        // casts it to LobbyPlayerHuman (pin 2.0.17-e474f0f93ce5): a view with no player has no yields.
        if (h.getLobbyPlayer() == null) return;
        forge.gamemodes.match.YieldController yc = h.getYieldController();
        forge.gamemodes.match.YieldMarker marker = yc.getAutoPassUntilMarker();
        JsonObject y = Yields.describe(yc.autoPassUntilEndOfTurn(), yc.autoPassUntilStackEmpty(),
            marker == null ? null : marker.getPhaseOwner().getId(), marker == null ? null : marker.getPhase().name());
        msg.add("yield", y == null ? com.google.gson.JsonNull.INSTANCE : y);
        JsonArray keys = new JsonArray();
        for (String k : yc.getAutoYields()) keys.add(k);
        msg.add("autoYields", keys);
        if (game.has("stack")) for (var e : game.getAsJsonArray("stack")) {
            JsonObject s = e.getAsJsonObject();
            if (s.has("yieldKey") && h.shouldAutoYield(s.get("yieldKey").getAsString())) s.addProperty("autoYield", true);
        }
    }

    /** Forge's current input for this seat, or null. */
    Object input() { return currentInput(); }

    /**
     * True when passing priority now would lose the seat's floating mana: Forge's own check for its
     * lost-mana prompt (InputPassPriority.passPriority), which the host turns off so that each person's
     * page warns instead (SeatPrompts). The stack is empty and the pool will empty at the end of the step.
     */
    private boolean manaLost() {
        forge.game.Game g = game;
        if (g == null || !(currentInput() instanceof forge.gamemodes.match.input.InputPassPriority)) return false;
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return false;
        try {
            forge.game.player.Player p = h.getPlayer();
            return g.getStack().isEmpty() && g.getPhaseHandler().getPriorityPlayer() == p && p.getManaPool().willManaBeLostAtEndOfPhase();
        } catch (RuntimeException e) {
            return false; // the game moved on while the state was built
        }
    }

    /**
     * Whether Forge's question about the order of cards going to this seat's graveyard reaches the
     * person (SeatPrompts.asksGraveyardOrder). Forge asks it for every seat (the host's preference is
     * Always: WebHost.setPreferences); an effect that reorders the graveyard is Forge's ReorderZone
     * (ReorderZoneEffect), and a card that cares about the order is Game.isGraveyardOrdered's. Matches
     * Forge's message key lblChooseOrderCardsPutIntoGraveyard (PlayerControllerHuman.orderMoveToZoneList);
     * recheck on an upgrade.
     */
    private boolean asksGraveyardOrder(String title) {
        if (title == null || !title.equals(forge.util.Localizer.getInstance().getMessage("lblChooseOrderCardsPutIntoGraveyard"))) return true;
        forge.game.Game g = game;
        if (g == null || !(getGameController() instanceof forge.player.PlayerControllerHuman h)) return true;
        forge.game.spellability.SpellAbility resolving = g.getStack().getResolvingAbility();
        boolean reorder = resolving != null && resolving.getApi() == forge.game.ability.ApiType.ReorderZone;
        return prompts.asksGraveyardOrder(reorder, g.isGraveyardOrdered(h.getPlayer()));
    }

    /**
     * True if Forge would pass for this seat without asking it, were it asked now: a yield, or a
     * phase its stops skip with nothing on the stack (PlayerControllerHuman.mayAutoPass and its
     * skipsPromptForStackOrPhase, which also yields to abilities set to auto-yield; that case
     * counts as asked here).
     */
    boolean wouldPassUnasked() {
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return false;
        if (h.mayAutoPass()) return true;
        GameView g = getGameView();
        if (g == null || g.peekStack() != null || g.getPlayerTurn() == null || g.getPhase() == null) return false;
        return isUiSetToSkipPhase(g.getPlayerTurn(), g.getPhase());
    }

    /**
     * A view that only watches: the page on a seat Forge's AI plays, as Forge's spectator
     * (HostedMatch.registerSpectator). Forge plays no player for it, so its board is drawn from the
     * seat's player, named here, and the seat's result is that player's.
     */
    private volatile String viewpoint;
    void watchAs(String seatName) { viewpoint = seatName; }
    boolean watchesOnly() { return viewpoint != null; }

    /**
     * Whether this seat may see a face-down card's face: its controller, or a player an effect lets
     * look (CardView.canFaceDownBeShownTo). AbstractGuiGame.mayFlip says the same, but also says yes
     * whenever it has no current player, which would show the face to an opponent.
     */
    private boolean mayLookUnder(CardView c) {
        return !hasLocalPlayers() || c.canFaceDownBeShownToAny(getLocalPlayers());
    }

    /** Why an exiled card waits in exile (ExileStatus); null without a game to look in. */
    private String exiledFor(CardView v) {
        forge.game.Game g = game;
        return g == null ? null : ExileStatus.of(g.findById(v.getId()));
    }

    /** The player whose board this view shows: Forge's player for the seat, or the watched seat's. */
    private PlayerView viewer(GameView g) {
        PlayerView me = getCurrentPlayer();
        String v = viewpoint;
        if (me != null || v == null || g.getPlayers() == null) return me;
        for (PlayerView p : g.getPlayers()) if (v.equals(p.getName())) return p;
        return null;
    }

    /**
     * The game is being ended for everyone (WebHost "endGame"): from now on every question gets
     * Forge's default at once, and an open one is answered so the game thread can go on.
     */
    void ending() {
        ending = true;
        for (CompletableFuture<JsonElement> f : pending.values()) f.complete(TIMED_OUT);
    }
    private volatile boolean ending;

    /**
     * Forge's AI has taken this seat over (WebHost.changeSeat): no limits, and an open question gets
     * Forge's default answer, so the game thread goes on to the AI.
     */
    void handedToAi() {
        for (CompletableFuture<JsonElement> f : pending.values()) f.complete(TIMED_OUT);
        markTableDirty();
    }

    /** Pushes every seat's board: what this seat is deciding shows on all of them. */
    private void markTableDirty() {
        WebGuiGame[] t = table;
        if (t == null) { markDirty(); return; }
        for (WebGuiGame g : t) if (g != null) g.markDirty();
    }

    /** What Forge is waiting on this seat for at {@code now} (see Waiting), or null. */
    JsonObject waiting(long now) {
        Asked a = asked;
        JsonObject w;
        if (a != null) w = waiting.at(a, Waiting.forAsk(a.kind(), a.purpose()), now);
        else {
            Object in = currentInput();
            w = waiting.at(in, Waiting.forInput(inputName(in)), now);
        }
        return w;
    }

    /** Each seat's waiting entry, by player id. */
    private java.util.Map<Integer, JsonObject> tableWaiting() {
        java.util.Map<Integer, JsonObject> m = new java.util.HashMap<>();
        WebGuiGame[] t = table;
        long now = System.currentTimeMillis();
        for (WebGuiGame g : t == null ? new WebGuiGame[]{this} : t) {
            if (g == null) continue;
            PlayerView p = g.getCurrentPlayer();
            JsonObject w = p == null ? null : g.waiting(now);
            if (w != null) m.put(p.getId(), w);
        }
        return m;
    }

    long statePushes() { return statePushes; }
    int gameNo() { return gameNo; }

    /** Waits until Forge reports this game finished. */
    boolean awaitFinished(long millis) throws InterruptedException {
        return finished.await(millis, TimeUnit.MILLISECONDS);
    }

    /** Every message carries the game number, so the client can drop messages from an older game. */
    private void send(JsonObject m) {
        m.addProperty("gameNo", gameNo);
        session.send(m);
    }
    long stateBytes() { return stateBytes; }

    // ---------- Outgoing state ----------


    /** Sends the whole state at most every 60 ms. */
    void markDirty() {
        if (timer.isShutdown()) return; // a replaced game still reporting its last events
        if (pushScheduled.compareAndSet(false, true)) timer.schedule(this::pushState, 60, TimeUnit.MILLISECONDS);
    }

    void pushState() {
        pushScheduled.set(false);
        GameView g = getGameView();
        if (g == null) return;
        RuntimeException failure = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                JsonObject msg = new JsonObject();
                msg.addProperty("type", "state");
                msg.addProperty("key", "state");
                // Read before the state is built, so the state is at least as new as that prompt.
                msg.addProperty("promptSeq", promptSeq.get());
                PlayerView me = viewer(g);
                msg.addProperty("me", me == null ? null : me.getId());
                msg.add("paying", payingMana());
                JsonObject game = ViewJson.game(g, seatView, tableWaiting()::get, session.table == null ? MatchArt.MAIN : session.table.art);
                JsonObject selection = ViewJson.selection(getSelection());
                addPriorityTools(selection);
                game.add("selection", selection);
                game.add("log", ViewJson.log(g));
                addYields(msg, game);
                if (manaLost()) msg.addProperty("manaLost", true);
                msg.add("game", game);
                statePushes++;
                stateBytes += msg.toString().length();
                send(msg);
                pushFailures.set(0);
                Recording r = recording;
                if (r != null) {
                    try { r.state(g); }
                    catch (RuntimeException e) { /* the game thread changed something; the next push saves it */ }
                }
                return;
            } catch (RuntimeException e) {
                // The game thread changed something while we read it. Try again.
                failure = e;
            }
        }
        // Still failing: the browser would otherwise keep an old board until the next change. Try again shortly.
        int n = pushFailures.incrementAndGet();
        if (n == 1 || n % 50 == 0) {
            System.err.println("Could not build the game state, " + n + " time(s) in a row. Trying again.");
            failure.printStackTrace();
        }
        markDirty();
    }

    /** Call with the prompt locked. */
    private void sendPrompt() {
        Object in = currentInput();
        if (in != promptInput) {
            promptInput = in;
            decision++;
            opened(in);
        }
        prompt.addProperty("input", inputName(in));
        JsonArray about = effectCards(in);
        if (about != null) prompt.add("cards", about); else prompt.remove("cards");
        JsonObject mull = mulliganKeep(in);
        if (mull != null) prompt.add("mulligan", mull); else prompt.remove("mulligan");
        prompt.addProperty("seq", promptSeq.incrementAndGet());
        prompt.addProperty("decision", decision);
        send(prompt.deepCopy());
        // A state always follows a prompt, so the browser can tell when its board has caught up.
        // Every other seat's board shows what this seat now decides.
        markTableDirty();
    }

    /** Forge opened a new input for this seat. */
    private void opened(Object in) {
        // A keep-or-mulligan question about an empty opening hand (a seat started with none): a
        // mulligan would change nothing, so keep it without asking.
        if (in instanceof forge.gamemodes.match.input.InputConfirmMulligan icm && emptyHand()) {
            forge.gui.GuiBase.getInterface().invokeInEdtLater(() -> { if (currentInput() == icm) icm.selectButtonOK(); });
            return;
        }
    }

    /** This seat's player has no cards in hand. */
    private boolean emptyHand() {
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return false;
        return h.getPlayer().getCardsIn(forge.game.zone.ZoneType.Hand).isEmpty();
    }

    /** On the keep-or-mulligan prompt, what keeping now leaves this seat with (Mulligans). Null otherwise. */
    private JsonObject mulliganKeep(Object input) {
        if (!(input instanceof forge.gamemodes.match.input.InputConfirmMulligan)) return null;
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return null;
        int hand = h.getPlayer().getCardsIn(forge.game.zone.ZoneType.Hand).size();
        return Mulligans.keep(forge.StaticData.instance().getMulliganRule().name(), hand);
    }

    /**
     * The cards a yes-or-no question during an effect is about, when Forge names more than one or
     * none (Dawnbreak Reclaimer: "Return the chosen creature cards...?"): the cards the resolving
     * ability has chosen or remembered (the stack's resolving ability, its source's chosen and
     * remembered cards), as far as this seat may see them. Null for any other prompt.
     */
    private JsonArray effectCards(Object input) {
        if (!(input instanceof forge.gamemodes.match.input.InputConfirm)) return null;
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return null;
        try {
            forge.game.zone.MagicStack stack = h.getGame().getStack();
            forge.game.spellability.SpellAbility sa = stack.isResolving() ? stack.getResolvingAbility() : null;
            if (sa == null || sa.getHostCard() == null) return null;
            forge.game.card.Card host = sa.getHostCard();
            java.util.LinkedHashSet<forge.game.card.Card> cards = new java.util.LinkedHashSet<>(host.getChosenCards());
            for (Object o : host.getRemembered()) if (o instanceof forge.game.card.Card c) cards.add(c);
            JsonArray out = new JsonArray();
            for (forge.game.card.Card c : cards) {
                CardView v = c.getView();
                if (v != null && mayView(v) && out.size() < 8) out.add(ViewJson.card(v, seatView));
            }
            return out.size() == 0 ? null : out;
        } catch (RuntimeException e) {
            return null; // the game thread changed something while we read it
        }
    }

    /** Forge's current input for this seat, or null. Forge makes a new one for each decision. */
    /**
     * The mana this seat has put towards the cost it is paying now, by pool letter (as `mana`): taken
     * from its pool, not spent until the spell or ability is done, and back in the pool if the payment
     * is cancelled. Forge's own screens don't show it. Empty when nothing is being paid.
     * The payment may be under another input while that one is answered (Lotus Petal's "Sacrifice
     * Lotus Petal?" while paying), so the whole input stack is searched.
     * Reads InputQueue's private `inputStack` and InputPayMana's protected `saPaidFor` (Forge 2.0.17 (ef8103c8f1))
     * and the SpellAbility's paying mana; if a Forge upgrade renames either field this sends nothing.
     */
    private JsonObject payingMana() {
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return new JsonObject();
        try {
            forge.gamemodes.match.input.InputPayMana ipm = null;
            if (h.getInputQueue().getInput() instanceof forge.gamemodes.match.input.InputPayMana top) ipm = top;
            else {
                java.lang.reflect.Field q = forge.gamemodes.match.input.InputQueue.class.getDeclaredField("inputStack");
                q.setAccessible(true);
                for (Object in : java.util.List.copyOf((java.util.Collection<?>) q.get(h.getInputQueue())))
                    if (in instanceof forge.gamemodes.match.input.InputPayMana p) { ipm = p; break; }
            }
            if (ipm == null) return new JsonObject();
            java.lang.reflect.Field f = forge.gamemodes.match.input.InputPayMana.class.getDeclaredField("saPaidFor");
            f.setAccessible(true);
            forge.game.spellability.SpellAbility sa = (forge.game.spellability.SpellAbility) f.get(ipm);
            if (sa == null) return new JsonObject();
            java.util.Map<Byte, Integer> n = new java.util.HashMap<>();
            for (forge.game.mana.Mana mana : java.util.List.copyOf(sa.getPayingMana())) n.merge(mana.getColor(), 1, Integer::sum);
            return ViewJson.mana(b -> n.getOrDefault(b, 0));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new JsonObject();
        }
    }

    private static final forge.game.zone.ZoneType[] MANA_SOURCE_ZONES = {
        forge.game.zone.ZoneType.Hand, forge.game.zone.ZoneType.Battlefield, forge.game.zone.ZoneType.Graveyard,
        forge.game.zone.ZoneType.Exile, forge.game.zone.ZoneType.Command,
    };

    /**
     * On this seat's own priority prompt, adds what Forge's desktop leaves to a click or a key:
     * `mana`, the cards with a mana ability the seat can use now, and `undo`, whether Forge would
     * undo the last action. Forge's priority scan (selection.actionable) leaves mana abilities out,
     * so a client that offers an action only for listed cards could never tap a land for mana.
     * The test is the one Forge's payment prompt highlights with (InputPayMana.getAllManaAbilities,
     * as PlayerControllerHuman.getActionableCards in payment mode, over the same zones); it reads
     * only mana abilities, so it never reaches the stack look-ahead that rewrites layer state. The
     * game thread waits on the priority prompt while this runs.
     */
    private void addPriorityTools(JsonObject selection) {
        if (!(getGameController() instanceof forge.player.PlayerControllerHuman h)) return;
        if (!(h.getInputQueue().getInput() instanceof forge.gamemodes.match.input.InputPassPriority)) return;
        forge.game.player.Player p = h.getPlayer();
        JsonArray mana = new JsonArray();
        for (forge.game.zone.ZoneType z : MANA_SOURCE_ZONES)
            for (forge.game.card.Card c : p.getCardsIn(z).threadSafeIterable())
                if (!forge.gamemodes.match.input.InputPayMana.getAllManaAbilities(c, p).isEmpty()) mana.add(c.getId());
        selection.add("mana", mana);
        if (h.canUndoLastAction()) selection.addProperty("undo", true);
    }

    private Object currentInput() {
        return getGameController() instanceof forge.player.PlayerControllerHuman h ? h.getInputQueue().getInput() : null;
    }

    /** Simple class name of an input, or null. */
    static String inputName(Object in) {
        if (in == null) return null;
        // Forge builds some inputs as unnamed subclasses (the cleanup discard, for one); report the named parent.
        Class<?> c = in.getClass();
        while (c.getSimpleName().isEmpty() && c.getSuperclass() != null) c = c.getSuperclass();
        return c.getSimpleName();
    }

    /**
     * True if a button press is for the prompt Forge is waiting on now. A press names the decision
     * it was made for; one made for an earlier prompt (a second tab, a countdown that ran out late)
     * must not land on the next one. A press that names no decision is taken as current.
     */
    boolean isCurrent(Integer pressedFor) {
        if (pressedFor == null) return true;
        synchronized (prompt) { return pressedFor == decision && currentInput() == promptInput; }
    }

    private void toast(String kind, String title, String message) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "toast");
        m.addProperty("kind", kind);
        m.addProperty("title", title);
        m.addProperty("message", message);
        send(m);
    }

    // ---------- Questions ----------

    /** Sends a question and blocks until the browser answers it. */
    private JsonElement ask(String kind, JsonObject payload) {
        // A game that is over asks no one: Forge's default answers (an ended game can still be
        // working through questions it had lined up, like its notices about the AI's decks).
        GameView over = getGameView();
        if (retired || ending || (over != null && over.isGameOver())) return TIMED_OUT;
        int id = askIds.incrementAndGet();
        CompletableFuture<JsonElement> f = new CompletableFuture<>();
        pending.put(id, f);
        payload.addProperty("type", "ask");
        payload.addProperty("key", "ask:" + id);
        payload.addProperty("id", id);
        payload.addProperty("kind", kind);
        asked = new Asked(kind, payload.has("purpose") ? payload.get("purpose").getAsString() : null);
        markTableDirty();
        send(payload);
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            asked = null;
            markTableDirty();
            pending.remove(id);
            session.forget("ask:" + id);
            // Other open tabs still show the question; tell them it's settled.
            JsonObject done = new JsonObject();
            done.addProperty("type", "answered");
            done.addProperty("id", id);
            session.send(done);
        }
    }

    /** The seat's connections. */
    Session session() { return session; }

    /** Called from the network thread with the browser's answer. */
    void answer(int id, JsonElement value) {
        CompletableFuture<JsonElement> f = pending.get(id);
        // "default": the answer the question's method falls back on.
        boolean dflt = value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && value.getAsString().equals("default");
        if (f != null) f.complete(dflt ? TIMED_OUT : value);
    }

    void cancelQuestions() {
        retired = true;
        for (CompletableFuture<JsonElement> f : pending.values()) f.cancel(true);
        timer.shutdownNow();
    }

    /**
     * Set once another game replaces this one. A replaced game may still end later (Forge finishes
     * it on its own thread); its end then goes to no one and into no game record: the seats and the
     * recorder are the new game's by then.
     */
    private volatile boolean retired;

    private <T> JsonArray options(List<T> items, FSerializableFunction<T, String> display) {
        JsonArray arr = new JsonArray();
        for (int i = 0; i < items.size(); i++) {
            T t = items.get(i);
            JsonObject o = new JsonObject();
            o.addProperty("i", i);
            o.addProperty("label", display != null ? display.apply(t) : String.valueOf(t));
            String ref = ViewJson.entityRef(t);
            if (ref != null) o.addProperty("ref", ref);
            // Cards the board state doesn't include (library cards during scry, a revealed hand).
            if (t instanceof CardView c && mayView(c)) o.add("card", ViewJson.card(c, seatView));
            // Abilities (triggers to put in order): drawn as they look on the stack, the source's
            // art over the ability's text.
            if (t instanceof SpellAbilityView sa) {
                JsonObject ab = new JsonObject();
                ab.addProperty("text", sa.getDescription());
                ab.addProperty("spell", sa.isSpell());
                CardView src = sa.getHostCard();
                if (src != null && mayView(src)) ab.add("source", ViewJson.card(src, seatView));
                o.add("ability", ab);
            }
            arr.add(o);
        }
        return arr;
    }

    /** An answer the question doesn't allow, with what to tell the player. */
    private static final class BadAnswer extends Exception {
        BadAnswer(String message) { super(message, null, false, false); }
    }

    private interface Reader<R> { R read(JsonElement answer) throws BadAnswer; }

    /**
     * Asks until the answer is allowed. A rejected answer is asked again with the reason in
     * "error"; after MAX_ASKS rejections the fallback is used, so a broken client can't stall the game.
     */
    private <R> R askChecked(String kind, JsonObject payload, Reader<R> reader, java.util.function.Supplier<R> fallback) {
        for (int attempt = 1; ; attempt++) {
            JsonElement a = ask(kind, payload.deepCopy());
            if (a == TIMED_OUT) return fallback.get();
            try {
                return reader.read(a);
            } catch (BadAnswer e) {
                System.err.printf("Rejected an answer to a \"%s\" question (%s): %s%n", kind, e.getMessage(), a);
                if (attempt >= MAX_ASKS) {
                    toast("error", null, "That answer wasn't allowed, so Forge's default was used.");
                    return fallback.get();
                }
                payload.addProperty("error", e.getMessage());
            }
        }
    }

    /** The options an answer picks, in the order picked: between min and max of them, none twice. */
    private static <T> List<T> picked(List<T> items, JsonElement answer, int min, int max) throws BadAnswer {
        List<Integer> indexes = Answers.indexes(answer, items.size(), min, max);
        if (indexes == null) {
            int lo = Math.min(min, items.size()), hi = Math.min(max, items.size());
            throw new BadAnswer(lo == hi ? "Choose " + lo + "." : "Choose between " + lo + " and " + hi + ".");
        }
        List<T> out = new ArrayList<>();
        for (int i : indexes) out.add(items.get(i));
        return out;
    }

    /** As picked, or a number named outright within getInteger's bounds (Answers.number) when range isn't null. */
    private static <T> List<T> pickedNumber(List<T> items, JsonElement answer, int min, int max, int[] range) throws BadAnswer {
        if (range == null || answer == null || !answer.isJsonObject() || !answer.getAsJsonObject().has("number")) return picked(items, answer, min, max);
        Integer n = Answers.number(answer, range[0], range[1]);
        if (n == null) throw new BadAnswer("Choose a number from " + range[0] + " to " + range[1] + ".");
        @SuppressWarnings("unchecked") T number = (T) n;
        return new ArrayList<>(List.of(number));
    }

    private static <T> List<T> first(List<T> items, int n) {
        return new ArrayList<>(items.subList(0, Math.max(0, Math.min(n, items.size()))));
    }

    private JsonArray cardRefs(Iterable<CardView> cards) {
        JsonArray arr = new JsonArray();
        if (cards != null) for (CardView c : cards) arr.add(ViewJson.card(c, seatView));
        return arr;
    }

    @Override
    public <T> List<T> getChoices(String message, int min, int max, List<T> choices, List<T> selected, FSerializableFunction<T, String> display) {
        if (choices == null || choices.isEmpty()) return new ArrayList<>();
        JsonObject p = new JsonObject();
        p.addProperty("message", message);
        if (min < 0 || max < 0) {
            // Forge's reveal(): a list to look at, nothing to choose.
            p.add("options", options(choices, display));
            ask("reveal", p);
            return new ArrayList<>();
        }
        int lo = Math.min(min, choices.size()), hi = Math.min(max, choices.size());
        p.addProperty("min", lo);
        p.addProperty("max", hi);
        p.add("options", options(choices, display));
        String purpose = purpose(message);
        if (purpose != null) p.addProperty("purpose", purpose);
        // A number of mana to pay (X, Well of Lost Dreams): the most this seat can pay now (ManaToPay).
        XAsk x = null;
        if (ManaToPay.isNumberList(choices) && getGameController() instanceof forge.player.PlayerControllerHuman h) {
            try {
                Integer most = ManaToPay.forPlayer(h.getPlayer());
                if (most != null) {
                    p.addProperty("affordable", most);
                    Integer useful = ManaToPay.usefulX(h.getPlayer(), most);
                    if (useful != null) p.addProperty("useful", useful);
                }
                x = xAsk(h, message);
            } catch (RuntimeException e) {
                // Forge's estimate failed: offer every number, and say why in the host's log.
                System.err.println("Could not work out the most this seat can pay: " + e);
                e.printStackTrace();
            }
        }
        int[] range = ManaToPay.isNumberList(choices) ? integerRange : null;
        if (range != null) {
            // Forge's getInteger: a number past its list (as its "Other..." box takes) may be answered outright.
            JsonObject numbers = new JsonObject();
            numbers.addProperty("min", range[0]);
            numbers.addProperty("max", range[1]);
            p.add("numbers", numbers);
        }
        if (x == null) return askChecked("choose", p, a -> pickedNumber(choices, a, lo, hi, range), () -> first(choices, lo));
        // A spell's X: the spell's card, and whether the player is casting it themselves (byPlayer).
        XAsk open = x;
        p.addProperty("purpose", "x");
        // The spell or ability's card, for its cost with X filled in (the mobile view's X sheet).
        CardView xCard = open.spell().getHostCard().getView();
        if (xCard != null && mayView(xCard)) p.add("card", ViewJson.card(xCard, seatView));
        if (castByPlayer(open.spell())) p.addProperty("byPlayer", true);
        return askChecked("choose", p, a -> pickedNumber(choices, a, lo, hi, range), () -> first(choices, lo));
    }

    // Forge's getInteger builds its list of numbers and asks it through getChoices; keep its bounds
    // for an X question, whose answer from marked sources may be a number the list leaves out.
    @Override
    public Integer getInteger(String message, int min, int max, boolean sortDesc) {
        int[] was = integerRange;
        integerRange = new int[] { min, max };
        try { return super.getInteger(message, min, max, sortDesc); } finally { integerRange = was; }
    }

    @Override
    public Integer getInteger(String message, int min, int max, int cutoff) {
        int[] was = integerRange;
        integerRange = new int[] { min, max };
        try { return super.getInteger(message, min, max, cutoff); } finally { integerRange = was; }
    }

    /**
     * The X question being asked, or null: Forge's getInteger with "Choose X for <card>"
     * (PlayerControllerHuman.announceRequirements, message key lblChooseAnnounceForCard with the
     * ability's XAnnounceTitle, Forge 2.0.17 (ef8103c8f1)) while this seat casts a spell with X
     * (ManaToPay.casting) or pays an ability's X as something resolves (ManaToPay.paying: Halo Forager).
     */
    private XAsk xAsk(forge.player.PlayerControllerHuman h, String message) {
        int[] range = integerRange;
        if (range == null) return null;
        forge.game.spellability.SpellAbility spell = ManaToPay.xAbility(h.getPlayer());
        if (spell == null || spell.getHostCard() == null) return null;
        String title = spell.getParamOrDefault("XAnnounceTitle", "X");
        String expected = forge.util.Localizer.getInstance().getMessage("lblChooseAnnounceForCard", title, spell.getHostCard().getTranslatedName());
        if (!expected.equals(message)) return null;
        return new XAsk(spell, range[0], range[1]);
    }

    /**
     * Whether the seat is casting a spell itself, from priority: not a copy, not one cast by an
     * effect (a miracle's trigger, cascade: PlayEffect), and not while something resolves. Cancelling
     * its X question (an empty answer) rolls the cast back and the seat keeps priority, as backing
     * out of a cast does in Forge's own client.
     */
    private static boolean castByPlayer(forge.game.spellability.SpellAbility sa) {
        forge.game.card.Card c = sa.getHostCard();
        if (c == null || !sa.isSpell() || sa.isCopied() || sa.isCastFromPlayEffect()) return false;
        return !c.getGame().getStack().isResolving();
    }

    /**
     * Forge asks surveil and scry as "pick the cards that go to the graveyard (or bottom)", then an
     * order for the rest. Tag the first question so the client can show two zones to sort cards into.
     */
    private static String purpose(String message) {
        if (message == null) return null;
        forge.util.Localizer l = forge.util.Localizer.getInstance();
        if (message.equals(l.getMessage("lblSelectCardsToBePutIntoTheGraveyard"))) return "surveil";
        if (message.equals(l.getMessage("lblSelectCardsToBeOutOnTheBottomOfYourLibrary"))) return "scry";
        if (message.equals(l.getMessage("lblArrangeCardsToBePutOnTopOfYourLibrary"))) return "libraryTop";
        return null;
    }

    @Override
    public <T> OrderResult<T> order(String title, String top, int remainingObjectsMin, int remainingObjectsMax, List<T> sourceChoices, List<T> destChoices, CardView referenceCard, boolean sideboardingMode, boolean showRememberCheckbox) {
        List<T> all = new ArrayList<>(sourceChoices);
        if (destChoices != null) all.addAll(destChoices);
        // The person's graveyard order setting: unasked, the cards go in the order Forge has them.
        if (!asksGraveyardOrder(title)) return new OrderResult<>(all, false);
        JsonObject p = new JsonObject();
        p.addProperty("message", title + (top != null ? " (" + top + ")" : ""));
        // Forge passes -1 for "no limit" on how many may be left over (surveil and scry use this).
        int lo = remainingObjectsMax < 0 ? 0 : Math.max(0, all.size() - remainingObjectsMax);
        int hi = remainingObjectsMin < 0 ? all.size() : Math.min(all.size(), all.size() - remainingObjectsMin);
        p.addProperty("min", lo);
        p.addProperty("max", hi);
        p.add("options", options(all, null));
        String purpose = purpose(title);
        if (purpose != null) p.addProperty("purpose", purpose);
        return new OrderResult<>(askChecked("order", p, a -> picked(all, a, lo, hi), () -> first(all, lo)), false);
    }

    /** A question with exactly one answer out of a few; returns the index chosen. */
    private int askOne(String kind, JsonObject p, List<String> opts, int fallback) {
        p.add("options", options(opts, null));
        p.addProperty("min", 1);
        p.addProperty("max", 1);
        return askChecked(kind, p, a -> {
            List<Integer> i = Answers.indexes(a, opts.size(), 1, 1);
            if (i == null) throw new BadAnswer("Choose one.");
            return i.get(0);
        }, () -> fallback);
    }

    @Override
    public boolean confirm(CardView c, String question, boolean defaultIsYes, List<String> options) {
        List<String> opts = options == null || options.isEmpty() ? List.of("Yes", "No") : options;
        JsonObject p = new JsonObject();
        p.addProperty("message", question);
        if (c != null) p.add("card", ViewJson.card(c, seatView));
        return askOne("confirm", p, opts, defaultIsYes ? 0 : 1) == 0;
    }

    @Override
    public boolean showConfirmDialog(String message, String title, String yesButtonText, String noButtonText, boolean defaultYes) {
        JsonObject p = new JsonObject();
        p.addProperty("message", (title != null ? title + ": " : "") + message);
        return askOne("confirm", p, List.of(yesButtonText, noButtonText), defaultYes ? 0 : 1) == 0;
    }

    @Override
    public int showOptionDialog(String message, String title, FSkinProp icon, List<String> options, int defaultOption) {
        JsonObject p = new JsonObject();
        p.addProperty("message", (title != null ? title + ": " : "") + message);
        return askOne("option", p, options, defaultOption);
    }

    @Override
    public String showInputDialog(String message, String title, FSkinProp icon, String initialInput, List<String> inputOptions, boolean isNumeric) {
        JsonObject p = new JsonObject();
        p.addProperty("message", (title != null ? title + ": " : "") + message);
        p.addProperty("initial", initialInput);
        p.addProperty("numeric", isNumeric);
        if (inputOptions != null) p.add("options", options(inputOptions, null));
        return askChecked("input", p, a -> {
            if (a == null || a.isJsonNull()) return null; // cancelled, as closing Forge's dialog
            if (!a.isJsonPrimitive()) throw new BadAnswer("Enter a value.");
            String text = a.getAsString();
            if (inputOptions != null && !inputOptions.contains(text)) throw new BadAnswer("Choose one of the options.");
            if (isNumeric && !text.matches("-?\\d+")) throw new BadAnswer("Enter a whole number.");
            return text;
        }, () -> initialInput);
    }

    /**
     * Lethal damage for one target of a creature's combat damage, as Forge's VAssignCombatDamage
     * (forge-gui-mobile) works it out: loyalty for a planeswalker, defense for a battle. Null is the
     * defender. poisonToLose is the game's poison count for losing, used with infect.
     */
    static int lethalDamage(CardView target, GameEntityView defender, boolean deathtouch, boolean infect, int poisonToLose) {
        if (target == null) {
            if (defender instanceof PlayerView pv) {
                return infect ? poisonToLose - pv.getCounters(forge.game.card.CounterEnumType.POISON) : pv.getLife();
            }
            return defender instanceof CardView permanent ? damageToDefeat(permanent.getCurrentState()) : 0;
        }
        if (target.getCurrentState().isPlaneswalker() || target.getCurrentState().getType().isBattle()) {
            return damageToDefeat(target.getCurrentState());
        }
        int lethal = Math.max(0, target.getLethalDamage());
        return deathtouch ? Math.min(lethal, 1) : lethal;
    }

    /** A planeswalker's loyalty, or a battle's defense. */
    private static int damageToDefeat(CardView.CardStateView state) {
        return wholeNumber(state.isPlaneswalker() ? state.getLoyalty() : state.getDefense());
    }

    private static int wholeNumber(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    @Override
    public Map<CardView, Integer> assignCombatDamage(CardView attacker, List<CardView> blockers, int damage, GameEntityView defender, boolean overrideOrder, boolean maySkip) {
        // The same rules Forge's own dialog applies. Forge passes the defender whenever there is
        // one; only a creature with trample, or one that divides its damage as it likes, may
        // assign damage to it.
        CardView.CardStateView state = attacker.getCurrentState();
        boolean divides = state.hasDivideDamage();
        boolean pastBlockers = defender != null && (state.hasTrample() || (divides && overrideOrder));
        List<CardView> targets = new ArrayList<>(blockers);
        if (pastBlockers) targets.add(null);
        int[] lethal = new int[targets.size()];
        for (int i = 0; i < lethal.length; i++) lethal[i] = lethalDamage(targets.get(i), defender, state.hasDeathtouch(), state.hasInfect(), getGameView().getPoisonCountersToLose());
        Answers.CombatRules rules = new Answers.CombatRules(lethal, pastBlockers, !overrideOrder, divides && overrideOrder);

        JsonObject p = new JsonObject();
        p.addProperty("message", "Assign " + damage + " combat damage from " + attacker.getName());
        p.add("source", ViewJson.card(attacker, seatView));
        p.addProperty("amount", damage);
        List<Object> shown = new ArrayList<>(blockers);
        if (pastBlockers) shown.add(defender);
        JsonArray opts = options(shown, null);
        for (int i = 0; i < lethal.length; i++) opts.get(i).getAsJsonObject().addProperty("lethal", lethal[i]);
        p.add("options", opts);
        JsonObject r = new JsonObject();
        r.addProperty("combat", true);
        r.addProperty("defender", pastBlockers);
        r.addProperty("ordered", rules.ordered());
        r.addProperty("free", rules.free());
        p.add("rules", r);
        if (maySkip) p.addProperty("maySkip", true);

        final int[] skip = new int[0];
        int[] amounts = askChecked("assign", p, a -> {
            // "Decide this one after the others", when Forge allows it.
            if (maySkip && a != null && a.isJsonPrimitive() && "skip".equals(a.getAsString())) return skip;
            // Forge's damage rules are the app's to check, as
            // Forge's own dialog checks them; the host takes any split of the right shape.
            int[] n = Answers.amounts(a, targets.size());
            if (n == null) throw new BadAnswer("Give one whole amount, none negative, for each target.");
            return n;
        }, () -> Answers.defaultCombatDamage(damage, rules));
        if (amounts == skip) return null;
        // Every target with its amount, as Forge's dialog returns them. The defender goes under the null key.
        Map<CardView, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < amounts.length; i++) out.put(targets.get(i), amounts[i]);
        return out;
    }

    @Override
    public Map<Object, Integer> assignGenericAmount(CardView effectSource, Map<Object, Integer> target, int amount, boolean atLeastOne, String amountLabel) {
        List<Object> targets = new ArrayList<>(target.keySet());
        // Each target's value is the most it may get; none means up to the whole amount.
        int[] max = new int[targets.size()];
        for (int i = 0; i < max.length; i++) { Integer m = target.get(targets.get(i)); max[i] = m != null ? m : amount; }
        JsonObject p = new JsonObject();
        p.addProperty("message", "Divide " + amount + " " + (amountLabel == null ? "" : amountLabel) + (atLeastOne ? " (at least 1 each)" : ""));
        if (effectSource != null) p.add("source", ViewJson.card(effectSource, seatView));
        p.addProperty("amount", amount);
        JsonArray opts = options(targets, null);
        for (int i = 0; i < max.length; i++) opts.get(i).getAsJsonObject().addProperty("max", max[i]);
        p.add("options", opts);
        JsonObject r = new JsonObject();
        r.addProperty("atLeastOne", atLeastOne);
        p.add("rules", r);
        int[] amounts = askChecked("assign", p, a -> {
            // The division's rules (each target's limit, at least one each, all of it used) are the client's and the
            // app's to check, as Forge's own dialog checks them.
            int[] n = Answers.amounts(a, targets.size());
            if (n == null) throw new BadAnswer("Give one whole amount, none negative, for each target.");
            return n;
        }, () -> Answers.defaultGenericAmount(max, amount, atLeastOne));
        Map<Object, Integer> out = new HashMap<>();
        for (int i = 0; i < amounts.length; i++) out.put(targets.get(i), amounts[i]);
        return out;
    }

    /**
     * Forge's arrangeForMove: the cards in order, top first. Forge reads the manipulable cards at
     * the start as the top pile and those at the end as the second pile (`secondPile`, the library's
     * bottom or another zone); we offer one order of all of them, so everything stays on top.
     */
    @Override
    public List<CardView> manipulateCardList(String title, Iterable<CardView> cards, Iterable<CardView> manipulable, forge.game.zone.ZoneType secondPile) {
        List<CardView> list = new ArrayList<>();
        cards.forEach(list::add);
        JsonObject p = new JsonObject();
        p.addProperty("message", title);
        p.add("options", options(list, null));
        p.addProperty("min", list.size());
        p.addProperty("max", list.size());
        return askChecked("order", p, a -> picked(list, a, list.size(), list.size()), () -> list);
    }

    @Override
    public GameEntityView chooseSingleEntityForEffect(String title, List<? extends GameEntityView> optionList, DelayedReveal delayedReveal, boolean isOptional) {
        List<GameEntityView> list = new ArrayList<>(optionList);
        if (list.isEmpty()) return null;
        int lo = isOptional ? 0 : 1;
        JsonObject p = new JsonObject();
        p.addProperty("message", title);
        p.addProperty("min", lo);
        p.addProperty("max", 1);
        p.add("options", options(list, null));
        if (delayedReveal != null) p.add("revealed", cardRefs(delayedReveal.getCards()));
        List<GameEntityView> r = askChecked("choose", p, a -> picked(list, a, lo, 1), () -> first(list, lo));
        return r.isEmpty() ? null : r.get(0);
    }

    @Override
    public List<GameEntityView> chooseEntitiesForEffect(String title, List<? extends GameEntityView> optionList, int min, int max, DelayedReveal delayedReveal) {
        List<GameEntityView> list = new ArrayList<>(optionList);
        int lo = Math.max(0, Math.min(min, list.size())), hi = Math.min(max, list.size());
        JsonObject p = new JsonObject();
        p.addProperty("message", title);
        p.addProperty("min", lo);
        p.addProperty("max", hi);
        p.add("options", options(list, null));
        if (delayedReveal != null) p.add("revealed", cardRefs(delayedReveal.getCards()));
        return askChecked("choose", p, a -> picked(list, a, lo, hi), () -> first(list, lo));
    }

    @Override
    public SpellAbilityView getAbilityToPlay(CardView hostCard, List<SpellAbilityView> abilities, ITriggerEvent triggerEvent) {
        if (abilities.size() == 1) return abilities.get(0);
        JsonObject p = new JsonObject();
        p.addProperty("message", "Choose an ability of " + hostCard.getName());
        p.addProperty("min", 0);
        p.addProperty("max", 1);
        p.add("options", options(abilities, null));
        List<SpellAbilityView> r = askChecked("choose", p, a -> picked(abilities, a, 0, 1), ArrayList::new);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Whether this seat sideboards between a match's games (WebHost.seatGui): a person's seat, unless the match says not to. */
    private volatile boolean sideboarding = true;

    void setSideboarding(boolean on) { sideboarding = on; }

    /** Told the deck a person sideboarded into (main deck, then sideboard), for the game's record. */
    private volatile java.util.function.BiConsumer<List<PaperCard>, List<PaperCard>> onSideboarded;

    void setOnSideboarded(java.util.function.BiConsumer<List<PaperCard>, List<PaperCard>> f) { onSideboarded = f; }

    /**
     * Between a match's games: which of the player's cards are in the next game's main deck. The
     * page gets the player's pool (main deck and sideboard, a card and its copies each) and answers
     * how many of each go in the main deck (Answers.sideboardMain). Null keeps the deck as it was
     * (PlayerControllerHuman.sideboard): for a seat set not to sideboard, and for a match set not to.
     */
    @Override
    public List<PaperCard> sideboard(CardPool sideboard, CardPool main, String message) {
        if (!sideboarding) return null;
        List<PaperCard> cards = new ArrayList<>();
        java.util.Map<PaperCard, int[]> counts = new java.util.LinkedHashMap<>();
        for (var e : main) counts.computeIfAbsent(e.getKey(), k -> new int[2])[0] += e.getValue();
        if (sideboard != null) for (var e : sideboard) counts.computeIfAbsent(e.getKey(), k -> new int[2])[1] += e.getValue();
        JsonArray pool = new JsonArray();
        int[] owned = new int[counts.size()];
        int i = 0;
        for (var e : counts.entrySet()) {
            cards.add(e.getKey());
            owned[i] = e.getValue()[0] + e.getValue()[1];
            JsonObject c = DeckEditing.card(e.getKey(), null);
            c.addProperty("count", owned[i]);
            c.addProperty("main", e.getValue()[0]);
            pool.add(c);
            i++;
        }
        JsonObject p = new JsonObject();
        p.addProperty("message", message == null ? "" : message);
        p.addProperty("mainSize", main.countAll());
        p.add("cards", pool);
        int[] n = askChecked("sideboard", p, a -> {
            int[] r = Answers.sideboardMain(a, owned);
            if (r == null) throw new BadAnswer("Give how many of each card go in the main deck, from none to the copies you have.");
            return r;
        }, () -> null);
        if (n == null) return null;
        List<PaperCard> out = new ArrayList<>(), rest = new ArrayList<>();
        for (int k = 0; k < n.length; k++) {
            for (int c = 0; c < n[k]; c++) out.add(cards.get(k));
            for (int c = n[k]; c < owned[k]; c++) rest.add(cards.get(k));
        }
        var told = onSideboarded;
        if (told != null) told.accept(out, rest);
        return out;
    }

    // ---------- Non-blocking UI calls ----------

    @Override
    public void showPromptMessage(PlayerView playerView, String message, CardView card) {
        synchronized (prompt) {
            prompt.addProperty("message", message);
            if (card != null) prompt.add("card", ViewJson.card(card, seatView)); else prompt.remove("card");
            sendPrompt();
        }
    }

    @Override
    public void updateButtons(PlayerView owner, String label1, String label2, boolean enable1, boolean enable2, boolean focus1) {
        synchronized (prompt) {
            prompt.addProperty("ok", label1);
            prompt.addProperty("cancel", label2);
            prompt.addProperty("okEnabled", enable1);
            prompt.addProperty("cancelEnabled", enable2);
            sendPrompt();
        }
    }

    @Override public void message(String message, String title) { toast("info", title, message); }
    @Override public void showErrorDialog(String message, String title) { toast("error", title, message); }
    @Override public void flashIncorrectAction() { toast("flash", null, "That action isn't allowed right now."); }
    @Override public void alertUser() { }

    /** Forge connects the seat's controller here at the start of each game: set its yield settings. */
    @Override
    public void setOriginalGameController(PlayerView player, forge.interfaces.IGameController gameController) {
        super.setOriginalGameController(player, gameController);
        if (gameController instanceof forge.player.PlayerControllerHuman h) {
            applyYieldPrefs(h.getYieldController());
            h.getInputQueue().addObserver(inputChanged); // added once: Observable ignores a second add
            game = h.getGame();
            watchDice(h.getGame());
        }
    }

    // ---------- A decision that ends with no next one (DecisionEnded) ----------

    /** Forge's input queue for this seat changed: check, after Forge's own pause, whether the prompt is stale. */
    private final java.util.Observer inputChanged = (queue, arg) ->
        forge.util.ThreadUtil.delay((int) DecisionEnded.DELAY_MS, () -> forge.gui.GuiBase.getInterface().invokeInEdtLater(this::decisionEnded));

    /** The seat's decision is over and Forge asks it nothing else: the browser's prompt says so. */
    private void decisionEnded() {
        synchronized (prompt) {
            if (!DecisionEnded.due(promptInput, currentInput())) return;
            DecisionEnded.clear(prompt);
            sendPrompt();
        }
    }

    // ---------- Dice ----------

    private java.lang.ref.WeakReference<forge.game.Game> diceGame = new java.lang.ref.WeakReference<>(null);

    /**
     * Sends each roll of the dice as it happens (`dice`), from the events Forge's mobile client
     * animates (DiceOverlay). Forge's own text of the result still comes as a toast after it.
     */
    private synchronized void watchDice(forge.game.Game game) {
        if (game == null || diceGame.get() == game) return;
        diceGame = new java.lang.ref.WeakReference<>(game);
        DiceRolls rolls = new DiceRolls();
        game.subscribeToEvents(new Object() {
            private Integer roller() {
                Map<Integer, Integer> counts = new HashMap<>();
                for (forge.game.player.Player p : game.getPlayers()) counts.put(p.getId(), p.getNumRollsThisTurn());
                return rolls.roller(game.getPhaseHandler().getTurn(), counts);
            }
            @com.google.common.eventbus.Subscribe
            public void numbered(forge.game.event.GameEventRollDice ev) {
                if (retired || ev.results().isEmpty()) return;
                send(DiceRolls.numbered(roller(), ev.sides(), ev.results()));
            }
            @com.google.common.eventbus.Subscribe
            public void planar(forge.game.event.GameEventRollDie ev) {
                // Numbered dice also fire one of these per die; only the planar die's carries a face.
                if (retired || ev.planar() == null) return;
                send(DiceRolls.planar(roller(), ev.planar().name()));
            }
        });
    }

    @Override
    public void openView(TrackableCollection<PlayerView> myPlayers) {
        markDirty();
    }

    @Override
    public void finishGame() {
        if (retired) {
            finished.countDown();
            Runnable after = afterFinish;
            if (after != null) after.run();
            return;
        }
        pushState();
        JsonObject m = new JsonObject();
        m.addProperty("type", "gameover");
        m.addProperty("key", "gameover");
        GameView g = getGameView();
        if (g != null) {
            m.addProperty("winner", g.getWinningPlayerName());
            m.addProperty("turn", g.getTurn());
            // Whether this seat won. Forge names one winning player; in a team game that may be a
            // teammate, and a seat knocked out earlier still wins with its team.
            try {
                forge.game.GameOutcome outcome = g.getOutcome();
                if (outcome != null) {
                    int team = g.getWinningTeam();
                    m.addProperty("draw", outcome.isDraw());
                    m.addProperty("won", outcome.isWinner(seatPlayer) || (seatTeam >= 0 && team == seatTeam));
                    if (team >= 0) m.addProperty("winningTeam", team);
                }
            } catch (RuntimeException e) {
                System.err.println("Could not read the game's outcome: " + e);
            }
            // A match of several games (a lobby match, a gauntlet round, a quest duel): where it stands.
            try {
                if (g.getNumGamesInMatch() > 1 && g.getMatch() != null) {
                    // The match's outcomes, with this game's when Forge hasn't counted it yet (MatchScore).
                    List<forge.game.GameOutcome> outcomes = new ArrayList<>(g.getMatch().getOutcomes());
                    if (g.getOutcome() != null && !outcomes.contains(g.getOutcome())) outcomes.add(g.getOutcome());
                    List<String> winners = new ArrayList<>();
                    for (forge.game.GameOutcome o : outcomes) winners.add(o.isDraw() || o.getWinningLobbyPlayer() == null ? null : o.getWinningLobbyPlayer().getName());
                    m.add("match", MatchScore.of(g.getNumGamesInMatch(), winners, seatPlayer.getName()));
                }
            } catch (RuntimeException e) {
                System.err.println("Could not read the match's score: " + e);
            }
        }
        send(m);
        Recording rec = recording;
        if (rec != null && g != null) {
            try { rec.finished(g); } catch (RuntimeException e) { System.err.println("Could not save the game's end: " + e); }
        }
        finished.countDown();
        Runnable after = afterFinish;
        if (after != null) after.run();
        System.out.printf("State messages: %d, %d bytes total, %d bytes average.%n", statePushes, stateBytes, statePushes == 0 ? 0 : stateBytes / statePushes);
    }

    @Override public void setCard(CardView card) { }
    @Override public void setSelection(forge.gamemodes.match.Selection next) { super.setSelection(next); markDirty(); }
    @Override public void setPanelSelection(CardView hostCard) { }
    @Override public void showCombat() { markDirty(); }
    @Override public void setPlayerAvatar(LobbyPlayer player, IHasIcon ihi) { }
    @Override protected void updateCurrentPlayer(PlayerView player) { markDirty(); }

    @Override
    public boolean isUiSetToSkipPhase(PlayerView playerTurn, PhaseType phase) {
        // A team's shared turn is each teammate's own (CR 805.4): Forge names the team lead as the
        // turn's player, so a teammate checks the team.
        PlayerView me = getCurrentPlayer();
        boolean mine = playerTurn != null && (isLocalPlayer(playerTurn) || (me != null && me.sharesTeamWith(playerTurn)));
        return !(mine ? stopsMine : stopsTheirs).contains(phase);
    }

    // ---------- State change notifications: all trigger a state push ----------

    @Override public void handleGameEvent(GameEvent event) { super.handleGameEvent(event); markDirty(); }
    @Override public void updatePhase(boolean saveState) { markDirty(); }
    @Override public void updateTurn(PlayerView player) { markDirty(); }
    @Override public void updatePlayerControl() { markDirty(); }
    @Override public void updateStack() { markDirty(); }
    @Override public void updateZones(Iterable<PlayerZoneUpdate> zonesToUpdate) { markDirty(); }
    @Override public void updateCards(Iterable<CardView> cards) { markDirty(); }
    @Override public void updateManaPool(Iterable<PlayerView> manaPoolUpdate) { markDirty(); }
    @Override public void updateLives(Iterable<PlayerView> livesUpdate) { markDirty(); }
    @Override public void updateShards(Iterable<PlayerView> shardsUpdate) { markDirty(); }
    @Override public void updateDependencies() { markDirty(); }
}
