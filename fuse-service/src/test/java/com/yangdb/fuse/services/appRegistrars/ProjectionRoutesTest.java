package com.yangdb.fuse.services.appRegistrars;

/*-
 * #%L
 * fuse-service
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.executor.projection.ProjectionAggregator;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.executor.projection.ProjectionReader;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.StorageType;
import com.yangdb.fuse.model.transport.ProjectionAggregation;
import com.yangdb.fuse.model.transport.ProjectionPage;
import com.yangdb.fuse.services.modules.LoggingJacksonModule;
import com.yangdb.fuse.services.suppliers.RequestExternalMetadataSupplier;
import com.yangdb.fuse.services.suppliers.RequestIdSupplier;
import org.jooby.Jooby;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * The projection read and aggregate routes on a query id the engine doesn't know: 404 with the error, not a 200 with
 * nothing (found by the Python client's recordings). A known query with no saved rows, and a projection this engine
 * ran, still answer 200 with total 0.
 */
public class ProjectionRoutesTest {
    private static final AppUrlSupplier URLS = new DefaultAppUrlSupplier("/fuse");
    private static Jooby app;
    private static int port;

    /** saved rows only for the query "saved"; nothing for any other id, as the reader and aggregator answer; the
     * reader refuses a page size below 1 as the real one does */
    private static final ProjectionReader READER = new ProjectionReader(null) {
        @Override
        public ProjectionPage read(String queryId, int pageSize, Long after, Integer page) {
            if (pageSize < 1) {
                throw new IllegalArgumentException("pageSize must be between 1 and 10000, was " + pageSize);
            }
            return new ProjectionPage(queryId, "saved".equals(queryId) ? 3 : 0, pageSize, after, null,
                    AssignmentsQueryResult.Builder.instance().withQueryId(queryId).build());
        }
    };
    private static final ProjectionAggregator AGGREGATOR = new ProjectionAggregator(null) {
        @Override
        public ProjectionAggregation aggregate(String queryId, String tag, String field, int size) {
            return new ProjectionAggregation(queryId, "saved".equals(queryId) ? 3 : 0, field);
        }
    };

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        InMemoryResourceStore store = new InMemoryResourceStore();
        Query query = Query.Builder.instance().withName("known").withOnt("Dragons").build();
        store.addQueryResource(new QueryResource(new CreateQueryRequest("known", "known", query), query, null,
                new QueryMetadata(StorageType._volatile, "known", "known", false, System.currentTimeMillis(), 100000L),
                PlanWithCost.EMPTY_PLAN));
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry();
        progress.start("running");
        app = new Jooby();
        app.port(port);
        app.use(ConfigFactory.empty()
                .withValue("application.profile", ConfigValueFactory.fromAnyRef("test"))
                .withValue("modules.test", ConfigValueFactory.fromIterable(
                        Collections.singletonList(LoggingJacksonModule.class.getName()))));
        new LoggingJacksonRendererRegistrar(new MetricRegistry()).register(app, URLS);
        app.use((env, conf, binder) -> {
            binder.bind(ResourceStore.class).toInstance(store);
            binder.bind(ProjectionReader.class).toInstance(READER);
            binder.bind(ProjectionAggregator.class).toInstance(AGGREGATOR);
            binder.bind(ProjectionProgressRegistry.class).toInstance(progress);
            binder.bind(RequestIdSupplier.class).toInstance(() -> "test");
            binder.bind(RequestExternalMetadataSupplier.class).toInstance(() -> null);
        });
        new QueryControllerRegistrar().register(app, URLS);
        app.start("server.join=false");
        awaitServer();
    }

    @AfterClass
    public static void stop() {
        if (app != null) {
            app.stop();
        }
    }

    @Test
    public void testProjectionReadOfAnUnknownQueryIsNotFound() throws Exception {
        assertNotFound(call("/fuse/query/no-such-query/projection?pageSize=10"), "no-such-query");
    }

    @Test
    public void testProjectionAggregateOfAnUnknownQueryIsNotFound() throws Exception {
        assertNotFound(call("/fuse/query/no-such-query/projection/aggregate"), "no-such-query");
    }

    @Test
    public void testProjectionOfAQueryWithSavedRowsIsOk() throws Exception {
        assertTotal(call("/fuse/query/saved/projection"), 3);
        assertTotal(call("/fuse/query/saved/projection/aggregate"), 3);
    }

    @Test
    public void testProjectionOfAKnownQueryWithoutSavedRowsIsOkAndEmpty() throws Exception {
        assertTotal(call("/fuse/query/known/projection"), 0);
        assertTotal(call("/fuse/query/known/projection/aggregate"), 0);
    }

    @Test
    public void testProjectionThisEngineRunsIsOkBeforeItsFirstRow() throws Exception {
        assertTotal(call("/fuse/query/running/projection"), 0);
        assertTotal(call("/fuse/query/running/projection/aggregate"), 0);
    }

    @Test
    public void testBadInputOnAnUnknownQueryIsStillBadRequest() throws Exception {
        Assert.assertEquals(400, call("/fuse/query/no-such-query/projection?pageSize=0").status);
    }

    private static void assertNotFound(Reply reply, String queryId) throws IOException {
        Assert.assertEquals(reply.body, 404, reply.status);
        JsonNode error = new ObjectMapper().readTree(reply.body).path("error").path("error");
        Assert.assertEquals(reply.body, "Query", error.path("errorCode").asText());
        Assert.assertTrue(reply.body, error.path("errorDescription").asText().startsWith("query " + queryId + " not found"));
    }

    private static void assertTotal(Reply reply, long total) throws IOException {
        Assert.assertEquals(reply.body, 200, reply.status);
        Assert.assertEquals(reply.body, total, new ObjectMapper().readTree(reply.body).path("data").path("total").asLong());
    }

    private static void awaitServer() throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                call("/fuse/query/saved/projection");
                return;
            } catch (IOException notReadyYet) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IllegalStateException("test server did not start on port " + port, notReadyYet);
                }
            }
            Thread.sleep(100);
        }
    }

    private static Reply call(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
        connection.setRequestMethod("GET");
        connection.setRequestProperty("Accept", "application/json");
        Reply reply = new Reply();
        reply.status = connection.getResponseCode();
        InputStream in = reply.status < 400 ? connection.getInputStream() : connection.getErrorStream();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        if (in != null) {
            try (InputStream stream = in) {
                stream.transferTo(buffer);
            }
        }
        reply.body = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        connection.disconnect();
        return reply;
    }

    private static class Reply {
        int status;
        String body;
    }
}
