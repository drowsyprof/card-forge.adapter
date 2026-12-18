package forgeadapter;

import forge.gamemodes.match.HostedMatch;
import forge.gui.download.GuiDownloadService;
import forge.gui.interfaces.IGuiBase;
import forge.gui.interfaces.IGuiGame;
import forge.item.PaperCard;
import forge.localinstance.skin.FSkinProp;
import forge.localinstance.skin.ISkinImage;
import forge.sound.IAudioClip;
import forge.sound.IAudioMusic;
import forge.util.FSerializableFunction;
import forge.util.ImageFetcher;
import org.jupnp.UpnpServiceConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Forge's platform interface with no windows, sound or images. Anything that would open a
 * dialog takes the default answer.
 *
 * <p>Without a UI thread, Forge's "UI thread" work runs on whatever thread asks for it, which is
 * enough for AI-only games. With one, a single thread plays the part of Swing's event thread:
 * work posted to the UI thread runs there in order, as on the desktop. Games with human seats
 * need this, because Forge's input handling assumes it.
 *
 * <p>Thread names must not start with "Game": Forge treats any such thread as a game thread.
 */
public final class HeadlessGui implements IGuiBase {
    /** Answers Forge's choice dialogs outside a game (Sealed setup, for one). */
    public interface Chooser {
        <T> List<T> getChoices(String message, int min, int max, Collection<T> choices, Collection<T> selected, FSerializableFunction<T, String> display);
        /** Forge's text prompt (SOptionPane.showInputDialog): a cube's id, a name. Null cancels. */
        default String input(String message, String initial, List<String> options, boolean numeric) { return initial; }
        /** Forge's option dialog (SOptionPane.showOptionDialog, and its confirm dialog): the chosen option's index. */
        default int option(String message, List<String> options, int defaultOption) { return defaultOption; }
        /** Forge showing cards (showCardList: a booster's contents, a prize): nothing to answer. */
        default void showCards(String title, String message, List<PaperCard> cards) { }
    }

    private final String assetsDir;
    private volatile Chooser chooser;

    /** Routes Forge's choice dialogs to the given chooser, or back to the defaults with null. */
    public void setChooser(Chooser c) { chooser = c; }
    private final ExecutorService uiThread;
    private volatile Thread uiThreadRef;

    public HeadlessGui(String assetsDir, boolean withUiThread) {
        this.assetsDir = assetsDir.endsWith(File.separator) ? assetsDir : assetsDir + File.separator;
        this.uiThread = withUiThread ? Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Adapter-UI");
            t.setDaemon(true);
            uiThreadRef = t;
            return t;
        }) : null;
    }

    /** Runs work on the UI thread, or inline when there is none. */
    public void post(Runnable r) {
        if (uiThread == null) r.run(); else uiThread.execute(wrap(r));
    }

    private static Runnable wrap(Runnable r) {
        return () -> {
            try { r.run(); } catch (Throwable t) { System.err.println("UI thread task failed:"); t.printStackTrace(); }
        };
    }

    @Override public boolean isRunningOnDesktop() { return true; }
    @Override public boolean isLibgdxPort() { return false; }
    @Override public String getCurrentVersion() { return forge.util.BuildInfo.getVersionString(); }
    @Override public String getUserAgent() { return "ForgeAdapter/0.1 Forge/" + forge.util.BuildInfo.getVersionString(); }
    @Override public void invokeInEdtNow(Runnable runnable) { runnable.run(); }
    @Override public void invokeInEdtLater(Runnable runnable) { post(runnable); }
    @Override public void invokeInEdtAndWait(Runnable proc) {
        if (uiThread == null || isGuiThread()) { proc.run(); return; }
        try { uiThread.submit(proc).get(); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        catch (ExecutionException e) { throw new RuntimeException(e.getCause()); }
    }
    @Override public void runBackgroundTask(String message, Runnable task) {
        if (uiThread == null) task.run(); else new Thread(task, "Adapter-Background").start();
    }
    @Override public boolean isGuiThread() { return uiThread == null || Thread.currentThread() == uiThreadRef; }
    @Override public String getAssetsDir() { return assetsDir; }
    @Override public ImageFetcher getImageFetcher() { return null; }
    @Override public ISkinImage getSkinIcon(FSkinProp skinProp) { return null; }
    @Override public ISkinImage getUnskinnedIcon(String path) { return null; }
    /**
     * The card a picture would be of. Forge asks for card art only for Conquest's region art
     * (ConquestRegion.getArt), which picks the card and face; the host reads them back from this.
     */
    public record CardArt(PaperCard card, boolean backFace) implements ISkinImage { }
    @Override public ISkinImage getCardArt(PaperCard card, boolean backFace) { return card == null ? null : new CardArt(card, backFace); }
    @Override public ISkinImage createLayeredImage(PaperCard card, FSkinProp background, String overlayFilename, float opacity) { return null; }
    @Override public void clearImageCache() { }
    @Override public String encodeSymbols(String str, boolean formatReminderText) { return str; }
    @Override public int getAvatarCount() { return 0; }
    @Override public int getSleevesCount() { return 0; }
    @Override public float getScreenScale() { return 1.0f; }
    @Override public void preventSystemSleep(boolean preventSleep) { }
    @Override public void download(GuiDownloadService service, Consumer<Boolean> callback) { callback.accept(false); }
    @Override public void copyToClipboard(String text) { }
    @Override public void browseToUrl(String url) { }
    @Override public void showCardList(String title, String message, List<PaperCard> list) {
        Chooser c = chooser;
        if (c != null) c.showCards(title, message, list);
    }
    /** Shows each pack of a boxed product in turn (false: don't skip the rest). */
    @Override public boolean showBoxedProduct(String title, String message, List<PaperCard> list) {
        Chooser c = chooser;
        if (c != null) c.showCards(title, message, list);
        return false;
    }
    @Override public void showBugReportDialog(String title, String text, boolean showExitAppBtn) { System.err.println(title + "\n" + text); }
    @Override public void showImageDialog(ISkinImage image, String message, String title) { }
    @Override public int showOptionDialog(String message, String title, FSkinProp icon, List<String> options, int defaultOption) {
        Chooser c = chooser;
        return c != null ? c.option(message, options, defaultOption) : defaultOption;
    }
    @Override public String showInputDialog(String message, String title, FSkinProp icon, String initialInput, List<String> inputOptions, boolean isNumeric) {
        Chooser c = chooser;
        return c != null ? c.input(message, initialInput, inputOptions, isNumeric) : initialInput;
    }
    @Override public String showFileDialog(String title, String defaultDir) { return defaultDir; }
    @Override public File getSaveFile(File defaultFile) { return defaultFile; }
    @Override public <T> List<T> order(String title, String top, int remainingObjectsMin, int remainingObjectsMax, List<T> sourceChoices, List<T> destChoices) { return destChoices; }
    @Override public <T> List<T> getChoices(String message, int min, int max, Collection<T> choices, Collection<T> selected, FSerializableFunction<T, String> display) {
        Chooser c = chooser;
        if (c != null) return c.getChoices(message, min, max, choices, selected, display);
        return selected == null ? new ArrayList<>() : new ArrayList<>(selected);
    }
    @Override public PaperCard chooseCard(String title, String message, List<PaperCard> list) {
        Chooser c = chooser;
        if (c != null && !list.isEmpty()) {
            List<PaperCard> got = c.getChoices(message == null ? title : message, 1, 1, list, null, PaperCard::toString);
            if (got != null && !got.isEmpty()) return got.get(0);
        }
        return list.isEmpty() ? null : list.get(0);
    }
    @Override public boolean isSupportedAudioFormat(File file) { return false; }
    @Override public IAudioClip createAudioClip(String filename) { return null; }
    @Override public IAudioMusic createAudioMusic(String filename) { return null; }
    @Override public void startAltSoundSystem(String filename, boolean isSynchronized) { }
    @Override public void showSpellShop() { }
    @Override public void showBazaar() { }
    /**
     * The GUI Forge gets when it asks for a new one: in a game with no human seat, HostedMatch.startGame
     * asks for one to watch the game with (humanCount == 0, then registerSpectator). The host sets it
     * around its startMatch call; without one there is no window to give, and Forge's call fails.
     */
    private static volatile IGuiGame nextGuiGame;
    public static void setNextGuiGame(IGuiGame gui) { nextGuiGame = gui; }
    @Override public IGuiGame getNewGuiGame() { return nextGuiGame; }
    /**
     * The match Forge last asked for. Forge's own modes start their matches themselves
     * (ConquestController.startBattle asks for one here), and the host needs it to end or continue it.
     */
    private static volatile HostedMatch lastMatch;
    public static HostedMatch lastHostedMatch() { return lastMatch; }
    @Override public HostedMatch hostMatch() { HostedMatch m = new HostedMatch(); lastMatch = m; return m; }
    @Override public UpnpServiceConfiguration getUpnpPlatformService() { return null; }
    @Override public boolean hasNetGame() { return false; }
}
