package forgeadapter.web;

/**
 * A quest match being played: one of Forge's quest duels or challenges, or a round of a Quest Draft
 * tournament. Forge plays a match as several games (best of three, or the length the quest's charms
 * allow); after a game that doesn't end the match, the player plays on or quits, as Forge's quest
 * win/lose screen offers (QuestWinLose, QuestDraftWinLose). The match is the one HostedMatch, so its
 * games share the game number the host gave it.
 */
final class QuestMatch {
    /** duel, challenge or draft. */
    final String kind;
    /** The duel's or challenge's title, or the draft opponent's name. */
    final String title;
    /** The host's game number for the match. */
    final int gameNo;
    private int games;
    private boolean gameOver, matchOver, ended;

    QuestMatch(String kind, String title, int gameNo) {
        this.kind = kind;
        this.title = title;
        this.gameNo = gameNo;
    }

    /**
     * Counts a game of the match as finished. False for a game of another match, or a second report
     * of the same game.
     */
    synchronized boolean finished(int gameNo, boolean matchOver) {
        if (gameNo != this.gameNo || gameOver || ended) return false;
        gameOver = true;
        games++;
        this.matchOver = matchOver;
        return true;
    }

    /** True when the match has another game to play: this game is over and the match isn't. */
    synchronized boolean canContinue() { return gameOver && !matchOver && !ended; }

    /** Starts the match's next game. False when there is none to start. */
    synchronized boolean nextGame() {
        if (!canContinue()) return false;
        gameOver = false;
        return true;
    }

    /**
     * Ends the match before its last game (the player quits, as Forge's Quit button does mid-match).
     * False when the match can't be quit now: a game is in progress, or it's already over.
     */
    synchronized boolean quit() {
        if (!canContinue()) return false;
        ended = true;
        return true;
    }

    synchronized int games() { return games; }
    synchronized boolean matchOver() { return matchOver; }
    synchronized boolean ended() { return ended || matchOver; }
}
