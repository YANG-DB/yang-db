package com.yangdb.fuse.services.controllers;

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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.introspect.BeanPropertyDefinition;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.module.paramnames.ParameterNamesModule;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.yangdb.fuse.dispatcher.cursor.CompositeCursorFactory;
import com.yangdb.fuse.dispatcher.cursor.CreateCursorRequestDeserializer;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.ontology.AiContext;
import com.yangdb.fuse.model.ontology.CompositeType;
import com.yangdb.fuse.model.ontology.DirectiveType;
import com.yangdb.fuse.model.ontology.EPair;
import com.yangdb.fuse.model.ontology.EntityType;
import com.yangdb.fuse.model.ontology.EnumeratedType;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.ontology.Value;
import com.yangdb.fuse.model.profile.QueryProfileStepInfoData;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.results.TableQueryResult;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.transport.Status;
import com.yangdb.fuse.model.transport.cursor.CountCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCsvCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateForwardOnlyPathTraversalCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateHierarchyFlattenCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateInnerQueryCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateSubgraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.FindPathTraversalCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * F12 (spec work items 4 and 7): the answers of the query, cursor, page and catalog routes, and the cursor requests,
 * are what the distribution's OpenAPI spec describes. Each check writes real engine objects with a mapper set up as the
 * engine's renderer sets up its own ({@code LoggingJacksonModule}) and validates the JSON against the spec's schema;
 * the field-name checks compare each schema's properties with the ones Jackson writes for the class.
 */
public class OpenApiSchemasTest {
    private static final Path REPO = Paths.get("..").toAbsolutePath().normalize();
    private static final String SPEC = "distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json";
    private static final ObjectMapper mapper = new ObjectMapper();
    /** reads request bodies: the engine adds the cursor request deserializer to it (ServiceModule.PostConfigurer) */
    private static final ObjectMapper bodyMapper = new ObjectMapper();
    private static JsonNode spec;
    private static JsonNode schemas;

    /** the cursor request classes, by the cursorType they declare */
    private static final Map<String, Class<? extends CreateCursorRequest>> CURSORS = new LinkedHashMap<>();

    static {
        // as LoggingJacksonModule configures the renderer's mapper
        mapper.registerModule(new Jdk8Module());
        mapper.registerModule(new JavaTimeModule());
        mapper.registerModule(new ParameterNamesModule());

        CURSORS.put(CreateForwardOnlyPathTraversalCursorRequest.CursorType, CreateForwardOnlyPathTraversalCursorRequest.class);
        CURSORS.put(CreatePathsCursorRequest.CursorType, CreatePathsCursorRequest.class);
        CURSORS.put(CountCursorRequest.CursorType, CountCursorRequest.class);
        CURSORS.put(CreateHierarchyFlattenCursorRequest.CursorType, CreateHierarchyFlattenCursorRequest.class);
        CURSORS.put(CreateGraphCursorRequest.CursorType, CreateGraphCursorRequest.class);
        CURSORS.put(CreateGraphHierarchyCursorRequest.CursorType, CreateGraphHierarchyCursorRequest.class);
        CURSORS.put(LogicalGraphCursorRequest.CursorType, LogicalGraphCursorRequest.class);
        CURSORS.put(CreateSubgraphCursorRequest.CursorType, CreateSubgraphCursorRequest.class);
        CURSORS.put(CreateNeighbourhoodCursorRequest.CursorType, CreateNeighbourhoodCursorRequest.class);
        CURSORS.put(FindPathTraversalCursorRequest.CursorType, FindPathTraversalCursorRequest.class);
        CURSORS.put(CreateCsvCursorRequest.CursorType, CreateCsvCursorRequest.class);
        CURSORS.put(ProjectionCursorRequest.CursorType, ProjectionCursorRequest.class);
        CURSORS.put(CreateInnerQueryCursorRequest.CursorType, CreateInnerQueryCursorRequest.class);

        List<CompositeCursorFactory.Binding> bindings = new ArrayList<>();
        CURSORS.forEach((type, klass) -> bindings.add(new CompositeCursorFactory.Binding(type, klass, null)));
        SimpleModule cursors = new SimpleModule();
        cursors.addDeserializer(CreateCursorRequest.class, new CreateCursorRequestDeserializer(bindings));
        bodyMapper.registerModule(cursors);
    }

    @BeforeClass
    public static void readSpec() throws IOException {
        spec = mapper.readTree(REPO.resolve(SPEC).toFile());
        schemas = spec.path("components").path("schemas");
    }

    // ---------------------------------------------------------------- helpers

    private static Set<ValidationMessage> validate(String schemaName, JsonNode value) {
        ObjectNode root = mapper.createObjectNode();
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        root.putObject("components").set("schemas", schemas);
        root.put("$ref", "#/components/schemas/" + schemaName);
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(root).validate(value);
    }

    private static JsonNode assertValid(String schemaName, Object value) {
        JsonNode json = mapper.valueToTree(value);
        Set<ValidationMessage> errors = validate(schemaName, json);
        Assert.assertTrue(schemaName + " should describe " + json + ", but: " + errors, errors.isEmpty());
        return json;
    }

    private static JsonNode schema(String name) {
        JsonNode schema = schemas.path(name);
        Assert.assertFalse(name + " is not in components/schemas", schema.isMissingNode());
        return schema;
    }

    /** a schema's property names, its allOf parts included */
    private static TreeSet<String> documented(String name) {
        TreeSet<String> names = new TreeSet<>();
        collect(schema(name), names);
        return names;
    }

    private static void collect(JsonNode schema, Set<String> names) {
        if (schema.has("$ref")) {
            collect(schema(schema.get("$ref").asText().replace("#/components/schemas/", "")), names);
        }
        schema.path("properties").fieldNames().forEachRemaining(names::add);
        for (JsonNode part : schema.path("allOf")) {
            collect(part, names);
        }
    }

    /** the property names Jackson writes for a class (a class-level @JsonIgnoreProperties applied) */
    private static TreeSet<String> written(Class<?> type) {
        TreeSet<String> names = new TreeSet<>();
        for (BeanPropertyDefinition property : mapper.getSerializationConfig().introspect(mapper.constructType(type)).findProperties()) {
            if (property.couldSerialize()) {
                names.add(property.getName());
            }
        }
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            JsonIgnoreProperties ignored = c.getAnnotation(JsonIgnoreProperties.class);
            if (ignored != null) {
                names.removeAll(Arrays.asList(ignored.value()));
            }
        }
        return names;
    }

    private static String responseSchema(String method, String path, String code) {
        JsonNode schema = spec.path("paths").path(path).path(method).path("responses").path(code)
                .path("content").path("application/json").path("schema");
        Assert.assertFalse(method + " " + path + " " + code + " has no JSON body", schema.isMissingNode());
        return schema.path("$ref").asText().replace("#/components/schemas/", "");
    }

    private static <T> ContentResponse<T> envelope(Status status, T data) {
        return ContentResponse.Builder.<T>builder(status, Status.INTERNAL_SERVER_ERROR).requestId("r1").elapsed(12)
                .data(data).compose();
    }

    private static QueryResourceInfo query(CreateCursorRequest cursorRequest) {
        PageResourceInfo page = new PageResourceInfo("/fuse/query/q1/cursor/1/page/1", "1", 10, 2, 7, true,
                Collections.singletonMap("assignments", Collections.emptyList()));
        CursorResourceInfo cursor = new CursorResourceInfo("/fuse/query/q1/cursor/1", "1", cursorRequest,
                Collections.singletonList(new QueryProfileStepInfoData("step", 3, 100, "{}")),
                "/fuse/query/q1/cursor/1/page", Collections.singletonList(page));
        return new QueryResourceInfo(CreateQueryRequestMetadata.QueryType.concrete, "/fuse/query/q1", "q1",
                "/fuse/query/q1/cursor", cursor);
    }

    // ---------------------------------------------------------------- envelopes and resource infos

    @Test
    public void testQueryAnswersMatchQueryResourceInfoResponse() {
        JsonNode json = assertValid("QueryResourceInfoResponse", envelope(Status.CREATED, query(new CreateGraphCursorRequest())));
        Assert.assertEquals("00000012", json.path("elapsed").asText());
        Assert.assertEquals("q1", json.path("data").path("resourceId").asText());
        // a query without cursors, and a query whose cursor failed
        assertValid("QueryResourceInfoResponse", envelope(Status.OK, new QueryResourceInfo(
                CreateQueryRequestMetadata.QueryType.parameterized, "/fuse/query/q2", "q2", "/fuse/query/q2/cursor")));
        CursorResourceInfo failed = new CursorResourceInfo("/fuse/query/q3/cursor/1", "1", null, "/fuse/query/q3/cursor/1/page")
                .withState("failed").error(new FuseError("Cursor", "boom"));
        assertValid("QueryResourceInfoResponse", envelope(Status.CREATED, new QueryResourceInfo(
                CreateQueryRequestMetadata.QueryType.concrete, "/fuse/query/q3", "q3", "/fuse/query/q3/cursor", failed)
                .error(new FuseError("Query", "boom"))));
    }

    @Test
    public void testCursorAndPageAnswersMatchTheirResponses() {
        QueryResourceInfo query = query(new CreateNeighbourhoodCursorRequest().withTag("p"));
        CursorResourceInfo cursor = query.getCursorResourceInfos().get(0);
        assertValid("CursorResourceInfoResponse", envelope(Status.CREATED, cursor));
        assertValid("PageResourceInfoResponse", envelope(Status.CREATED, cursor.getPageResourceInfos().get(0)));
        assertValid("PageResourceInfoResponse", envelope(Status.OK,
                new PageResourceInfo("/fuse/query/q1/cursor/1/page/2", "2", 10, 0, 0, false)));
        assertValid("StoreResourceInfoResponse", envelope(Status.OK,
                new StoreResourceInfo("/fuse/query", null, Arrays.asList("/fuse/query/q1", "/fuse/query/q2"))));
        assertValid("BooleanResponse", envelope(Status.ACCEPTED, true));
        // the page data routes answer the bare envelope; an engine failure carries the exception
        assertValid("ContentResponse", envelope(Status.OK, Collections.singletonMap("assignments", Collections.emptyList())));
        JsonNode failure = assertValid("ContentResponse", ContentResponse.internalError(new IllegalStateException("boom")));
        Assert.assertEquals("boom", failure.path("error").path("message").asText());
    }

    @Test
    public void testATableMatchesItsSchemaWholeAndTruncated() {
        TableQueryResult table = new TableQueryResult(Arrays.asList("d.color", "n"),
                Arrays.asList(Arrays.asList("GRAY", 137L), Arrays.asList(null, 1L)));
        table.setQueryId("q1");
        table.setCursorId("1");
        assertValid("TableQueryResult", table);
        table.setTruncated(new BudgetBreach(BudgetBreach.MAX_GROUPS, 2, null).explained("groups are missing", Arrays.asList("raise it")));
        JsonNode json = assertValid("TableQueryResult", table);
        Assert.assertEquals("[\"raise it\"]", json.path("truncated").path("alternatives").toString());
    }

    @Test
    public void testCatalogAnswersMatchTheOntologySchemas() throws IOException {
        List<Ontology> ontologies = new ArrayList<>();
        for (String dir : Arrays.asList("distribution/resources/assembly/Dragons/ontology", "fuse-model/src/test/resources/OntologyJsons",
                "fuse-service/src/test/resources/ontology", "examples/flights/ontology", "examples/openalex/ontology",
                "docs/tutorial/sample/social/ontology")) {
            try (Stream<Path> files = Files.list(REPO.resolve(dir))) {
                for (Path file : files.filter(p -> p.toString().endsWith(".json"))
                        .filter(p -> !p.getFileName().toString().startsWith("._"))
                        // an OntologyTransformer (OntologyTransformerTest), not an ontology
                        .filter(p -> !p.getFileName().toString().equals("Knowledge_Transformation.json"))
                        .sorted().collect(Collectors.toList())) {
                    JsonNode node = mapper.readTree(file.toFile());
                    if (node.has("ont") && node.has("entityTypes")) {
                        Ontology ontology = mapper.treeToValue(node, Ontology.class);
                        assertValid("Ontology", ontology);
                        ontologies.add(ontology);
                    }
                }
            }
        }
        Assert.assertTrue("expected the ontology corpus, found " + ontologies.size(), ontologies.size() >= 8);
        assertValid("OntologyResponse", envelope(Status.OK, ontologies.get(0)));
        assertValid("OntologyListResponse", envelope(Status.OK, ontologies));
        assertValid("StringListResponse", envelope(Status.OK, Arrays.asList("Dragons", "Flights")));
        assertValid("StringResponse", envelope(Status.OK, "{\"entityTypes\":[]}"));
        // the spec's own example is an ontology the engine reads
        assertValid("Ontology", mapper.convertValue(schema("Ontology").path("example"), Ontology.class));
    }

    @Test
    public void testDocumentedFieldsAreTheSerializedOnes() {
        Map<String, Class<?>> pairs = new LinkedHashMap<>();
        pairs.put("ContentResponse", ContentResponse.class);
        pairs.put("QueryResourceInfo", QueryResourceInfo.class);
        pairs.put("CursorResourceInfo", CursorResourceInfo.class);
        pairs.put("PageResourceInfo", PageResourceInfo.class);
        pairs.put("StoreResourceInfo", StoreResourceInfo.class);
        pairs.put("QueryProfileStepInfo", QueryProfileStepInfoData.class);
        pairs.put("Error", FuseError.class);
        pairs.put("Ontology", Ontology.class);
        pairs.put("OntologyEntityType", EntityType.class);
        pairs.put("OntologyRelationshipType", RelationshipType.class);
        pairs.put("OntologyEPair", EPair.class);
        pairs.put("OntologyProperty", Property.class);
        pairs.put("OntologyDirective", DirectiveType.class);
        pairs.put("OntologyEnumeratedType", EnumeratedType.class);
        pairs.put("OntologyValue", Value.class);
        pairs.put("OntologyCompositeType", CompositeType.class);
        pairs.put("AiContext", AiContext.class);
        pairs.put("TableQueryResult", TableQueryResult.class);
        pairs.put("BudgetBreach", BudgetBreach.class);
        pairs.put("CsvElement", CreateCsvCursorRequest.CsvElement.class);
        for (Map.Entry<String, Class<?>> pair : pairs.entrySet()) {
            Assert.assertEquals(pair.getKey() + " vs " + pair.getValue().getSimpleName(), written(pair.getValue()), documented(pair.getKey()));
        }
    }

    // ---------------------------------------------------------------- cursor requests (item 7)

    /** a request of each type with its own fields set, as a client would send it */
    private static final Map<String, String> SAMPLES = new LinkedHashMap<>();

    static {
        String common = "\"ontology\":\"Dragons\",\"include\":\"entities\",\"maxExecutionTime\":1000,\"profile\":true,"
                + "\"consistent\":true,\"createPageRequest\":{\"pageSize\":10,\"fetch\":true},"
                + "\"budget\":{\"maxNodes\":100,\"maxFrontier\":10,\"maxEdgesPerNode\":5,\"timeoutMs\":1000,\"onBreach\":\"truncate\"}";
        for (String type : CURSORS.keySet()) {
            SAMPLES.put(type, "{\"cursorType\":\"" + type + "\"," + common + "}");
        }
        SAMPLES.put("graph", "{\"cursorType\":\"graph\",\"format\":\"XML\"," + common + "}");
        SAMPLES.put("graphHierarchy", "{\"cursorType\":\"graphHierarchy\",\"format\":\"JSON\",\"countTags\":[\"A\"]," + common + "}");
        SAMPLES.put("LogicalGraphCursorRequest", "{\"cursorType\":\"LogicalGraphCursorRequest\",\"countTags\":[\"A\"]," + common + "}");
        SAMPLES.put("subgraph", "{\"cursorType\":\"subgraph\",\"rank\":{\"decay\":0.5,\"weightProperty\":\"w\",\"topK\":3}," + common + "}");
        SAMPLES.put("neighbourhood", "{\"cursorType\":\"neighbourhood\",\"tag\":\"p\",\"text\":{\"field\":\"name\",\"query\":\"x\"},"
                + "\"aggregate\":{\"field\":\"color\",\"size\":5},"
                + "\"knn\":{\"field\":\"embedding\",\"vector\":[0.5,1.0],\"k\":4},\"maxIds\":50," + common + "}");
        SAMPLES.put("findPaths", "{\"cursorType\":\"findPaths\",\"amount\":3," + common + "}");
        SAMPLES.put("csv", "{\"cursorType\":\"csv\",\"withHeaders\":false,\"csvElements\":[{\"tag1\":\"A\",\"tag2\":\"B\","
                + "\"property\":\"name\",\"elementType\":\"Prop\"}]," + common + "}");
        SAMPLES.put("projection", "{\"cursorType\":\"projection\",\"async\":true," + common + "}");
        // inner: the engine builds it (StandardCursorDriver); a body's nested cursorRequest is read by a plain mapper
        // (CreateCursorRequestDeserializer), which cannot build the abstract CreateCursorRequest, so none is sent here
        SAMPLES.put("inner", "{\"cursorType\":\"inner\",\"cursorRequest\":null," + common + "}");
    }

    private static String variant(String cursorType) {
        JsonNode mapped = schema("CreateCursorRequest").path("discriminator").path("mapping").path(cursorType);
        Assert.assertFalse(cursorType + " is not in the discriminator mapping", mapped.isMissingNode());
        return mapped.asText().replace("#/components/schemas/", "");
    }

    @Test
    public void testCursorTypeEnumIsTheEngineList() {
        List<String> documented = new ArrayList<>();
        schema("CursorType").path("enum").forEach(v -> documented.add(v.asText()));
        Assert.assertEquals(new TreeSet<>(CURSORS.keySet()), new TreeSet<>(documented));
        Assert.assertEquals(documented.size(), new TreeSet<>(documented).size());
        List<String> mapped = new ArrayList<>();
        schema("CreateCursorRequest").path("discriminator").path("mapping").fieldNames().forEachRemaining(mapped::add);
        Assert.assertEquals(new TreeSet<>(documented), new TreeSet<>(mapped));
        Assert.assertEquals("cursorType", schema("CreateCursorRequest").path("discriminator").path("propertyName").asText());
        // the /run routes resolve each name to its class (an unknown name falls back to LogicalGraphCursorRequest)
        for (Map.Entry<String, Class<? extends CreateCursorRequest>> type : CURSORS.entrySet()) {
            Assert.assertEquals(type.getKey(), type.getValue(), CursorFactory.resolve(type.getKey()));
        }
    }

    @Test
    public void testEveryCursorRequestRoundTripsThroughItsVariant() throws IOException {
        for (Map.Entry<String, Class<? extends CreateCursorRequest>> type : CURSORS.entrySet()) {
            JsonNode sent = mapper.readTree(SAMPLES.get(type.getKey()));
            String variant = variant(type.getKey());
            Assert.assertTrue(type.getKey() + ": " + validate(variant, sent), validate(variant, sent).isEmpty());
            Assert.assertTrue(type.getKey() + ": " + validate("CreateCursorRequest", sent), validate("CreateCursorRequest", sent).isEmpty());
            // what the engine reads from it and writes back (in a CursorResourceInfo) matches too
            CreateCursorRequest request = bodyMapper.treeToValue(sent, CreateCursorRequest.class);
            Assert.assertEquals(type.getKey(), type.getValue(), request.getClass());
            JsonNode written = assertValid("CreateCursorRequest", request);
            assertValid(variant, request);
            assertKept(type.getKey(), sent, written);
        }
        // a request of the wrong shape for its type is refused
        Assert.assertFalse(validate("CreateCursorRequest", mapper.readTree("{\"cursorType\":\"graph\",\"format\":\"PNG\"}")).isEmpty());
        Assert.assertFalse(validate("CreateCursorRequest", mapper.readTree("{\"cursorType\":\"nope\"}")).isEmpty());
        Assert.assertFalse(validate("CreateCursorRequest", mapper.readTree("{\"format\":\"JSON\"}")).isEmpty());
    }

    /** every field sent is read and written back with the same value */
    private static void assertKept(String where, JsonNode sent, JsonNode written) {
        for (Iterator<Map.Entry<String, JsonNode>> fields = sent.fields(); fields.hasNext(); ) {
            Map.Entry<String, JsonNode> field = fields.next();
            JsonNode back = written.get(field.getKey());
            Assert.assertNotNull(where + "." + field.getKey() + " is not written back", back);
            if (field.getValue().isObject()) {
                assertKept(where + "." + field.getKey(), field.getValue(), back);
            } else {
                Assert.assertEquals(where + "." + field.getKey(), field.getValue().toString(), back.toString());
            }
        }
    }

    @Test
    public void testCursorVariantsDocumentEveryFieldTheClassesWrite() {
        for (Map.Entry<String, Class<? extends CreateCursorRequest>> type : CURSORS.entrySet()) {
            String variant = variant(type.getKey());
            Assert.assertEquals(type.getKey() + " (" + variant + ")", written(type.getValue()), documented(variant));
        }
    }

    // ---------------------------------------------------------------- routes

    @Test
    public void testRoutesDocumentTheEnvelopeTheyAnswer() {
        String[][] expected = {
                {"post", "/query", "201", "QueryResourceInfoResponse"},
                {"post", "/query/call", "201", "QueryResourceInfoResponse"},
                {"post", "/query/cypher", "201", "QueryResourceInfoResponse"},
                {"post", "/query/sparql", "201", "QueryResourceInfoResponse"},
                {"post", "/query/graphQL", "201", "QueryResourceInfoResponse"},
                {"post", "/query/v1", "201", "QueryResourceInfoResponse"},
                {"post", "/query/{id}", "201", "QueryResourceInfoResponse"},
                {"get", "/query/{id}", "200", "QueryResourceInfoResponse"},
                {"post", "/query/v1/run", "201", "QueryResourceInfoResponse"},
                {"get", "/query/cypher/run", "201", "QueryResourceInfoResponse"},
                {"post", "/query/cypher/run", "201", "QueryResourceInfoResponse"},
                {"get", "/query/graphQL/run", "201", "QueryResourceInfoResponse"},
                {"post", "/query/graphQL/run", "201", "QueryResourceInfoResponse"},
                {"get", "/query/sparql/run", "201", "QueryResourceInfoResponse"},
                {"post", "/query/sparql/run", "201", "QueryResourceInfoResponse"},
                {"get", "/query/{lang}/run", "201", "QueryResourceInfoResponse"},
                {"post", "/query/{lang}/run", "201", "QueryResourceInfoResponse"},
                {"get", "/query", "200", "StoreResourceInfoResponse"},
                {"delete", "/query/{id}", "202", "BooleanResponse"},
                {"post", "/query/{id}/cursor", "201", "CursorResourceInfoResponse"},
                {"get", "/query/{id}/cursor", "200", "StoreResourceInfoResponse"},
                {"get", "/query/{id}/cursor/{cursorId}", "200", "CursorResourceInfoResponse"},
                {"delete", "/query/{id}/cursor/{cursorId}", "202", "BooleanResponse"},
                {"post", "/query/{id}/cursor/{cursorId}/page", "201", "PageResourceInfoResponse"},
                {"get", "/query/{id}/cursor/{cursorId}/page", "200", "StoreResourceInfoResponse"},
                {"get", "/query/{id}/cursor/{cursorId}/page/{pageId}", "200", "PageResourceInfoResponse"},
                {"delete", "/query/{id}/cursor/{cursorId}/page/{pageId}", "202", "BooleanResponse"},
                {"get", "/query/{id}/cursor/{cursorId}/page/{pageId}/data", "200", "ContentResponse"},
                {"get", "/query/{id}/cursor/{cursorId}/page/{pageId}/format/{format}/data", "200", "ContentResponse"},
                {"get", "/query/{queryId}/cursor/{cursorId}/nextPageData", "200", "ContentResponse"},
                {"post", "/catalog/ontology", "200", "OntologyResponse"},
                {"get", "/catalog/ontology", "200", "OntologyListResponse"},
                {"get", "/catalog/ontology/{id}", "200", "OntologyResponse"},
                {"get", "/catalog/schema", "200", "StringListResponse"},
                {"get", "/catalog/schema/{id}", "200", "StringResponse"},
        };
        for (String[] route : expected) {
            Assert.assertEquals(route[0] + " " + route[1], route[3], responseSchema(route[0], route[1], route[2]));
        }
        Assert.assertEquals("#/components/schemas/Ontology", spec.path("paths").path("/catalog/ontology").path("post")
                .path("requestBody").path("content").path("application/json").path("schema").path("$ref").asText());
        Assert.assertEquals("#/components/schemas/CreateCursorRequest", spec.path("paths").path("/query/{id}/cursor").path("post")
                .path("requestBody").path("content").path("application/json").path("schema").path("$ref").asText());
    }

    @Test
    public void testCursorTypeParametersUseTheOneEnum() {
        int runs = 0;
        for (Iterator<Map.Entry<String, JsonNode>> paths = spec.path("paths").fields(); paths.hasNext(); ) {
            Map.Entry<String, JsonNode> path = paths.next();
            for (Iterator<Map.Entry<String, JsonNode>> ops = path.getValue().fields(); ops.hasNext(); ) {
                Map.Entry<String, JsonNode> op = ops.next();
                for (JsonNode parameter : op.getValue().path("parameters")) {
                    if ("cursorType".equals(parameter.path("name").asText())) {
                        String where = op.getKey() + " " + path.getKey();
                        Assert.assertTrue(where + " takes cursorType, but is not a /run route", path.getKey().endsWith("/run"));
                        Assert.assertEquals(where, "#/components/schemas/CursorType", parameter.path("schema").path("$ref").asText());
                        runs++;
                    }
                }
            }
        }
        Assert.assertEquals("the 9 /run operations", 9, runs);
        // cursor create reads the request body only
        for (JsonNode parameter : spec.path("paths").path("/query/{id}/cursor").path("post").path("parameters")) {
            Assert.assertEquals("path", parameter.path("in").asText());
        }
    }
}
