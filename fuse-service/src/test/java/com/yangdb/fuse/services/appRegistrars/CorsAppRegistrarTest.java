package com.yangdb.fuse.services.appRegistrars;

import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import org.jooby.Jooby;
import org.jooby.Results;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;

/**
 * KNOWN_ISSUES A12: every response carries the CORS headers, errors included. Before the fix, a 404 for an unknown
 * route and the 500 of an uncaught exception came without them, so a browser page on another origin couldn't read them.
 */
public class CorsAppRegistrarTest {
    private static Jooby app;
    private static int port;

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        app = new Jooby();
        app.port(port);
        new CorsAppRegistrar().register(app, new DefaultAppUrlSupplier("/fuse"));
        app.get("/ok", () -> "ok");
        app.get("/bad", () -> Results.with("bad request", 400));
        app.get("/boom", () -> {
            throw new IllegalStateException("boom");
        });
        app.start("server.join=false");
        long deadline = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                if (call("GET", "/ok").getResponseCode() == 200) {
                    return;
                }
            } catch (IOException notReadyYet) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IllegalStateException("test server did not start on port " + port, notReadyYet);
                }
                Thread.sleep(100);
            }
        }
    }

    @AfterClass
    public static void stop() {
        if (app != null) {
            app.stop();
        }
    }

    private static HttpURLConnection call(String method, String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
        connection.setRequestMethod(method);
        connection.setRequestProperty("Origin", "https://example.org");
        connection.setRequestProperty("Accept", "application/json");
        return connection;
    }

    private static void assertCors(String method, String path, int status) throws IOException {
        HttpURLConnection connection = call(method, path);
        Assert.assertEquals(path, status, connection.getResponseCode());
        Assert.assertEquals(path, "*", connection.getHeaderField("Access-Control-Allow-Origin"));
        Assert.assertNotNull(path, connection.getHeaderField("Access-Control-Allow-Methods"));
        connection.disconnect();
    }

    @Test
    public void aRouteAnswerHasTheHeaders() throws IOException {
        assertCors("GET", "/ok", 200);
    }

    @Test
    public void anErrorTheRouteBuildsHasTheHeaders() throws IOException {
        assertCors("GET", "/bad", 400);
    }

    @Test
    public void anUnknownRouteHasTheHeaders() throws IOException {
        assertCors("GET", "/no/such/route", 404);
    }

    @Test
    public void anUncaughtExceptionHasTheHeaders() throws IOException {
        assertCors("GET", "/boom", 500);
    }

    @Test
    public void aPreflightIsAnsweredWithTheHeaders() throws IOException {
        HttpURLConnection connection = call("OPTIONS", "/no/such/route");
        Assert.assertEquals("*", connection.getHeaderField("Access-Control-Allow-Origin"));
        Assert.assertTrue(connection.getResponseCode() < 400);
        connection.disconnect();
    }

    @Test
    public void testAllowHeadersIncludeAuthorizationAndAnyOriginWhileAuthIsOff() throws IOException {
        HttpURLConnection connection = call("GET", "/ok");
        Assert.assertEquals(200, connection.getResponseCode());
        Assert.assertTrue(connection.getHeaderFields().get("Access-Control-Allow-Headers").toString().contains("authorization"));
        Assert.assertEquals("*", connection.getHeaderField("Access-Control-Allow-Origin"));
        connection.disconnect();
    }

    @Test
    public void testTheOriginPolicy() {
        java.util.List<String> any = java.util.Collections.singletonList("*");
        java.util.List<String> listed = java.util.Arrays.asList("https://app.example", "*");
        Assert.assertEquals("*", CorsAppRegistrar.allowedOrigin(any, false, "https://x.example"));
        Assert.assertNull("with auth on, * is ignored", CorsAppRegistrar.allowedOrigin(any, true, "https://x.example"));
        Assert.assertEquals("https://app.example", CorsAppRegistrar.allowedOrigin(listed, true, "https://app.example"));
        Assert.assertNull(CorsAppRegistrar.allowedOrigin(listed, true, "https://x.example"));
        Assert.assertNull(CorsAppRegistrar.allowedOrigin(listed, true, null));
    }
}
