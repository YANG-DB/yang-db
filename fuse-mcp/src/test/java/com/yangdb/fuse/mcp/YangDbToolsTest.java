package com.yangdb.fuse.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;

public class YangDbToolsTest {
    private static final String ONTOLOGY = "{\"data\":{\"ont\":\"Dragons\","
            + "\"entityTypes\":[{\"eType\":\"Dragon\",\"name\":\"Dragon\",\"properties\":[\"name\",\"color\"],"
            + "\"aiContext\":{\"description\":\"A dragon\",\"synonyms\":[\"wyrm\"]}},"
            + "{\"eType\":\"Person\",\"name\":\"Person\",\"properties\":[\"name\"]}],"
            + "\"relationshipTypes\":[{\"rType\":\"Fire\",\"name\":\"Fire\",\"directional\":true,"
            + "\"ePairs\":[{\"eTypeA\":\"Dragon\",\"eTypeB\":\"Dragon\"}],\"properties\":[\"temperature\"],"
            + "\"aiContext\":{\"instructions\":\"source breathes\"}}],"
            + "\"properties\":[{\"pType\":\"name\",\"name\":\"name\",\"type\":\"string\"},"
            + "{\"pType\":\"color\",\"name\":\"color\",\"type\":\"string\",\"aiContext\":{\"exampleQuestions\":[\"Which are red?\"]}},"
            + "{\"pType\":\"temperature\",\"name\":\"temperature\",\"type\":\"int\"}]}}";

    private final ObjectMapper mapper = new ObjectMapper();
    private FakeApi api;
    private YangDbTools tools;

    @Before
    public void setUp() {
        api = new FakeApi();
        tools = new YangDbTools(api, 50, 1000);
    }

    @Test
    public void testListOntologiesGivesNameAndSize() throws Exception {
        api.answers.put("/fuse/catalog/ontology", "{\"data\":[" + ONTOLOGY.substring(8, ONTOLOGY.length() - 1) + "]}");
        JsonNode list = mapper.readTree(tools.listOntologies());
        Assert.assertEquals("Dragons", list.get(0).path("ontology").asText());
        Assert.assertEquals(2, list.get(0).path("entityTypes").asInt());
        Assert.assertEquals(1, list.get(0).path("relationshipTypes").asInt());
    }

    @Test
    public void testGetOntologyDescribesTypesAndCarriesAiContext() throws Exception {
        api.answers.put("/fuse/catalog/ontology/Dragons", ONTOLOGY);
        JsonNode ontology = mapper.readTree(tools.getOntology("Dragons"));
        JsonNode dragon = ontology.path("entityTypes").get(0);
        Assert.assertEquals("Dragon", dragon.path("type").asText());
        Assert.assertEquals("wyrm", dragon.path("aiContext").path("synonyms").get(0).asText());
        Assert.assertEquals("color", dragon.path("properties").get(1).path("name").asText());
        Assert.assertEquals("string", dragon.path("properties").get(1).path("type").asText());
        Assert.assertEquals("Which are red?", dragon.path("properties").get(1).path("aiContext").path("exampleQuestions").get(0).asText());
        Assert.assertFalse(ontology.path("entityTypes").get(1).has("aiContext"));
        JsonNode fire = ontology.path("relationshipTypes").get(0);
        Assert.assertEquals("(Dragon)-[:Fire]->(Dragon)", fire.path("connects").get(0).asText());
        Assert.assertEquals("source breathes", fire.path("aiContext").path("instructions").asText());
        Assert.assertEquals("int", fire.path("properties").get(0).path("type").asText());
    }

    @Test
    public void testGetOntologyRefusesAPathThatLeavesTheRoute() {
        try {
            tools.getOntology("../query");
            Assert.fail();
        } catch (IllegalArgumentException | IOException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("Not a valid"));
        }
        Assert.assertTrue(api.calls.isEmpty());
    }

    @Test
    public void testRunCypherSendsTheQueryAndCapsThePageSize() throws Exception {
        api.answers.put("/fuse/query/cypher/run", "{\"data\":{\"rows\":1}}");
        Assert.assertEquals("{\"data\":{\"rows\":1}}", tools.runCypher("Dragons", "MATCH (d:Dragon) RETURN d.name", 100000, null));
        Assert.assertEquals("MATCH (d:Dragon) RETURN d.name", api.params.get(0).get("cypher"));
        Assert.assertEquals("Dragons", api.params.get(0).get("ontology"));
        Assert.assertEquals("50", api.params.get(0).get("pageSize"));
        Assert.assertFalse(api.params.get(0).containsKey("cursorType"));
        tools.runCypher("Dragons", "MATCH (d) RETURN d", null, "paths");
        Assert.assertEquals("50", api.params.get(1).get("pageSize"));
        Assert.assertEquals("paths", api.params.get(1).get("cursorType"));
        tools.runCypher("Dragons", "MATCH (d) RETURN d", 7, "projection");
        Assert.assertEquals("7", api.params.get(2).get("pageSize"));
        Assert.assertEquals("projection", api.params.get(2).get("cursorType"));
    }

    @Test
    public void testRunCypherRefusesWritesWithoutCallingTheService() throws Exception {
        for (String write : new String[]{"CREATE (n:Dragon)", "MATCH (n) DELETE n", "MATCH (n) SET n.x = 1", "MERGE (n)", "MATCH (n) REMOVE n.x", "DROP INDEX i"}) {
            try {
                tools.runCypher("Dragons", write, null, null);
                Assert.fail(write);
            } catch (IllegalArgumentException expected) {
                Assert.assertTrue(expected.getMessage().contains("read-only"));
            }
            try {
                tools.explainCypher("Dragons", write);
                Assert.fail(write);
            } catch (IllegalArgumentException expected) {
                Assert.assertTrue(expected.getMessage().contains("read-only"));
            }
        }
        Assert.assertTrue(api.calls.toString(), api.calls.isEmpty());
    }

    @Test
    public void testRunCypherRefusesAnUnknownResultFormat() throws Exception {
        try {
            tools.runCypher("Dragons", "MATCH (n) RETURN n", null, "subgraph");
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("rows"));
        }
    }

    @Test
    public void testLongResultsAreTruncated() throws Exception {
        api.answers.put("/fuse/query/cypher/run", new String(new char[5000]).replace('\0', 'x'));
        String result = tools.runCypher("Dragons", "MATCH (n) RETURN n", null, null);
        Assert.assertTrue(result.length() < 1200);
        Assert.assertTrue(result.contains("truncated at 1000"));
    }

    @Test
    public void testExplainStoresPrintsAndDeletesTheQuery() throws Exception {
        api.answers.put("/fuse/query/cypher", "{\"data\":{}}");
        api.answers.put("/fuse/query/mcp-explain-.*/plan/print", "plan: Dragon -> Fire");
        api.answers.put("DELETE", "{}");
        Assert.assertEquals("plan: Dragon -> Fire", tools.explainCypher("Dragons", "MATCH (d:Dragon) RETURN d"));
        Assert.assertEquals("POST /fuse/query/cypher", api.calls.get(0));
        JsonNode body = mapper.readTree(api.lastBody);
        Assert.assertEquals("Dragons", body.path("ontology").asText());
        Assert.assertEquals("MATCH (d:Dragon) RETURN d", body.path("query").asText());
        String id = body.path("id").asText();
        Assert.assertEquals("GET /fuse/query/" + id + "/plan/print", api.calls.get(1));
        Assert.assertEquals("DELETE /fuse/query/" + id, api.calls.get(2));
    }

    @Test
    public void testExplainStillDeletesWhenThePlanFails() throws Exception {
        api.answers.put("/fuse/query/cypher", "{}");
        api.answers.put("DELETE", "{}");
        try {
            tools.explainCypher("Dragons", "MATCH (d) RETURN d");
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertEquals(404, e.getStatus());
        }
        Assert.assertTrue(api.calls.get(2).startsWith("DELETE /fuse/query/mcp-explain-"));
    }

    @Test
    public void testProjectionToolsCallTheSavedResultsRoutes() throws Exception {
        api.answers.put("/fuse/projection", "{\"data\":{\"queries\":1}}");
        api.answers.put("/fuse/query/q1/projection", "{\"data\":{\"total\":3}}");
        api.answers.put("/fuse/query/q1/projection/aggregate", "{\"data\":{\"tags\":{}}}");
        Assert.assertEquals("{\"data\":{\"queries\":1}}", tools.listProjections("Dragons"));
        Assert.assertEquals("Dragons", api.params.get(0).get("ontology"));
        tools.readProjection("q1", 999, "12");
        Assert.assertEquals("50", api.params.get(1).get("pageSize"));
        Assert.assertEquals("12", api.params.get(1).get("after"));
        tools.aggregateProjection("q1", "d", "color", 10);
        Assert.assertEquals("d", api.params.get(2).get("tag"));
        Assert.assertEquals("color", api.params.get(2).get("field"));
        Assert.assertEquals("10", api.params.get(2).get("size"));
        Assert.assertEquals("GET /fuse/query/q1/projection/aggregate", api.calls.get(2));
    }

    @Test
    public void testServiceErrorsPropagateWithTheirStatus() throws Exception {
        try {
            tools.readProjection("missing", null, null);
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertEquals(404, e.getStatus());
            Assert.assertTrue(e.getMessage().contains("404"));
        }
    }
}
