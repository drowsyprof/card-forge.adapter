package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.deck.DeckSection;
import forge.gamemodes.limited.BoosterDraft;
import forge.gamemodes.limited.DraftPack;
import forge.gamemodes.limited.LimitedPlayer;
import forge.gamemodes.limited.LimitedPlayerAI;
import forge.item.PaperCard;

import java.util.ArrayList;
import java.util.List;

/**
 * Forge's BoosterDraft as a table draft's pod (TableDraft.Pod), driven as Forge's network draft
 * drives it (forge.gamemodes.net.draft.BoosterDraftHost): each seat's own pack queue, a pick passed
 * on at once unless the pick rule or a card keeps the pack (applyPickAndPass), the AI one pick at
 * a time (LimitedPlayerAI.chooseCard, shouldSkipThisPick). Depends on LimitedPlayer's nextChoice,
 * draftCard, passPack, receiveOpenedPack and getPackQueueSize, and on BoosterDraft's
 * keepsPackAfterPick, isRoundOver and startRound, all public in Forge for its network draft.
 */
final class ForgePod implements TableDraft.Pod {
    private final BoosterDraft draft;

    /** Call after BoosterDraft.initializeBoosters, which opens the first round's packs. */
    ForgePod(BoosterDraft draft) { this.draft = draft; stripOpened(); }

    /**
     * Takes Conspiracy's draft-matters cards (those with Forge draft actions, CardRules'
     * getDraftActions) out of each pack as a round opens: we don't play them. Forge's network draft
     * leaves out Conspiracy's own sets; this catches the ones a cube or every-card booster brings.
     * At a round's start each seat's queue holds just its opened pack (BoosterDraft.startRound).
     */
    private void stripOpened() {
        for (LimitedPlayer p : players()) {
            DraftPack head = p.nextChoice();
            if (head != null) TableDraft.strip(head, ForgePod::draftMatters);
        }
    }

    static boolean draftMatters(PaperCard c) {
        Iterable<String> actions = c.getRules().getMainPart().getDraftActions();
        return actions != null && actions.iterator().hasNext();
    }

    BoosterDraft draft() { return draft; }

    private List<LimitedPlayer> players() { return draft.getAllPlayers(); }

    @Override public int size() { return players().size(); }

    @Override public boolean ai(int seat) { return players().get(seat) instanceof LimitedPlayerAI; }

    @Override public int headSize(int seat) {
        DraftPack head = players().get(seat).nextChoice();
        return head == null ? 0 : head.size();
    }

    @Override public int queue(int seat) { return players().get(seat).getPackQueueSize(); }

    @Override public void pick(int seat, int index) {
        LimitedPlayer p = players().get(seat);
        DraftPack head = p.nextChoice();
        if (head == null || index < 0 || index >= head.size()) return;
        applyPickAndPass(p, seat, new ArrayList<>(head).get(index));
    }

    /** BoosterDraftHost.applyPickAndPass: an emptied pack is never kept, or the round would stall. */
    private void applyPickAndPass(LimitedPlayer player, int seat, PaperCard card) {
        Boolean passPack = player.draftCard(card, DeckSection.Sideboard);
        DraftPack head = player.nextChoice();
        boolean keeps = head != null && !head.isEmpty()
            && (Boolean.FALSE.equals(passPack) || draft.keepsPackAfterPick(player));
        if (!keeps) {
            DraftPack passed = player.passPack();
            if (passed != null && !passed.isEmpty()) passToNext(seat, passed);
        }
    }

    /** The next seat in this round's direction (BoosterDraftHost.passToNext; DraftPass names it). */
    private void passToNext(int from, DraftPack pack) {
        int n = size();
        int dir = draft.getRound() % 2 == 1 ? 1 : -1;
        players().get(Math.floorMod(from + dir, n)).receiveOpenedPack(pack);
    }

    @Override public boolean aiStep() {
        for (int i = 0; i < size(); i++) {
            if (!(players().get(i) instanceof LimitedPlayerAI ai)) continue;
            DraftPack head = ai.nextChoice();
            if (head == null || head.isEmpty()) continue;
            if (ai.shouldSkipThisPick()) {
                DraftPack skipped = ai.passPack();
                if (skipped != null && !skipped.isEmpty()) passToNext(i, skipped);
                return true;
            }
            PaperCard choice = ai.chooseCard();
            if (choice == null) continue;
            applyPickAndPass(ai, i, choice);
            return true;
        }
        return false;
    }

    @Override public boolean roundOver() { return draft.isRoundOver(); }

    @Override public boolean startRound() {
        if (!draft.startRound()) return false;
        stripOpened();
        return true;
    }

    @Override public int round() { return draft.getRound(); }

    @Override public int rounds() { return draft.getNumRounds(); }

    @Override public JsonArray pack(int seat) {
        JsonArray a = new JsonArray();
        DraftPack head = players().get(seat).nextChoice();
        if (head == null) return a;
        int i = 0;
        for (PaperCard c : head) {
            JsonObject o = DeckEditing.card(c, null);
            o.addProperty("i", i++);
            // The card's Oracle text and power/toughness, for a drafter who reads cards rather than
            // looking at their images (a program's seat).
            var r = c.getRules();
            String text = r.getOracleText();
            if (text != null && !text.isBlank()) o.addProperty("text", text.replace("\\n", "\n"));
            if (r.getPower() != null) o.addProperty("pt", r.getPower() + "/" + r.getToughness());
            a.add(o);
        }
        return a;
    }

    @Override public JsonObject picked(int seat) { return DeckEditing.sectionsJson(players().get(seat).getDeck()); }

    @Override public void finish() { draft.postDraftActions(); }
}
