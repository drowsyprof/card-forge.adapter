package forgeadapter.adventure;

import com.badlogic.gdx.Gdx;
import com.google.gson.JsonObject;
import forge.Forge;
import forge.adventure.data.SettingData;
import forge.adventure.scene.DuelScene;
import forge.adventure.util.Config;
import forge.adventure.world.WorldSave;
import forgeadapter.web.WebHost;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * POST /adventure/save-and-quit, from the main host on this machine (Campaign.closeAdventure): saves
 * the game Adventure has open to the slot it was loaded from, as Adventure's own Save does, then
 * quits Adventure, so the main host can change the save's decks without Adventure undoing it.
 * Refused during a duel, when Adventure can't save. Without a game open it only quits.
 *
 * <p>Depends on Forge 2.0.17 (ef8103c8f1)'s WorldSave (save, filenameToSlot, isSafeFile, header), the setting
 * lastActiveSave that Adventure keeps for the save in play, and DuelScene.
 */
final class SaveAndQuit {
    private SaveAndQuit() { }

    static void attach(WebHost host) {
        host.route("/adventure/save-and-quit", SaveAndQuit::serve);
    }

    private static void serve(ChannelHandlerContext ctx, FullHttpRequest req) {
        boolean local = ctx.channel().remoteAddress() instanceof InetSocketAddress a && a.getAddress().isLoopbackAddress();
        if (!local || !HttpMethod.POST.equals(req.method())) { reply(ctx, HttpResponseStatus.FORBIDDEN, "refused", "Only the app on this computer can close Adventure."); return; }
        CompletableFuture<String[]> done = new CompletableFuture<>();
        Gdx.app.postRunnable(() -> {
            try { done.complete(save()); }
            catch (Throwable t) { done.complete(new String[]{"failed", "Adventure couldn't save: " + t}); }
        });
        String[] result;
        try { result = done.get(60, TimeUnit.SECONDS); }
        catch (Exception e) { result = new String[]{"failed", "Adventure didn't answer."}; }
        if (result != null) { reply(ctx, HttpResponseStatus.CONFLICT, result[0], result[1]); return; }
        reply(ctx, HttpResponseStatus.OK, null, null);
        // Quit once the reply is out. The game is saved already. Forge's own exit (Forge.exit) plays a
        // closing animation first, which never runs while its window is hidden (the client shows
        // Adventure's screen); its device adapter's Gdx.app.exit then relies on every thread being a
        // daemon, and our web host's aren't. So: libGDX's exit, then the process's own if it is
        // still here. Either runs the shutdown hook that takes the open marker away.
        Gdx.app.postRunnable(() -> Gdx.app.exit());
        Thread fallback = new Thread(() -> {
            try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
            System.exit(0);
        }, "Adapter-AdventureQuit");
        fallback.setDaemon(true);
        fallback.start();
    }

    /** Saves the open game on libGDX's thread: null when saved (or nothing to save), else {code, message}. */
    private static String[] save() {
        if (Forge.getCurrentScene() instanceof DuelScene) return new String[]{"adventureBusy", "Adventure is in a duel. Finish it first: Adventure can't save during one."};
        WorldSave current = WorldSave.getCurrentSave();
        if (current == null || current.getWorld() == null || current.getWorld().getData() == null) return null;
        SettingData settings = Config.instance().getSettingData();
        String last = settings.lastActiveSave;
        int slot = last != null && WorldSave.isSafeFile(last) ? WorldSave.filenameToSlot(last) : WorldSave.AUTO_SAVE_SLOT;
        File file = new File(WorldSave.getSaveFile(slot));
        long before = file.lastModified();
        current.save(current.header.name, slot);
        // WorldSave.save shows its own error dialog and returns true either way: check the file.
        if (file.lastModified() == before) return new String[]{"failed", "Adventure didn't save. Its window says why."};
        return null;
    }

    private static void reply(ChannelHandlerContext ctx, HttpResponseStatus status, String code, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", code == null);
        if (code != null) { o.addProperty("code", code); o.addProperty("message", message); }
        byte[] body = o.toString().getBytes(StandardCharsets.UTF_8);
        FullHttpResponse r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(body));
        r.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/json");
        r.headers().set(HttpHeaderNames.CONTENT_LENGTH, body.length);
        r.headers().set(HttpHeaderNames.CACHE_CONTROL, "no-store");
        ctx.writeAndFlush(r).addListener(ChannelFutureListener.CLOSE);
    }
}
