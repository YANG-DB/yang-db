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
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.dispatcher.cursor.CompositeCursorFactory;
import com.yangdb.fuse.dispatcher.cursor.CreateCursorRequestDeserializer;
import com.yangdb.fuse.dispatcher.driver.CursorDriver;
import com.yangdb.fuse.dispatcher.driver.PageDriver;
import com.yangdb.fuse.dispatcher.driver.QueryDriverBase;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import com.yangdb.fuse.services.controllers.PageController;
import com.yangdb.fuse.services.controllers.QueryController;
import com.yangdb.fuse.services.controllers.StandardPageController;
import com.yangdb.fuse.services.controllers.StandardQueryController;
import com.yangdb.fuse.services.modules.LoggingJacksonModule;
import com.yangdb.fuse.services.suppliers.RequestExternalMetadataSupplier;
import com.yangdb.fuse.services.suppliers.RequestIdSupplier;
import org.jooby.Jooby;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Optional;

/**
 * KNOWN_ISSUES Q53: a traversal budget that runs out with {@code onBreach: fail} (F26) is refused with 422 on every
 * route that reads a page, and the error names the budget, its limit and the hop. The routes run over HTTP as the
 * service registers them, with the real query and page controllers and the real query driver; only the plan and the
 * page are stand-ins (the page runs out of budget, as {@code StandardPageDriver} does on OpenSearch). Q55: also on a
 * later page ({@code nextPageData}).
 */
public class BudgetRefusalRoutesTest {
    private static final AppUrlSupplier URLS = new DefaultAppUrlSupplier("/fuse");
    private static final int UNPROCESSABLE = 422;
    private static final String NAMED = "maxNodes=3 at hop 'A'";
    private static final String CURSOR = "\"createCursorRequest\":{\"cursorType\":\"paths\",\"budget\":{\"maxNodes\":3},"
            + "\"createPageRequest\":{\"pageSize\":100}}";
    private static final String V1_QUERY = "{\"ont\":\"Dragons\",\"name\":\"q\",\"elements\":[]}";
    private static final String INVALID = "invalid";
    private static final RuntimeException OVER_BUDGET = new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A"));
    /** why the page fails */
    private static volatile RuntimeException failure = OVER_BUDGET;
    private static Jooby app;
    private static int port;

    private static QueryDriverBase driver(PageDriver pages) {
        CursorDriver cursors = (CursorDriver) Proxy.newProxyInstance(BudgetRefusalRoutesTest.class.getClassLoader(),
                new Class[]{CursorDriver.class}, (proxy, method, args) -> "create".equals(method.getName())
                        ? Optional.of(new CursorResourceInfo("/fuse/query/" + args[0] + "/cursor/1", "1",
                        (CreateCursorRequest) args[1], "/fuse/query/" + args[0] + "/cursor/1/page")) : Optional.empty());
        return new QueryDriverBase(cursors, pages, null, type -> query -> shortestPath(),
                query -> INVALID.equals(query.getName()) || INVALID.equals(query.getOnt())
                ? new ValidationResult(false, "stub", "not allowed") : ValidationResult.OK, new InMemoryResourceStore(), URLS) {
            @Override
            protected Optional<QueryResourceInfo> create(CreateJsonQueryRequest request, QueryMetadata metadata) {
                if (request.getQuery().contains("shortestPath")) {
                    return super.create(request, metadata);
                }
                return Optional.of(new QueryResourceInfo(null, "/fuse/query/" + metadata.getId(), metadata.getId(),
                        "/fuse/query/" + metadata.getId() + "/cursor"));
            }

            @Override
            protected AsgQuery transform(Query query) {
                return AsgQuery.Builder.start(query.getName(), query.getOnt()).build();
            }

            @Override
            protected QueryResource createResource(CreateQueryRequest request, Query query, AsgQuery asgQuery, QueryMetadata metadata) {
                return new QueryResource(request, query, asgQuery, metadata, null);
            }

            @Override
            protected PlanWithCost<Plan, PlanDetailedCost> planWithCost(QueryMetadata metadata, AsgQuery query) {
                return null;
            }

            @Override
            protected AsgQuery rewrite(AsgQuery asgQuery) {
                return asgQuery;
            }
        };
    }

    /** {@code (a:Person)-[:Know]->(b:Person)} marked as shortestPath of up to 2 hops, so length 1 is a probe */
    private static AsgQuery shortestPath() {
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons")
                .next(AsgQuery.Builder.typed(1, "Person", "a"))
                .next(AsgQuery.Builder.rel(2, "Know", Rel.Direction.R, "k"))
                .next(AsgQuery.Builder.typed(3, "Person", "b"))
                .build();
        query.setShortestPath(new AsgShortestPath(2, 2));
        return query;
    }

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        PageDriver pages = (PageDriver) Proxy.newProxyInstance(BudgetRefusalRoutesTest.class.getClassLoader(),
                new Class[]{PageDriver.class}, (proxy, method, args) -> {
                    if ("create".equals(method.getName())) {
                        throw failure;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        PageController pageController = new StandardPageController(pages);
        QueryController queryController = new StandardQueryController(driver(pages), null, pageController);
        app = new Jooby();
        app.port(port);
        app.use(ConfigFactory.empty()
                .withValue("application.profile", ConfigValueFactory.fromAnyRef("test"))
                .withValue("modules.test", ConfigValueFactory.fromIterable(
                        Collections.singletonList(LoggingJacksonModule.class.getName()))));
        new LoggingJacksonRendererRegistrar(new MetricRegistry()).register(app, URLS);
        app.use((env, conf, binder) -> {
            binder.bind(QueryController.class).toInstance(queryController);
            binder.bind(PageController.class).toInstance(pageController);
            binder.bind(RequestIdSupplier.class).toInstance(() -> "test");
            binder.bind(RequestExternalMetadataSupplier.class).toInstance(() -> null);
        });
        // the service's order: the fixed routes, then the generic language routes
        new QueryControllerRegistrar().register(app, URLS);
        new PageControllerRegistrar().register(app, URLS);
        new QueryLanguageRoutesRegistrar().register(app, URLS);
        app.start("server.join=false");
        // as the service's ServiceModule does: a createCursorRequest is read by its cursorType
        SimpleModule cursors = new SimpleModule();
        cursors.addDeserializer(CreateCursorRequest.class, new CreateCursorRequestDeserializer(Collections.singletonList(
                new CompositeCursorFactory.Binding(CreatePathsCursorRequest.CursorType, CreatePathsCursorRequest.class, null))));
        app.require(ObjectMapper.class).registerModule(cursors);
        awaitServer();
    }

    @AfterClass
    public static void stop() {
        if (app != null) {
            app.stop();
        }
    }

    @Test
    public void testCypherPostOverBudgetIsUnprocessable() throws Exception {
        assertRefused(call("POST", "/fuse/query/cypher",
                "{\"id\":\"c1\",\"name\":\"c1\",\"query\":\"MATCH (a:Person)-[r]->(b) RETURN *\",\"ontology\":\"Dragons\"," + CURSOR + "}"));
    }

    @Test
    public void testV1PostOverBudgetIsUnprocessable() throws Exception {
        assertRefused(call("POST", "/fuse/query",
                "{\"id\":\"v1\",\"name\":\"v1\",\"ontology\":\"Dragons\",\"query\":" + V1_QUERY + "," + CURSOR + "}"));
    }

    @Test
    public void testCypherRunOverBudgetIsUnprocessable() throws Exception {
        assertRefused(call("GET", "/fuse/query/cypher/run?ontology=Dragons&query=MATCH%20(a)%20RETURN%20a", null));
        assertRefused(call("POST", "/fuse/query/cypher/run?ontology=Dragons&query=MATCH%20(a)%20RETURN%20a", null));
    }

    @Test
    public void testGenericLanguageRunOverBudgetIsUnprocessable() throws Exception {
        assertRefused(call("GET", "/fuse/query/graphql/run?ontology=Dragons&query=q", null));
    }

    @Test
    public void testV1RunOverBudgetIsUnprocessable() throws Exception {
        assertRefused(call("POST", "/fuse/query/v1/run", V1_QUERY));
    }

    @Test
    public void testPageRouteOverBudgetIsUnprocessable() throws Exception {
        assertRefused(call("POST", "/fuse/query/q1/cursor/1/page", "{\"pageSize\":100}"));
        assertRefused(call("POST", "/fuse/query/q1/cursor/1/page", "{\"pageSize\":100,\"fetch\":true}"));
    }

    /** Q55: a later page over budget (GET .../nextPageData) answered 200 with the error in its body; now 422 as the first page */
    @Test
    public void testNextPageDataOverBudgetIsUnprocessable() throws Exception {
        // a query stored without a cursor; the page of its cursor runs out of budget
        Reply created = call("POST", "/fuse/query", "{\"id\":\"n1\",\"name\":\"n1\",\"ontology\":\"Dragons\",\"query\":" + V1_QUERY + "}");
        Assert.assertEquals(created.body, 201, created.status);
        assertRefused(call("GET", "/fuse/query/n1/cursor/1/nextPageData?pageSize=10", null));
    }

    /** Q55: the next page of an unknown query answered 200 with the error in its body; now 404 */
    @Test
    public void testNextPageDataOfAnUnknownQueryIsNotFound() throws Exception {
        Reply reply = call("GET", "/fuse/query/none/cursor/1/nextPageData?pageSize=10", null);
        Assert.assertEquals(reply.body, 404, reply.status);
        Assert.assertTrue(reply.body, reply.body.contains("Query with id[none] not found in store"));
    }

    /** Q80: a query the validator refuses answered 500; now 400 with the validator's message */
    @Test
    public void testAQueryTheValidatorRefusesIsABadRequest() throws Exception {
        String query = V1_QUERY.replace("\"q\"", "\"" + INVALID + "\"");
        for (Reply reply : new Reply[]{call("POST", "/fuse/query/v1/run", query), call("POST", "/fuse/query",
                "{\"id\":\"i1\",\"name\":\"" + INVALID + "\",\"ontology\":\"Dragons\",\"query\":" + query + "}")}) {
            Assert.assertEquals(reply.body, 400, reply.status);
            Assert.assertTrue(reply.body, reply.body.contains("stub:[not allowed]"));
        }
    }

    /** Q85: a shortestPath() probe the validator refuses answered 500; now 400, naming the probe's length */
    @Test
    public void testAShortestPathProbeTheValidatorRefusesIsABadRequest() throws Exception {
        String path = "MATCH shortestPath((a:Person)-[:Know*..2]->(b:Person)) RETURN *";
        String run = "/fuse/query/cypher/run?ontology=" + INVALID + "&query=" + URLEncoder.encode(path, "UTF-8");
        for (Reply reply : new Reply[]{call("GET", run, null), call("POST", run, null), call("POST", "/fuse/query/cypher",
                "{\"id\":\"s1\",\"name\":\"s1\",\"query\":\"" + path + "\",\"ontology\":\"" + INVALID + "\"}")}) {
            Assert.assertEquals(reply.body, 400, reply.status);
            Assert.assertTrue(reply.body, reply.body.contains("shortestPath() length 1: stub:[not allowed]"));
        }
    }

    @After
    public void overBudgetAgain() {
        failure = OVER_BUDGET;
    }

    /** Q87: a search on an index that does not exist answered 201 without rows; now 400 naming the index, on every page route */
    @Test
    public void testAPageOnAMissingIndexIsABadRequest() throws Exception {
        String reason = "no index provider is registered for ontology Flights; the engine searched index flight";
        failure = new FuseError.FuseErrorException(reason, new FuseError.Refusal("Missing index", reason));
        assertPagesFail("mi", 400, reason);
    }

    /** Q87: a search OpenSearch fails (a 429, a closed index) answered 201 without rows; now 500 with OpenSearch's reason */
    @Test
    public void testAPageOpenSearchFailsIsAServerError() throws Exception {
        String reason = "OpenSearch exception [type=index_closed_exception, reason=closed]";
        failure = new FuseError.FuseErrorException(reason, new IllegalStateException(reason), new FuseError("Cursor Error", reason));
        assertPagesFail("of", 500, reason);
    }

    /** F35.3b: a page of a cursor another engine holds is a 409 that says when to ask again, on both next-page routes */
    @Test
    public void testAPageOfACursorAnotherEngineHoldsSaysWhenToAskAgain() throws Exception {
        Reply created = call("POST", "/fuse/query", "{\"id\":\"he\",\"name\":\"n\",\"ontology\":\"Dragons\",\"query\":" + V1_QUERY + "}");
        Assert.assertEquals(created.body, 201, created.status);
        failure = CursorInterruptedException.heldElsewhere("he", "1", 12_000);
        assertNextPageConflict("12");
        // asking again does not help a cursor that is lost
        failure = new CursorInterruptedException("he", "1", CursorResource.INTERRUPTED);
        assertNextPageConflict(null);
    }

    private static void assertNextPageConflict(String retryAfter) throws Exception {
        for (Reply reply : new Reply[]{call("POST", "/fuse/query/he/cursor/1/page", "{\"pageSize\":10}"),
                call("POST", "/fuse/query/he/cursor/1/page", "{\"pageSize\":10,\"fetch\":true}"),
                call("GET", "/fuse/query/he/cursor/1/nextPageData?pageSize=10", null)}) {
            Assert.assertEquals(reply.body, 409, reply.status);
            Assert.assertEquals(reply.body, retryAfter, reply.retryAfter);
            Assert.assertEquals(reply.body, retryAfter != null, reply.body.contains("\"retryAfterSeconds\":" + retryAfter));
        }
    }

    private static void assertPagesFail(String id, int status, String reason) throws Exception {
        Reply created = call("POST", "/fuse/query", "{\"id\":\"" + id + "\",\"name\":\"n\",\"ontology\":\"Dragons\",\"query\":" + V1_QUERY + "}");
        Assert.assertEquals(created.body, 201, created.status);
        for (Reply reply : new Reply[]{
                call("POST", "/fuse/query/cypher", "{\"id\":\"" + id + "1\",\"name\":\"n\",\"query\":\"MATCH (a) RETURN *\",\"ontology\":\"Dragons\"," + CURSOR + "}"),
                call("POST", "/fuse/query", "{\"id\":\"" + id + "2\",\"name\":\"n\",\"ontology\":\"Dragons\",\"query\":" + V1_QUERY + "," + CURSOR + "}"),
                call("GET", "/fuse/query/cypher/run?ontology=Dragons&query=MATCH%20(a)%20RETURN%20a", null),
                call("POST", "/fuse/query/v1/run", V1_QUERY),
                call("GET", "/fuse/query/" + id + "/cursor/1/nextPageData?pageSize=10", null),
                call("POST", "/fuse/query/" + id + "/cursor/1/page", "{\"pageSize\":100}"),
                call("POST", "/fuse/query/" + id + "/cursor/1/page", "{\"pageSize\":100,\"fetch\":true}")}) {
            Assert.assertEquals(reply.body, status, reply.status);
            Assert.assertTrue(reply.body, reply.body.contains(reason));
        }
        // the profile route runs the stored query again; it has no 4xx for a run that fails
        Reply profile = call("GET", "/fuse/query/" + id + "2/profile", null);
        Assert.assertEquals(profile.body, 500, profile.status);
        Assert.assertTrue(profile.body, profile.body.contains(reason));
    }

    private static void assertRefused(Reply reply) throws IOException {
        Assert.assertEquals(reply.body, UNPROCESSABLE, reply.status);
        Assert.assertTrue(reply.body, reply.body.contains("traversal budget exceeded: " + NAMED));
        // F12: the budget, its limit and the hop as fields of the object that holds the text
        JsonNode error = errorHoldingText(new ObjectMapper().readTree(reply.body));
        Assert.assertNotNull(reply.body, error);
        Assert.assertEquals(reply.body, "maxNodes", error.path("budget").asText());
        Assert.assertEquals(reply.body, 3, error.path("limit").asLong());
        Assert.assertEquals(reply.body, "A", error.path("hop").asText());
    }

    /** the object whose errorDescription (a FuseError) or message (the page route's exception) is the refusal's text */
    private static JsonNode errorHoldingText(JsonNode node) {
        if (node.isObject()) {
            for (String text : new String[]{"errorDescription", "message"}) {
                if (node.path(text).asText().startsWith("traversal budget exceeded: ")) {
                    return node;
                }
            }
            for (JsonNode child : node) {
                JsonNode found = errorHoldingText(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void awaitServer() throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                call("GET", "/fuse/query/none/elastic/view", null);
                return;
            } catch (IOException notReadyYet) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IllegalStateException("test server did not start on port " + port, notReadyYet);
                }
            }
            Thread.sleep(100);
        }
    }

    private static Reply call(String method, String path, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
        connection.setRequestMethod(method);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "application/json");
        if (body != null || method.equals("POST")) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", body != null && body.startsWith("{") ? "application/json" : "text/plain");
            try (OutputStream out = connection.getOutputStream()) {
                out.write((body == null ? "" : body).getBytes(StandardCharsets.UTF_8));
            }
        }
        Reply reply = new Reply();
        reply.status = connection.getResponseCode();
        reply.retryAfter = connection.getHeaderField("Retry-After");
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
        String retryAfter;
    }
}
