package com.yangdb.fuse.mcp;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class YangDbMcpServerTest {
    private FakeApi api;
    private List<SyncToolSpecification> specs;

    @Before
    public void setUp() {
        api = new FakeApi();
        specs = YangDbMcpServer.specifications(new YangDbTools(api), McpJsonDefaults.getMapper());
    }

    private McpSchema.CallToolResult call(String tool, Map<String, Object> arguments) {
        SyncToolSpecification spec = specs.stream().filter(s -> s.tool().name().equals(tool)).findFirst().orElseThrow(AssertionError::new);
        return spec.callHandler().apply(null, new McpSchema.CallToolRequest(tool, arguments));
    }

    private static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().get(0)).text();
    }

    @Test
    public void testServerOffersTheReadOnlyToolsAllMarkedReadOnly() {
        Assert.assertEquals("[list_ontologies, get_ontology, run_cypher, explain_cypher, list_projections, read_projection, aggregate_projection]",
                specs.stream().map(s -> s.tool().name()).collect(Collectors.toList()).toString());
        for (SyncToolSpecification spec : specs) {
            Assert.assertTrue(spec.tool().name(), spec.tool().annotations().readOnlyHint());
            Assert.assertFalse(spec.tool().name(), spec.tool().description().isEmpty());
            Assert.assertEquals("object", spec.tool().inputSchema().type());
        }
    }

    @Test
    public void testToolSchemasAreUnchangedByTheResources() {
        for (SyncToolSpecification spec : specs) {
            Assert.assertFalse(spec.tool().inputSchema().properties() == null && !spec.tool().name().equals("list_ontologies") && !spec.tool().name().equals("list_projections"));
        }
        SyncToolSpecification run = specs.stream().filter(s -> s.tool().name().equals("run_cypher")).findFirst().get();
        Assert.assertEquals("[ontology, query, pageSize, resultFormat, budget]", run.tool().inputSchema().properties().keySet().toString());
        Assert.assertEquals(7, specs.size());
    }

    @Test
    public void testRunCypherToolReturnsTheServiceAnswer() {
        api.answers.put("/fuse/query/cypher/run", "{\"data\":\"rows\"}");
        Map<String, Object> args = new HashMap<>();
        args.put("ontology", "Dragons");
        args.put("query", "MATCH (d:Dragon) RETURN d.name");
        args.put("pageSize", 5);
        McpSchema.CallToolResult result = call("run_cypher", args);
        Assert.assertFalse(result.isError());
        Assert.assertEquals("{\"data\":\"rows\"}", text(result));
        Assert.assertEquals("5", api.params.get(0).get("pageSize"));
    }

    @Test
    public void testRunCypherSchemaOffersTheOptionalBudget() throws Exception {
        SyncToolSpecification spec = specs.stream().filter(s -> s.tool().name().equals("run_cypher")).findFirst().orElseThrow(AssertionError::new);
        Map<String, Object> budget = (Map<String, Object>) spec.tool().inputSchema().properties().get("budget");
        Assert.assertEquals("object", budget.get("type"));
        Assert.assertEquals("[maxNodes, maxFrontier, maxEdgesPerNode, maxPaths, timeoutMs, onBreach]", ((Map<String, Object>) budget.get("properties")).keySet().toString());
        Assert.assertFalse(spec.tool().inputSchema().required().contains("budget"));
    }

    @Test
    public void testRunCypherToolSendsTheBudget() throws Exception {
        api.answers.put("/fuse/query/cypher", "{\"data\":\"rows\"}");
        Map<String, Object> args = new HashMap<>();
        args.put("ontology", "Dragons");
        args.put("query", "MATCH (d:Dragon) RETURN d.name");
        args.put("budget", Map.of("maxNodes", 3, "onBreach", "fail"));
        McpSchema.CallToolResult result = call("run_cypher", args);
        Assert.assertFalse(text(result), result.isError());
        Assert.assertEquals("[POST /fuse/query/cypher]", api.calls.toString());
        Assert.assertTrue(api.lastBody, api.lastBody.contains("\"maxNodes\":3"));
    }

    @Test
    public void testABudgetBreachIsAToolError() {
        api.answers.put("/fuse/query/cypher", "{\"error\":{\"budget\":\"maxNodes\",\"limit\":3,\"hop\":\"A\"}}");
        api.failures.put("/fuse/query/cypher", 422);
        Map<String, Object> args = new HashMap<>();
        args.put("ontology", "Dragons");
        args.put("query", "MATCH (d:Dragon) RETURN d.name");
        args.put("budget", Map.of("maxNodes", 3));
        McpSchema.CallToolResult result = call("run_cypher", args);
        Assert.assertTrue(result.isError());
        Assert.assertTrue(text(result), text(result).contains("422") && text(result).contains("maxNodes"));
    }

    @Test
    public void testAZeroBudgetIsAToolErrorNotAServiceCall() {
        Map<String, Object> args = new HashMap<>();
        args.put("ontology", "Dragons");
        args.put("query", "MATCH (d:Dragon) RETURN d.name");
        args.put("budget", Map.of("maxNodes", 0));
        McpSchema.CallToolResult result = call("run_cypher", args);
        Assert.assertTrue(result.isError());
        Assert.assertTrue(text(result), text(result).contains("positive"));
        Assert.assertTrue(api.calls.isEmpty());
        args.put("budget", "lots");
        Assert.assertTrue(call("run_cypher", args).isError());
        Assert.assertTrue(api.calls.isEmpty());
    }

    @Test
    public void testAWriteQueryIsAToolErrorNotAServiceCall() {
        Map<String, Object> args = new HashMap<>();
        args.put("ontology", "Dragons");
        args.put("query", "MATCH (d) DETACH DELETE d");
        McpSchema.CallToolResult result = call("run_cypher", args);
        Assert.assertTrue(result.isError());
        Assert.assertTrue(text(result), text(result).contains("read-only"));
        Assert.assertTrue(api.calls.isEmpty());
    }

    @Test
    public void testAServiceErrorIsAToolError() {
        Map<String, Object> args = new HashMap<>();
        args.put("ontology", "Nope");
        McpSchema.CallToolResult result = call("get_ontology", args);
        Assert.assertTrue(result.isError());
        Assert.assertTrue(text(result), text(result).contains("404"));
    }

    @Test
    public void testAMissingArgumentIsAToolError() {
        McpSchema.CallToolResult result = call("get_ontology", new HashMap<>());
        Assert.assertTrue(result.isError());
        Assert.assertTrue(text(result), text(result).contains("'ontology' is required"));
    }

    @Test
    public void testVersionConstantFollowsPomVersion() throws Exception {
        String pom = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("pom.xml")), java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("</groupId>\\s*<version>([^<]+)</version>").matcher(pom);
        Assert.assertTrue("parent version not found in pom.xml", m.find());
        Assert.assertEquals(m.group(1), YangDbMcpServer.VERSION);
    }
}
