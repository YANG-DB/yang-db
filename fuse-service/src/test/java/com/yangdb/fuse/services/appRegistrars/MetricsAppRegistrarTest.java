package com.yangdb.fuse.services.appRegistrars;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *      http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */


import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import org.jooby.Jooby;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MetricsAppRegistrarTest {
    private static Jooby app;
    private static int port;
    private static volatile CountDownLatch entered;
    private static volatile CountDownLatch release;

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        app = new Jooby();
        app.port(port);
        // like FuseApp
        app.use(MetricsAppRegistrar.timeRequests(new MetricRegistry()));
        new MetricsAppRegistrar().register(app, new DefaultAppUrlSupplier("/fuse"));
        // like QueryControllerRegistrar: fixed routes registered before the generic /:lang ones
        app.get("/fuse/query/cypher/run", () -> "cypher");
        app.post("/fuse/query/cypher/run", () -> "cypher");
        app.get("/fuse/query/:lang/run", () -> "done");
        app.get("/other", () -> "other");
        app.post("/slow", () -> {
            entered.countDown();
            release.await(30, TimeUnit.SECONDS);
            return "slow";
        });
        app.start("server.join=false");
        long deadline = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                if (call("/other").getResponseCode() == 200) {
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
        com.yangdb.fuse.dispatcher.metrics.FuseMetrics.bindRequestsInFlight(() -> 0);
    }

    private static HttpURLConnection call(String path) throws IOException {
        return (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
    }

    private static String body(String path) throws IOException {
        HttpURLConnection c = call(path);
        Assert.assertEquals(200, c.getResponseCode());
        try (java.io.InputStream in = c.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void testScrapeAfterQueryShowsTheLanguageTimer() throws IOException {
        body("/fuse/query/gremlin/run");
        body("/fuse/query/gremlin/run");
        String text = body("/fuse/metrics");
        Assert.assertTrue(text, text.contains("fuse_query_latency_seconds_count{language=\"gremlin\"}"));
        Assert.assertTrue(text, text.contains("fuse_cursors_open"));
    }

    @Test
    public void testFixedCypherRunRouteIsTimed() throws IOException {
        for (int i = 0; i < 3; i++) {
            body("/fuse/query/cypher/run");
        }
        HttpURLConnection post = call("/fuse/query/cypher/run");
        post.setRequestMethod("POST");
        post.setDoOutput(true);
        post.getOutputStream().close();
        Assert.assertEquals(200, post.getResponseCode());
        String text = body("/fuse/metrics");
        Assert.assertTrue(text, text.contains("fuse_query_latency_seconds_count{language=\"cypher\"}"));
    }

    @Test
    public void testScrapeContentTypeIsPrometheusText() throws IOException {
        HttpURLConnection c = call("/fuse/metrics");
        Assert.assertEquals(200, c.getResponseCode());
        Assert.assertTrue(c.getContentType(), c.getContentType().startsWith("text/plain"));
    }

    @Test
    public void testOtherRoutesAreNotTimedAsQueries() throws IOException {
        body("/other");
        Assert.assertFalse(body("/fuse/metrics").contains("language=\"other\""));
    }

    private static double inFlight() throws IOException {
        Matcher m = Pattern.compile("(?m)^fuse_requests_in_flight (\\S+)$").matcher(body("/fuse/metrics"));
        Assert.assertTrue(m.find());
        return Double.parseDouble(m.group(1));
    }

    @Test
    public void testRequestsInFlightCountsAPostWhileItIsServed() throws Exception {
        //the scrape counts itself
        double idle = inFlight();
        entered = new CountDownLatch(1);
        release = new CountDownLatch(1);
        Thread post = new Thread(() -> {
            try {
                HttpURLConnection c = call("/slow");
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.getOutputStream().close();
                c.getResponseCode();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
        post.start();
        Assert.assertTrue(entered.await(30, TimeUnit.SECONDS));
        try {
            Assert.assertEquals(idle + 1, inFlight(), 0);
        } finally {
            release.countDown();
            post.join(30_000);
        }
        Assert.assertEquals(idle, inFlight(), 0);
    }

    @Test
    public void testLanguageOfRoute() {
        Assert.assertEquals("sparql", MetricsAppRegistrar.language("/fuse/query/:lang/run", "sparql"));
        Assert.assertEquals("unknown", MetricsAppRegistrar.language("/fuse/query/:lang", "a b!"));
        Assert.assertEquals("cypher", MetricsAppRegistrar.language("/fuse/query/cypher/run", null));
        Assert.assertEquals("cypher", MetricsAppRegistrar.language("/fuse/query/cypher", null));
        Assert.assertEquals("sparql", MetricsAppRegistrar.language("/fuse/query/sparql/run", null));
        Assert.assertEquals("v1", MetricsAppRegistrar.language("/fuse/query/v1/run", null));
        Assert.assertEquals("v1", MetricsAppRegistrar.language("/fuse/query/v1", null));
        Assert.assertNull(MetricsAppRegistrar.language("/fuse/query/v1/plan", null));
        Assert.assertNull(MetricsAppRegistrar.language("/fuse/health", null));
        Assert.assertNull(MetricsAppRegistrar.language(null, null));
    }
}
