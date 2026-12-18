package forgeadapter.web;

import java.util.Set;

/**
 * Which thread runs a player's action from the browser (WebHost.act). No Forge objects.
 *
 * <p>In Adventure, Forge's UI thread is libGDX's loop, which also keeps Forge's music playing. A
 * click on a card or a player can ask the browser a question (which ability to play, say), and
 * WebGuiGame waits for the answer on the thread that asked; on the loop that stops the music until
 * the question is answered. Forge's own Adventure match screen runs those two clicks on a game
 * thread "in case a dialog needs to be shown" (VCardDisplayArea.CardAreaPanel.tap, VAvatar.tap:
 * ThreadUtil.invokeInGameThread) and the rest on its UI thread, and so do we. Our own host's UI
 * thread is Forge's desktop EDT stand-in (HeadlessGui), where every action stays.
 */
final class ActionThread {
    private ActionThread() { }

    /** The actions Forge's Adventure match screen runs on a game thread. */
    static final Set<String> GAME_THREAD_IN_ADVENTURE = Set.of("card", "player");

    /** True if the action goes to a game thread rather than Forge's UI thread. */
    static boolean gameThread(String action, boolean adventure) {
        return adventure && GAME_THREAD_IN_ADVENTURE.contains(action);
    }
}
