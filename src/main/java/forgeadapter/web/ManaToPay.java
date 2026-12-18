package forgeadapter.web;

import forge.ai.ComputerUtilMana;
import forge.game.Game;
import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.MagicStack;
import forge.game.zone.ZoneType;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * The most mana a seat can pay right now for the number Forge is asking it for, so the client can
 * offer the amounts it can afford first. Forge asks these as a plain list of numbers (its
 * getInteger and chooseNumber build 0..max, and "Other"), and doesn't pass the ability to the
 * screen, so the host finds it on the game:
 * - X of a spell being cast: Forge moves the spell to the stack zone and sets its cast ability
 *   before it asks for X (PlaySpellAbility.playAbility, GameAction.moveToStack), but the ability
 *   isn't on the stack yet.
 * - A number to pay during an effect (Well of Lost Dreams: "UnlessCost$ X" with X the chosen
 *   number): the stack's resolving ability.
 * - X of a spell cast while something resolves (miracle's trigger casts the card with its miracle
 *   cost through PlayEffect, as do cascade and other "you may cast" effects): the same as a spell
 *   being cast, found in the stack zone.
 * - X of an ability paid as part of the resolving ability (Halo Forager's "you may pay {X}": a
 *   trigger whose ability has "Cost$ X" with X the amount paid): found in the resolving ability,
 *   its wrapped trigger and their sub-abilities (paying).
 * All use the AI's own reckoning of what a player can pay (ComputerUtilMana.determineLeftoverMana),
 * which counts mana triggers such as Mana Flare's, and convoke, improvise and delve as the AI would use them.
 * An activated ability's X isn't found: its ability is nowhere on the game while X is asked.
 * Call on Forge's game thread.
 */
final class ManaToPay {
    private ManaToPay() { }

    /** True for a list of numbers, optionally ending with Forge's "Other" (a text option). */
    static boolean isNumberList(List<?> options) {
        if (options == null || options.isEmpty()) return false;
        int numbers = 0;
        for (int i = 0; i < options.size(); i++) {
            Object o = options.get(i);
            if (o instanceof Integer) numbers++;
            else if (!(i == options.size() - 1 && o instanceof String)) return false;
        }
        return numbers > 0;
    }

    /** The most the player can pay for the number being asked, or null when it isn't mana or the ability isn't found. */
    static Integer forPlayer(Player p) {
        if (p == null) return null;
        Game g = p.getGame();
        MagicStack stack = g.getStack();
        SpellAbility resolving = stack.isResolving() ? stack.getResolvingAbility() : null;
        if (lookAt(resolving != null, resolving != null && paysChosenNumber(resolving)) == Look.RESOLVING) {
            return asAi(p, () -> ComputerUtilMana.determineLeftoverMana(resolving, p, "1", true));
        }
        SpellAbility cast = xAbility(p);
        return cast == null ? null : asAi(p, () -> mostX(cast, p));
    }

    /** The ability whose X this player is being asked: a spell being cast, else an ability paying X as something resolves. */
    static SpellAbility xAbility(Player p) {
        SpellAbility cast = casting(p);
        return cast != null ? cast : paying(p);
    }

    /**
     * The ability paying an X this player chooses as part of the stack's resolving ability, or null:
     * the resolving ability (the trigger's own ability when it is a wrapped trigger) or one of its
     * sub-abilities, with X in its cost and X the amount paid, which Forge asks for before paying it
     * (PlaySpellAbility.announceValuesLikeX: "Count$xPaid" or no X of its own).
     */
    static SpellAbility paying(Player p) {
        if (p == null) return null;
        MagicStack stack = p.getGame().getStack();
        SpellAbility resolving = stack.isResolving() ? stack.getResolvingAbility() : null;
        if (resolving == null || paysChosenNumber(resolving)) return null;
        SpellAbility start = resolving instanceof forge.game.trigger.WrappedAbility w ? w.getWrappedAbility() : resolving;
        return firstWithX(start, SpellAbility::getSubAbility, s -> {
            if (s.getActivatingPlayer() != p || s.getPayCosts() == null || !s.getPayCosts().hasXInAnyCostPart()) return false;
            String x = s.getParamOrDefault("XAlternative", s.getSVar("X"));
            return "Count$xPaid".equals(x) || x.isEmpty();
        });
    }

    /** The first in a chain of abilities (each to its next, until null) that pays X, or null. */
    static <A> A firstWithX(A first, UnaryOperator<A> next, Predicate<A> paysX) {
        for (A a = first; a != null; a = next.apply(a)) if (paysX.test(a)) return a;
        return null;
    }

    /**
     * The most X worth paying for the spell this player is casting, by the card's own hint to
     * Forge's AI (AIXMax: Chord of Calling, Green Sun's Zenith and Nature's Rhythm find no creature
     * above the biggest in the library), or null when the card has none or no spell is being cast.
     * The hint is worked out for X = most, as Forge's AI does, and the spell's X is put back after.
     */
    static Integer usefulX(Player p, int most) {
        SpellAbility sa = xAbility(p);
        if (sa == null || !sa.hasParam("AIXMax")) return null;
        Integer was = sa.getXManaCostPaid();
        try {
            sa.setXManaCostPaid(most);
            return Math.max(0, forge.game.ability.AbilityUtils.calculateAmount(sa.getHostCard(), sa.getParam("AIXMax"), sa));
        } finally {
            sa.setXManaCostPaid(was);
        }
    }

    /**
     * ComputerUtilMana.determineLeftoverMana(sa, player, effect) without its AIXMax: the largest X up
     * to 99, or to the spell's XMax, that the player can pay. AIXMax is a hint to Forge's AI about
     * the X worth choosing (Chord of Calling's is the biggest creature in the library), not a limit
     * on the player (usefulX gives it separately), and working it out sets the spell's X.
     */
    private static int mostX(SpellAbility sa, Player p) {
        int max = 99;
        if (sa.hasParam("XMax")) {
            max = Math.min(max, forge.game.ability.AbilityUtils.calculateAmount(sa.getHostCard(), sa.getParam("XMax"), sa));
        }
        for (int i = 1; i <= max; i++) {
            if (!ComputerUtilMana.canPayManaCost(sa.getRootAbility(), p, i, false)) return i - 1;
        }
        return max;
    }

    /**
     * Runs the AI's reckoning with Forge's AI standing in as the player's controller. The reckoning
     * adjusts the cost as a payment would (CostAdjustment.adjust), and that asks the payer's
     * controller which creatures to convoke, which artifacts to improvise with and which cards to
     * delve; asked of a person, each try of an amount put the question on their screen, up to 99
     * times. Forge's AI answers them in its head instead. Player.runWithController fires no events.
     */
    private static int asAi(Player p, java.util.function.IntSupplier reckon) {
        if (p.getController().isAI()) return reckon.getAsInt();
        int[] most = new int[1];
        p.runWithController(() -> most[0] = reckon.getAsInt(), new forge.ai.PlayerControllerAi(p.getGame(), p, p.getLobbyPlayer()));
        return most[0];
    }

    /**
     * The spell with an X cost this player is casting now, or null: in the stack zone with its cast
     * ability set, but not on the stack yet. While Forge asks a number and this isn't null (and the
     * stack's resolving ability doesn't pay a chosen number, see lookAt), the number is that X.
     */
    static SpellAbility casting(Player p) {
        if (p == null) return null;
        Game g = p.getGame();
        MagicStack stack = g.getStack();
        SpellAbility resolving = stack.isResolving() ? stack.getResolvingAbility() : null;
        if (resolving != null && paysChosenNumber(resolving)) return null;
        for (Card c : g.getCardsIn(ZoneType.Stack)) {
            SpellAbility cast = c.getCastSA();
            if (cast == null || cast.getActivatingPlayer() != p || cast.getPayCosts() == null || !cast.getPayCosts().hasXInAnyCostPart()) continue;
            if (stack.getInstanceMatchingSpellAbilityID(cast) != null) continue; // already cast
            return cast;
        }
        return null;
    }

    enum Look { RESOLVING, CASTING }

    /**
     * Where the number comes from: the resolving ability when it has the player pay the number
     * chosen, otherwise a spell being cast, which may be cast by the resolving ability (miracle).
     */
    static Look lookAt(boolean resolving, boolean resolvingPaysChosenNumber) {
        return resolving && resolvingPaysChosenNumber ? Look.RESOLVING : Look.CASTING;
    }

    /** An effect that has the player pay {X}, X being the number they choose ("UnlessCost$ X", "X:Count$ChosenNumber"). */
    private static boolean paysChosenNumber(SpellAbility sa) {
        for (SpellAbility s = sa; s != null; s = s.getSubAbility()) {
            if ("X".equals(s.getParam("UnlessCost")) && "Count$ChosenNumber".equals(s.getSVar("X"))) return true;
        }
        return false;
    }
}
