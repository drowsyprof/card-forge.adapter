package forgeadapter.web;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;

/**
 * The host's HTTP and WebSocket server (Netty): card images at /img, the routes the host and other
 * front ends add, and the socket at /ws, whose messages go
 * to the host.
 *
 * <p>Adapter: the host's transport (docs/adapter-protocol.md). Pages reach it through the app.
 */
final class HttpServer {
    private final Host host;

    HttpServer(Host host) {
        this.host = host;
        // Adventure's battle backdrops, for our games' "background" (Backdrop).
        routes.put("/backdrop", (ctx, req) -> {
            String name = new io.netty.handler.codec.http.QueryStringDecoder(req.uri()).parameters().getOrDefault("name", List.of("")).get(0);
            Path f = Backdrop.file(Path.of(forge.localinstance.properties.ForgeConstants.DEFAULT_SKINS_DIR), name);
            try {
                if (f == null || !java.nio.file.Files.isRegularFile(f)) { respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0], "no-store"); return; }
                respond(ctx, HttpResponseStatus.OK, "image/jpeg", java.nio.file.Files.readAllBytes(f), "public, max-age=86400");
            } catch (java.io.IOException e) {
                respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0], "no-store");
            }
        });
        // Forge's player avatars, as people's portraits (Portraits): one 100 by 100 PNG by index.
        routes.put("/portrait", (ctx, req) -> {
            String i = new io.netty.handler.codec.http.QueryStringDecoder(req.uri()).parameters().getOrDefault("i", List.of("")).get(0);
            try {
                byte[] png = i.matches("\\d{1,4}") ? host.portraits().png(Integer.parseInt(i)) : null;
                if (png == null) { respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0], "no-store"); return; }
                respond(ctx, HttpResponseStatus.OK, "image/png", png, "public, max-age=86400");
            } catch (java.io.IOException e) {
                respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0], "no-store");
            }
        });
        // Adventure's music, for our games' "music" (Music).
        routes.put("/music", (ctx, req) -> {
            String name = new io.netty.handler.codec.http.QueryStringDecoder(req.uri()).parameters().getOrDefault("name", List.of("")).get(0);
            Path f = Music.file(Path.of(forge.localinstance.properties.ForgeConstants.ADVENTURE_COMMON_MUSIC_DIR), name);
            try {
                if (f == null || !java.nio.file.Files.isRegularFile(f)) { respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0], "no-store"); return; }
                respond(ctx, HttpResponseStatus.OK, "audio/mpeg", java.nio.file.Files.readAllBytes(f), "public, max-age=86400");
            } catch (java.io.IOException e) {
                respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain", new byte[0], "no-store");
            }
        });
    }

    CardImages images;
    /** Extra HTTP paths and socket messages another front end adds (Adventure's screen). */
    final java.util.Map<String, java.util.function.BiConsumer<ChannelHandlerContext, FullHttpRequest>> routes = new java.util.concurrent.ConcurrentHashMap<>();
    NioEventLoopGroup serverBoss, serverWorkers;
    /** The routes a guest may fetch: the table's pictures. */
    /** The handlers for each connection: HTTP, then the WebSocket at /ws. */
    ChannelInitializer<SocketChannel> pipeline() {
        return new ChannelInitializer<SocketChannel>() {
            @Override protected void initChannel(SocketChannel sc) {
                sc.pipeline().addLast(new HttpServerCodec(), new CloseAfterResponse(), new HttpObjectAggregator(1 << 20),
                    new WebSocketServerProtocolHandler("/ws", null, false, 1 << 20),
                    new HttpPage(), new SocketHandler());
            }
        };
    }
    /**
     * Says `Connection: close` on every HTTP response but the WebSocket's upgrade. The host closes each
     * connection after its response (respond); without the header a keep-alive client, such as an app's
     * proxy, sends its next request on a socket that is closing, and gets a hang-up or no answer.
     */
    static final class CloseAfterResponse extends io.netty.channel.ChannelOutboundHandlerAdapter {
        @Override public void write(ChannelHandlerContext ctx, Object msg, io.netty.channel.ChannelPromise promise) throws Exception {
            if (msg instanceof io.netty.handler.codec.http.HttpResponse r && r.status().code() != 101) {
                r.headers().set(HttpHeaderNames.CONNECTION, io.netty.handler.codec.http.HttpHeaderValues.CLOSE);
            }
            super.write(ctx, msg, promise);
        }
    }

    void serve(int port) throws InterruptedException {
        NioEventLoopGroup boss = new NioEventLoopGroup(1), workers = new NioEventLoopGroup(2);
        serverBoss = boss;
        serverWorkers = workers;
        try {
            Channel ch = new ServerBootstrap().group(boss, workers).channel(NioServerSocketChannel.class)
                .childHandler(pipeline())
                .bind(new InetSocketAddress("127.0.0.1", port)).sync().channel();
            System.out.printf("Open http://localhost:%d/%n", port);
            ch.closeFuture().sync();
        } finally {
            boss.shutdownGracefully();
            workers.shutdownGracefully();
        }
    }

    /** Serves card images at /img and the routes; any other path is not found. */
    private final class HttpPage extends SimpleChannelInboundHandler<FullHttpRequest> {
        @Override protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) throws Exception {
            var q = new io.netty.handler.codec.http.QueryStringDecoder(req.uri());
            String path = q.path();
            if (path.equals("/img")) { serveImage(ctx, q); return; }
            var route = routes.get(path);
            if (route != null) { route.accept(ctx, req); return; }
            respond(ctx, HttpResponseStatus.NOT_FOUND, "text/plain; charset=utf-8", "Not found".getBytes(java.nio.charset.StandardCharsets.UTF_8), "no-store");
        }
    }

    static void respond(ChannelHandlerContext ctx, HttpResponseStatus status, String type, byte[] body, String cache) {
        FullHttpResponse r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(body));
        r.headers().set(HttpHeaderNames.CONTENT_TYPE, type);
        r.headers().set(HttpHeaderNames.CONTENT_LENGTH, body.length);
        r.headers().set(HttpHeaderNames.CACHE_CONTROL, cache);
        ctx.writeAndFlush(r).addListener(ChannelFutureListener.CLOSE);
    }

    /** GET /img?key=<Forge image key>[&crop=1]: the card image, downloaded once and kept in the cache folder. */
    private void serveImage(ChannelHandlerContext ctx, io.netty.handler.codec.http.QueryStringDecoder q) {
        String key = q.parameters().getOrDefault("key", List.of("")).get(0);
        boolean crop = "1".equals(q.parameters().getOrDefault("crop", List.of("0")).get(0));
        images.get(key, crop).whenComplete((file, err) -> {
            FullHttpResponse r;
            try {
                if (file == null) throw new java.io.FileNotFoundException(key);
                byte[] body = java.nio.file.Files.readAllBytes(file);
                r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK, Unpooled.wrappedBuffer(body));
                r.headers().set(HttpHeaderNames.CONTENT_TYPE, file.toString().endsWith(".png") ? "image/png" : "image/jpeg");
                r.headers().set(HttpHeaderNames.CONTENT_LENGTH, body.length);
                // The key names the printing, so the image for a URL never changes.
                r.headers().set(HttpHeaderNames.CACHE_CONTROL, "public, max-age=31536000, immutable");
            } catch (Exception e) {
                r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.NOT_FOUND, Unpooled.EMPTY_BUFFER);
                r.headers().set(HttpHeaderNames.CONTENT_LENGTH, 0);
                r.headers().set(HttpHeaderNames.CACHE_CONTROL, "no-store");
            }
            ctx.writeAndFlush(r).addListener(ChannelFutureListener.CLOSE);
        });
    }

    private final class SocketHandler extends SimpleChannelInboundHandler<TextWebSocketFrame> {
        // A connection joins a seat with its hello (WebHost.hello), not when it opens.
        @Override public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            host.closed(ctx.channel());
            super.channelInactive(ctx);
        }
        @Override protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame frame) {
            host.received(ctx.channel(), frame.text());
        }
    }
}
