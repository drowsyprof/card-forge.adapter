package forgeadapter.web;

import java.util.Arrays;

/**
 * A Quest Draft tournament's bracket, as Forge keeps it (QuestEventDraft.getStandings): fifteen
 * places. Places 0 to 7 are the eight players in their first-round pairs (0 against 1, 2 against
 * 3...); places 8 to 11 the first round's winners, 12 and 13 the semi-finals' and 14 the final's. A
 * place is the human's code, an AI player's number ("1" to "7"), or the undetermined code. This
 * finds the next match the way Forge's own client does (QuestDraftUtils.injectRandomMatchOutcome
 * and isNextMatchAIvsAI): the first undetermined place, decided by the pair that feeds it.
 */
final class QuestBracket {
    private QuestBracket() { }

    static final int PLACES = 15;

    /** The next place to decide, or -1 when the tournament is over. */
    static int nextPlace(String[] standings, String undetermined) {
        return Arrays.asList(standings).indexOf(undetermined);
    }

    /** The two places whose match decides a place (8 and up): Forge's (place - 8) * 2 and the one after. */
    static int[] feeders(int place) {
        if (place < 8 || place >= PLACES) throw new IllegalArgumentException("Place " + place + " isn't decided by a match.");
        int offset = (place - 8) * 2;
        return new int[]{offset, offset + 1};
    }

    /** The place of the human's opponent in the match deciding this place, or -1 when the human isn't in it. */
    static int humanOpponent(String[] standings, int place, String human) {
        int[] f = feeders(place);
        if (human.equals(standings[f[0]])) return f[1];
        if (human.equals(standings[f[1]])) return f[0];
        return -1;
    }

    /** The AI player's index in the event's AI names and decks (0-based) for a place holding an AI number. */
    static int aiIndex(String[] standings, int place) {
        return Integer.parseInt(standings[place]) - 1;
    }

    /**
     * The round a place's match belongs to, for the client: 1 for places 8-11, 2 for 12-13, 3 for 14.
     */
    static int round(int place) {
        return place < 8 ? 0 : place < 12 ? 1 : place < 14 ? 2 : 3;
    }
}
