package com.yangdb.fuse.client;

import com.sun.net.httpserver.HttpServer;
import com.typesafe.config.ConfigFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The client's list of engines. One stub server is OpenSearch, with the {@code fuse_node_info} index, and the engines: the
 * one at {@code 127.0.0.1} answers, the one at {@code localhost} drops every call.
 */
public class SnifferFuseClientTest {
    private static final String NO_ENGINE = hits("");
    private static final String ONE_ENGINE = hits(engine("127.0.0.1"));
    private static final String A_STOPPED_ENGINE_FIRST = hits(engine("localhost") + "," + engine("127.0.0.1"));

    private final AtomicInteger searches = new AtomicInteger();
    private volatile int status = 200;
    private volatile String answer = NO_ENGINE;
    private HttpServer server;
    private SnifferFuseClient client;

    private static String engine(String host) {
        return "{\"_index\":\"fuse_node_info\",\"_id\":\"" + host + "\",\"_score\":1.0,\"_source\":{}}";
    }

    private static String hits(String hits) {
        return "{\"took\":1,\"timed_out\":false,\"_shards\":{\"total\":1,\"successful\":1,\"skipped\":0,\"failed\":0},"
                + "\"hits\":{\"total\":{\"value\":1,\"relation\":\"eq\"},\"max_score\":1.0,\"hits\":[" + hits + "]}}";
    }

    @Before
    public void startStub() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            if (exchange.getRequestURI().getPath().startsWith("/fuse/")) {
                if (!exchange.getRequestHeaders().getFirst("Host").startsWith("localhost")) {
                    byte[] bindings = "{\"data\":{}}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, bindings.length);
                    exchange.getResponseBody().write(bindings);
                }
                exchange.close();
                return;
            }
            byte[] body = (status == 200 ? answer : "{\"error\":{\"type\":\"exception\",\"reason\":\"no\"},\"status\":" + status + "}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
            searches.incrementAndGet();
        });
        server.start();
    }

    @After
    public void stop() {
        if (client != null) {
            client.shutdown();
        }
        server.stop(0);
    }

    private SnifferFuseClient connect() {
        return new SnifferFuseClient(ConfigFactory.parseMap(Map.of("fuse.port", server.getAddress().getPort(), "fuse.protocol", "http", "fuse.base.uri", "/fuse",
                "opensearch.hosts", "127.0.0.1", "opensearch.http.port", server.getAddress().getPort(), "opensearch.port", 9300,
                "opensearch.cluster_name", "stub")), 20, 20);
    }

    private static boolean within10Seconds(BooleanSupplier condition) throws InterruptedException {
        for (long end = System.nanoTime() + 10_000_000_000L; !condition.getAsBoolean(); Thread.sleep(10)) {
            if (System.nanoTime() > end) {
                return false;
            }
        }
        return true;
    }

    private String engineUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/fuse";
    }

    private boolean knowsTheEngine() {
        try {
            return client.getFuseUrl().equals(engineUrl());
        } catch (NoSuchElementException e) {
            return false;
        }
    }

    @Test
    public void testAnEngineThatStartsLaterIsFound() throws Exception {
        client = connect();
        assertThrows("no engine yet", NoSuchElementException.class, () -> client.getFuseUrl());
        answer = ONE_ENGINE;
        assertTrue(within10Seconds(this::knowsTheEngine));
    }

    /** Q113 */
    @Test
    public void testAfterFailedRefreshesTheNextOneFindsTheEngines() throws Exception {
        client = connect();
        status = 500;
        int before = searches.get();
        // one may have been answered before the status changed
        assertTrue("the refresh goes on after a failure", within10Seconds(() -> searches.get() >= before + 3));
        status = 200;
        answer = ONE_ENGINE;
        assertTrue(within10Seconds(this::knowsTheEngine));
    }

    @Test
    public void testAFailedRefreshKeepsTheKnownEngines() throws Exception {
        answer = ONE_ENGINE;
        client = connect();
        status = 500;
        int before = searches.get();
        assertTrue(within10Seconds(() -> searches.get() >= before + 3));
        assertEquals(engineUrl(), client.getFuseUrl());
    }

    /** Q113: a stopped engine stays in the index, and making its client calls it */
    @Test
    public void testAStoppedEngineDoesNotHideTheOthers() throws Exception {
        client = connect();
        answer = A_STOPPED_ENGINE_FIRST;
        assertTrue(within10Seconds(this::knowsTheEngine));
        int before = searches.get();
        assertTrue("the refresh goes on", within10Seconds(() -> searches.get() >= before + 3));
        assertEquals("the stopped engine is not listed", engineUrl(), client.getFuseUrl());
    }

    @Test
    public void testAClientStartsWhileAnEngineIsStopped() {
        answer = A_STOPPED_ENGINE_FIRST;
        client = connect();
        assertEquals(engineUrl(), client.getFuseUrl());
    }

    @Test
    public void testTheFirstReadFailingFailsTheConstructor() {
        status = 500;
        assertThrows(RuntimeException.class, this::connect);
    }
}
