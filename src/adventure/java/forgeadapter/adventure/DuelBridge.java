package forgeadapter.adventure;

import com.badlogic.gdx.Gdx;
import forge.Forge;
import forge.adventure.scene.DuelScene;
import forge.game.GameView;
import forge.gui.interfaces.IGuiGame;
import forge.screens.match.MatchController;
import forgeadapter.web.WebHost;

/**
 * Sends Adventure's duels to the browser. Forge's Adventure app (forge-gui-mobile) runs the
 * overworld in its own window; when a duel starts, {@code DuelScene.enter()} asks {@link #seat} for
 * the human player's IGuiGame instead of using its own match screen. The two calls into this class
 * are added to DuelScene by scripts/adventure.mjs when it builds, from Forge's own source.
 *
 * <p>Depends on Forge 2.0.17 (ef8103c8f1)'s DuelScene and MatchController (forge-gui-mobile): which IGuiGame
 * DuelScene puts in the match's GUI map, and what {@code MatchController.finishGame()} does for
 * Adventure when the duel ends.
 */
public final class DuelBridge {
    private static volatile WebHost host;

    private DuelBridge() { }

    static void install(WebHost h) { host = h; }

    /** True once the web host is up: duels go to the browser. */
    public static boolean active() { return host != null; }

    /** The human seat's GUI for a duel: the browser's when the bridge is on, else Forge's own. */
    public static IGuiGame seat(IGuiGame forgesOwn) {
        WebHost h = host;
        if (h == null) return forgesOwn;
        System.out.println("Adventure duel: playing it in the browser.");
        // The backdrop and portraits Forge's match screen would show, before the first state goes out.
        DuelArt.take();
        return h.adventureSeat(DuelBridge::gameFinished);
    }

    /**
     * What Forge's MatchController.finishGame() does in Adventure mode with the win/lose screen off:
     * when the match is over, Adventure takes the result and leaves the duel; otherwise the next game
     * of the match starts. Between a match's games the host calls this only once the page asks for
     * the next game (WebHost.adventureSeat), as Forge's win/lose screen waits for Continue.
     */
    private static void gameFinished(GameView view) {
        boolean matchOver = view == null || view.isMatchOver();
        Gdx.app.postRunnable(() -> {
            if (matchOver) {
                DuelScene duel = DuelScene.instance();
                // GameEnd may raise Forge's dialogs before leaving the duel (a boss's taunt after a loss,
                // the ante cards won and lost), and then leaves the duel itself once they are answered.
                // Forge draws a dialog only over the screen that was current when it opened (FOverlay's
                // openedOnScreen), and the browser seat keeps Forge's match screen from opening
                // (scripts/adventure.mjs), so with no screen they were drawn nowhere and Adventure
                // waited on a black picture. A plain screen, open before GameEnd, gives them one; Forge's
                // own exit (DuelScene's endRunnable: Forge.clearScreenStack) closes it either way.
                if (Forge.getCurrentScreen() == null) Forge.openScreen(new AfterDuelScreen());
                duel.GameEnd();
                if (!duel.hasCallbackExit()) duel.exitDuelScene();
            } else {
                MatchController.getHostedMatch().continueMatch();
            }
        });
    }

    /** A plain screen, Adventure's background with no header, for the dialogs Forge shows as a duel ends. */
    static final class AfterDuelScreen extends forge.screens.FScreen {
        AfterDuelScreen() {
            super((forge.screens.FScreen.Header) null);
            setSize(Forge.getScreenWidth(), Forge.getScreenHeight());
        }

        @Override protected void doLayout(float startY, float width, float height) { }
    }

}
