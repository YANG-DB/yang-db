package com.yangdb.fuse.services.appRegistrars;

import com.codahale.metrics.MetricRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.services.controllers.QueryController;
import com.yangdb.fuse.services.modules.LoggingJacksonModule;
import com.yangdb.fuse.services.suppliers.RequestExternalMetadataSupplier;
import com.yangdb.fuse.services.suppliers.RequestIdSupplier;
import com.yangdb.fuse.executor.opensearch.ProfilingClient;
import org.jooby.Jooby;
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.action.search.ShardSearchFailure;
import org.opensearch.common.settings.Settings;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.search.internal.InternalSearchResponse;
import org.opensearch.transport.client.Client;
import org.opensearch.transport.client.support.AbstractClient;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.yangdb.fuse.model.transport.Status.NOT_FOUND;
import static com.yangdb.fuse.model.transport.Status.OK;

/**
 * The fixed query routes of {@link QueryControllerRegistrar} over HTTP, registered as the service registers them
 * (before the generic {@link QueryLanguageRoutesRegistrar} routes), with a query controller that records what it is
 * called with instead of planning and executing (execution needs OpenSearch).
 */
public class QueryRoutesTest {
    private static final AppUrlSupplier URLS = new DefaultAppUrlSupplier("/fuse");
    private static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());
    private static Jooby app;
    private static int port;

    private static QueryController recordingController() {
        return (QueryController) Proxy.newProxyInstance(QueryController.class.getClassLoader(), new Class<?>[]{QueryController.class},
                (proxy, method, args) -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("method", method.getName());
                    switch (method.getName()) {
                        case "runV1Query":
                            CALLS.add("runV1Query " + ((Query) args[0]).getOnt());
                            search(2);
                            return ContentResponse.Builder.builder(OK, NOT_FOUND).data((Object) data).compose();
                        case "fetchNextPage":
                            CALLS.add("fetchNextPage " + args[0] + " " + args[1] + " " + args[2]);
                            search(1);
                            if ("broken".equals(args[0])) {
                                return ContentResponse.Builder.builder(OK, NOT_FOUND).data(Optional.empty()).compose();
                            }
                            return ContentResponse.Builder.builder(OK, NOT_FOUND).data((Object) data).compose();
                        case "create":
                            if (args[0] instanceof CreateJsonQueryRequest) {
                                CreateJsonQueryRequest request = (CreateJsonQueryRequest) args[0];
                                CALLS.add("create " + request.getType());
                                return ContentResponse.Builder.builder(OK, NOT_FOUND)
                                        .data(new QueryResourceInfo(null, "/fuse/query/" + request.getId(), request.getId(), null))
                                        .compose();
                            }
                            break;
                        case "run":
                        case "runSparql":
                        case "runCypher":
                            CALLS.add(method.getName() + " " + Arrays.toString(args));
                            search(3);
                            return ContentResponse.Builder.builder(OK, NOT_FOUND).data((Object) data).compose();
                        default:
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    /** F3: what the controller sends to OpenSearch, through the engine's profiling client; the test double counts it */
    private static final AtomicInteger SENT = new AtomicInteger();
    private static final Client OPENSEARCH = new ProfilingClient(new AbstractClient(Settings.EMPTY, null) {
        @Override
        @SuppressWarnings("unchecked")
        protected <Q extends ActionRequest, R extends ActionResponse> void doExecute(ActionType<R> action, Q request, ActionListener<R> listener) {
            SENT.incrementAndGet();
            listener.onResponse((R) new SearchResponse(InternalSearchResponse.empty(), null, 1, 1, 0, 1,
                    ShardSearchFailure.EMPTY_ARRAY, SearchResponse.Clusters.EMPTY));
        }

        @Override
        public void close() {
        }
    });

    private static void search(int times) {
        for (int i = 0; i < times; i++) {
            OPENSEARCH.prepareSearch("dragon").get();
        }
    }

    @BeforeClass
    public static void start() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        app = new Jooby();
        app.port(port);
        app.use(ConfigFactory.empty()
                .withValue("application.profile", ConfigValueFactory.fromAnyRef("test"))
                .withValue("modules.test", ConfigValueFactory.fromIterable(
                        Collections.singletonList(LoggingJacksonModule.class.getName()))));
        new LoggingJacksonRendererRegistrar(new MetricRegistry()).register(app, URLS);
        QueryController controller = recordingController();
        app.use((env, conf, binder) -> {
            binder.bind(QueryController.class).toInstance(controller);
            binder.bind(RequestIdSupplier.class).toInstance(() -> "test");
            binder.bind(RequestExternalMetadataSupplier.class).toInstance(() -> null);
        });
        // the service's order: the fixed routes, then the generic language routes
        new QueryControllerRegistrar().register(app, URLS);
        new PageControllerRegistrar().register(app, URLS);
        new QueryLanguageRoutesRegistrar().register(app, URLS);
        app.start("server.join=false");
        awaitServer();
    }

    @AfterClass
    public static void stop() {
        if (app != null) {
            app.stop();
        }
    }

    @Before
    public void clear() {
        CALLS.clear();
        SENT.set(0);
    }

    /** characterization: nextPageData passes its parameters to the controller and answers with what it returns */
    @Test
    public void testNextPageDataAnswersWithTheControllersPage() throws Exception {
        Reply reply = call("GET", "/fuse/query/q1/cursor/1/nextPageData?pageSize=10", null);
        Assert.assertEquals(reply.body, 200, reply.status);
        JsonNode json = new ObjectMapper().readTree(reply.body);
        Assert.assertEquals("fetchNextPage", json.path("data").path("method").asText());
        Assert.assertFalse(reply.body, json.has("profile"));
        Assert.assertEquals(Collections.singletonList("fetchNextPage q1 Optional[1] 10"), CALLS);
    }

    /** characterization: a run answers with the controller's data and no profile when none is asked for */
    @Test
    public void testARunWithoutProfileHasNoProfile() throws Exception {
        for (String query : Arrays.asList("", "&profile=false")) {
            Reply reply = call("GET", "/fuse/query/cypher/run?ontology=Dragons&query=q" + query, null);
            Assert.assertEquals(reply.body, 200, reply.status);
            Assert.assertFalse(reply.body, new ObjectMapper().readTree(reply.body).has("profile"));
        }
    }

    /**
     * F3: with profile=true each run route and nextPageData answer with the same data plus the call's profile, whose
     * request count is what was sent
     */
    @Test
    public void testProfileTrueAddsTheProfileAndCountsWhatWasSent() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Object[][] calls = {
                {"GET", "/fuse/query/cypher/run?ontology=Dragons&query=q", null, "run"},
                {"POST", "/fuse/query/sparql/run?ontology=Dragons&query=q", null, "run"},
                {"GET", "/fuse/query/graphql/run?ontology=Dragons&query=q", null, "run"},
                {"POST", "/fuse/query/v1/run", "{\"ont\":\"Dragons\",\"name\":\"q\",\"elements\":[]}", "run"},
                {"GET", "/fuse/query/q1/cursor/1/nextPageData?pageSize=10", null, "page"}};
        for (Object[] c : calls) {
            String path = (String) c[1];
            String separator = path.contains("?") ? "&" : "?";
            Reply plain = call((String) c[0], path, (String) c[2]);
            SENT.set(0);
            Reply profiled = call((String) c[0], path + separator + "profile=true", (String) c[2]);
            Assert.assertEquals(path + ": " + profiled.body, 200, profiled.status);
            JsonNode json = mapper.readTree(profiled.body);
            JsonNode profile = json.path("profile");
            Assert.assertEquals(path, c[3], profile.path("call").asText());
            Assert.assertEquals(path, SENT.get(), profile.path("totals").path("requests").asInt());
            Assert.assertTrue(path, SENT.get() > 0);
            // the same data with the profile on as off
            Assert.assertEquals(path, mapper.readTree(plain.body).path("data"), json.path("data"));
        }
    }

    /** F3: the error response carries the profile of what ran before the failure */
    @Test
    public void testAnErrorResponseCarriesTheProfile() throws Exception {
        Reply reply = call("GET", "/fuse/query/broken/cursor/1/nextPageData?pageSize=10&profile=true", null);
        Assert.assertEquals(reply.body, 404, reply.status);
        Assert.assertEquals(1, new ObjectMapper().readTree(reply.body).path("profile").path("totals").path("requests").asInt());
    }

    /** F3: a profile value other than true or false is a 400, and nothing runs */
    @Test
    public void testABadProfileValueIsRefused() throws Exception {
        for (String path : Arrays.asList("/fuse/query/cypher/run?ontology=Dragons&query=q&profile=yes",
                "/fuse/query/q1/cursor/1/nextPageData?pageSize=10&profile=1")) {
            Reply reply = call("GET", path, null);
            Assert.assertEquals(path + ": " + reply.body, 400, reply.status);
            Assert.assertTrue(reply.body, reply.body.contains("profile"));
        }
        Reply reply = call("POST", "/fuse/query/v1/run?profile=maybe", "{\"ont\":\"Dragons\",\"name\":\"q\",\"elements\":[]}");
        Assert.assertEquals(reply.body, 400, reply.status);
        Assert.assertEquals(Collections.emptyList(), CALLS);
    }

    /** A9: the fixed /v1/run route answers itself instead of falling through to /:lang/run */
    @Test
    public void runsAV1Query() throws Exception {
        Reply reply = call("POST", "/fuse/query/v1/run", "{\"ont\":\"Dragons\",\"name\":\"q\",\"elements\":[]}");
        Assert.assertEquals(reply.body, 200, reply.status);
        Assert.assertEquals(reply.body, "runV1Query", new ObjectMapper().readTree(reply.body).path("data").path("method").asText());
        Assert.assertEquals(Collections.singletonList("runV1Query Dragons"), CALLS);
    }

    /** A10: the fixed create routes take the language from the URL when the body names no type */
    @Test
    public void createsACypherAndASparqlQueryWithoutATypeInTheBody() throws Exception {
        String body = "{\"id\":\"q1\",\"name\":\"q1\",\"query\":\"MATCH (n) RETURN n\",\"ontology\":\"Dragons\"}";
        Reply reply = call("POST", "/fuse/query/cypher", body);
        Assert.assertEquals(reply.body, 200, reply.status);
        reply = call("POST", "/fuse/query/sparql", body);
        Assert.assertEquals(reply.body, 200, reply.status);
        Assert.assertEquals(Arrays.asList("create " + CreateQueryRequestMetadata.TYPE_CYPHERQL,
                "create " + CreateQueryRequestMetadata.TYPE_SPARQL), CALLS);
    }

    /** A5: the sparql run route */
    @Test
    public void runsASparqlQuery() throws Exception {
        for (String method : Arrays.asList("GET", "POST")) {
            Reply reply = call(method, "/fuse/query/sparql/run?ontology=Dragons&query=q", null);
            Assert.assertEquals(method + ": " + reply.body, 200, reply.status);
        }
        Assert.assertEquals(CALLS.toString(), 2, CALLS.size());
    }

    /**
     * A8: nothing keeps the OpenSearch requests of a query or page, so there is no elastic view: the routes and the
     * advertised URLs are gone
     */
    @Test
    public void noElasticViewIsAdvertisedOrRouted() throws Exception {
        for (String path : Arrays.asList("/fuse/query/q1/elastic/view", "/fuse/query/q1/cursor/1/page/1/elastic/view")) {
            Reply reply = call("GET", path, null);
            Assert.assertEquals(path + ": " + reply.body, 404, reply.status);
        }
        Reply reply = call("POST", "/fuse/query/cypher", "{\"id\":\"q1\",\"name\":\"q1\",\"query\":\"MATCH (n) RETURN n\",\"ontology\":\"Dragons\"}");
        Assert.assertEquals(reply.body, 200, reply.status);
        Assert.assertTrue(reply.body, reply.body.contains("\"v1QueryUrl\""));
        Assert.assertFalse(reply.body, reply.body.contains("elastic"));
        String page = new ObjectMapper().writeValueAsString(new PageResourceInfo("/fuse/query/q1/cursor/1/page/1", "1", 10, 10, 0, true));
        Assert.assertTrue(page, page.contains("\"dataUrl\""));
        Assert.assertFalse(page, page.contains("elastic"));
        // a resource from before still reads
        Assert.assertNotNull(new ObjectMapper().readValue("{\"resourceId\":\"q1\",\"elasticQueryUrl\":\"/fuse/query/q1/elastic\"}", QueryResourceInfo.class));
        Assert.assertNotNull(new ObjectMapper().readValue("{\"resourceId\":\"1\",\"elasticQueryUrl\":\"/fuse/query/q1/cursor/1/page/1/elastic\"}", PageResourceInfo.class));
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
