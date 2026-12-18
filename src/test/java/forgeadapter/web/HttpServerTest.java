package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The host's HTTP routes (their dispatch was once removed by mistake, and only a live test caught it). */
class HttpServerTest {
    @Test
    void aRegisteredRouteAnswersItsPath() throws Exception {
        HttpServer http = new HttpServer(null);
        http.routes.put("/hello", (ctx, req) -> HttpServer.respond(ctx, io.netty.handler.codec.http.HttpResponseStatus.OK, "text/plain",
            "hi".getBytes(StandardCharsets.UTF_8), "no-store"));
        int port;
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        Thread t = new Thread(() -> { try { http.serve(port); } catch (InterruptedException ignored) { } }, "test-http");
        t.setDaemon(true);
        t.start();
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<String> r = null;
        for (int i = 0; i < 50 && r == null; i++) {
            try { r = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/hello")).build(), HttpResponse.BodyHandlers.ofString()); }
            catch (java.net.ConnectException e) { Thread.sleep(100); }
        }
        assertEquals(200, r.statusCode());
        assertEquals("hi", r.body());
        // The host closes the connection after a response, and says so, so a keep-alive client
        // doesn't send its next request on a closing socket (an app's proxy did).
        try (java.net.Socket raw = new java.net.Socket("127.0.0.1", port)) {
            raw.getOutputStream().write("GET /hello HTTP/1.1\r\nHost: x\r\nConnection: keep-alive\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            String head = new String(raw.getInputStream().readAllBytes(), StandardCharsets.US_ASCII).toLowerCase(java.util.Locale.ROOT);
            org.junit.jupiter.api.Assertions.assertTrue(head.contains("connection: close"), head);
        }
    }
}
