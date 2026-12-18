package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.StaticData;
import forge.card.CardEdition;
import forge.game.GameFormat;
import forge.gui.UiCommand;
import forge.gui.download.GuiDownloadFilteredCardImages;
import forge.gui.interfaces.IButton;
import forge.gui.interfaces.IProgressBar;
import forge.gui.interfaces.ITextField;
import forge.item.PaperCard;
import forge.localinstance.skin.FSkinProp;
import forge.model.FModel;
import forge.localinstance.properties.ForgeConstants;
import forge.util.ImageUtil;
import forge.util.TextUtil;
import org.apache.commons.lang3.StringUtils;

import java.io.File;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Forge's Download Card Images, run by the host for the Options screen. Forge's own screen for it
 * (forge-gui-mobile CardImageBrowserScreen) chooses every set, a format or some sets, counts the
 * cards that have a picture and those that don't, and downloads the missing
 * ones with Forge's GuiDownloadFilteredCardImages. The host does the same with that class: the
 * text fields, progress bar and button Forge's download screen would pass it
 * (GuiDownloadService.initialize) are stand-ins here that report to the page.
 *
 * <p>One run at a time for the whole host. The images go to Forge's own image cache, so any
 * Forge install on this computer has them.
 */
final class ImageDownloads {
    /** The state sent to the page: {@code cardImages}, see adapter-protocol.md. */
    private final Consumer<JsonObject> send;
    private volatile Run run;

    ImageDownloads(Consumer<JsonObject> send) { this.send = send; }

    /** Forge's formats for the chooser, the sets, the counts for a scope and the current run. Slow: counting checks every printing's file. */
    JsonObject status(ImageScope scope) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "cardImages");
        m.add("scope", scope.toJson());
        JsonArray formats = new JsonArray();
        for (GameFormat f : FModel.getFormats().getFilterList()) formats.add(f.getName());
        m.add("formats", formats);
        JsonArray sets = new JsonArray();
        List<CardEdition> eds = new ArrayList<>();
        for (CardEdition e : StaticData.instance().getEditions()) if (e.getType() != CardEdition.Type.CUSTOM_SET) eds.add(e);
        eds.sort(Comparator.comparing(CardEdition::getDate).reversed());
        for (CardEdition e : eds) {
            JsonObject s = new JsonObject();
            s.addProperty("code", e.getCode());
            s.addProperty("name", e.getName());
            s.addProperty("kind", e.getType().name());
            s.addProperty("year", e.getDate() == null ? null : 1900 + e.getDate().getYear());
            sets.add(s);
        }
        m.add("sets", sets);
        m.add("counts", counts(filter(scope)));
        Run r = run;
        if (r != null) m.add("run", r.toJson());
        return m;
    }

    /**
     * Every printing in the scope, with or without a picture. A printing has one when the file
     * Forge's job would download it to is there, as ".full.jpg" or ".fullborder.jpg"
     * (GuiDownloadFilteredCardImages.addIfMissing), so "missing" is what a run will fetch. Forge's
     * own screen counts with PaperCard.hasImage instead, which takes an art crop for a picture
     * and keeps its answer for the session.
     */
    private static JsonObject counts(Predicate<PaperCard> filter) {
        int total = 0, downloaded = 0;
        for (PaperCard c : allCards()) {
            if (!filter.test(c)) continue;
            if (StringUtils.isBlank(c.getEdition()) || CardEdition.UNKNOWN_CODE.equals(c.getEdition())) continue;
            total++;
            if (hasPicture(c)) downloaded++;
        }
        JsonObject o = new JsonObject();
        o.addProperty("total", total);
        o.addProperty("downloaded", downloaded);
        o.addProperty("missing", total - downloaded);
        return o;
    }

    private static boolean hasPicture(PaperCard c) {
        String key = ImageUtil.getImageKey(c, "", true);
        if (key == null) return true; // nothing Forge's job could download
        String fullborder = TextUtil.fastReplace(key, ".full", ".fullborder") + (key.contains(".full") ? "" : ".fullborder");
        return new File(ForgeConstants.CACHE_CARD_PICS_DIR, key + ".jpg").exists()
            || new File(ForgeConstants.CACHE_CARD_PICS_DIR, fullborder + ".jpg").exists();
    }

    private static Iterable<PaperCard> allCards() {
        List<PaperCard> all = new ArrayList<>(FModel.getMagicDb().getCommonCards().getAllCards());
        all.addAll(FModel.getMagicDb().getVariantCards().getAllCards());
        return all;
    }

    /** The cards in a scope, as Forge's screen filters them (CardImageBrowserScreen.buildCurrentFilter, MultiSetSelect). */
    static Predicate<PaperCard> filter(ImageScope scope) {
        return switch (scope.kind()) {
            case "format" -> {
                for (GameFormat f : FModel.getFormats().getFilterList()) {
                    if (f.getName().equalsIgnoreCase(scope.format())) yield f.getFilterRules();
                }
                throw new IllegalArgumentException("Forge has no format called " + scope.format() + ".");
            }
            case "sets" -> {
                for (String code : scope.sets()) {
                    if (StaticData.instance().getEditions().get(code) == null) throw new IllegalArgumentException("Forge has no set " + code + ".");
                }
                yield new GameFormat(null, new HashSet<>(scope.sets()), null).getFilterPrinted();
            }
            default -> c -> true;
        };
    }

    /** Starts a run for the scope. Throws IllegalStateException when one is running. */
    synchronized void start(ImageScope scope) {
        Run r = run;
        if (r != null && r.running()) throw new IllegalStateException("Card images are already downloading.");
        Predicate<PaperCard> f = filter(scope);
        run = new Run(scope, f);
        Thread t = new Thread(run, "Adapter-ImageDownload");
        t.setDaemon(true);
        t.start();
    }

    void cancel() {
        Run r = run;
        if (r != null) r.cancel();
    }

    /** Sends the current run's state now. */
    private void report(Run r) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "cardImages");
        m.add("scope", r.scope.toJson());
        m.add("run", r.toJson());
        send.accept(m);
    }

    /**
     * One run of Forge's job. Forge's download screen passes the job a progress bar, a start
     * button and proxy fields; the run passes these, which keep what the job sets for the page.
     * The job finds the missing images on a background thread and then enables the button; the
     * run then calls the job's run() itself, so it knows when it ends.
     */
    private final class Run implements Runnable {
        final ImageScope scope;
        final GuiDownloadFilteredCardImages job;
        volatile String state = "preparing"; // preparing, downloading, done, cancelled, failed
        volatile int done, total;
        volatile String status = "";
        private volatile long lastSent;
        private final CountDownLatch ready = new CountDownLatch(1);

        Run(ImageScope scope, Predicate<PaperCard> filter) {
            this.scope = scope;
            this.job = new GuiDownloadFilteredCardImages(filter);
        }

        boolean running() { return state.equals("preparing") || state.equals("downloading"); }

        void cancel() {
            job.setCancel(true);
            if (running()) { state = "cancelled"; report(this); }
            ready.countDown();
        }

        @Override public void run() {
            try {
                report(this);
                job.initialize(new Field(), new Field(), new Bar(), new Button(), () -> { }, null, null);
                // Finding the missing images can sync Scryfall's card data first: minutes, the first time.
                if (!ready.await(30, TimeUnit.MINUTES)) { state = "failed"; status = "Timed out looking for missing images."; report(this); return; }
                if (!state.equals("preparing")) return; // cancelled
                if (total == 0) { state = "done"; report(this); return; }
                state = "downloading";
                report(this);
                job.run();
                if (!state.equals("cancelled")) state = "done";
                report(this);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                state = "failed";
                status = String.valueOf(e.getMessage());
                report(this);
            }
        }

        /** Reports progress at most four times a second. */
        private void progressed() {
            long now = System.currentTimeMillis();
            if (now - lastSent < 250) return;
            lastSent = now;
            report(this);
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("state", state);
            o.addProperty("done", done);
            o.addProperty("total", total);
            // Forge's own progress line, shown as it is; the page doesn't read anything from it.
            o.addProperty("status", status);
            o.add("scope", scope.toJson());
            return o;
        }

        private final class Bar implements IProgressBar {
            private int max;
            @Override public void setDescription(String s) { status = s == null ? "" : s; progressed(); }
            @Override public void setValue(int v) { done = v; progressed(); }
            @Override public void reset() { done = 0; }
            @Override public void setShowETA(boolean b) { }
            @Override public void setShowCount(boolean b) { }
            @Override public void setPercentMode(boolean b) { }
            @Override public int getMaximum() { return max; }
            @Override public void setMaximum(int m) { max = m; total = m; }
        }

        /** The job enables its button when it has its list of missing images (or none). */
        private final class Button implements IButton {
            private String text = "";
            @Override public boolean isSelected() { return false; }
            @Override public void setSelected(boolean b) { }
            @Override public boolean requestFocusInWindow() { return false; }
            @Override public void setCommand(UiCommand c) { }
            @Override public void setImage(FSkinProp p) { }
            @Override public void setTextColor(int r, int g, int b) { }
            @Override public String getText() { return text; }
            @Override public void setText(String t) { text = t; }
            @Override public boolean isEnabled() { return true; }
            @Override public void setEnabled(boolean b) { if (b) ready.countDown(); }
            @Override public boolean isVisible() { return true; }
            @Override public void setVisible(boolean b) { }
            @Override public String getToolTipText() { return null; }
            @Override public void setToolTipText(String s) { }
        }

        /** The proxy fields: empty, so no proxy, as Forge's screen starts. */
        private static final class Field implements ITextField {
            @Override public boolean requestFocusInWindow() { return false; }
            @Override public String getText() { return ""; }
            @Override public void setText(String t) { }
            @Override public boolean isEnabled() { return true; }
            @Override public void setEnabled(boolean b) { }
            @Override public boolean isVisible() { return true; }
            @Override public void setVisible(boolean b) { }
            @Override public String getToolTipText() { return null; }
            @Override public void setToolTipText(String s) { }
        }
    }
}
