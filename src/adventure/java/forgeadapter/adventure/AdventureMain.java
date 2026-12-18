package forgeadapter.adventure;

import forge.gui.GuiBase;
import forgeadapter.AppDirs;
import forgeadapter.ForgeRuntime;
import forgeadapter.web.WebHost;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Runs Forge's Adventure mode in its own window, with a web host in the same process that plays its
 * duels in the browser ({@link DuelBridge}), and can show Adventure's screen there too ({@link ScreenStream}). Start it with scripts/adventure.mjs, which builds the
 * patched DuelScene and runs this from the app's Forge assets folder: Forge's desktop launcher
 * looks for its res folder in the working folder.
 */
public final class AdventureMain {
    private AdventureMain() { }

    public static void main(String[] args) throws Exception {
        // Our install folder (FORGE_ADAPTER_FORGE_INSTALL, or FORGE_ADAPTER_ASSETS_DIR set by the script), with its res/.
        // Forge's launcher finds res/ in the working folder; Forge's data and saves are its own.
        AppDirs dirs = AppDirs.forProcess();
        dirs.prepare(ForgeRuntime.defaultRes());
        Path cwd = Path.of("").toAbsolutePath().normalize();
        if (!cwd.equals(dirs.assets.toAbsolutePath().normalize()) || !Files.isDirectory(cwd.resolve("res"))) {
            throw new IllegalStateException("Run from " + dirs.assets + ", not " + cwd + ". Use scripts/adventure.mjs.");
        }

        Thread waiter = new Thread(AdventureMain::startHostWhenForgeIsUp, "Adapter-AdventureHost");
        waiter.setDaemon(true);
        waiter.start();

        // Forge's own desktop launcher for its libGDX app. Doesn't return until the window closes.
        forge.app.Main.main(args);
        // Forge's Exit (Forge.exit, then its desktop adapter's Gdx.app.exit) ends libGDX's loop and
        // leaves the process to stop once only daemon threads are left. The adapter's threads aren't
        // daemons, so the process would stay, and an app that waits for this process to stop would
        // keep showing Adventure. Depends on Forge 2.0.17 (ef8103c8f1)'s forge.app.Main
        // returning when libGDX's loop ends. Runs the shutdown hooks (the open marker, a restart's).
        System.exit(0);
    }

    /**
     * The host serves the client, and Adventure's screen ({@link ScreenStream}), as soon as libGDX
     * is up. Duels need Forge loaded: Forge.isMobileAdventureMode turns true when the player opens
     * Adventure (Forge.openAdventure), which is after loading. Don't poll FModel.getMagicDb(): it
     * loads the card database on first call, ahead of Forge.
     */
    private static void markOpen() {
        int port;
        try { port = Integer.parseInt(System.getenv().getOrDefault("PORT", "0").trim()); } catch (NumberFormatException e) { port = 0; }
        forgeadapter.campaign.AdventureOpen.mark(java.nio.file.Path.of(forge.localinstance.properties.ForgeConstants.USER_ADVENTURE_DIR), port);
    }

    private static void startHostWhenForgeIsUp() {
        try {
            while (GuiBase.getInterface() == null || com.badlogic.gdx.Gdx.app == null) Thread.sleep(100);
            // While Adventure runs, the main host doesn't write its saves (Campaign): Adventure would undo the change.
            // Its web host's port goes in the marker: the main host asks there to save and quit (SaveAndQuit).
            // Only now: ForgeConstants can't be read before Forge's GUI is set, and fails for good if it is.
            markOpen();
            WebHost host = WebHost.embedded();
            ScreenStream.attach(host);
            DuelArt.attach(host);
            SaveAndQuit.attach(host);
            while (!forge.Forge.isMobileAdventureMode) Thread.sleep(250);
            GuiBase.getInterface().invokeInEdtLater(WebHost::setPreferences);
            DuelBridge.install(host);
        } catch (Throwable t) {
            System.err.println("The web host did not start; duels stay in the Adventure window.");
            t.printStackTrace();
        }
    }
}
