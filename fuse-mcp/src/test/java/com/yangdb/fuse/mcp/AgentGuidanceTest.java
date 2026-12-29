package com.yangdb.fuse.mcp;

import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceTemplateSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

public class AgentGuidanceTest {
    private static final String ONTOLOGY = "{\"data\":{\"ont\":\"Dragons\","
            + "\"entityTypes\":[{\"eType\":\"Dragon\",\"name\":\"Dragon\",\"properties\":[\"name\"]}],"
            + "\"relationshipTypes\":[],\"properties\":[{\"pType\":\"name\",\"name\":\"name\",\"type\":\"string\"}]}}";

    private FakeApi api;
    private YangDbTools tools;

    @Before
    public void setUp() {
        api = new FakeApi();
        tools = new YangDbTools(api);
    }

    private static String text(McpSchema.ReadResourceResult result) {
        return ((McpSchema.TextResourceContents) result.contents().get(0)).text();
    }

    private static McpSchema.ReadResourceResult read(SyncResourceSpecification spec) {
        return spec.readHandler().apply(null, new McpSchema.ReadResourceRequest(spec.resource().uri()));
    }

    @Test
    public void testResourceListHasTheCheatSheetAndTheOntologiesAndATemplateForOne() {
        List<String> uris = YangDbMcpResources.resources(tools).stream().map(s -> s.resource().uri()).collect(Collectors.toList());
        Assert.assertEquals("[yangdb://guide/cypher, yangdb://ontologies]", uris.toString());
        List<SyncResourceTemplateSpecification> templates = YangDbMcpResources.templates(tools);
        Assert.assertEquals("yangdb://ontology/{ontology}", templates.get(0).resourceTemplate().uriTemplate());
    }

    @Test
    public void testCheatSheetResourceReadsTheSheetWithItsExamples() {
        String sheet = text(read(YangDbMcpResources.resources(tools).get(0)));
        Assert.assertEquals(AgentGuidance.CHEAT_SHEET, sheet);
        Assert.assertTrue(sheet.contains("Refused"));
        for (String example : AgentGuidance.EXAMPLES) {
            Assert.assertTrue(example, sheet.contains(example));
        }
    }

    @Test
    public void testOntologiesResourceIsTheListOntologiesTool() throws Exception {
        api.answers.put("/fuse/catalog/ontology", "{\"data\":[" + ONTOLOGY.substring(8, ONTOLOGY.length() - 1) + "]}");
        Assert.assertEquals(tools.listOntologies(), text(read(YangDbMcpResources.resources(tools).get(1))));
    }

    @Test
    public void testOntologyTemplateReadsTheGetOntologyDigest() throws Exception {
        api.answers.put("/fuse/catalog/ontology/Dragons", ONTOLOGY);
        McpSchema.ReadResourceResult result = YangDbMcpResources.templates(tools).get(0).readHandler()
                .apply(null, new McpSchema.ReadResourceRequest("yangdb://ontology/Dragons"));
        Assert.assertEquals(tools.getOntology("Dragons"), text(result));
        Assert.assertEquals("yangdb://ontology/Dragons", result.contents().get(0).uri());
    }

    @Test
    public void testOntologyTemplateRefusesAnEmptyNameAndAPathThatLeavesTheRoute() {
        try {
            YangDbMcpResources.templates(tools).get(0).readHandler().apply(null, new McpSchema.ReadResourceRequest("yangdb://ontology/"));
            Assert.fail();
        } catch (IllegalArgumentException expected) {
            // ok
        }
        try {
            YangDbMcpResources.templates(tools).get(0).readHandler().apply(null, new McpSchema.ReadResourceRequest("yangdb://ontology/..%2Fx"));
            Assert.fail();
        } catch (IllegalArgumentException expected) {
            Assert.assertTrue(api.calls.isEmpty());
        }
    }

    @Test
    public void testEveryCheatSheetExampleIsAcceptedAsReadOnly() {
        Assert.assertFalse(AgentGuidance.EXAMPLES.isEmpty());
        for (String example : AgentGuidance.EXAMPLES) {
            CypherGuard.requireReadOnly(example);
        }
    }

    private static void taught(String engineMessage, String hintPart) {
        String out = AgentGuidance.withHint(engineMessage);
        Assert.assertTrue(out, out.startsWith(engineMessage));
        Assert.assertTrue(out, out.contains("\nHint: "));
        Assert.assertTrue(out, out.contains(hintPart));
    }

    @Test
    public void testVariableLengthRefusalHintNamesTheBoundAndTheCheatSheetListsTheForm() {
        taught("Unsupported Cypher pattern: Variable-length relationships need an upper bound", "an upper bound");
        Assert.assertTrue(AgentGuidance.CHEAT_SHEET.contains("[:T*1..3]"));
        Assert.assertTrue(AgentGuidance.CHEAT_SHEET.contains("maxPaths"));
    }

    @Test
    public void testEachKnownRefusalGetsAHintAndKeepsItsOriginalText() {
        taught("Unsupported Cypher clause: The OPTIONAL MATCH clause is not supported: only MATCH ... [WHERE ...] RETURN is translated.", "OPTIONAL MATCH");
        taught("Unsupported Cypher clause: The MATCH clause is not supported: only one MATCH clause is translated (list further patterns in the same MATCH, separated by commas).", "separated by commas");
        taught("Unsupported Cypher clause: The WITH clause is not supported: only MATCH", "one MATCH");
        taught("Unsupported Cypher clause: The UNWIND clause is not supported", "IN [");
        taught("Unsupported Cypher RETURN: RETURN DISTINCT is not supported (the result already has no duplicate rows)", "aggregate_projection");
        taught("Unsupported Cypher RETURN: the expression 'count(d)' is not supported", "aggregate_projection");
        taught("Unsupported Cypher RETURN: LIMIT is not supported without ORDER BY search.score(n) DESC (it would be ignored)", "pageSize");
        taught("Unsupported Cypher pattern: Variable-length relationships are supported only inside shortestPath() (F2.1)", "shortestPath");
        taught("Unsupported Cypher syntax: Relationship type union such as [r:A|B] is not supported", "one query per relationship type");
        taught("Unsupported Cypher pattern: Cyclic patterns are not supported: relationship [r] ends on (a)", "Drop one relationship");
        taught("Unsupported Cypher condition: x IS NULL: this condition is not supported", "WHERE accepts");
        taught("Unsupported Cypher something new", "yangdb://guide/cypher");
    }

    @Test
    public void testAggregatesAreTaughtByTheCheatSheetAndTheHints() {
        Assert.assertTrue(AgentGuidance.CHEAT_SHEET.contains("count(DISTINCT x.p), sum(x.p), avg(x.p), min(x.p) or max(x.p)"));
        Assert.assertTrue(AgentGuidance.CHEAT_SHEET.contains("truncated.alternatives"));
        String supported = ". Supported: RETURN *, whole pattern variables (RETURN p, o), properties of pattern variables "
                + "(RETURN d.name), counts, sums, averages, minimums and maximums (RETURN p.id, count(*) AS n).";
        taught("Unsupported Cypher RETURN: the aggregate 'collect(d.name)' is not supported: only count, sum, avg, min and max are" + supported, "avg(b.size)");
        taught("Unsupported Cypher RETURN: 'sum(d.name)' is not supported: sum needs a number, and the type of 'name' is string" + supported, "avg(b.size)");
        taught("Unsupported Cypher RETURN: 'sum(DISTINCT d.power)' is not supported: only count takes DISTINCT" + supported, "avg(b.size)");
        taught("Unsupported Cypher RETURN: grouping by the whole element 'p' is not supported" + supported, "RETURN p.id, count(*)");
        taught("Unsupported Cypher RETURN: ORDER BY 'x' is not a returned column: with an aggregate, order by an alias" + supported, "ORDER BY n DESC");
        taught("Unsupported Cypher RETURN: LIMIT is not supported without ORDER BY search.score(n) DESC" + supported, "pageSize");
    }

    @Test
    public void testAMessageWithoutAdviceIsLeftAlone() {
        Assert.assertEquals("YANG-DB answered HTTP 404: no such ontology", AgentGuidance.withHint("YANG-DB answered HTTP 404: no such ontology"));
        Assert.assertEquals("", AgentGuidance.hint(null));
    }

    @Test
    public void testRunCypherAppendsTheHintToAnEngineRefusalAndKeepsTheServiceText() throws Exception {
        FakeApi failing = new FakeApi() {
            @Override
            public String get(String path, java.util.Map<String, String> query) throws java.io.IOException {
                throw new YangDbApiException(400, "{\"errorCode\":\"Unsupported Cypher clause\",\"errorDescription\":\"The WITH clause is not supported\"}");
            }
        };
        try {
            new YangDbTools(failing).runCypher("Dragons", "MATCH (d:Dragon) WITH d RETURN d", null, null);
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertEquals(400, e.getStatus());
            Assert.assertTrue(e.getMessage(), e.getMessage().startsWith("YANG-DB answered HTTP 400: {\"errorCode\":\"Unsupported Cypher clause\""));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("The WITH clause is not supported"));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("\nHint: Use one MATCH"));
        }
    }

    @Test
    public void testExplainCypherAppendsTheHintToARefusalOnTheStoreStep() throws Exception {
        FakeApi failing = new FakeApi() {
            @Override
            public String post(String path, String body) throws java.io.IOException {
                throw new YangDbApiException(400, "Unsupported Cypher RETURN: RETURN DISTINCT is not supported");
            }
        };
        try {
            new YangDbTools(failing).explainCypher("Dragons", "MATCH (d:Dragon) RETURN DISTINCT d");
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("RETURN DISTINCT is not supported"));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("\nHint: "));
        }
    }

    @Test
    public void testAnErrorWithoutAdviceIsRethrownUnchanged() throws Exception {
        try {
            tools.runCypher("Nope", "MATCH (d) RETURN d", null, null);
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertEquals("YANG-DB answered HTTP 404: no answer for /fuse/query/cypher/run", e.getMessage());
        }
    }

    @Test
    public void testWriteRefusalKeepsItsTextAndAddsTheHint() {
        try {
            CypherGuard.requireReadOnly("MATCH (n) DELETE n");
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().startsWith("Refused: this server is read-only and the query contains DELETE. Only MATCH ... RETURN queries are allowed."));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("\nHint: "));
        }
    }
}
