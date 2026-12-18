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

public class MetricsAppRegistrarTest {
    private static Jooby app;
    private static int port;

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        app = new Jooby();
        app.port(port);
        new MetricsAppRegistrar().register(app, new DefaultAppUrlSupplier("/fuse"));
        // like QueryControllerRegistrar: fixed routes registered before the generic /:lang ones
        app.get("/fuse/query/cypher/run", () -> "cypher");
        app.post("/fuse/query/cypher/run", () -> "cypher");
        app.get("/fuse/query/:lang/run", () -> "done");
        app.get("/other", () -> "other");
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

    @Test
    public void testLanguageOfRoute() {
        Assert.assertEquals("sparql", MetricsAppRegistrar.language("/fuse/query/:lang/run", "sparql"));
        Assert.assertEquals("unknown", MetricsAppRegistrar.language("/fuse/query/:lang", "a b!"));
        Assert.assertEquals("cypher", MetricsAppRegistrar.language("/fuse/query/cypher/run", null));
        Assert.assertEquals("cypher", MetricsAppRegistrar.language("/fuse/query/cypher", null));
        Assert.assertEquals("sparql", MetricsAppRegistrar.language("/fuse/query/sparql/run", null));
        Assert.assertNull(MetricsAppRegistrar.language("/fuse/query/v1/plan", null));
        Assert.assertNull(MetricsAppRegistrar.language("/fuse/health", null));
        Assert.assertNull(MetricsAppRegistrar.language(null, null));
    }
}
