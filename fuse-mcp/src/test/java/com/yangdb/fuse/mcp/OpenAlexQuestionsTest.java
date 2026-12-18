package com.yangdb.fuse.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;

/**
 * The S7 OpenAlex questions that need no vector, run through the tools against a fake service. These tests check what
 * this server does (guard, parameters sent, refusal hints, pass-through); they do not check the engine's answers, which
 * the engine's own tests and the e2e suite cover.
 */
public class OpenAlexQuestionsTest {
    static final String ONTOLOGY = "OpenAlex";
    static final String PAPERS_OF_A_TOPIC = "MATCH (p:Paper)-[:has_topic]->(t:Topic {name: 'Graph neural network'}) RETURN p.title, p.year";
    static final String RECENT_CITATIONS = "MATCH (a:Paper)-[:cites]->(b:Paper) WHERE a.year > 2022 RETURN a.title, b.title";
    static final String AUTHORS_AND_INSTITUTIONS = "MATCH (p:Paper)<-[:authored]-(a:Author)-[:affiliated_with]->(i:Institution) "
            + "WHERE search.match(p.abstract, 'contrastive') AND p.year = 2019 RETURN p.title, a.name, i.name";
    static final String TOPICS_OF_RECENT_PAPERS = "MATCH (p:Paper)-[:has_topic]->(t:Topic) WHERE p.year >= 2020 RETURN t";
    static final String CITATION_CHAIN = "MATCH (a:Paper)-[:cites]->(b:Paper)-[:cites]->(c:Paper) WHERE c.citedByCount > 500 RETURN a.title, c.title";
    static final String[] QUESTIONS = {PAPERS_OF_A_TOPIC, RECENT_CITATIONS, AUTHORS_AND_INSTITUTIONS, TOPICS_OF_RECENT_PAPERS, CITATION_CHAIN};

    private final ObjectMapper mapper = new ObjectMapper();
    private FakeApi api;
    private YangDbTools tools;

    @Before
    public void setUp() {
        api = new FakeApi();
        tools = new YangDbTools(api, 50, 1000);
    }

    @Test
    public void testNoQuestionHasAWriteKeywordOrAKnnCall() {
        for (String question : QUESTIONS) {
            CypherGuard.requireReadOnly(question);
            Assert.assertFalse(question, question.contains("knn"));
            Assert.assertFalse(question, question.contains("$"));
        }
    }

    @Test
    public void testEachQuestionIsSentToTheRunRouteWithTheOntologyAndACappedPage() throws Exception {
        api.answers.put("/fuse/query/cypher/run", "{\"data\":{\"rows\":[]}}");
        for (int i = 0; i < QUESTIONS.length; i++) {
            Assert.assertEquals("{\"data\":{\"rows\":[]}}", tools.runCypher(ONTOLOGY, QUESTIONS[i], 10000, null));
            Map<String, String> sent = api.params.get(i);
            Assert.assertEquals(QUESTIONS[i], sent.get("cypher"));
            Assert.assertEquals(ONTOLOGY, sent.get("ontology"));
            Assert.assertEquals("50", sent.get("pageSize"));
        }
    }

    @Test
    public void testTheTopicQuestionKeepsItsPropertyMapAndTheTextQuestionKeepsItsSearchCall() throws Exception {
        api.answers.put("/fuse/query/cypher/run", "{}");
        tools.runCypher(ONTOLOGY, PAPERS_OF_A_TOPIC, null, null);
        tools.runCypher(ONTOLOGY, AUTHORS_AND_INSTITUTIONS, null, null);
        Assert.assertTrue(api.params.get(0).get("cypher").contains("{name: 'Graph neural network'}"));
        Assert.assertTrue(api.params.get(1).get("cypher").contains("search.match(p.abstract, 'contrastive')"));
    }

    @Test
    public void testTheCountQuestionRunsAsAProjectionAndIsAggregatedByTopic() throws Exception {
        api.answers.put("/fuse/query/cypher/run", "{\"data\":{\"resourceId\":\"q7\"}}");
        api.answers.put("/fuse/query/q7/projection/aggregate", "{\"data\":{\"tags\":{}}}");
        JsonNode run = mapper.readTree(tools.runCypher(ONTOLOGY, TOPICS_OF_RECENT_PAPERS, null, "projection"));
        Assert.assertEquals("projection", api.params.get(0).get("cursorType"));
        String id = run.path("data").path("resourceId").asText();
        tools.aggregateProjection(id, "t", "name", 10);
        Assert.assertEquals("GET /fuse/query/q7/projection/aggregate", api.calls.get(1));
        Assert.assertEquals("t", api.params.get(1).get("tag"));
        Assert.assertEquals("name", api.params.get(1).get("field"));
    }

    @Test
    public void testExplainOfTheCitationChainStoresPrintsAndDeletes() throws Exception {
        api.answers.put("/fuse/query/cypher", "{\"data\":{}}");
        api.answers.put("/fuse/query/mcp-explain-.*/plan/print", "plan");
        api.answers.put("DELETE", "{}");
        Assert.assertEquals("plan", tools.explainCypher(ONTOLOGY, CITATION_CHAIN));
        Assert.assertEquals(CITATION_CHAIN, mapper.readTree(api.lastBody).path("query").asText());
        Assert.assertTrue(api.calls.get(2).startsWith("DELETE /fuse/query/mcp-explain-"));
    }

    @Test
    public void testAMostCitedQuestionWithOrderByAndLimitIsTaughtToUsePageSize() throws Exception {
        final String refused = "Unsupported Cypher RETURN: LIMIT is not supported without ORDER BY search.score(n) DESC (it would be ignored)";
        FakeApi failing = new FakeApi() {
            @Override
            public String get(String path, Map<String, String> query) throws IOException {
                throw new YangDbApiException(400, refused);
            }
        };
        try {
            new YangDbTools(failing).runCypher(ONTOLOGY, "MATCH (p:Paper) RETURN p.title ORDER BY p.citedByCount DESC LIMIT 10", null, null);
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains(refused));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("\nHint: "));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("pageSize"));
        }
    }

    @Test
    public void testASecondMatchForTheSameQuestionIsTaughtToUseOneMatch() throws Exception {
        final String refused = "Unsupported Cypher clause: The MATCH clause is not supported: only one MATCH clause is translated "
                + "(list further patterns in the same MATCH, separated by commas).";
        FakeApi failing = new FakeApi() {
            @Override
            public String get(String path, Map<String, String> query) throws IOException {
                throw new YangDbApiException(400, refused);
            }
        };
        try {
            new YangDbTools(failing).runCypher(ONTOLOGY,
                    "MATCH (a:Author)-[:authored]->(p:Paper) MATCH (p)-[:has_topic]->(t:Topic) RETURN a.name, t.name", null, null);
            Assert.fail();
        } catch (YangDbApiException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("separated by commas"));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("\nHint: Put the patterns in one MATCH"));
        }
    }

    @Test
    public void testAQuestionThatWritesIsRefusedBeforeAnythingIsSent() throws Exception {
        try {
            tools.runCypher(ONTOLOGY, "MATCH (p:Paper) SET p.year = 2030 RETURN p", null, null);
            Assert.fail();
        } catch (IllegalArgumentException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("read-only"));
        }
        Assert.assertTrue(api.calls.isEmpty());
    }
}
