package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.execution.plan.descriptors.AsgQueryDescriptor;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.Rel;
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
 * F2.2 PR 2 (docs/revival/F2_2_IMPLEMENTATION_PLAN.md): a variable-length relationship {@code [:T*n..m]} is translated
 * as the one hop {@code [:T]} plus an {@link AsgVariableLength} mark, or refused with a message before anything is
 * translated (docs/revival/F2_2_VARIABLE_PATHS.md section 1).
 */
public class CypherVariableLengthTranslatorTest {
    private static final String WHERE = " WHERE a.name = 'x' ";

    private CypherTranslator translator;
    private CypherTranslator translator8;

    @Before
    public void setUp() throws Exception {
        StringWriter writer = new StringWriter();
        IOUtils.copy(Thread.currentThread().getContextClassLoader().getResourceAsStream("Dragons_Ontology.json"), writer);
        CypherTestUtils utils = new CypherTestUtils().setUp(writer.toString());
        translator = new CypherTranslator(() -> Collections.singleton(utils.match));
        CypherTestUtils utils8 = new CypherTestUtils().setUp(writer.toString(), AsgShortestPath.DEFAULT_MAX_HOPS, 8);
        translator8 = new CypherTranslator(() -> Collections.singleton(utils8.match));
    }

    private AsgQuery translate(String cypher) {
        return translate(translator, cypher);
    }

    private static AsgQuery translate(CypherTranslator translator, String cypher) {
        return translator.translate(new QueryInfo<>(cypher, "q", TYPE_CYPHERQL, "Dragons"));
    }

    private void assertRefused(String cypher, String expectedStart) {
        try {
            translate(cypher);
            fail("expected a refusal of: " + cypher);
        } catch (FuseError.FuseErrorException e) {
            assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            String description = e.getError().getErrorDescription();
            assertTrue(description, description.startsWith(expectedStart));
        }
    }

    /** the variable-length query translates to exactly the one-hop query, and its mark points at that hop */
    private AsgVariableLength assertOneHopMarked(String variable, String oneHop) {
        AsgQuery marked = translate(variable);
        AsgQuery plain = translate(oneHop);
        assertEquals(AsgQueryDescriptor.print(plain), AsgQueryDescriptor.print(marked));
        assertNull(plain.getVariableLength());
        AsgVariableLength mark = marked.getVariableLength();
        assertNotNull(mark);
        AsgEBase<Rel> rel = AsgQueryUtil.<Rel>element(marked, mark.getRelENum()).get();
        assertTrue(rel.geteBase() instanceof Rel);
        assertNull("the variable-length form is never a shortestPath", marked.getShortestPath());
        return mark;
    }

    //region characterization: what PR 2 keeps

    @Test
    public void testOneHopQueryHasNoMark() {
        AsgQuery query = translate("MATCH (a:Person)-[:knows]->(b:Person)" + WHERE + "RETURN *");
        assertNull(query.getVariableLength());
        assertNull(query.getShortestPath());
    }

    @Test
    public void testPathVariableOfAOneHopPatternIsStillRefusedInReturn() {
        assertRefused("MATCH p = (a:Person)-[:knows]->(b:Person)" + WHERE + "RETURN p", "the path variable 'p' is not supported");
    }

    //endregion

    //region supported forms (note section 1)

    @Test
    public void testRangeIsMarkedWithItsBounds() {
        AsgVariableLength mark = assertOneHopMarked("MATCH (a:Person)-[:knows*2..4]->(b:Person)" + WHERE + "RETURN *",
                "MATCH (a:Person)-[:knows]->(b:Person)" + WHERE + "RETURN *");
        assertEquals(2, mark.getMinHops());
        assertEquals(4, mark.getMaxHops());
    }

    @Test
    public void testUpperBoundOnlyStartsAtOne() {
        AsgVariableLength mark = assertOneHopMarked("MATCH (a:Person)-[:knows*..3]->(b:Person)" + WHERE + "RETURN *",
                "MATCH (a:Person)-[:knows]->(b:Person)" + WHERE + "RETURN *");
        assertEquals(1, mark.getMinHops());
        assertEquals(3, mark.getMaxHops());
    }

    @Test
    public void testFixedLengthHasEqualBounds() {
        AsgVariableLength mark = assertOneHopMarked("MATCH (a:Person)-[:knows*2]->(b:Person)" + WHERE + "RETURN *",
                "MATCH (a:Person)-[:knows]->(b:Person)" + WHERE + "RETURN *");
        assertEquals(2, mark.getMinHops());
        assertEquals(2, mark.getMaxHops());
    }

    @Test
    public void testEveryDirectionIsKept() {
        for (String[] arrows : new String[][]{{"-[:knows*1..2]->", "-[:knows]->"}, {"<-[:knows*1..2]-", "<-[:knows]-"},
                {"-[:knows*1..2]-", "-[:knows]-"}}) {
            assertOneHopMarked("MATCH (a:Person)" + arrows[0] + "(b:Person)" + WHERE + "RETURN *",
                    "MATCH (a:Person)" + arrows[1] + "(b:Person)" + WHERE + "RETURN *");
        }
        assertEquals(Rel.Direction.L, onlyRel(translate("MATCH (a:Person)<-[:knows*1..2]-(b:Person)" + WHERE + "RETURN *")).getDir());
        assertEquals(Rel.Direction.RL, onlyRel(translate("MATCH (a:Person)-[:knows*1..2]-(b:Person)" + WHERE + "RETURN *")).getDir());
    }

    @Test
    public void testInlinePropertiesAndARelationshipNameAreKeptOnTheHop() {
        assertOneHopMarked("MATCH (a:Dragon)-[f:fire*1..2 {timestamp: 187}]->(b:Dragon)" + WHERE + "RETURN *",
                "MATCH (a:Dragon)-[f:fire {timestamp: 187}]->(b:Dragon)" + WHERE + "RETURN *");
    }

    @Test
    public void testEitherEndMayBeTheAnchor() {
        assertOneHopMarked("MATCH (a:Person)-[:knows*1..2]->(b:Person {name: 'y'}) RETURN *",
                "MATCH (a:Person)-[:knows]->(b:Person {name: 'y'}) RETURN *");
        assertOneHopMarked("MATCH (a:Person)-[:knows*1..2]->(b) WHERE a.name = 'x' RETURN *",
                "MATCH (a:Person)-[:knows]->(b) WHERE a.name = 'x' RETURN *");
    }

    @Test
    public void testAVariableStepInsideAChainMarksThatStep() {
        AsgQuery query = translate("MATCH (a:Person)-[:own]->(d:Dragon)-[:fire*1..2]->(e:Dragon)" + WHERE + "RETURN *");
        assertEquals(AsgQueryDescriptor.print(translate("MATCH (a:Person)-[:own]->(d:Dragon)-[:fire]->(e:Dragon)" + WHERE + "RETURN *")),
                AsgQueryDescriptor.print(query));
        Rel marked = AsgQueryUtil.<Rel>element(query, query.getVariableLength().getRelENum()).get().geteBase();
        assertEquals("fire", marked.getrType());
    }

    @Test
    public void testOnePatternPartMayBeAnchoredBesideAnother() {
        AsgQuery query = translate("MATCH (a:Person)-[:knows*1..2]->(b:Person), (b)-[:own]->(d:Dragon)" + WHERE + "RETURN *");
        Rel marked = AsgQueryUtil.<Rel>element(query, query.getVariableLength().getRelENum()).get().geteBase();
        assertEquals("knows", marked.getrType());
    }

    @Test
    public void testFilterOnTheFarEndAnchorsAndIsKept() {
        assertOneHopMarked("MATCH (a:Person)-[:knows*1..2]->(b:Person) WHERE b.name = 'y' RETURN *",
                "MATCH (a:Person)-[:knows]->(b:Person) WHERE b.name = 'y' RETURN *");
    }

    @Test
    public void testReturnStarWithANamedVariableLengthRelationshipIsTheWholePath() {
        // a choice recorded for PR 4: RETURN * returns k as the path's relationships, like RETURN p
        assertOneHopMarked("MATCH (a:Person)-[k:knows*1..2]->(b:Person)" + WHERE + "RETURN *",
                "MATCH (a:Person)-[k:knows]->(b:Person)" + WHERE + "RETURN *");
    }

    @Test
    public void testReturnOfThePathVariableMeansTheWholePath() {
        AsgQuery query = translate("MATCH p = (a:Person)-[:knows*1..2]->(b:Person)" + WHERE + "RETURN p");
        assertNotNull(query.getVariableLength());
        assertTrue(query.getReturnSpec().isEmpty());
    }

    @Test
    public void testProjectionOfTheEndsIsKept() {
        AsgQuery query = translate("MATCH (a:Person)-[:knows*1..2]->(b:Person)" + WHERE + "RETURN a, b.firstName");
        assertNotNull(query.getVariableLength());
        assertEquals(2, query.getReturnSpec().size());
    }

    @Test
    public void testTheMaximumComesFromTheConfiguredValue() {
        assertEquals(8, translate(translator8, "MATCH (a:Person)-[:knows*1..8]->(b:Person)" + WHERE + "RETURN *")
                .getVariableLength().getMaxHops());
        assertEquals(5, translate("MATCH (a:Person)-[:knows*5]->(b:Person)" + WHERE + "RETURN *")
                .getVariableLength().getMaxHops());
    }

    @Test
    public void testShortestPathIsNotMarkedAsVariableLength() {
        AsgQuery query = translate("MATCH shortestPath((a:Person)-[:knows*..3]-(b:Person)) WHERE a.name = 'x' AND b.name = 'y' RETURN *");
        assertNotNull(query.getShortestPath());
        assertNull(query.getVariableLength());
    }

    //endregion

    //region refusals (note section 1, refusal table)

    @Test
    public void testOpenUpperBoundIsRefused() {
        String needs = "Variable-length relationships need an upper bound: [:T*n..m] with m <= 5 (query.variableLength.maxHops)";
        assertRefused("MATCH (a:Person)-[:knows*]->(b:Person)" + WHERE + "RETURN *", needs);
        assertRefused("MATCH (a:Person)-[:knows*2..]->(b:Person)" + WHERE + "RETURN *", needs);
        assertRefused("MATCH (a:Person)-[k:knows*]-(b:Person)" + WHERE + "RETURN *", needs);
    }

    @Test
    public void testOverTheMaximumIsRefused() {
        assertRefused("MATCH (a:Person)-[:knows*1..6]->(b:Person)" + WHERE + "RETURN *",
                "Variable-length length m=6 is over the engine maximum 5 (query.variableLength.maxHops)");
        assertRefused("MATCH (a:Person)-[:knows*9]->(b:Person)" + WHERE + "RETURN *",
                "Variable-length length m=9 is over the engine maximum 5");
        assertRefused("MATCH (a:Person)-[:knows*..9]->(b:Person)" + WHERE + "RETURN *",
                "Variable-length length m=9 is over the engine maximum 5");
    }

    @Test
    public void testZeroLengthIsRefused() {
        String zero = "Zero-length relationships [*0..m] are not supported yet (F2.2 phase 2)";
        assertRefused("MATCH (a:Person)-[:knows*0..2]->(b:Person)" + WHERE + "RETURN *", zero);
        assertRefused("MATCH (a:Person)-[:knows*0]->(b:Person)" + WHERE + "RETURN *", zero);
    }

    @Test
    public void testLowerBoundOverTheUpperBoundIsRefused() {
        assertRefused("MATCH (a:Person)-[:knows*3..2]->(b:Person)" + WHERE + "RETURN *",
                "Variable-length bounds [*3..2] match nothing");
        assertRefused("MATCH (a:Person)-[:knows*..0]->(b:Person)" + WHERE + "RETURN *",
                "Variable-length bounds [*1..0] match nothing");
    }

    @Test
    public void testUntypedOrTypeUnionIsRefused() {
        String one = "Variable-length relationships need exactly one relationship type";
        assertRefused("MATCH (a:Person)-[*1..2]->(b:Person)" + WHERE + "RETURN *", one);
        assertRefused("MATCH (a:Person)-[k*1..2]->(b:Person)" + WHERE + "RETURN *", one);
        assertRefused("MATCH (a:Person)-[:knows|own*1..2]->(b:Person)" + WHERE + "RETURN *", one);
    }

    @Test
    public void testUnanchoredPatternIsRefused() {
        String anchor = "Variable-length relationships need a label and a filter on at least one node";
        assertRefused("MATCH (a:Person)-[:knows*1..2]->(b:Person) RETURN *", anchor);
        // a filter without a label, and a label without a filter
        assertRefused("MATCH (a)-[:knows*1..2]->(b:Person) WHERE a.name = 'x' RETURN *", anchor);
        assertRefused("MATCH (a {name: 'x'})-[:knows*1..2]->(b:Person) RETURN *", anchor);
        // a filter on the relationship does not anchor it
        assertRefused("MATCH (a:Dragon)-[:fire*1..2 {timestamp: 187}]->(b:Dragon) RETURN *", anchor);
        // an anchored node in another pattern part does not anchor this one
        assertRefused("MATCH (a:Person)-[:knows*1..2]->(b:Person), (d:Dragon {name: 'x'}) RETURN *", anchor);
    }

    @Test
    public void testTwoVariableStepsInOneMatchAreRefused() {
        String two = "Two variable-length relationships in one MATCH are not supported yet (F2.2 phase 2)";
        assertRefused("MATCH (a:Person)-[:knows*1..2]->(b:Person)-[:knows*1..2]->(c:Person)" + WHERE + "RETURN *", two);
        assertRefused("MATCH (a:Person)-[:knows*1..2]->(b:Person), (a)-[:knows*1..2]->(c:Person)" + WHERE + "RETURN *", two);
    }

    @Test
    public void testRelationshipVariableInWhereOrReturnIsRefused() {
        assertRefused("MATCH (a:Person)-[k:knows*1..2]->(b:Person)" + WHERE + "RETURN k",
                "the relationship variable 'k' in WHERE or RETURN");
        assertRefused("MATCH (a:Person)-[k:knows*1..2]->(b:Person)" + WHERE + "RETURN k.since",
                "the relationship variable 'k' in WHERE or RETURN");
        assertRefused("MATCH (a:Person)-[k:knows*1..2]->(b:Person) WHERE a.name = 'x' AND k.since = 1 RETURN *",
                "the relationship variable 'k' in WHERE or RETURN");
    }

    @Test
    public void testPathFunctionsAndOtherUsesOfThePathAreRefused() {
        String with = "is not supported with variable-length relationships";
        assertRefused("MATCH p = (a:Person)-[:knows*1..2]->(b:Person)" + WHERE + "RETURN length(p)",
                "the path variable 'p' in 'length(p)' (only RETURN p is) " + with);
        assertRefused("MATCH p = (a:Person)-[:knows*1..2]->(b:Person)" + WHERE + "RETURN p, a",
                "the path variable 'p' in 'p'");
        assertRefused("MATCH p = (a:Person)-[:knows*1..2]->(b:Person) WHERE a.name = 'x' AND length(p) > 1 RETURN *",
                "a WHERE filter on the path variable 'p' " + with);
    }

    @Test
    public void testPathVariableBesideAnotherPatternPartIsRefused() {
        assertRefused("MATCH p = (a:Person)-[:knows*1..2]->(b:Person), (b)-[:own]->(d:Dragon)" + WHERE + "RETURN p",
                "the path variable 'p' is not supported");
    }

    @Test
    public void testSameVariableAtBothEndsIsRefusedAsACycle() {
        assertRefused("MATCH (a:Person)-[:knows*1..3]-(a:Person)" + WHERE + "RETURN *", "Cyclic patterns are not supported");
    }

    //endregion

    private static Rel onlyRel(AsgQuery query) {
        List<AsgEBase<Rel>> rels = AsgQueryUtil.elements(query, Rel.class);
        assertEquals(1, rels.size());
        return rels.get(0).geteBase();
    }
}
