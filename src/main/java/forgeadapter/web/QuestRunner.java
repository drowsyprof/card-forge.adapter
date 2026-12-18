package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.game.GameType;
import forge.game.GameView;
import forge.gamemodes.match.HostedMatch;
import forgeadapter.HeadlessGui;
import forgeadapter.web.WebHost.Setup;

import java.util.EnumSet;
import java.util.List;

/**
 * Forge's Quest mode (Quest): its messages, and its matches played at the host's main table.
 *
 * <p>Adapter: one of Forge's modes (docs/adapter-protocol.md, Forge's modes).
 */
final class QuestRunner {
    private final Host host;

    QuestRunner(Host host) { this.host = host; }

    // ---------- Quest mode (Quest) ----------

    /** The quest match being played (QuestMatch), its opponent's name, and what started it, for its later games. */
    private volatile QuestMatch questMatch;
    private volatile String questOpponent;
    private volatile List<Deck> questDecks;
    private volatile Setup questHow;
    /** How to quit the quest match before its last game (Forge's Quit button mid-match), or null. */
    private volatile Runnable questQuit;

    /** Forge's dialogs during quest work: SetupAsker's questions, and the cards Forge shows sent as questCards. */
    private final HeadlessGui.Chooser questDialogs = new HeadlessGui.Chooser() {
        @Override public <T> List<T> getChoices(String message, int min, int max, java.util.Collection<T> choices, java.util.Collection<T> selected, forge.util.FSerializableFunction<T, String> display) {
            return host.setupAsker().getChoices(message, min, max, choices, selected, display);
        }
        @Override public String input(String message, String initial, List<String> options, boolean numeric) { return host.setupAsker().input(message, initial, options, numeric); }
        @Override public int option(String message, List<String> options, int defaultOption) { return host.setupAsker().option(message, options, defaultOption); }
        @Override public void showCards(String title, String message, List<forge.item.PaperCard> cards) {
            JsonObject m = new JsonObject();
            m.addProperty("type", "questCards");
            if (title != null) m.addProperty("title", title);
            if (message != null) m.addProperty("message", message);
            m.add("cards", Quest.cardList(cards));
            host.session(0).send(m);
        }
    };

    private interface QuestWork { void run() throws Exception; }

    /**
     * Runs quest work on the setup thread, one piece at a time, with Forge's dialogs going to the
     * browser. A refusal goes back as an error with its code.
     */
    private void questDo(Session s, QuestWork work) {
        host.onSetupThread(() -> {
            try {
                host.setupAsker().begin(List.of(), false, false, false);
                host.setupAsker().begun();
                host.askThrough(questDialogs);
                work.run();
            } catch (Quest.Refused e) {
                host.error(s, e.getMessage(), e.code);
            } catch (Quest.IllegalQuestDeck e) {
                host.error(s, e.getMessage(), "illegalDeck");
            } catch (IllegalArgumentException e) {
                host.error(s, e.getMessage(), "questFailed");
            } catch (Exception e) {
                System.err.println("Quest work failed:");
                e.printStackTrace();
                host.error(s, "Forge's quest code failed: " + e, "questFailed");
            } finally {
                host.askThrough(null);
            }
        });
    }

    /** Quest mode's messages (WebHost.receive, after the host's checks of who may send them). */
    void message(Session s, String t, JsonObject m) {
        if (!host.mayStart(s)) return;
        switch (t) {
            case "quests" -> questDo(s, () -> s.send(Quest.listJson()));
            case "questOptions" -> questDo(s, () -> s.send(Quest.optionsJson()));
            case "questNew" -> questDo(s, () -> { Quest.create(QuestOptions.from(m)); s.send(Quest.hubJson()); s.send(Quest.listJson()); });
            case "questLoad" -> questDo(s, () -> { Quest.load(WebHost.str(m, "name")); s.send(Quest.hubJson()); });
            case "questDelete" -> questDo(s, () -> { Quest.delete(WebHost.str(m, "name")); s.send(Quest.listJson()); s.send(Quest.hubJson()); });
            case "quest" -> questDo(s, () -> s.send(Quest.hubJson()));
            case "questLoadout" -> questDo(s, () -> { Quest.loadout(m); s.send(Quest.hubJson()); });
            case "questZeppelin" -> questDo(s, () -> { Quest.zeppelin(); s.send(Quest.hubJson()); });
            case "questUnlock" -> questDo(s, () -> { Quest.unlock(); s.send(Quest.hubJson()); });
            case "questTravel" -> questDo(s, () -> { Quest.travel(); s.send(Quest.hubJson()); });
            case "questDeck" -> questDo(s, () -> s.send(Quest.deckJson(WebHost.str(m, "name"))));
            case "questSaveDeck" -> questDo(s, () -> { Quest.saveDeck(m); s.send(Quest.deckJson(WebHost.str(m, "name"))); s.send(Quest.hubJson()); });
            case "questDeleteDeck" -> questDo(s, () -> { Quest.deleteDeck(WebHost.str(m, "name")); s.send(Quest.hubJson()); });
            case "questSelectDeck" -> questDo(s, () -> { Quest.selectDeck(WebHost.str(m, "name")); s.send(Quest.hubJson()); });
            case "questShop" -> questDo(s, () -> s.send(Quest.shopJson()));
            case "questBuy" -> questDo(s, () -> { Quest.buy(items(m)); s.send(Quest.shopJson()); s.send(Quest.hubJson()); });
            case "questSell" -> questDo(s, () -> { Quest.sell(items(m)); s.send(Quest.shopJson()); s.send(Quest.hubJson()); });
            case "questSellExtras" -> questDo(s, () -> { Quest.sellExtras(); s.send(Quest.shopJson()); });
            case "questBazaar" -> questDo(s, () -> s.send(Quest.bazaarJson()));
            case "questBazaarBuy" -> questDo(s, () -> {
                Quest.bazaarBuy(WebHost.str(m, "stall"), m.has("i") ? m.get("i").getAsInt() : -1, WebHost.str(m, "name"));
                s.send(Quest.bazaarJson());
                s.send(Quest.hubJson());
            });
            case "questPlay" -> {
                boolean allowIllegal = m.has("allowIllegal") && m.get("allowIllegal").getAsBoolean();
                host.setupAsker().cancel();
                questDo(s, () -> startQuestMatch(Quest.start(WebHost.str(m, "kind"), m.has("i") ? m.get("i").getAsInt() : -1, WebHost.str(m, "title"), WebHost.str(m, "id"), allowIllegal)));
            }
            case "questContinue" -> questContinue(s);
            case "questQuit" -> {
                QuestMatch qm = questMatch;
                Runnable quit = questQuit;
                if (qm == null || quit == null || !qm.quit()) { host.error(s, "There is no quest match to quit.", "questFailed"); return; }
                questQuit = null;
                for (Session x : host.mainTable().sessions) x.forget("questResult");
                questDo(s, () -> { quit.run(); s.send(Quest.hubJson()); if (qm.kind.equals("draft")) s.send(Quest.draftsJson()); });
            }
            case "questDrafts" -> questDo(s, () -> s.send(Quest.draftsJson()));
            case "questDraftJoin" -> {
                int i = m.has("i") ? m.get("i").getAsInt() : -1;
                host.setupAsker().cancel();
                Limited.DraftRun old = host.limited().draftRun;
                if (old != null) old.cancel();
                questDo(s, () -> {
                    Limited.DraftRun run = new Limited.DraftRun("questDraft");
                    host.limited().draftRun = run;
                    try {
                        boolean made = Quest.joinDraft(i, run, s::send);
                        s.forget("draft");
                        if (made) {
                            JsonObject ev = Limited.eventJson("questDraft", forge.gamemodes.quest.QuestEventDraft.DECK_NAME);
                            ev.addProperty("new", true);
                            s.send(ev);
                        } else if (!run.cancelled()) host.error(s, "The draft was cancelled.", "setupCancelled");
                        s.send(Quest.draftsJson());
                    } finally {
                        if (host.limited().draftRun == run) host.limited().draftRun = null;
                        s.forget("draft");
                    }
                });
            }
            case "questDraftStart" -> questDo(s, () -> { Quest.startTournament(); s.send(Quest.draftsJson()); });
            case "questDraftNext" -> {
                boolean allowIllegal = m.has("allowIllegal") && m.get("allowIllegal").getAsBoolean();
                host.setupAsker().cancel();
                questDo(s, () -> {
                    Quest.Start st = Quest.draftStart(allowIllegal);
                    s.send(Quest.draftsJson());
                    if (st == null) host.error(s, "You have no match left in this tournament.", "questNoMatch");
                    else startQuestMatch(st);
                });
            }
            case "questDraftLeave" -> questDo(s, () -> { Quest.leaveTournament(); s.send(Quest.draftsJson()); s.send(Quest.hubJson()); });
            case "questSpendToken" -> questDo(s, () -> { Quest.spendToken(); s.send(Quest.draftsJson()); });
            default -> host.error(s, "Unknown quest message: " + t, "badMessage");
        }
    }

    private static com.google.gson.JsonArray items(JsonObject m) {
        return m.has("items") && m.get("items").isJsonArray() ? m.getAsJsonArray("items") : new com.google.gson.JsonArray();
    }

    /**
     * Starts a quest match: the player in the first seat under Forge's player name, the event's
     * opponent as Forge's AI with the event's AI profile, played as Forge's Quest (with Commander's
     * rules in a Commander quest, as QuestUtil.finishStartingGame does) or Quest Draft, with the
     * match's rules and seats tuned as Forge's quest code sets them. Runs on the setup thread.
     */
    private void startQuestMatch(Quest.Start st) throws InterruptedException {
        host.limited().endLimitedRun();
        questMatch = null;
        questQuit = null;
        for (Session x : host.mainTable().sessions) x.forget("questResult");
        String me = Quest.playerName(), them = st.aiName();
        if (them == null || them.isBlank()) them = st.title();
        if (them.equals(me)) them = them + " (AI)";
        JsonObject seats = new JsonObject();
        com.google.gson.JsonArray list = new com.google.gson.JsonArray();
        JsonObject mine = new JsonObject();
        mine.addProperty("deck", "quest:" + st.mine().getName());
        mine.addProperty("player", "human");
        mine.addProperty("name", me);
        JsonObject theirs = new JsonObject();
        theirs.addProperty("deck", "quest:" + st.title());
        theirs.addProperty("player", "ai");
        theirs.addProperty("name", them);
        if (st.aiProfile() != null && forge.ai.AiProfileUtil.getAvailableProfiles().contains(st.aiProfile())) theirs.addProperty("aiProfile", st.aiProfile());
        list.add(mine);
        list.add(theirs);
        seats.add("seats", list);
        EnumSet<GameType> variants = st.commander() ? EnumSet.of(GameType.Commander) : EnumSet.noneOf(GameType.class);
        Setup how = new Setup(variants, null, true, null, -1, null, st.base(), st.tuning());
        List<Deck> decks = List.of(st.mine(), st.theirs());
        host.replaceGame(SeatPlan.from(seats), decks, how);
        questDecks = decks;
        questHow = how;
        questOpponent = them;
        questMatch = new QuestMatch(st.kind(), st.title(), host.gameNo());
    }

    /**
     * A quest game is over: Forge's quest code gives the rewards (Quest.duelResult) or the bracket
     * its winner (Quest.draftResult), and every page hears it in questResult.
     */
    void questResult(int gameNo, GameView view) {
        QuestMatch qm = questMatch;
        if (qm == null) return;
        boolean over;
        try { over = view.isMatchOver(); } catch (RuntimeException e) { over = true; }
        if (!qm.finished(gameNo, over)) return;
        String opponent = questOpponent;
        questDo(host.session(0), () -> {
            Quest.Finished f = qm.kind.equals("draft") ? Quest.draftResult(view, opponent) : Quest.duelResult(view);
            questQuit = f.quit();
            JsonObject m = f.message();
            m.addProperty("gameNo", gameNo);
            m.addProperty("kind", qm.kind);
            m.addProperty("title", qm.title);
            m.addProperty("opponent", opponent);
            m.addProperty("canContinue", qm.canContinue());
            m.addProperty("games", qm.games());
            host.sendAll(m);
        });
    }

    /**
     * Plays the quest match's next game, as the win/lose screen's Continue does
     * (HostedMatch.continueMatch). The match keeps its game number; the pages hear `started` again.
     */
    private void questContinue(Session s) {
        QuestMatch qm = questMatch;
        HostedMatch hm = host.mainTable().match;
        if (qm == null || hm == null || qm.gameNo != host.gameNo() || !qm.nextGame()) { host.error(s, "There is no next game in this match.", "questFailed"); return; }
        questQuit = null;
        for (Session x : host.mainTable().sessions) {
            x.forget("questResult");
            x.forget("gameover");
            x.forget("state");
            x.forget("prompt");
            x.forgetPrefix("ask:");
        }
        WebGuiGame[] g = host.mainTable().games;
        for (WebGuiGame w : g) if (w != null) w.nextGameOfMatch();
        String id = host.records().startRecording(host.mainTable(), host.mainTable().plan, host.mainTable().deckNames, questDecks, questHow, qm.gameNo, g);
        host.mainTable().lastGameId = id;
        JsonObject started = new JsonObject();
        started.addProperty("type", "started");
        started.addProperty("gameNo", qm.gameNo);
        started.addProperty("gameId", id);
        host.sendAll(started);
        host.sendSeats();
        WebHost.post(hm::continueMatch);
    }
}
