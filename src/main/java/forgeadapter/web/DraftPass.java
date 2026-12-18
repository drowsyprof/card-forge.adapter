package forgeadapter.web;

/**
 * Which way a booster draft's packs go, as Forge passes them (BoosterDraft.passPacks): in odd
 * rounds each pack goes to the seat Forge's getNeighbor calls left (seat + 1), in even rounds to the
 * seat on the right (seat − 1). Depends on passPacks' "nextBoosterGroup % 2 == 1 ? 1 : -1" and on
 * getRound returning that same 1-based nextBoosterGroup; if Forge changes either, change this.
 */
final class DraftPass {
    private DraftPass() {}

    /** The protocol's code for a round's passing direction: "left" or "right". Rounds count from 1. */
    static String direction(int round) {
        return Math.floorMod(round, 2) == 1 ? "left" : "right";
    }
}
