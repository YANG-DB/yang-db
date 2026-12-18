package com.yangdb.fuse.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class TextSearchToolTest {
    static final String PAPERS = "{\"data\":{\"ont\":\"Papers\","
            + "\"entityTypes\":[{\"eType\":\"Paper\",\"properties\":[\"title\",\"embedding\"]},{\"eType\":\"Author\",\"properties\":[\"name\"]}],"
            + "\"relationshipTypes\":[],"
            + "\"properties\":[{\"pType\":\"title\",\"type\":\"string\"},{\"pType\":\"name\",\"type\":\"string\"},"
            + "{\"pType\":\"embedding\",\"type\":\"knn_vector(4, cosinesimil, lucene)\"}]}}";
    static final String QUERY = "MATCH (p:Paper)<-[:authored]-(a:Author) WHERE knn(p.embedding, $v, 5) RETURN p.title, a.name";

    private final ObjectMapper mapper = new ObjectMapper();
    private FakeApi api;
    private FakeEmbeddingClient embedder;
    private TextSearchTool tool;

    @Before
    public void setUp() {
        api = new FakeApi();
        api.answers.put("/fuse/catalog/ontology/Papers", PAPERS);
        api.answers.put("/fuse/query/cypher", "{\"data\":{\"rows\":\"graph paper\"}}");
        embedder = new FakeEmbeddingClient(0.123456f, -0.5f, 0.25f, 0.75f);
        tool = new TextSearchTool(api, new YangDbTools(api, 50, 100_000), embedder);
    }

    @Test
    public void testTextBecomesAVectorOfTheFieldsDimensionSentAsParameterV() throws Exception {
        String out = tool.searchByText("Papers", "graph databases", QUERY, 500, null);

        Assert.assertEquals(List.of("graph databases"), embedder.texts);
        Assert.assertEquals(List.of("GET /fuse/catalog/ontology/Papers", "POST /fuse/query/cypher"), api.calls);
        JsonNode body = mapper.readTree(api.lastBody);
        Assert.assertEquals(QUERY, body.path("query").asText());
        Assert.assertEquals("Papers", body.path("ontology").asText());
        Assert.assertEquals("cypher", body.path("type").asText());
        Assert.assertEquals(TextSearchTool.QUERY_TTL_MS, body.path("ttl").asLong());
        JsonNode v = body.path("parameters").path("v");
        Assert.assertEquals(4, v.size());
        Assert.assertEquals(0.123456f, v.get(0).floatValue(), 0f);
        Assert.assertEquals(0.75f, v.get(3).floatValue(), 0f);
        Assert.assertEquals("forwardPaths", body.path("createCursorRequest").path("cursorType").asText());
        Assert.assertEquals(50, body.path("createCursorRequest").path("createPageRequest").path("pageSize").asInt());
        Assert.assertTrue(body.path("createCursorRequest").path("createPageRequest").path("fetch").asBoolean());

        JsonNode answer = mapper.readTree(out);
        Assert.assertEquals("Paper.embedding", answer.path("knnField").asText());
        Assert.assertEquals(4, answer.path("dimensions").asInt());
        Assert.assertEquals("graph paper", answer.path("answer").path("data").path("rows").asText());
        // the vector goes to the engine, never back to the agent
        Assert.assertFalse(out, out.contains("0.123456"));
    }

    @Test
    public void testProjectionFormatAsksForTheProjectionCursor() throws Exception {
        tool.searchByText("Papers", "graph databases", QUERY, 10, "projection");
        JsonNode body = mapper.readTree(api.lastBody);
        Assert.assertEquals("projection", body.path("createCursorRequest").path("cursorType").asText());
        Assert.assertEquals(10, body.path("createCursorRequest").path("createPageRequest").path("pageSize").asInt());
    }

    @Test
    public void testDimensionMismatchIsRefusedAndNothingIsSent() throws Exception {
        embedder.vector = new float[]{0.1f, 0.2f, 0.3f};
        try {
            tool.searchByText("Papers", "graph databases", QUERY, null, null);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("Dimension mismatch"));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("knn_vector(4"));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("3 numbers"));
        }
        Assert.assertEquals(List.of("GET /fuse/catalog/ontology/Papers"), api.calls);
    }

    @Test
    public void testEmptyOrBlankTextIsRefusedBeforeEmbedding() throws Exception {
        for (String text : new String[]{null, "", "   "}) {
            try {
                tool.searchByText("Papers", text, QUERY, null, null);
                Assert.fail(String.valueOf(text));
            } catch (IllegalArgumentException e) {
                Assert.assertTrue(e.getMessage(), e.getMessage().contains("'text' is required"));
            }
        }
        Assert.assertTrue(embedder.texts.isEmpty());
        Assert.assertTrue(api.calls.isEmpty());
    }

    @Test
    public void testTooLongTextIsRefused() throws Exception {
        try {
            tool.searchByText("Papers", "x".repeat(TextSearchTool.MAX_TEXT_CHARS + 1), QUERY, null, null);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("at most " + TextSearchTool.MAX_TEXT_CHARS));
        }
        Assert.assertTrue(embedder.texts.isEmpty());
    }

    @Test
    public void testQueryNeedsExactlyOneKnnOnV() throws Exception {
        String[] bad = {
                "MATCH (p:Paper) RETURN p.title",
                "MATCH (p:Paper) WHERE knn(p.embedding, [0.1, 0.2], 5) RETURN p.title",
                "MATCH (p:Paper) WHERE knn(p.embedding, $v, 5) AND knn(p.embedding, $v, 3) RETURN p.title",
        };
        for (String query : bad) {
            try {
                tool.searchByText("Papers", "graph", query, null, null);
                Assert.fail(query);
            } catch (IllegalArgumentException e) {
                Assert.assertTrue(e.getMessage(), e.getMessage().contains("exactly one knn"));
            }
        }
        Assert.assertTrue(embedder.texts.isEmpty());
        Assert.assertTrue(api.calls.isEmpty());
    }

    @Test
    public void testKnnVariableNeedsALabel() throws Exception {
        try {
            tool.searchByText("Papers", "graph", "MATCH (p) WHERE knn(p.embedding, $v, 5) RETURN p", null, null);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("(p:Paper)"));
        }
    }

    @Test
    public void testFieldThatIsNotAKnnVectorIsRefused() throws Exception {
        try {
            tool.searchByText("Papers", "graph", "MATCH (p:Paper) WHERE knn(p.title, $v, 5) RETURN p", null, null);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("not a knn_vector"));
        }
        try {
            tool.searchByText("Papers", "graph", "MATCH (a:Author) WHERE knn(a.embedding, $v, 5) RETURN a", null, null);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("Author has no property embedding"));
        }
        Assert.assertTrue(embedder.texts.isEmpty());
    }

    @Test
    public void testAWriteQueryIsRefused() throws Exception {
        try {
            tool.searchByText("Papers", "graph", "MATCH (p:Paper) WHERE knn(p.embedding, $v, 5) DETACH DELETE p", null, null);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("read-only"));
        }
        Assert.assertTrue(api.calls.isEmpty());
    }

    @Test
    public void testProviderFailureIsAToolErrorWithoutCredentialsInOutputOrLogs() throws Exception {
        String secret = "fake-secret-" + "for-this-test-only";
        String keyId = "AKIA" + "TESTONLYNOTAKEY0";
        embedder.failure = new IOException("Bedrock answered HTTP 403: User: arn:aws:iam::000000000000:user/someone is not "
                + "authorized to perform: bedrock:InvokeModel; key " + keyId);
        Map<String, Object> args = new HashMap<>();
        args.put("ontology", "Papers");
        args.put("text", "graph databases " + secret);
        args.put("query", QUERY);
        List<SyncToolSpecification> specs = YangDbMcpServer.specifications(new YangDbTools(api), tool, McpJsonDefaults.getMapper());
        SyncToolSpecification spec = specs.stream().filter(s -> s.tool().name().equals("search_by_text")).findFirst().orElseThrow(AssertionError::new);

        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream logs = new ByteArrayOutputStream();
        McpSchema.CallToolResult result;
        try {
            System.setOut(new PrintStream(logs, true));
            System.setErr(new PrintStream(logs, true));
            result = spec.callHandler().apply(null, new McpSchema.CallToolRequest("search_by_text", args));
        } finally {
            System.setOut(out);
            System.setErr(err);
        }

        Assert.assertTrue(result.isError());
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        Assert.assertTrue(text, text.contains("Embedding failed with fake:test-model"));
        Assert.assertTrue(text, text.contains("403"));
        for (String leak : new String[]{"000000000000", "user/someone", keyId, secret}) {
            Assert.assertFalse(leak, text.contains(leak));
            Assert.assertFalse(leak, logs.toString().contains(leak));
        }
        Assert.assertEquals(List.of("GET /fuse/catalog/ontology/Papers"), api.calls);
    }

    @Test
    public void testRedactRemovesArnsAccountsAndKeyIdsAndCutsLongMessages() {
        Assert.assertEquals("not authorized: arn:(redacted) in (account) by (access key id)",
                TextSearchTool.redact("not authorized: arn:aws:bedrock:us-east-1:000000000000:foundation-model/x in 000000000000 by " + "ASIA" + "TESTONLYNOTAKEY0"));
        Assert.assertEquals(503, TextSearchTool.redact("y".repeat(900)).length());
    }

    @Test
    public void testServerOffersSearchByTextOnlyWithAnEmbeddingProvider() {
        List<String> without = YangDbMcpServer.specifications(new YangDbTools(api), null, McpJsonDefaults.getMapper())
                .stream().map(s -> s.tool().name()).collect(Collectors.toList());
        Assert.assertFalse(without.contains("search_by_text"));
        List<SyncToolSpecification> with = YangDbMcpServer.specifications(new YangDbTools(api), tool, McpJsonDefaults.getMapper());
        SyncToolSpecification spec = with.get(with.size() - 1);
        Assert.assertEquals("search_by_text", spec.tool().name());
        Assert.assertTrue(spec.tool().description().contains("fake:test-model"));
        Assert.assertEquals(List.of("ontology", "text", "query"), spec.tool().inputSchema().required());
    }
}
