package forgeadapter.web;

/**
 * Why an exiled card is waiting there to be played or to come back, as a code for the client
 * (adapter-protocol.md, Card, exiledFor). Other clients keep these cards in view beside the battlefield
 * instead of in the exile pile. A card exiled for good has no code.
 */
final class ExileStatus {
    private ExileStatus() { }

    /**
     * The code for an exiled card, from Forge's Card: hasSuspend (suspend and a time counter, CR 702.62b),
     * isOnAdventure (CR 715.3d), isForetold (CR 702.143), isPlotted (CR 702.170), isWarped,
     * and mayPlay (an effect lets a player play it from exile). Null when none applies.
     * A card both suspended and playable is named for suspend, the more specific reason.
     */
    static String code(boolean suspended, boolean onAdventure, boolean foretold, boolean plotted, boolean warped, boolean playable) {
        if (suspended) return "suspend";
        if (onAdventure) return "adventure";
        if (foretold) return "foretold";
        if (plotted) return "plotted";
        if (warped) return "warp";
        if (playable) return "playable";
        return null;
    }

    /** The code for a card Forge has in exile; null for one in another zone. */
    static String of(forge.game.card.Card c) {
        if (c == null || !c.isInZone(forge.game.zone.ZoneType.Exile)) return null;
        return code(c.hasSuspend(), c.isOnAdventure(), c.isForetold(), c.isPlotted(), c.isWarped(), !c.getMayPlay().isEmpty());
    }
}
