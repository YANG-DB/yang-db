package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.execution.plan.descriptors.AsgQueryDescriptor;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.quant.QuantBase;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * F2.1 (docs/revival/F2_PATHS.md): the translator's shortestPath form, its mark, the rungs, and every refusal (Q38).
 */
public class CypherShortestPathTranslatorTest {
    private static final String WHERE = " WHERE a.name = 'x' AND b.name = 'y' ";
    private CypherTranslator translator;
    private CypherTranslator translator6;

    @Before
    public void setUp() throws Exception {
        StringWriter writer = new StringWriter();
        IOUtils.copy(Thread.currentThread().getContextClassLoader().getResourceAsStream("Dragons_Ontology.json"), writer);
        CypherTestUtils utils = new CypherTestUtils().setUp(writer.toString());
        translator = new CypherTranslator(() -> Collections.singleton(utils.match));
        CypherTestUtils utils6 = new CypherTestUtils().setUp(writer.toString(), 6);
        translator6 = new CypherTranslator(() -> Collections.singleton(utils6.match));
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
            org.junit.Assert.assertTrue("Q39: a refusal is a Refusal (HTTP 400)", e.getError() instanceof FuseError.Refusal);
            String description = e.getError().getErrorDescription();
            assertTrue(description, description.startsWith(expectedStart));
        }
    }

    //region the supported form

    @Test
    public void testShortestPathTranslatesAsOneHopAndMarksTheQuery() {
        AsgQuery sp = translate("MATCH shortestPath((a:Person)-[:knows*..3]-(b:Person))" + WHERE + "RETURN *");
        AsgQuery oneHop = translate("MATCH (a:Person)-[:knows]-(b:Person)" + WHERE + "RETURN *");
        assertEquals(AsgQueryDescriptor.print(oneHop), AsgQueryDescriptor.print(sp));
        assertNull(oneHop.getShortestPath());
        assertNotNull(sp.getShortestPath());
        assertEquals(3, sp.getShortestPath().getMaxHops());
        assertEquals(onlyRel(sp).geteNum(), sp.getShortestPath().getRelENum());
    }

    @Test
    public void testShortestPathKeepsTheDirectionAndAcceptsLowerBoundOne() {
        AsgQuery sp = translate("MATCH shortestPath((a:Person)-[:knows*1..2]->(b:Person))" + WHERE + "RETURN *");
        assertEquals(Rel.Direction.R, onlyRel(sp).geteBase().getDir());
        assertEquals(2, sp.getShortestPath().getMaxHops());
        sp = translate("MATCH shortestPath((a:Person)<-[:knows*..2]-(b:Person))" + WHERE + "RETURN *");
        assertEquals(Rel.Direction.L, onlyRel(sp).geteBase().getDir());
        sp = translate("MATCH shortestPath((a:Person)-[:knows*..2]-(b:Person))" + WHERE + "RETURN *");
        assertEquals(Rel.Direction.RL, onlyRel(sp).geteBase().getDir());
    }

    @Test
    public void testShortestPathAcceptsInlineEndPropertiesAsFilters() {
        AsgQuery sp = translate("MATCH shortestPath((a:Person {name: 'x'})-[:knows*..2]-(b:Person {name: 'y'})) RETURN *");
        assertEquals(2, sp.getShortestPath().getMaxHops());
    }

    @Test
    public void testReturnOfThePathVariableMeansTheWholePath() {
        AsgQuery sp = translate("MATCH p = shortestPath((a:Person)-[:knows*..2]-(b:Person))" + WHERE + "RETURN p");
        assertNotNull(sp.getShortestPath());
        assertTrue(sp.getReturnSpec().isEmpty());
    }

    @Test
    public void testProjectionOfTheEndsIsKept() {
        AsgQuery sp = translate("MATCH p = shortestPath((a:Person)-[:knows*..2]-(b:Person))" + WHERE + "RETURN a.firstName, b.lastName");
        assertEquals(2, sp.getReturnSpec().size());
    }

    @Test
    public void testTheMaximumComesFromTheConfiguredValue() {
        assertEquals(6, translate(translator6, "MATCH shortestPath((a:Person)-[:knows*..6]-(b:Person))" + WHERE
                + "RETURN *").getShortestPath().getMaxHops());
    }

    //endregion

    //region rungs

    @Test
    public void testRungOneIsTheOneHopQuery() {
        AsgQuery rung = AsgShortestPath.rung(translate("MATCH shortestPath((a:Person)-[:knows*..3]-(b:Person))" + WHERE + "RETURN *"), 1);
        assertEquals(AsgQueryDescriptor.print(translate("MATCH (a:Person)-[:knows]-(b:Person)" + WHERE + "RETURN *")),
                AsgQueryDescriptor.print(rung));
    }

    @Test
    public void testRungKIsTheFixedChainOfKHopsWithTheEndFilterOnTheLastNodeOnly() {
        for (int k = 2; k <= 3; k++) {
            AsgQuery rung = AsgShortestPath.rung(translate("MATCH shortestPath((a:Person)-[:knows*..3]->(b:Person))" + WHERE + "RETURN *"), k);
            StringBuilder chain = new StringBuilder("MATCH (a:Person)");
            for (int i = 1; i < k; i++) chain.append("-[:knows]->(:Person)");
            AsgQuery fixed = translate(chain.append("-[:knows]->(b:Person)").append(WHERE).append("RETURN *").toString());
            assertEquals(shape(fixed), shape(rung));
            assertEquals(k, AsgQueryUtil.elements(rung, Rel.class).size());
            assertEquals(2 * k + 1, rung.getProjectedFields().size());
            // tags are unique, so every element of the path is returned
            List<String> tags = new ArrayList<>();
            AsgQueryUtil.elements(rung, ETyped.class).forEach(e -> tags.add(((ETyped) e.geteBase()).geteTag()));
            assertEquals(tags.size(), new java.util.HashSet<>(tags).size());
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRungOverTheMarkedLengthIsRejected() {
        AsgShortestPath.rung(translate("MATCH shortestPath((a:Person)-[:knows*..2]-(b:Person))" + WHERE + "RETURN *"), 3);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRungOfAnUnmarkedQueryIsRejected() {
        AsgShortestPath.rung(translate("MATCH (a:Person)-[:knows]-(b:Person)" + WHERE + "RETURN *"), 1);
    }

    /** the path from the start as (element class, type, direction, filters below its quant) */
    private static List<String> shape(AsgQuery query) {
        List<String> shape = new ArrayList<>();
        AsgEBase<? extends EBase> current = query.getStart().getNext().get(0);
        while (current != null) {
            EBase e = current.geteBase();
            if (e instanceof ETyped) shape.add("E:" + ((ETyped) e).geteType());
            else if (e instanceof Rel) shape.add("R:" + ((Rel) e).getrType() + ":" + ((Rel) e).getDir());
            else if (e instanceof QuantBase) {
                current.getNext().stream().filter(n -> n.geteBase() instanceof EPropGroup)
                        .forEach(n -> shape.add("F:" + n.geteBase().toString().replaceAll("\\d+", "")));
            }
            AsgEBase<? extends EBase> next = null;
            for (AsgEBase<? extends EBase> n : current.getNext()) {
                if (!(n.geteBase() instanceof EPropGroup)) next = n;
            }
            current = next;
        }
        return shape;
    }

    private static AsgEBase<Rel> onlyRel(AsgQuery query) {
        List<AsgEBase<Rel>> rels = AsgQueryUtil.elements(query, Rel.class);
        assertEquals(1, rels.size());
        return rels.get(0);
    }

    //endregion

    //region refusals (F2_PATHS.md section 6)

    @Test
    public void testVariableLengthOutsideShortestPathIsRefused() {
        String q38 = "Variable-length relationships are supported only inside shortestPath() (F2.1)";
        assertRefused("MATCH (a:Person)-[:knows*1..3]->(b:Person) RETURN *", q38);
        assertRefused("MATCH (a:Person)-[k:knows*]->(b:Person) RETURN *", q38);
        assertRefused("MATCH (a:Person)-[:knows*2]->(b:Person) RETURN *", q38);
        assertRefused("MATCH (a:Person)-[:knows]->(c:Person)-[:knows*..2]->(b:Person) RETURN *", q38);
    }

    @Test
    public void testAllShortestPathsIsRefused() {
        assertRefused("MATCH allShortestPaths((a:Person)-[:knows*..3]-(b:Person))" + WHERE + "RETURN *",
                "allShortestPaths() is not supported; use shortestPath()");
    }

    @Test
    public void testUnboundedOrOtherLowerBoundIsRefused() {
        String needs = "shortestPath() needs [:T*..n] with 1 <= n <= 4 (query.shortestPath.maxHops)";
        assertRefused("MATCH shortestPath((a:Person)-[:knows*]-(b:Person))" + WHERE + "RETURN *", needs);
        assertRefused("MATCH shortestPath((a:Person)-[:knows*2..]-(b:Person))" + WHERE + "RETURN *", needs);
        assertRefused("MATCH shortestPath((a:Person)-[:knows*0..3]-(b:Person))" + WHERE + "RETURN *", needs);
        assertRefused("MATCH shortestPath((a:Person)-[:knows*2..3]-(b:Person))" + WHERE + "RETURN *", needs);
        assertRefused("MATCH shortestPath((a:Person)-[:knows]-(b:Person))" + WHERE + "RETURN *", needs);
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..0]-(b:Person))" + WHERE + "RETURN *", needs);
    }

    @Test
    public void testOverTheMaximumIsRefused() {
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..5]-(b:Person))" + WHERE + "RETURN *",
                "shortestPath() length n=5 is over the engine maximum 4 (query.shortestPath.maxHops)");
        assertRefused("MATCH shortestPath((a:Person)-[:knows*1..9]-(b:Person))" + WHERE + "RETURN *",
                "shortestPath() length n=9 is over the engine maximum 4");
    }

    @Test
    public void testEndpointRuleIsEnforced() {
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..3]-(b:Person)) WHERE a.name = 'x' RETURN *",
                "shortestPath() needs a label and a filter on both ends; 'b' has none");
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..3]-(b:Person)) WHERE b.name = 'y' RETURN *",
                "shortestPath() needs a label and a filter on both ends; 'a' has none");
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..3]-(:Person)) WHERE a.name = 'x' RETURN *",
                "shortestPath() needs a label and a filter on both ends; '(anonymous node)' has none");
        assertRefused("MATCH shortestPath((a)-[:knows*..3]-(b:Person))" + WHERE + "RETURN *",
                "shortestPath() needs a label and a filter on both ends; 'a' has none");
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..3]-(a:Person)) WHERE a.name = 'x' RETURN *",
                "Cyclic patterns are not supported");
    }

    @Test
    public void testRelationshipRulesAreEnforced() {
        String rel = "shortestPath() needs exactly one relationship type, no relationship variable and no relationship properties";
        assertRefused("MATCH shortestPath((a:Person)-[*..3]-(b:Person))" + WHERE + "RETURN *", rel);
        assertRefused("MATCH shortestPath((a:Person)-[:knows|offspringOf*..3]-(b:Person))" + WHERE + "RETURN *", rel);
        assertRefused("MATCH shortestPath((a:Person)-[k:knows*..3]-(b:Person))" + WHERE + "RETURN *", rel);
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..3 {since: 2000}]-(b:Person))" + WHERE + "RETURN *", rel);
    }

    @Test
    public void testTypeRuleIsEnforced() {
        assertRefused("MATCH shortestPath((a:Person)-[:own*..2]-(b:Person))" + WHERE + "RETURN *",
                "shortestPath() over 'own' needs both ends labelled 'Person' and 'own' joining 'Person' to 'Person'");
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..2]-(b:Dragon))" + WHERE + "RETURN *",
                "shortestPath() over 'knows' needs both ends labelled 'Person'");
    }

    @Test
    public void testOtherPatternsAndPathFunctionsAreRefused() {
        String with = "is not supported with shortestPath()";
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..2]-(b:Person)), (d:Dragon)" + WHERE + "RETURN *",
                "another pattern beside shortestPath() in the same MATCH " + with);
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..2]-(c:Person)-[:knows]-(b:Person))" + WHERE + "RETURN *",
                "a pattern of more than one relationship " + with);
        assertRefused("MATCH p = shortestPath((a:Person)-[:knows*..2]-(b:Person))" + WHERE + "RETURN length(p)",
                "the path variable 'p' in 'length(p)'");
        assertRefused("MATCH p = shortestPath((a:Person)-[:knows*..2]-(b:Person))" + WHERE + "RETURN p, a",
                "the path variable 'p' in 'p'");
        assertRefused("MATCH p = shortestPath((a:Person)-[:knows*..2]-(b:Person)) WHERE a.name = 'x' AND b.name = 'y' " +
                "AND length(p) > 1 RETURN *", "a WHERE filter on 'p' (only the two ends may be filtered) " + with);
    }

    @Test
    public void testSecondMatchIsRefused() {
        assertRefused("MATCH shortestPath((a:Person)-[:knows*..2]-(b:Person))" + WHERE + "MATCH (d:Dragon) RETURN *",
                "The MATCH clause is not supported");
    }

    //endregion
}
