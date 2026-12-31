package com.yangdb.fuse.executor.materialized;

/*-
 * #%L
 * fuse-dv-core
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import com.yangdb.fuse.dispatcher.ontology.IndexProviderFactory;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.IndexProviderRules;
import com.yangdb.fuse.model.schema.MaterializedStatus;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.common.settings.Settings;
import org.opensearch.transport.client.Client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * What the engine asks of OpenSearch to build, refresh, read and drop a materialized entity (F51.3), against a stub that
 * keeps what it is given. That OpenSearch then builds the right entities is checked on a real one:
 * docker/e2e/materialized_entities.py.
 */
public class MaterializedEntitiesTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FLIGHTS = "{\"properties\":{\"Carrier\":{\"type\":\"keyword\"},\"timestamp\":{\"type\":\"date\"},"
            + "\"FlightDelayMin\":{\"type\":\"integer\"},\"AvgTicketPrice\":{\"type\":\"float\"},\"Cancelled\":{\"type\":\"boolean\"},"
            + "\"at\":{\"type\":\"date_nanos\"},\"gate\":{\"type\":\"long\"},\"legs\":{\"type\":\"nested\",\"properties\":{\"no\":{\"type\":\"keyword\"}}},"
            + "\"note\":{\"type\":\"text\",\"fields\":{\"raw\":{\"type\":\"keyword\"}}}}}";
    private static final String CARRIER_KEY = "{\"field\":\"Carrier\",\"name\":\"carrier\"}";
    private static final String START_KEY = "{\"field\":\"timestamp\",\"name\":\"start\",\"interval\":\"6h\"}";
    private static final String SHIFT = block(CARRIER_KEY + "," + START_KEY, "shift:{carrier}:{start}",
            "{\"name\":\"flights\",\"function\":\"count\"},{\"name\":\"delay\",\"function\":\"sum\",\"field\":\"FlightDelayMin\"},"
                    + "{\"name\":\"price\",\"function\":\"avg\",\"field\":\"AvgTicketPrice\"},{\"name\":\"last\",\"function\":\"max\",\"field\":\"timestamp\"}");
    private static final String TRANSFORM = "/_plugins/_transform/yangdb-shifts";
    private static final String PIPELINE = "/_ingest/pipeline/yangdb-shifts";

    private final Map<String, JsonNode> stored = new TreeMap<>();
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final List<JsonNode> searches = new CopyOnWriteArrayList<>();
    private String hits = "";
    private String failing;
    private String answerLost;
    private boolean noTransforms;
    private String explain = "null";
    private IndexProvider provider;
    private HttpServer server;
    private Client client;
    private MaterializedEntities entities;

    @Before
    public void setUp() throws Exception {
        stored.put("/flights", JSON.readTree("{\"mappings\":" + FLIGHTS + "}"));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String method = exchange.getRequestMethod();
            String at = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(method + " " + at + (query == null ? "" : "?" + query));
            String answer = answer(method, at, body);
            byte[] bytes = answer.substring(4).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(Integer.parseInt(answer.substring(0, 3)), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        client = ClientFactory.remote(new String[]{"127.0.0.1"}, server.getAddress().getPort(), Settings.EMPTY);
        register(SHIFT);
        entities = entities(true);
    }

    @After
    public void tearDown() {
        client.close();
        server.stop(0);
    }

    /** "status body" */
    private String answer(String method, String at, String body) throws IOException {
        if (noTransforms && at.contains("/_transform/") && !method.equals("PUT")) {
            return "400 {\"error\":{\"reason\":\"missing system index\"}}";
        }
        if ((method + " " + at).equals(failing)) {
            return "403 {\"error\":{\"reason\":\"no permissions\"}}";
        }
        if (at.endsWith("/_mapping")) {
            String index = at.substring(1, at.length() - "/_mapping".length());
            ObjectNode found = JSON.createObjectNode();
            stored.forEach((name, content) -> {
                if (name.equals("/" + index) || content.path("aliases").has(index)) {
                    found.putObject(name.substring(1)).set("mappings", content.path("mappings"));
                }
            });
            return found.isEmpty() ? "404 {\"error\":{\"reason\":\"no such index\"}}" : "200 " + found;
        }
        if (at.endsWith("/_search")) {
            searches.add(JSON.readTree(body));
            return "200 {\"hits\":{\"hits\":[" + hits + "]}}";
        }
        if (at.endsWith("/_explain")) {
            String id = at.split("/")[3];
            return "200 {\"" + id + "\":" + explain + "}";
        }
        if (method.equals("PUT") && at.contains("/_transform/") && stored.containsKey(at)) {
            return "409 {\"error\":{\"reason\":\"version conflict, document already exists\"}}";
        }
        switch (method) {
            case "PUT":
                stored.put(at, JSON.readTree(body));
                return at.equals(answerLost) ? "504 {}" : "200 {}";
            case "DELETE":
                return stored.remove(at) == null ? "404 {}" : "200 {}";
            default:
                return stored.containsKey(at) ? "200 " + stored.get(at) : "404 {}";
        }
    }

    private static String block(String keys, String template, String values) {
        return "\"source\":\"flights\",\"key\":[" + keys + "],\"values\":[" + values + "]" + (template == null ? "" : ",\"idTemplate\":\"" + template + "\"");
    }

    private void register(String block) throws IOException {
        provider = IndexProviderRules.validate(JSON.readValue("{\"ontology\":\"Shifts\",\"relations\":[],\"entities\":["
                + "{\"type\":\"Flight\",\"partition\":\"static\",\"mapping\":\"Event\",\"idField\":\"n\",\"props\":{\"values\":[\"flights\"]}},"
                + "{\"type\":\"Shift\",\"partition\":\"static\",\"mapping\":\"Event\",\"idField\":\"shiftId\",\"props\":{\"values\":[\"shifts\"]},"
                + "\"materialized\":{" + block + "}}]}", IndexProvider.class), "0.24.0");
    }

    private MaterializedEntities entities(boolean enabled) throws IOException {
        IndexProviderFactory providers = Mockito.mock(IndexProviderFactory.class);
        Mockito.when(providers.get("Shifts")).thenAnswer(call -> Optional.of(provider));
        Mockito.when(providers.get("Other")).thenReturn(Optional.empty());
        OntologyProvider ontologies = Mockito.mock(OntologyProvider.class);
        Mockito.when(ontologies.get("Shifts")).thenReturn(Optional.of(JSON.readValue("{\"ont\":\"Shifts\",\"entityTypes\":["
                + "{\"eType\":\"E1\",\"name\":\"Shift\",\"properties\":[\"carrier\"]}],\"properties\":["
                + "{\"pType\":\"p1\",\"name\":\"carrier\",\"type\":\"string\"}]}", Ontology.class)));
        return new MaterializedEntities(client, providers, ontologies, enabled);
    }

    private void built() {
        entities.build("Shifts", "Shift");
        ended("finished", 1735689600000L, null);
        calls.clear();
    }

    /** as OpenSearch leaves the transform after a run */
    private void ended(String status, long at, String failure) {
        ((ObjectNode) stored.get(TRANSFORM).path("transform")).put("enabled", false);
        explain = "{\"metadata_id\":\"m\",\"transform_metadata\":{\"status\":\"" + status + "\",\"last_updated_at\":" + at
                + ",\"failure_reason\":" + (failure == null ? "null" : "\"" + failure + "\"") + "}}";
    }

    private static void assertError(Class<? extends FuseError> kind, String reason, Runnable call) {
        try {
            call.run();
        } catch (FuseError.FuseErrorException e) {
            Assert.assertEquals(e.getError().toString(), kind, e.getError().getClass());
            Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains(reason));
            return;
        }
        Assert.fail("expected an error: " + reason);
    }

    private void assertBuildRefused(String reason, String block) throws IOException {
        register(block);
        assertError(FuseError.Refusal.class, reason, () -> entities.build("Shifts", "Shift"));
        Assert.assertEquals("a refused build creates nothing", 0, calls.stream().filter(call -> call.startsWith("PUT")).count());
    }

    private String script() {
        return stored.get(PIPELINE).at("/processors/0/script/source").asText();
    }

    @Test
    public void testABuildCreatesTheIndexThePipelineAndATransformThatRunsOnce() {
        MaterializedStatus status = entities.build("Shifts", "Shift");
        Assert.assertEquals(MaterializedStatus.RUNNING, status.getStatus());
        Assert.assertEquals("shifts", status.getIndex());
        Assert.assertEquals(List.of("PUT /shifts", "PUT " + PIPELINE, "PUT " + TRANSFORM),
                calls.stream().filter(call -> call.startsWith("PUT")).collect(Collectors.toList()));

        JsonNode index = stored.get("/shifts");
        Assert.assertEquals("yangdb-shifts", index.at("/settings/index.default_pipeline").asText());
        Assert.assertEquals("{\"shiftId\":{\"type\":\"keyword\"},\"carrier\":{\"type\":\"keyword\"},\"start\":{\"type\":\"date\"},"
                + "\"flights\":{\"type\":\"long\"},\"delay\":{\"type\":\"long\"},\"price\":{\"type\":\"double\"},\"last\":{\"type\":\"date\"}}",
                index.at("/mappings/properties").toString());
        Assert.assertFalse(index.has("aliases"));

        JsonNode transform = stored.get(TRANSFORM).path("transform");
        Assert.assertEquals("flights", transform.path("source_index").asText());
        Assert.assertEquals("shifts", transform.path("target_index").asText());
        Assert.assertTrue(transform.path("enabled").asBoolean());
        Assert.assertFalse("one run per call", transform.path("continuous").asBoolean(true));
        Assert.assertEquals("[{\"terms\":{\"source_field\":\"Carrier\",\"target_field\":\"carrier\"}},"
                + "{\"date_histogram\":{\"source_field\":\"timestamp\",\"target_field\":\"start\",\"fixed_interval\":\"6h\"}}]",
                transform.path("groups").toString());
        Assert.assertEquals("a count is the group's own, not an aggregation", "{\"delay\":{\"sum\":{\"field\":\"FlightDelayMin\"}},"
                + "\"price\":{\"avg\":{\"field\":\"AvgTicketPrice\"}},\"last\":{\"max\":{\"field\":\"timestamp\"}}}",
                transform.path("aggregations").toString());
        Assert.assertEquals("{\"bool\":{\"filter\":[{\"exists\":{\"field\":\"Carrier\"}},{\"exists\":{\"field\":\"timestamp\"}}]}}",
                transform.path("data_selection_query").toString());
    }

    @Test
    public void testThePipelineWritesTheIdAndRefusesASeparatorInAKey() {
        entities.build("Shifts", "Shift");
        Assert.assertTrue(script(), script().contains("if (ctx.carrier.contains(':')) { throw new IllegalArgumentException("));
        Assert.assertTrue(script(), script().contains("ctx.shiftId = '' + 'shift:' + ctx.carrier + ':' + ctx.start; "));
        Assert.assertTrue(script(), script().contains("ctx.flights = ((Number) ctx._doc_count).longValue(); "));
        Assert.assertTrue(script(), script().endsWith("ctx.remove('_doc_count');"));
    }

    @Test
    public void testTheTextOfATemplateCannotEndTheScriptsString() throws Exception {
        register(block(CARRIER_KEY + ",{\"field\":\"gate\",\"name\":\"gate\"}", "it's \\\\{carrier}'{gate}", ""));
        entities.build("Shifts", "Shift");
        Assert.assertTrue(script(), script().contains("ctx.shiftId = '' + 'it\\'s \\\\' + ctx.carrier + '\\'' + ctx.gate; "));
        Assert.assertTrue(script(), script().contains("ctx.carrier.contains('\\'')"));
    }

    @Test
    public void testAKeyThatContainsTheSeparatorIsRefusedAndNamesADocument() throws Exception {
        hits = "{\"_id\":\"f7\"}";
        assertBuildRefused("a value of Carrier contains the id's separator \":\" (document f7)", SHIFT);
        Assert.assertEquals("[{\"exists\":{\"field\":\"Carrier\"}},{\"exists\":{\"field\":\"timestamp\"}},{\"wildcard\":{\"Carrier\":{\"value\":\"*:*\"}}}]",
                searches.get(0).at("/query/bool/filter").toString());
        Assert.assertTrue("a missing shard is not an all-clear", calls.contains("POST /flights/_search?allow_partial_search_results=false"));
    }

    @Test
    public void testASeparatorThatIsAWildcardIsSearchedAsItself() throws Exception {
        register(block(CARRIER_KEY + "," + START_KEY, "{carrier}*{start}", ""));
        entities.build("Shifts", "Shift");
        Assert.assertEquals("*\\**", searches.get(0).at("/query/bool/filter/2/wildcard/Carrier/value").asText());
        Assert.assertEquals("dates have no separator to look for", 1, searches.size());
    }

    @Test
    public void testOneKeyNeedsNoSeparatorCheck() throws Exception {
        register(block("{\"field\":\"Carrier\",\"name\":\"shiftId\"}", null, "").replace("\"values\":[]", "\"query\":{\"term\":{\"Cancelled\":false}}"));
        assertError(FuseError.Refusal.class, "property carrier is neither a key nor a value", () -> entities.build("Shifts", "Shift"));
        register(block(CARRIER_KEY, "carrier:{carrier}", ""));
        entities.build("Shifts", "Shift");
        Assert.assertTrue(searches.isEmpty());
        Assert.assertFalse(script(), script().contains("throw"));
    }

    @Test
    public void testFieldsATransformCannotUseAreRefused() throws Exception {
        String[][] keys = {
                {"{\"field\":\"nope\",\"name\":\"carrier\"}", "no field nope"},
                {"{\"field\":\"note\",\"name\":\"carrier\"}", "note is text"},
                {"{\"field\":\"AvgTicketPrice\",\"name\":\"carrier\"}", "AvgTicketPrice is float"},
                {"{\"field\":\"Cancelled\",\"name\":\"carrier\"}", "Cancelled is boolean"},
                {"{\"field\":\"timestamp\",\"name\":\"carrier\"}", "timestamp is date"},
                {"{\"field\":\"at\",\"name\":\"carrier\",\"interval\":\"1h\"}", "at is date_nanos"},
                {"{\"field\":\"Carrier\",\"name\":\"carrier\",\"interval\":\"1h\"}", "Carrier is keyword"},
                {"{\"field\":\"legs.no\",\"name\":\"carrier\"}", "nested"}};
        for (String[] key : keys) {
            assertBuildRefused(key[1], block(key[0], "{carrier}", ""));
        }
        assertBuildRefused("avg of the field timestamp", block(CARRIER_KEY, "{carrier}", "{\"name\":\"x\",\"function\":\"avg\",\"field\":\"timestamp\"}"));
        assertBuildRefused("max of the field Carrier", block(CARRIER_KEY, "{carrier}", "{\"name\":\"x\",\"function\":\"max\",\"field\":\"Carrier\"}"));
        assertBuildRefused("no field gone", block(CARRIER_KEY, "{carrier}", "") + ",\"query\":{\"term\":{\"gone\":1}}");
        register(block("{\"field\":\"note.raw\",\"name\":\"carrier\"}", "{carrier}", ""));
        entities.build("Shifts", "Shift");
    }

    @Test
    public void testASourceThatIsMissingOrAnAliasIsRefused() throws Exception {
        assertBuildRefused("not the name of an index", SHIFT.replace("\"flights\",\"key\"", "\"gone\",\"key\""));
        stored.put("/flights", ((ObjectNode) stored.get("/flights")).set("aliases", JSON.readTree("{\"all\":{}}")));
        assertBuildRefused("not the name of an index", SHIFT.replace("\"flights\",\"key\"", "\"all\",\"key\""));
    }

    @Test
    public void testAnExistingIndexIsNeverBuiltOver() {
        stored.put("/shifts", JSON.createObjectNode());
        assertError(FuseError.Conflict.class, "exists already", () -> entities.build("Shifts", "Shift"));
        Assert.assertEquals(List.of("GET /shifts/_mapping"), calls);
    }

    @Test
    public void testABuildThatFailsLeavesNothingBehind() {
        failing = "PUT " + TRANSFORM;
        assertError(FuseError.class, "OpenSearch answered 403 to PUT " + TRANSFORM + ": no permissions", () -> entities.build("Shifts", "Shift"));
        Assert.assertEquals("only the source is left", Set.of("/flights"), stored.keySet());
    }

    @Test
    public void testANewIndexBehindAnAliasIsBuiltNextToTheOldOne() throws Exception {
        register("\"index\":\"shifts-1\"," + SHIFT);
        entities.build("Shifts", "Shift");
        Assert.assertEquals("the first one gets the alias", "{\"shifts\":{}}", stored.get("/shifts-1").path("aliases").toString());
        register("\"index\":\"shifts-2\"," + SHIFT);
        entities.build("Shifts", "Shift");
        Assert.assertFalse("queries still read the first", stored.get("/shifts-2").has("aliases"));
        Assert.assertTrue(stored.containsKey("/_plugins/_transform/yangdb-shifts-2"));
    }

    @Test
    public void testTheStatusFollowsTheRun() {
        Assert.assertEquals(MaterializedStatus.NONE, entities.status("Shifts", "Shift").getStatus());
        entities.build("Shifts", "Shift");
        Assert.assertEquals("started, nothing recorded yet", MaterializedStatus.RUNNING, entities.status("Shifts", "Shift").getStatus());
        ended("finished", 1735689600000L, null);
        Assert.assertEquals("2025-01-01T00:00:00Z", entities.status("Shifts", "Shift").getLastRun());
        ended("failed", 1735689600000L, "why");
        MaterializedStatus failed = entities.status("Shifts", "Shift");
        Assert.assertEquals(MaterializedStatus.FAILED, failed.getStatus());
        Assert.assertEquals("why", failed.getFailure());
        Assert.assertNull("a failed run is not the age of the answers", failed.getLastRun());
    }

    /** the transform is enabled again before its last run's record is replaced */
    @Test
    public void testARunThatIsDueIsNotReportedAsTheOneBefore() {
        built();
        ((ObjectNode) stored.get(TRANSFORM).path("transform")).put("enabled", true);
        MaterializedStatus status = entities.status("Shifts", "Shift");
        Assert.assertEquals(MaterializedStatus.RUNNING, status.getStatus());
        Assert.assertNull(status.getLastRun());
    }

    @Test
    public void testARefreshRunsTheTransformAnewAndKeepsTheIndex() {
        built();
        Assert.assertEquals(MaterializedStatus.RUNNING, entities.refresh("Shifts", "Shift").getStatus());
        Assert.assertEquals(List.of("PUT " + PIPELINE, "DELETE " + TRANSFORM, "PUT " + TRANSFORM),
                calls.stream().filter(call -> !call.startsWith("GET") && !call.startsWith("POST")).collect(Collectors.toList()));
        Assert.assertTrue(stored.get(TRANSFORM).at("/transform/enabled").asBoolean());
    }

    @Test
    public void testARefreshIsRefusedBeforeABuildWhileRunningAndAfterAChange() throws Exception {
        assertError(FuseError.Conflict.class, "build it first", () -> entities.refresh("Shifts", "Shift"));
        entities.build("Shifts", "Shift");
        assertError(FuseError.Conflict.class, "a run is under way", () -> entities.refresh("Shifts", "Shift"));
        ended("finished", 1L, null);
        register(SHIFT.replace("6h", "1h"));
        assertError(FuseError.Conflict.class, "its definition has changed", () -> entities.refresh("Shifts", "Shift"));
        register("\"index\":\"shifts\"," + SHIFT);
        hits = "{\"_id\":\"f8\"}";
        assertError(FuseError.Refusal.class, "document f8", () -> entities.refresh("Shifts", "Shift"));
    }

    @Test
    public void testADropDeletesWhatTheBuildCreatedAndCanBeRepeated() {
        built();
        Assert.assertEquals(MaterializedStatus.NONE, entities.drop("Shifts", "Shift").getStatus());
        Assert.assertEquals(Set.of("/flights"), stored.keySet());
        entities.drop("Shifts", "Shift");
    }

    @Test
    public void testADropWaitsForTheRunToEnd() {
        entities.build("Shifts", "Shift");
        assertError(FuseError.Conflict.class, "a run is under way", () -> entities.drop("Shifts", "Shift"));
        Assert.assertTrue(stored.containsKey("/shifts"));
        ended("failed", 1L, "why");
        entities.drop("Shifts", "Shift");
        Assert.assertFalse(stored.containsKey("/shifts"));
    }

    @Test
    public void testARefreshIsRefusedWhenAFieldOfTheSourceHasAnotherType() throws Exception {
        built();
        stored.put("/flights", JSON.readTree("{\"mappings\":" + FLIGHTS.replace("integer", "float") + "}"));
        assertError(FuseError.Conflict.class, "types of the source's fields have changed (delay is long, and would be double)", () -> entities.refresh("Shifts", "Shift"));
        Assert.assertTrue("the entity stays as it was", stored.containsKey(TRANSFORM));
    }

    @Test
    public void testTheFirstBuildOnAClusterThatNeverHadATransform() {
        noTransforms = true;
        Assert.assertEquals(MaterializedStatus.NONE, entities.status("Shifts", "Shift").getStatus());
        Assert.assertEquals(MaterializedStatus.RUNNING, entities.build("Shifts", "Shift").getStatus());
        Assert.assertTrue(stored.containsKey(TRANSFORM));
    }

    @Test
    public void testARefreshIgnoresFieldsThatAnIndexTemplateAdded() {
        built();
        ((ObjectNode) stored.get("/shifts").at("/mappings/properties")).putObject("distanceKm").put("type", "float");
        Assert.assertEquals(MaterializedStatus.RUNNING, entities.refresh("Shifts", "Shift").getStatus());
    }

    @Test
    public void testABuildWhoseLastAnswerIsLostDeletesTheTransformItMade() {
        answerLost = TRANSFORM;
        assertError(FuseError.class, "504", () -> entities.build("Shifts", "Shift"));
        Assert.assertEquals(Set.of("/flights"), stored.keySet());
    }

    @Test
    public void testABuildAfterTheIndexWasDeletedByHandReplacesTheTransform() {
        built();
        stored.remove("/shifts");
        Assert.assertEquals(MaterializedStatus.RUNNING, entities.build("Shifts", "Shift").getStatus());
        stored.remove("/shifts");
        assertError(FuseError.Conflict.class, "a run is under way", () -> entities.build("Shifts", "Shift"));
    }

    /** a transform's document id joins the keys by ':', whatever the template's separator is */
    @Test
    public void testTheDocumentIdIsTheEntitysId() {
        entities.build("Shifts", "Shift");
        Assert.assertTrue(script(), script().contains("ctx._id = ctx.shiftId; "));
    }

    @Test
    public void testAnIndexDeletedByHandIsNotReportedAsFinished() {
        built();
        stored.remove("/shifts");
        Assert.assertEquals(MaterializedStatus.NONE, entities.status("Shifts", "Shift").getStatus());
    }

    /** an index of the same name that someone else made, or that another entity's build made */
    @Test
    public void testAnIndexTheEngineDidNotBuildForTheEntityIsNeverTouched() throws Exception {
        String[] others = {"{}", "{\"mappings\":{\"_meta\":{\"yangdb\":{\"ontology\":\"Shifts\",\"entity\":\"Carrier\"}}}}",
                "{\"mappings\":{\"_meta\":{\"yangdb\":{\"ontology\":\"Other\",\"entity\":\"Shift\"}}}}"};
        for (String other : others) {
            stored.put("/shifts", JSON.readTree(other));
            assertError(FuseError.Conflict.class, "was not built for this entity", () -> entities.drop("Shifts", "Shift"));
            assertError(FuseError.Conflict.class, "was not built for this entity", () -> entities.refresh("Shifts", "Shift"));
        }
        Assert.assertTrue(calls.toString(), calls.stream().allMatch(call -> call.equals("GET /shifts/_mapping")));
    }

    @Test
    public void testAnUnknownOntologyOrEntityIsNotFound() {
        assertError(FuseError.NotFound.class, "no index provider", () -> entities.build("Other", "Shift"));
        assertError(FuseError.NotFound.class, "no materialized entity Nope", () -> entities.status("Shifts", "Nope"));
        assertError(FuseError.NotFound.class, "no materialized entity Flight", () -> entities.drop("Shifts", "Flight"));
    }

    @Test
    public void testAProfileReadsTheRunOfTheIndexBehindTheAlias() throws Exception {
        register("\"index\":\"shifts-1\"," + SHIFT);
        entities.build("Shifts", "Shift");
        register("\"index\":\"shifts-2\"," + SHIFT);
        Assert.assertEquals(MaterializedStatus.RUNNING, entities.read("Shifts").get(0).getStatus());
        ((ObjectNode) stored.get("/_plugins/_transform/yangdb-shifts-1").path("transform")).put("enabled", false);
        explain = "{\"transform_metadata\":{\"status\":\"finished\",\"last_updated_at\":1735689600000}}";
        List<MaterializedStatus> read = entities.read("Shifts");
        Assert.assertEquals(1, read.size());
        Assert.assertEquals("shifts-1", read.get(0).getIndex());
        Assert.assertEquals("2025-01-01T00:00:00Z", read.get(0).getLastRun());
        explain = "{\"transform_metadata\":{\"status\":\"failed\",\"failure_reason\":\"internals\"}}";
        Assert.assertEquals(MaterializedStatus.FAILED, entities.read("Shifts").get(0).getStatus());
        Assert.assertNull("the profile's reader need not be an admin", entities.read("Shifts").get(0).getFailure());
    }

    @Test
    public void testAProfileNeverFailsForItsMaterializedEntities() throws Exception {
        Assert.assertEquals(MaterializedStatus.UNKNOWN, entities.read("Shifts").get(0).getStatus());
        Assert.assertTrue(entities.read("Other").isEmpty());
        calls.clear();
        Assert.assertTrue(entities(false).read("Shifts").isEmpty());
        Assert.assertTrue("off asks nothing of the cluster", calls.isEmpty());
    }
}
