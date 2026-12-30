package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * 7.11a / Q34 / Q35: the translator records what {@code RETURN} lists on the ASG (no row changes yet) and refuses
 * every RETURN item and every clause after the first MATCH that it can't honour, instead of ignoring it.
 */
public class CypherReturnTranslatorTest {
    private static final String PATTERN = "MATCH (p:Person)-[r:own]->(d:Dragon) ";
    private CypherTranslator translator;

    @Before
    public void setUp() throws Exception {
        StringWriter writer = new StringWriter();
        IOUtils.copy(Thread.currentThread().getContextClassLoader().getResourceAsStream("Dragons_Ontology.json"), writer);
        CypherTestUtils utils = new CypherTestUtils().setUp(writer.toString());
        translator = new CypherTranslator(() -> Collections.singleton(utils.match));
    }

    private AsgQuery translate(String cypher) {
        return translator.translate(new QueryInfo<>(cypher, "q", TYPE_CYPHERQL, "Dragons"));
    }

    private Map<String, java.util.List<String>> spec(String ret) {
        return translate(PATTERN + ret).getReturnSpec();
    }

    @Test
    public void returnStarHasNoSpec() {
        assertTrue(spec("RETURN *").isEmpty());
    }

    @Test
    public void wholeVariables() {
        Map<String, java.util.List<String>> expected = new LinkedHashMap<>();
        expected.put("p", Collections.emptyList());
        expected.put("r", Collections.emptyList());
        assertEquals(expected, spec("RETURN p, r"));
    }

    @Test
    public void properties() {
        Map<String, java.util.List<String>> expected = new LinkedHashMap<>();
        expected.put("p", Arrays.asList("firstName", "lastName"));
        expected.put("d", Collections.singletonList("name"));
        assertEquals(expected, spec("RETURN p.firstName, d.name, p.lastName, p.firstName"));
    }

    @Test
    public void mixedAndWholeWins() {
        Map<String, java.util.List<String>> expected = new LinkedHashMap<>();
        expected.put("p", Collections.emptyList());
        expected.put("d", Collections.singletonList("name"));
        assertEquals(expected, spec("RETURN p, d.name"));
        assertEquals(Collections.singletonList("p"), new java.util.ArrayList<>(spec("RETURN p.firstName, p").keySet()));
        assertTrue(spec("RETURN p, p.firstName").get("p").isEmpty());
    }

    @Test
    public void relationshipProperty() {
        assertEquals(Collections.singletonList("startDate"), spec("RETURN r.startDate").get("r"));
    }

    @Test
    public void legacyDistinctFunctionKeepsWorking() {
        AsgQuery query = translate("MATCH (d1:Dragon)-[:fire]->(f:Dragon)<-[:fire]-(d2:Dragon) RETURN d1, distinct(f), d2");
        assertEquals(new java.util.HashSet<>(Arrays.asList("d1", "f", "d2")), query.getReturnSpec().keySet());
        assertTrue(query.getReturnSpec().values().stream().allMatch(java.util.List::isEmpty));
    }

    @Test
    public void projectedFieldsStayEveryTag() {
        assertEquals(translate(PATTERN + "RETURN *").getProjectedFields().keySet(),
                translate(PATTERN + "RETURN d.name").getProjectedFields().keySet());
    }

    private void assertRefused(String cypher, String code, String... mentions) {
        try {
            translate(cypher);
            fail("expected '" + code + "' for " + cypher);
        } catch (FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            assertEquals(code, e.getError().getErrorCode());
            for (String m : mentions) {
                assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains(m));
            }
        }
    }

    private void assertReturnRefused(String ret, String... mentions) {
        assertRefused(PATTERN + ret, "Unsupported Cypher RETURN", mentions);
    }

    @Test
    public void returnItemsRefused() {
        assertReturnRefused("RETURN d.name AS dragon", "the alias in 'd.name AS dragon' is not supported without an aggregate");
        assertReturnRefused("RETURN d AS x", "'d AS x'");
        assertReturnRefused("RETURN DISTINCT d", "DISTINCT");
        assertReturnRefused("RETURN d.age + 1", "expression");
        assertReturnRefused("RETURN labels(d)", "labels(d)");
        assertRefused(PATTERN + "RETURN zzz", "Invalid Cypher query", "Variable `zzz` not defined"); // Q44 scope check
        assertReturnRefused("RETURN d.nonsense", "nonsense");
        assertReturnRefused("RETURN p.name", "no property 'name'");
    }

    @Test
    public void pathVariableRefused() {
        assertRefused("MATCH x = (p:Person)-[r:own]->(d:Dragon) RETURN x", "Unsupported Cypher RETURN", "path variable 'x'");
    }

    @Test
    public void orderSkipLimitRefused() {
        assertReturnRefused("RETURN d LIMIT 1", "LIMIT");
        assertReturnRefused("RETURN d SKIP 1", "SKIP");
        assertReturnRefused("RETURN d ORDER BY d.name", "ORDER BY");
        assertReturnRefused("RETURN * LIMIT 5", "LIMIT");
    }

    @Test
    public void laterClausesRefused() {
        assertRefused(PATTERN + "MATCH (x:Person) RETURN d", "Unsupported Cypher clause", "MATCH");
        assertRefused(PATTERN + "OPTIONAL MATCH (x:Person) RETURN d", "Unsupported Cypher clause", "OPTIONAL MATCH");
        assertRefused(PATTERN + "WITH d RETURN d", "Unsupported Cypher clause", "WITH");
        assertRefused(PATTERN + "UNWIND [1,2] AS i RETURN d", "Unsupported Cypher clause", "UNWIND");
        assertRefused(PATTERN + "RETURN d UNION " + PATTERN + "RETURN d", "Unsupported Cypher clause", "UNION");
    }

    @Test
    public void testExpressionsInReturnAreRefused() {
        for (String expression : Arrays.asList("toUpper(p.firstName)", "abs(d.age)", "size([1, 2])", "type(r)", "id(p)",
                "CASE WHEN d.age > 1 THEN 'old' ELSE 'young' END", "[1, 2]", "{a: d.name}", "[x IN [1, 2] | x]", "$x")) {
            assertReturnRefused("RETURN " + expression, "the expression '", "is not supported");
        }
    }

    @Test
    public void testWriteClausesAndProceduresAreRefused() {
        assertRefused("CREATE (p:Person) RETURN p", "Unsupported Cypher clause", "CREATE");
        assertRefused("MERGE (p:Person) RETURN p", "Unsupported Cypher clause", "MERGE");
        assertRefused(PATTERN + "SET p.firstName = 'a' RETURN p", "Unsupported Cypher clause", "SET");
        assertRefused(PATTERN + "DELETE r", "Unsupported Cypher clause", "DELETE");
        assertRefused(PATTERN + "REMOVE p.firstName RETURN p", "Unsupported Cypher clause", "REMOVE");
        assertRefused(PATTERN + "CALL db.labels() YIELD label RETURN p", "Unsupported Cypher clause", "CALL");
    }

    @Test
    public void testPathVariableThatIsNotReturnedIsAccepted() {
        assertEquals(Collections.singleton("d"), translate("MATCH x = (p:Person)-[r:own]->(d:Dragon) RETURN d").getReturnSpec().keySet());
    }

    @Test
    public void commaSeparatedPatternsStillWork() {
        assertTrue(translate("MATCH (p:Person), (d:Dragon) RETURN *").getReturnSpec().isEmpty());
    }
}
