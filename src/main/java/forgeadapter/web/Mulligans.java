package forgeadapter.web;

import com.google.gson.JsonObject;

/**
 * What keeping the hand now leaves a player with, for the keep-or-mulligan prompt (`mulligan` on
 * the prompt). Follows Forge's mulligan classes (forge.game.mulligan): under the London rule
 * (LondonMulligan.mulliganDraw) the cards go to the bottom right after each mulligan, before Forge
 * asks again, so the hand on screen is the hand kept; under the Houston rule
 * (HoustonMulligan.keep) three cards go to the bottom after keeping. The other rules put none
 * back. No Forge objects: the seat's GUI passes the rule's name (MulliganDefs.MulliganRule) and the
 * hand's size.
 */
final class Mulligans {
    private Mulligans() {}

    /** The cards a player puts on the bottom after keeping, under this rule. */
    static int bottomAfterKeep(String rule) {
        return "Houston".equals(rule) ? 3 : 0;
    }

    /** `{ keep, bottom }`: the cards kept, and the cards then put on the bottom. */
    static JsonObject keep(String rule, int hand) {
        int bottom = Math.min(hand, bottomAfterKeep(rule));
        JsonObject o = new JsonObject();
        o.addProperty("keep", hand - bottom);
        o.addProperty("bottom", bottom);
        return o;
    }
}
