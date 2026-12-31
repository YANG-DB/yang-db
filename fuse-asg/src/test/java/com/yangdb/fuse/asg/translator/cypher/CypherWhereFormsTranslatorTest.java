package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * Evidence for docs/spec/cypher-coverage.yml: the {@code WHERE} forms that are refused, and (KNOWN_ISSUES Q119) that a
 * value must be a literal: anything else used to be read as text, without an error.
 */
public class CypherWhereFormsTranslatorTest {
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

    private void assertConditionRefused(String condition, String... mentions) {
        assertRefused("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE " + condition + " RETURN p", "Unsupported Cypher condition", mentions);
    }

    private void assertRefused(String cypher, String code, String... mentions) {
        try {
            translate(cypher);
            fail("expected a refusal for " + cypher);
        } catch (FuseError.FuseErrorException e) {
            assertTrue(cypher, e.getError() instanceof FuseError.Refusal);
            assertEquals(cypher, code, e.getError().getErrorCode());
            for (String mention : mentions) {
                assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains(mention));
            }
        }
    }

    private void assertRelationshipFilter(String condition, ConstraintOp op, Object value) {
        AsgQuery query = translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE " + condition + " RETURN p");
        List<RelProp> props = AsgQueryUtil.elements(query, RelPropGroup.class).get(0).geteBase().getProps();
        assertEquals(condition, 1, props.size());
        assertEquals(condition, op, props.get(0).getCon().getOp());
        assertEquals(condition, value, props.get(0).getCon().getExpr());
    }

    private void assertFilter(String condition, ConstraintOp op, Object value) {
        AsgQuery query = translate("MATCH (p:Person) WHERE " + condition + " RETURN p");
        assertEquals(condition, 1, AsgQueryUtil.getEprops(query).size());
        Constraint constraint = AsgQueryUtil.getEprops(query).get(0).getCon();
        assertEquals(condition, op, constraint.getOp());
        assertEquals(condition, value, constraint.getExpr());
    }

    @Test
    public void testXorIsRefused() {
        assertConditionRefused("p.firstName = 'a' XOR p.lastName = 'b'");
    }

    @Test
    public void testNullChecksAreRefused() {
        assertConditionRefused("p.firstName IS NULL");
        assertConditionRefused("p.firstName IS NOT NULL");
        assertConditionRefused("exists(p.firstName)");
    }

    @Test
    public void testConditionsThatDoNotStartWithAPropertyAreRefused() {
        assertConditionRefused("p.height + 1 > 2");
        assertConditionRefused("1 < p.height < 5");
        assertConditionRefused("toUpper(p.firstName) = 'A'");
        assertConditionRefused("type(r) = 'own'");
        assertConditionRefused("id(p) = 1");
    }

    @Test
    public void testPatternPredicateIsRefused() {
        assertConditionRefused("(p)-[:own]->()");
    }

    /** Q119: every operator refuses the value, on a node and on a relationship, also under NOT and inside an OR */
    private void assertValueRefused(String value, String... mentions) {
        for (String property : Arrays.asList("p.firstName", "r.startDate")) {
            for (String operator : Arrays.asList("=", "<>", "<", "<=", ">", ">=", "CONTAINS", "STARTS WITH", "ENDS WITH", "=~")) {
                String condition = property + " " + operator + " " + value;
                assertConditionRefused(condition, mentions);
                assertConditionRefused("NOT " + condition, mentions);
                assertConditionRefused("p.lastName = 'b' OR " + condition, mentions);
            }
        }
    }

    @Test
    public void testParameterIsRefusedQ119() {
        assertValueRefused("$x", "'$x' is a parameter", "write the value itself");
    }

    @Test
    public void testParameterSentWithTheRequestIsRefusedOutsideKnnQ119() {
        try {
            translator.translate(new QueryInfo<>("MATCH (p:Person) WHERE p.firstName = $x RETURN p", "q", TYPE_CYPHERQL, "Dragons")
                    .parameters(Collections.singletonMap("x", "a")));
            fail("expected a refusal");
        } catch (FuseError.FuseErrorException e) {
            assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("only knn() reads"));
        }
    }

    @Test
    public void testNullIsRefusedQ119() {
        assertValueRefused("null", "a comparison with null never matches");
    }

    @Test
    public void testAnotherPropertyIsRefusedQ119() {
        assertValueRefused("p.lastName", "'p.lastName' is a property", "compare them in the client");
        assertValueRefused("d.name", "'d.name' is a property");
    }

    @Test
    public void testExpressionIsRefusedQ119() {
        for (String expression : Arrays.asList("toUpper('a')", "abs(5)", "size([1, 2])", "(1 + 2)", "('a' + 'b')", "count(d)",
                "CASE WHEN true THEN 'a' ELSE 'b' END", "{a: 1}", "p['firstName']", "(--5)", "(-$x)", "(-p.height)", "(p)-[:own]->()")) {
            assertValueRefused(expression, "is an expression, not a value", "write the result");
        }
    }

    @Test
    public void testListOutsideInIsRefusedQ119() {
        assertValueRefused("['a']", "is a list", "use IN");
    }

    @Test
    public void testSignApartFromItsNumberIsRefusedQ119() {
        for (String number : Arrays.asList("(- 5)", "(+5)")) {
            assertValueRefused(number, "write a negative number without a space (-5)");
        }
    }

    @Test
    public void testInTakesOnlyAListOfLiteralsQ119() {
        for (String property : Arrays.asList("p.firstName", "r.startDate")) {
            for (String not : Arrays.asList("", "NOT ")) {
                for (String value : Arrays.asList("$names", "p.names", "'abc'", "null", "range(1, 3)", "[x IN [1, 2] | x]")) {
                    assertConditionRefused(not + property + " IN " + value, "is not a list written in the query");
                }
                assertConditionRefused(not + property + " IN ['a', $x]", "the list item '$x' is a parameter");
                assertConditionRefused(not + property + " IN ['a', null]", "the list item 'NULL'", "a comparison with null never matches");
                assertConditionRefused(not + property + " IN ['a', p.lastName]", "the list item 'p.lastName' is a property");
                assertConditionRefused(not + property + " IN [1 + 2]", "the list item '1 + 2' is an expression");
                assertConditionRefused(not + property + " IN [['a']]", "the list item '[a]' is a list");
            }
        }
    }

    @Test
    public void testCountIsComparedOnlyWithALiteralQ119() {
        for (String value : Arrays.asList("$x", "1 + 2", "p.height", "count(d)", "null")) {
            assertConditionRefused("count(r) > " + value, "its right side");
        }
        assertConditionRefused("p.height > count(r)", "'count(r)' is an expression");
        assertConditionRefused("5 < count(r)", "its left side must be a property");
        assertConditionRefused("count(r) + 1 > 2", "its left side must be a property");
        // these two were read as count(r)
        assertConditionRefused("count(r.startDate) > 2", "its left side must be a property");
        assertConditionRefused("toUpper(count(r)) = 'a'", "its left side must be a property");
        for (String value : Arrays.asList("'a'", "'0 || true'", "true")) {
            assertConditionRefused("count(r) > " + value, "a count is compared with a number");
        }
    }

    @Test
    public void testPropertyMapTakesOnlyLiteralsQ119() {
        for (String value : Arrays.asList("$x", "null", "1 + 2", "toUpper('a')", "['a']")) {
            assertRefused("MATCH (p:Person {firstName: " + value + "}) RETURN p", "Unsupported Cypher condition", "its right side");
            assertRefused("MATCH (p:Person)-[r:own {startDate: " + value + "}]->(d:Dragon) RETURN p", "Unsupported Cypher condition", "its right side");
            assertRefused("MATCH (:Person)-[:own {startDate: " + value + "}]->(d:Dragon) RETURN d", "Unsupported Cypher condition", "its right side");
            assertRefused("MATCH (p:Person)-[:know*1..2]->(q:Person {firstName: " + value + "}) RETURN p, q", "Unsupported Cypher condition", "its right side");
        }
    }

    @Test
    public void testParameterAsAWholePropertyMapIsRefusedQ119() {
        assertRefused("MATCH (p:Person $x) RETURN p", "Unsupported Cypher pattern", "A parameter as the whole property map of 'p'");
        assertRefused("MATCH (p:Person)-[r:own $x]->(d:Dragon) RETURN p", "Unsupported Cypher pattern", "A parameter as the whole property map of 'r'");
    }

    @Test
    public void testLiteralValuesAreAccepted() {
        assertFilter("p.firstName = 'a'", ConstraintOp.eq, "a");
        assertFilter("p.firstName = '$x'", ConstraintOp.eq, "$x");
        assertFilter("p.firstName = 'null'", ConstraintOp.eq, "null");
        assertFilter("p.height > 5", ConstraintOp.gt, "5");
        assertFilter("p.height = -5", ConstraintOp.eq, "-5");
        assertFilter("p.height <= -5.5", ConstraintOp.le, "-5.5");
        assertFilter("p.height < 1e3", ConstraintOp.lt, "1e3");
        assertFilter("p.alive <> true", ConstraintOp.ne, "true");
        assertFilter("p.firstName CONTAINS 'a.b+'", ConstraintOp.contains, "a.b+");
        assertFilter("p.height IN [-1, 2.5]", ConstraintOp.inSet, Arrays.asList("-1", "2.5"));
        assertFilter("p.firstName IN []", ConstraintOp.inSet, Collections.emptyList());
    }

    @Test
    public void testLiteralValuesOnARelationshipAreAccepted() {
        assertRelationshipFilter("r.startDate = -5", ConstraintOp.eq, "-5");
        assertRelationshipFilter("NOT r.startDate > 'a'", ConstraintOp.le, "a");
        assertRelationshipFilter("r.startDate IN ['a', 'b']", ConstraintOp.inSet, Arrays.asList("a", "b"));
        assertRelationshipFilter("r.startDate =~ 'a.*'", ConstraintOp.like, "a*");
    }

    @Test
    public void testListOfLiteralsAfterInIsAccepted() {
        assertFilter("p.firstName IN ['a', 'b']", ConstraintOp.inSet, Arrays.asList("a", "b"));
    }

    @Test
    public void testOnlyDotStarOfARegularExpressionIsAccepted() {
        assertFilter("p.firstName =~ 'a.*'", ConstraintOp.like, "a*");
        assertFilter("p.firstName =~ '.*d Ve.*'", ConstraintOp.like, "*d Ve*");
        assertFilter("p.firstName =~ 'abc'", ConstraintOp.like, "abc");
        for (String pattern : Arrays.asList("'a.b'", "'a.b+'", "'a*'", "'a?'", "'.*?a'", "'[ab].*'", "'(?i)a.*'", "'a|b'", "'^a.*'",
                "'a.*$'", "'a{2}'", "'a\\\\.b'", "5", "true")) {
            assertConditionRefused("p.firstName =~ " + pattern, "'.*' (any text) is the only regular-expression syntax");
            assertConditionRefused("r.startDate =~ " + pattern, "'.*' (any text) is the only regular-expression syntax");
        }
    }
}
