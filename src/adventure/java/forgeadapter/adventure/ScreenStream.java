package forgeadapter.adventure;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.utils.BufferUtils;
import forgeadapter.screen.Frames;
import forgeadapter.screen.IdlePacing;
import forgeadapter.screen.ScreenInput;
import forgeadapter.web.WebHost;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.handler.codec.http.DefaultHttpContent;
import io.netty.handler.codec.http.DefaultHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.lwjgl.glfw.GLFWCharCallback;
import org.lwjgl.glfw.GLFWCursorPosCallback;
import org.lwjgl.glfw.GLFWKeyCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import org.lwjgl.glfw.GLFWScrollCallback;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shows Adventure's screen in the client instead of Forge's window. Set FORGE_ADAPTER_ADVENTURE_SCREEN=client
 * (an app's launcher does): Forge's window stays hidden, Forge draws into an offscreen framebuffer, and
 * the host serves the frames as an MJPEG stream at /adventure/screen. The client's mouse and keys
 * come back as adventureInput messages and go into libGDX through its own GLFW callbacks, so Forge
 * sees them as it would from its window, polled key state included.
 *
 * <p>Depends on libGDX 1.14 internals (Forge 2.0.17 (ef8103c8f1) pins it):
 * <ul>
 * <li>GLFrameBuffer.defaultFramebufferHandle, which FrameBuffer.end() binds. We set it to ours, so
 *     Forge's own framebuffers return to ours. Forge casts Gdx.app.getApplicationListener() to
 *     Forge, so its listener can't be wrapped.</li>
 * <li>Lwjgl3Application's loop taking its frame rate from the first window's configuration each
 *     pass, which Gdx.graphics.setForegroundFPS sets (see Pacing below).</li>
 * <li>DefaultLwjgl3Input's private callback fields (keyCallback, charCallback, scrollCallback,
 *     cursorPosCallback, mouseButtonCallback).</li>
 * <li>Lwjgl3Application running posted runnables after each window has rendered, before the next
 *     frame: that is where a frame is read.</li>
 * </ul>
 */
public final class ScreenStream {
    private ScreenStream() { }

    /** Set by an app's launcher: Forge's window stays hidden and the client shows the screen. */
    public static final boolean IN_CLIENT = "client".equals(System.getenv("FORGE_ADAPTER_ADVENTURE_SCREEN"));
    /*
     * Pacing. libGDX's loop draws, then waits for the next frame (foregroundFPS), or sleeps
     * 1000/idleFPS ms when nothing needed drawing; work posted to it (Gdx.app.postRunnable) runs
     * once per pass. That loop is Forge's UI thread, and Forge sends a duel's prompts, choices and
     * input through it (FThreads, WaitRunnable, InputProxy), thousands of hops a game, each
     * waiting for the next pass. A visible window waits for vsync; a hidden one doesn't wait at all.
     *
     * Watched: the loop runs at LOOP_FPS and the stream sends every other frame.
     * Not watched (a duel is on, or the page is hidden): no frame cap and continuous rendering off,
     * so Forge draws only when work arrives and the loop sleeps IDLE_MS between passes.
     */
    static final int LOOP_FPS = 60;
    static final int STREAM_FPS = 30;
    private static final int IDLE_FPS = 500;
    private static final long FRAME_NANOS = 1_000_000_000L / STREAM_FPS - 4_000_000L;
    private static final int MAX_WIDTH = 1600;
    /** Whether someone watches; read by the thread that keeps Forge from drawing when not. */
    private static volatile boolean watched;
    /** Whether Forge had continuous rendering on when we turned it off, to give it back. */
    private static volatile boolean forgeContinuous = true;

    private static final Set<Channel> viewers = ConcurrentHashMap.newKeySet();
    private static final ExecutorService encoder = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Adapter-ScreenEncoder");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicBoolean encoding = new AtomicBoolean();
    private static volatile byte[] lastPart;
    // GL thread only.
    private static Offscreen fbo;
    /** The frame scaled to at most MAX_WIDTH, which is what gets read back. */
    private static Offscreen small;
    private static SpriteBatch batch;
    private static ByteBuffer pixels;
    private static long lastFrame;
    /** True while frame() runs after every frame, which is only while someone watches. */
    private static boolean looping;

    /** Called from Forge's patched GameLauncher before it opens the window. */
    public static void configure(Lwjgl3ApplicationConfiguration config) {
        if (!IN_CLIENT) return;
        config.setInitialVisible(false);
        config.setForegroundFPS(LOOP_FPS);
        config.setIdleFPS(IDLE_FPS);
    }

    /** Serves the screen and takes input through the host. Call once Gdx.app exists. */
    public static void attach(WebHost host) {
        if (!IN_CLIENT) return;
        host.offerAdventureScreen();
        host.route("/adventure/screen", (ctx, req) -> watch(ctx.channel()));
        host.onMessage("adventureInput", m -> Gdx.app.postRunnable(() -> apply(m)));
        Gdx.app.postRunnable(ScreenStream::frame);
        Thread idler = new Thread(ScreenStream::keepIdle, "Adapter-ScreenIdle");
        idler.setDaemon(true);
        idler.start();
    }

    /**
     * While no one watches, keeps Forge's continuous rendering off. Forge turns it on and off itself
     * (Forge.startContinuousRendering), so this checks rather than setting it once. It starts before
     * libGDX has its graphics, and keeps going if a check fails: without it the hidden window draws flat out.
     */
    private static void keepIdle() {
        for (;;) {
            try {
                Thread.sleep(50);
                Graphics g = Gdx.graphics;
                if (IdlePacing.turnOff(watched, g == null ? null : g.isContinuousRendering())) {
                    forgeContinuous = true;
                    g.setContinuousRendering(false);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
        }
    }

    /** Switches the loop between watched and not. GL thread. */
    private static void pace(boolean watching) {
        watched = watching;
        Gdx.graphics.setForegroundFPS(watching ? LOOP_FPS : 0);
        if (watching) {
            Gdx.graphics.setContinuousRendering(forgeContinuous);
        } else {
            forgeContinuous = Gdx.graphics.isContinuousRendering();
            Gdx.graphics.setContinuousRendering(false);
        }
    }

    // ---------- Frames (GL thread) ----------

    /**
     * Runs after each frame Forge drew while someone watches, and posts itself for the next one (a
     * posted runnable makes libGDX draw again). With no one watching it stops and switches the loop
     * to waiting for work. Duels play in the client, so Adventure isn't watched during one.
     */
    private static void frame() {
        try {
            int w = Gdx.graphics.getBackBufferWidth(), h = Gdx.graphics.getBackBufferHeight();
            if (w > 0 && h > 0) {
                if (fbo == null || fbo.getWidth() != w || fbo.getHeight() != h) rebuild(w, h);
                else capture(w, h);
            }
        } catch (Throwable t) {
            System.err.println("Adventure screen: a frame failed.");
            t.printStackTrace();
        }
        boolean was = looping;
        looping = !viewers.isEmpty();
        if (looping) Gdx.app.postRunnable(ScreenStream::frame);
        else if (was || watched || Gdx.graphics.isContinuousRendering()) pace(false);
    }

    /** Starts frame() again for a new viewer. GL thread. */
    private static void resume() {
        if (looping) return;
        looping = true;
        pace(true);
        frame();
    }

    /** A framebuffer the size of the window's, left bound for Forge to draw into. */
    private static void rebuild(int w, int h) {
        Offscreen.redirect(null);
        if (fbo != null) fbo.dispose();
        if (small != null) small.dispose();
        fbo = new Offscreen(w, h, true);
        // Linear filtering, so halving a Retina frame averages its pixels.
        fbo.getColorBufferTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        int step = Frames.step(w, MAX_WIDTH);
        small = new Offscreen(w / step, h / step, false);
        if (batch == null) batch = new SpriteBatch(1);
        fbo.bind();
        Offscreen.redirect(fbo);
        Gdx.gl.glViewport(0, 0, w, h);
    }

    private static void capture(int w, int h) {
        long now = System.nanoTime();
        if (viewers.isEmpty() || now - lastFrame < FRAME_NANOS || !encoding.compareAndSet(false, true)) return;
        lastFrame = now;
        int sw = small.getWidth(), sh = small.getHeight();
        if (pixels == null || pixels.capacity() != sw * sh * 4) pixels = BufferUtils.newByteBuffer(sw * sh * 4);
        pixels.clear();
        // Scale on the GPU and read back only the small frame. The framebuffer's texture is
        // upside down to a SpriteBatch, hence flipY.
        small.begin();
        batch.getProjectionMatrix().setToOrtho2D(0, 0, sw, sh);
        batch.disableBlending();
        batch.begin();
        batch.draw(fbo.getColorBufferTexture(), 0, 0, sw, sh, 0, 0, w, h, false, true);
        batch.end();
        Gdx.gl.glPixelStorei(GL20.GL_PACK_ALIGNMENT, 1);
        Gdx.gl.glReadPixels(0, 0, sw, sh, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, pixels);
        small.end(); // binds fbo again: it is the default framebuffer now
        ByteBuffer px = pixels;
        // The GL thread reads into px again only once this has finished with it (encoding).
        encoder.execute(() -> {
            try {
                byte[] part = Frames.part(Frames.jpeg(Frames.image(px, sw, sh, 1), 0.85f));
                lastPart = part;
                for (Channel c : viewers) send(c, part);
            } catch (Throwable t) {
                System.err.println("Adventure screen: a frame didn't encode.");
                t.printStackTrace();
            } finally {
                encoding.set(false);
            }
        });
    }

    // ---------- The stream (Netty threads) ----------

    private static void watch(Channel c) {
        DefaultHttpResponse r = new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK);
        r.headers().set(HttpHeaderNames.CONTENT_TYPE, Frames.CONTENT_TYPE);
        r.headers().set(HttpHeaderNames.CACHE_CONTROL, "no-store");
        r.headers().set(HttpHeaderNames.CONNECTION, "close");
        c.writeAndFlush(r);
        // A viewer that goes away resets the connection; that's the end of its stream, not an error.
        c.pipeline().addLast(new io.netty.channel.ChannelInboundHandlerAdapter() {
            @Override public void exceptionCaught(io.netty.channel.ChannelHandlerContext ctx, Throwable cause) { ctx.close(); }
        });
        viewers.add(c);
        c.closeFuture().addListener(f -> viewers.remove(c));
        Gdx.app.postRunnable(ScreenStream::resume);
        byte[] last = lastPart;
        if (last != null) send(c, last);
    }

    /** Sends a frame, or skips it for a viewer still taking the last one. */
    private static void send(Channel c, byte[] part) {
        if (!c.isActive()) { viewers.remove(c); return; }
        if (c.isWritable()) c.writeAndFlush(new DefaultHttpContent(Unpooled.wrappedBuffer(part)));
    }

    // ---------- Input (GL thread) ----------

    private static void apply(com.google.gson.JsonObject m) {
        Lwjgl3Graphics g = (Lwjgl3Graphics) Gdx.graphics;
        long window = g.getWindow().getWindowHandle();
        for (ScreenInput.Call call : ScreenInput.calls(m, g.getLogicalWidth(), g.getLogicalHeight())) {
            switch (call.kind()) {
                case CURSOR -> Callbacks.<GLFWCursorPosCallback>get("cursorPosCallback").invoke(window, call.x(), call.y());
                case BUTTON -> Callbacks.<GLFWMouseButtonCallback>get("mouseButtonCallback").invoke(window, call.a(), call.b(), call.c());
                case SCROLL -> Callbacks.<GLFWScrollCallback>get("scrollCallback").invoke(window, call.x(), call.y());
                case KEY -> Callbacks.<GLFWKeyCallback>get("keyCallback").invoke(window, call.a(), 0, call.b(), call.c());
                case CHAR -> Callbacks.<GLFWCharCallback>get("charCallback").invoke(window, call.a());
                case FOCUS -> forge.Forge.setWindowFocus(call.a() == 1);
            }
        }
    }

    /** DefaultLwjgl3Input's GLFW callbacks, read from its private fields. */
    private static final class Callbacks {
        @SuppressWarnings("unchecked")
        static <T> T get(String name) {
            try {
                for (Class<?> c = Gdx.input.getClass(); c != null; c = c.getSuperclass()) {
                    try {
                        Field f = c.getDeclaredField(name);
                        f.setAccessible(true);
                        return (T) f.get(Gdx.input);
                    } catch (NoSuchFieldException e) { /* try the superclass */ }
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            throw new IllegalStateException("libGDX's input has no field " + name + "; see ScreenStream's notes.");
        }
    }

    /** Our framebuffer, and the static default handle FrameBuffer.end() returns to. */
    private static final class Offscreen extends FrameBuffer {
        private static Integer original;

        Offscreen(int w, int h, boolean depth) { super(Pixmap.Format.RGBA8888, w, h, depth); }

        /** Makes FrameBuffer.end() bind fbo, or the window's own framebuffer again for null. */
        static void redirect(Offscreen fbo) {
            if (original == null) original = defaultFramebufferHandle;
            defaultFramebufferHandle = fbo == null ? original : fbo.getFramebufferHandle();
        }
    }
}
