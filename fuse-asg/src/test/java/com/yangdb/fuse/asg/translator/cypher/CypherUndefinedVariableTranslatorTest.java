package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.asg.translator.cypher.strategies.MatchCypherTranslatorStrategy;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Collections;
import java.util.List;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * Q44 (docs/revival/KNOWN_ISSUES.md): a variable the MATCH pattern doesn't bind, and {@code RETURN *} with no named
 * element, are refused. Before, {@code p.name = undefinedVariable} filtered on the text "undefinedVariable".
 */
public class CypherUndefinedVariableTranslatorTest {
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

    private String refusal(String cypher) {
        try {
            translate(cypher);
            fail("expected a refusal of: " + cypher);
            return null;
        } catch (FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            assertEquals(MatchCypherTranslatorStrategy.INVALID, e.getError().getErrorCode());
            return e.getError().getErrorDescription();
        }
    }

    //region refused

    @Test
    public void testUndefinedVariableInWhereIsRefusedNamingIt() {
        // TCK Comparison1 [17]
        String description = refusal("MATCH (s:Person) WHERE s.name = undefinedVariable AND s.age = 10 RETURN s");
        assertTrue(description, description.startsWith("Variable `undefinedVariable` not defined"));
    }

    @Test
    public void testUndefinedVariableAloneInWhereIsRefused() {
        String description = refusal("MATCH (p:Person) WHERE p.name = sansa RETURN p");
        assertTrue(description, description.startsWith("Variable `sansa` not defined"));
    }

    @Test
    public void testUndefinedVariableUnderNotIsRefused() {
        String description = refusal("MATCH (p:Person) WHERE NOT p.name = typo RETURN p");
        assertTrue(description, description.startsWith("Variable `typo` not defined"));
    }

    @Test
    public void testUndefinedPropertyOwnerInWhereIsRefused() {
        String description = refusal("MATCH (p:Person) WHERE q.name = 'x' RETURN p");
        assertTrue(description, description.startsWith("Variable `q` not defined"));
    }

    @Test
    public void testUndefinedVariableInReturnIsRefused() {
        String description = refusal("MATCH (p:Person) RETURN x");
        assertTrue(description, description.startsWith("Variable `x` not defined"));
    }

    @Test
    public void testReturnStarWithNoVariableInScopeIsRefused() {
        // TCK Return7 [2]
        String description = refusal("MATCH () RETURN *");
        assertTrue(description, description.startsWith("RETURN * is not allowed when there are no variables in scope"));
    }

    @Test
    public void testReturnStarWithAnUnlabelledAnonymousRelationshipIsRefused() {
        String description = refusal("MATCH ()-[]->() RETURN *");
        assertTrue(description, description.startsWith("RETURN * is not allowed"));
    }

    @Test
    public void testBareEnumNameInWhereIsRefusedWithAQuoteHint() {
        // breaking change (Q44): was read as the string 'FEMALE'
        String description = refusal("MATCH (p:Person) WHERE p.gender = FEMALE RETURN p");
        assertTrue(description, description.startsWith("Variable `FEMALE` not defined"));
        assertTrue(description, description.contains("must be quoted: 'FEMALE'"));
    }

    @Test
    public void testBareNameInPropertyMapIsRefused() {
        // breaking change (Q44): (g:Guild {name:Bolling}) was read as name = 'Bolling'
        String description = refusal("MATCH (p:Person)-[m:MemberOf]-(g:Guild {name:Bolling}) RETURN *");
        assertTrue(description, description.startsWith("Variable `Bolling` not defined"));
    }

    @Test
    public void testBareNameInInequalityIsRefused() {
        String description = refusal("MATCH (d:Dragon) WHERE d.name > zzz RETURN d");
        assertTrue(description, description.startsWith("Variable `zzz` not defined"));
    }

    @Test
    public void testPatternElementAsComparisonValueIsRefused() {
        // p.name = d compared the name with the text 'd'
        try {
            translate("MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE p.name = d RETURN p");
            fail("expected a refusal");
        } catch (FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            assertEquals("Unsupported Cypher condition", e.getError().getErrorCode());
            assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("'d' is a pattern element, not a value"));
        }
    }

    //endregion

    //region still accepted

    @Test
    public void testQuotedValueIsAcceptedAndFiltersOnIt() {
        AsgQuery query = translate("MATCH (p:Person) WHERE p.gender = 'FEMALE' RETURN p");
        List<EProp> props = AsgQueryUtil.elements(query, com.yangdb.fuse.model.query.properties.EPropGroup.class).stream()
                .flatMap(e -> e.geteBase().getProps().stream()).collect(java.util.stream.Collectors.toList());
        assertEquals(1, props.size());
        assertEquals("FEMALE", String.valueOf(props.get(0).getCon().getExpr()));
    }

    @Test
    public void testQuotedValueInPropertyMapIsAccepted() {
        assertNotNull(translate("MATCH (p:Person)-[m:MemberOf]-(g:Guild {name:'Bolling'}) RETURN *"));
    }

    @Test
    public void testReturnStarWithOnlyLabelledAnonymousElementsIsAccepted() {
        // the pattern has no variable but has labels: kept (CypherNodePropertiesTranslatorTest.unnamedNodeKeepsEveryProperty)
        assertNotNull(translate("MATCH (:Person {name: 'x'}) RETURN *"));
        assertNotNull(translate("MATCH (:Person)-[:Own]->(:Dragon) RETURN *"));
    }

    @Test
    public void testReturnStarWithOneNamedElementIsAccepted() {
        assertNotNull(translate("MATCH (p:Person)-[:Own]->(:Dragon) RETURN *"));
    }

    @Test
    public void testVariablesBoundByThePatternAreAccepted() {
        assertNotNull(translate("MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE p.name = 'a' AND d.name = 'b' RETURN p, o, d.name"));
    }

    //endregion
}
