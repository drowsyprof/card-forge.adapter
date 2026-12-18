package forgeadapter.adventure;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.TextureData;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.FileTextureData;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.utils.BufferUtils;
import forge.adventure.util.AdventureBackgroundResolver;
import forge.assets.FSkin;
import forge.assets.FSkinTexture;
import forgeadapter.screen.Frames;
import forgeadapter.web.DuelPictureUrls;
import forgeadapter.web.MatchArt;
import forgeadapter.web.WebHost;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The pictures Forge's match screen shows in an Adventure duel, for the client's match screen: the
 * battle backdrop (AdventureBackgroundResolver, as Forge's MatchScreen.getBG picks it) and the
 * portraits DuelScene puts in FSkin's avatar table (key 90000 for the player, 90001 and up for
 * enemies). Taken when the duel starts and served at /adventure/art; MatchArt puts the URLs in the
 * game state.
 *
 * <p>Depends on FSkinTexture's private fields adventureBackgroundFile and texture (Forge 2.0.17 (ef8103c8f1)).
 */
final class DuelArt {
    private DuelArt() { }

    /** DuelScene's avatar keys: playerAvatarKey and enemyAvatarKey + i. */
    private static final int FIRST_KEY = 90000, LAST_KEY = 90010;

    private record Picture(String type, CompletableFuture<byte[]> bytes) { }

    private static final Map<String, Picture> pictures = new ConcurrentHashMap<>();
    private static int duel;
    private static final DuelPictureUrls urls = DuelPictureUrls.forThisRun();

    static void attach(WebHost host) {
        host.route("/adventure/art", DuelArt::serve);
    }

    /**
     * Takes the pictures for the duel DuelScene is starting. Runs on Forge's UI thread from
     * DuelBridge.seat, before the match starts; drawing waits until after the frame.
     */
    static void take() {
        pictures.clear();
        int n = ++duel;
        String background = null;
        Map<Integer, String> avatars = new HashMap<>();
        try {
            FSkinTexture bg = AdventureBackgroundResolver.getBattleBackground();
            FileHandle file = backgroundFile(bg);
            if (file != null) {
                String type = file.extension().toLowerCase(Locale.ROOT).equals("png") ? "image/png" : "image/jpeg";
                background = put("background", n, type, CompletableFuture.completedFuture(file.readBytes()));
            }
        } catch (Throwable t) {
            System.err.println("Adventure: no battle backdrop for the client.");
            t.printStackTrace();
        }
        for (int key = FIRST_KEY; key <= LAST_KEY; key++) {
            TextureRegion region = FSkin.getAvatars().get(key);
            if (region == null) continue;
            CompletableFuture<byte[]> png = new CompletableFuture<>();
            Gdx.app.postRunnable(() -> {
                try { png.complete(png(region)); }
                catch (Throwable t) { png.completeExceptionally(t); }
            });
            avatars.put(key, put("avatar-" + key, n, "image/png", png));
        }
        MatchArt.set(background, avatars);
    }

    private static String put(String name, int n, String type, CompletableFuture<byte[]> bytes) {
        pictures.put(name, new Picture(type, bytes));
        // Unique to this duel of this run, so a browser never shows another duel's cached picture.
        return urls.url(n, name);
    }

    /** The image file of the backdrop FSkinTexture chose: a random Adventure background, or its own. */
    private static FileHandle backgroundFile(FSkinTexture bg) throws ReflectiveOperationException {
        FileHandle chosen = (FileHandle) field(bg, "adventureBackgroundFile");
        if (chosen != null) return chosen;
        bg.load();
        Texture t = (Texture) field(bg, "texture");
        TextureData data = t == null ? null : t.getTextureData();
        return data instanceof FileTextureData f ? f.getFileHandle() : null;
    }

    private static Object field(Object o, String name) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    /** A texture region drawn to PNG at its own size. GL thread, outside Forge's drawing. */
    private static byte[] png(TextureRegion region) throws java.io.IOException {
        int w = Math.abs(region.getRegionWidth()), h = Math.abs(region.getRegionHeight());
        FrameBuffer fb = new FrameBuffer(Pixmap.Format.RGBA8888, w, h, false);
        SpriteBatch batch = new SpriteBatch(1);
        ByteBuffer px = BufferUtils.newByteBuffer(w * h * 4);
        try {
            fb.begin();
            Gdx.gl.glClearColor(0, 0, 0, 0);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            batch.getProjectionMatrix().setToOrtho2D(0, 0, w, h);
            batch.disableBlending();
            batch.begin();
            batch.draw(region, 0, 0, w, h);
            batch.end();
            Gdx.gl.glPixelStorei(GL20.GL_PACK_ALIGNMENT, 1);
            Gdx.gl.glReadPixels(0, 0, w, h, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, px);
            fb.end(); // binds the default framebuffer, which ScreenStream may have redirected to its own
        } finally {
            batch.dispose();
            fb.dispose();
        }
        return Frames.png(Frames.imageWithAlpha(px, w, h));
    }

    private static void serve(ChannelHandlerContext ctx, FullHttpRequest req) {
        List<String> names = new QueryStringDecoder(req.uri()).parameters().getOrDefault("name", List.of(""));
        Picture p = pictures.get(names.get(0));
        if (p == null) { respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0]); return; }
        p.bytes().whenComplete((bytes, err) -> {
            if (err != null) respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0]);
            else respond(ctx, HttpResponseStatus.OK, p.type(), bytes);
        });
    }

    private static void respond(ChannelHandlerContext ctx, HttpResponseStatus status, String type, byte[] body) {
        FullHttpResponse r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(body));
        r.headers().set(HttpHeaderNames.CONTENT_TYPE, type);
        r.headers().set(HttpHeaderNames.CONTENT_LENGTH, body.length);
        // A URL names one duel's picture, so it never changes.
        r.headers().set(HttpHeaderNames.CACHE_CONTROL, status == HttpResponseStatus.OK ? "public, max-age=86400" : "no-store");
        ctx.writeAndFlush(r).addListener(ChannelFutureListener.CLOSE);
    }
}
