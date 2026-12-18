package forgeadapter.web;

import com.google.gson.JsonObject;
import forge.game.card.CardView;
import forge.game.combat.CombatView;
import forge.game.player.PlayerView;
import forge.trackable.Tracker;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ViewJsonCombatTest {
    private final Tracker tracker = new Tracker();
    private final PlayerView defender = new PlayerView(1, tracker);
    private final CardView attacker = new CardView(41, tracker);
    private final CardView blocker = new CardView(57, tracker);
    private final CardView second = new CardView(58, tracker);

    private JsonObject only(CombatView cv) {
        return ViewJson.combat(cv).getAsJsonArray("attackers").get(0).getAsJsonObject();
    }

    @Test
    void blockersBeingChosenAreSent() {
        // While blockers are declared, Forge's GameView has the attacker unblocked (no blockers)
        // and the chosen ones as planned blockers.
        CombatView cv = new CombatView(tracker);
        cv.addAttackingBand(List.of(attacker), defender, null, List.of(blocker, second));
        JsonObject a = only(cv);
        assertEquals(41, a.get("card").getAsInt());
        assertEquals("player:1", a.get("defender").getAsString());
        assertEquals("[57,58]", a.get("blockers").toString());
    }

    @Test
    void declaredBlockersAreSent() {
        CombatView cv = new CombatView(tracker);
        cv.addAttackingBand(List.of(attacker), defender, List.of(blocker), List.of(blocker));
        assertEquals("[57]", only(cv).get("blockers").toString());
    }

    @Test
    void anUnblockedAttackerHasNoBlockers() {
        CombatView cv = new CombatView(tracker);
        cv.addAttackingBand(List.of(attacker), defender, null, List.of());
        assertEquals("[]", only(cv).get("blockers").toString());
    }
}
