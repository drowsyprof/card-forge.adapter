package forgeadapter.web;

import forge.item.IPaperCard;
import forge.item.PaperCard;

import java.util.ArrayList;
import java.util.List;

/** SeatStart applied with Forge's objects: a seat's library, its registered player, and its cards as the game starts. */
final class SeatStarts {
    private SeatStarts() { }

    /** A seat's player as Forge registered it, with its start's hand, life and starting cards. */
    static void apply(SeatStart start, forge.game.player.RegisteredPlayer rp) {
        if (start.startingHand() != null) rp.setStartingHand(start.startingHand());
        if (start.startingLife() != null) rp.setStartingLife(start.startingLife());
        if (!start.commandCards().isEmpty()) rp.addExtraCardsInCommandZone(cards(start.commandCards()));
        if (!start.battlefieldCards().isEmpty()) {
            // Through Forge's zone change, so a card enters with its counters (Player.initVariantsZones).
            rp.setEnableETBCountersEffect(true);
            rp.addExtraCardsOnBattlefield(cards(start.battlefieldCards()));
        }
    }

    /** Cards by "Name" or "Name|SET": from Forge's card database, else its variant cards (Power Play, a conspiracy). */
    static List<IPaperCard> cards(List<String> names) {
        List<IPaperCard> out = new ArrayList<>();
        for (String n : names) {
            String[] ns = SeatStart.nameAndSet(n);
            PaperCard c = ns[1] == null ? forge.StaticData.instance().getCommonCards().getCard(ns[0]) : forge.StaticData.instance().getCommonCards().getCard(ns[0], ns[1]);
            if (c == null) c = forge.StaticData.instance().getVariantCards().getCard(ns[0]);
            if (c == null) throw new IllegalArgumentException("Forge has no card " + n + ".");
            out.add(c);
        }
        return out;
    }
}
