package forgeadapter;

import forge.gui.GuiBase;
import forge.localinstance.properties.ForgeConstants;
import forge.model.FModel;

import java.nio.file.Files;
import java.nio.file.Path;

/** Starts Forge once per process, headless, on Forge's own data and cache folders (see AppDirs). */
public final class ForgeRuntime {
    private static AppDirs dirs;
    private static HeadlessGui gui;

    private ForgeRuntime() { }

    /**
     * @param forgeRes Forge's res folder. In development this is vendor/forge/forge-gui/res.
     */
    public static synchronized AppDirs start(Path forgeRes) throws Exception {
        return start(forgeRes, false);
    }

    /**
     * @param withUiThread true for games with human seats; see {@link HeadlessGui}.
     */
    public static synchronized AppDirs start(Path forgeRes, boolean withUiThread) throws Exception {
        if (dirs != null) return dirs;
        if (!Files.isDirectory(forgeRes.resolve("cardsfolder"))) {
            throw new IllegalArgumentException("Not a Forge res folder: " + forgeRes);
        }
        System.setProperty("java.awt.headless", "true");
        AppDirs d = AppDirs.forProcess();
        d.prepare(forgeRes);
        // Must be set before anything touches ForgeConstants, which reads the assets folder once.
        gui = new HeadlessGui(d.assets.toString(), withUiThread);
        GuiBase.setInterface(gui);
        // Forge's desktop app also starts Sentry crash reporting here. We don't.
        gui.invokeInEdtAndWait(() -> FModel.initialize(null, null));
        System.out.println("Forge folders: " + ForgeConstants.USER_DIR + " and " + ForgeConstants.CACHE_DIR);
        dirs = d;
        return d;
    }

    public static HeadlessGui gui() { return gui; }

    /**
     * Forge's res folder: the ready install folder's (FORGE_ADAPTER_FORGE_INSTALL), else FORGE_RES, else
     * the vendor checkout relative to the working folder.
     */
    public static Path defaultRes() {
        Path install = AppDirs.readyInstall();
        if (install != null) return install.resolve("res");
        String env = System.getenv("FORGE_RES");
        if (env != null) return Path.of(env);
        Path p = Path.of("").toAbsolutePath();
        while (p != null) {
            Path candidate = p.resolve("vendor/forge/forge-gui/res");
            if (Files.isDirectory(candidate)) return candidate;
            p = p.getParent();
        }
        throw new IllegalStateException("Forge res folder not found. Run scripts/build-forge.mjs or set FORGE_RES.");
    }
}
