package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * Evidence for docs/spec/cypher-coverage.yml: the {@code WHERE} forms that are refused, and (KNOWN_ISSUES Q119) the values
 * that are read as text although they are not literals. The Q119 tests describe today's behaviour, not the right one: the
 * fix changes them into refusals or real values.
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

    private void assertConditionRefused(String condition) {
        try {
            translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE " + condition + " RETURN p");
            fail("expected a refusal for " + condition);
        } catch (FuseError.FuseErrorException e) {
            assertTrue(condition, e.getError() instanceof FuseError.Refusal);
            assertEquals(condition, "Unsupported Cypher condition", e.getError().getErrorCode());
        }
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
        assertConditionRefused("5 > p.height");
        assertConditionRefused("1 < p.height < 5");
        assertConditionRefused("toUpper(p.firstName) = 'A'");
        assertConditionRefused("type(r) = 'own'");
        assertConditionRefused("id(p) = 1");
    }

    @Test
    public void testPatternPredicateIsRefused() {
        assertConditionRefused("(p)-[:own]->()");
    }

    @Test
    public void testParameterIsReadAsTextQ119() {
        assertFilter("p.firstName = $x", ConstraintOp.eq, "{x}");
        assertFilter("p.firstName <> $x", ConstraintOp.ne, "{x}");
        assertFilter("p.firstName CONTAINS $x", ConstraintOp.contains, "{x}");
        // a list parameter is an empty list
        assertFilter("p.firstName IN $names", ConstraintOp.inSet, Collections.emptyList());
        assertFilter("NOT p.firstName IN $names", ConstraintOp.notInSet, Collections.emptyList());
    }

    @Test
    public void testValueThatIsNotALiteralIsReadAsTextQ119() {
        assertFilter("p.firstName = p.lastName", ConstraintOp.eq, "p.lastName");
        assertFilter("p.firstName = toUpper('a')", ConstraintOp.eq, "toUpper(a)");
        assertFilter("p.height > 1 + 2", ConstraintOp.gt, "1 + 2");
        assertFilter("p.firstName = null", ConstraintOp.eq, "NULL");
        assertFilter("p.height > abs(5)", ConstraintOp.gt, "abs(5)");
        assertFilter("p.height > size([1, 2])", ConstraintOp.gt, "size([1, 2])");
        assertFilter("p.firstName = CASE WHEN true THEN 'a' ELSE 'b' END", ConstraintOp.eq,
                "CaseExpression(None,Vector((True(),StringLiteral(a))),Some(StringLiteral(b)))");
    }

    @Test(expected = NullPointerException.class)
    public void testParameterOnARelationshipCrashesQ119() {
        translate("MATCH (p:Person)-[r:own]->(d:Dragon) WHERE r.startDate = $x RETURN p");
    }

    @Test
    public void testListOfLiteralsAfterInIsAccepted() {
        assertFilter("p.firstName IN ['a', 'b']", ConstraintOp.inSet, Arrays.asList("a", "b"));
    }

    @Test
    public void testOnlyDotStarOfARegularExpressionIsUnderstood() {
        assertFilter("p.firstName =~ 'a.*'", ConstraintOp.like, "a*");
        assertFilter("p.firstName =~ 'a.b+'", ConstraintOp.like, "a.b+"); // Q119: not a pattern any more
    }
}
