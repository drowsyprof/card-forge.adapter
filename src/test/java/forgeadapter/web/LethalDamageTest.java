package forgeadapter.web;

import forge.card.CardType;
import forge.game.card.CardView;
import forge.trackable.Tracker;
import forge.trackable.TrackableProperty;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Lethal damage for combat damage assignment, as Forge's VAssignCombatDamage works it out. */
class LethalDamageTest {
    private final Tracker tracker = new Tracker();

    private CardView permanent(int id, String type, String loyalty, String defense) {
        CardView c = new CardView(id, tracker);
        c.getCurrentState().set(TrackableProperty.Type, CardType.parse(type, false));
        c.getCurrentState().set(TrackableProperty.Loyalty, loyalty);
        c.getCurrentState().set(TrackableProperty.Defense, defense);
        return c;
    }

    @Test
    void aBattleBeingAttackedTakesItsDefense() {
        CardView battle = permanent(60, "Battle Siege", "0", "5");
        assertEquals(5, WebGuiGame.lethalDamage(null, battle, false, false, 10));
    }

    @Test
    void aPlaneswalkerBeingAttackedTakesItsLoyalty() {
        CardView walker = permanent(61, "Legendary Planeswalker Jace", "4", "0");
        assertEquals(4, WebGuiGame.lethalDamage(null, walker, false, false, 10));
    }
}
