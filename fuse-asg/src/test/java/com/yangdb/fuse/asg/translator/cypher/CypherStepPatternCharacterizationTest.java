package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.*;

/**
 * F2.1 step 1: characterization of {@code StepPatternCypherTranslatorStrategy} on relationship patterns without a
 * {@code *} length, written before the Q38 check was added to it. These must not change.
 */
public class CypherStepPatternCharacterizationTest {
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

    private static List<Rel> rels(AsgQuery query) {
        return AsgQueryUtil.elements(query, Rel.class).stream().map(AsgEBase::geteBase).collect(Collectors.toList());
    }

    @Test
    public void testOneHopKeepsTypeDirectionAndGeneratedTag() {
        Rel out = rels(translate("MATCH (a:Person)-[:knows]->(b:Person) RETURN *")).get(0);
        assertEquals("knows", out.getrType());
        assertEquals(Rel.Direction.R, out.getDir());
        assertEquals(2, out.geteNum());
        assertEquals("Rel_#2", out.getWrapper());
        assertEquals(Rel.Direction.L, rels(translate("MATCH (a:Person)<-[:knows]-(b:Person) RETURN *")).get(0).getDir());
        assertEquals(Rel.Direction.RL, rels(translate("MATCH (a:Person)-[:knows]-(b:Person) RETURN *")).get(0).getDir());
    }

    @Test
    public void testNamedRelationshipUsesItsVariableAsTag() {
        assertEquals("k", rels(translate("MATCH (a:Person)-[k:knows]->(b:Person) RETURN *")).get(0).getWrapper());
    }

    @Test
    public void testUntypedRelationshipIsAStar() {
        assertEquals("*", rels(translate("MATCH (a:Person)-[k]->(b:Person) RETURN *")).get(0).getrType());
    }

    @Test
    public void testChainNumbersElementsInOrderAndNamesAnonymousNodes() {
        AsgQuery q = translate("MATCH (a:Person)-[:knows]->(:Person)-[:knows]->(b:Person) RETURN *");
        assertEquals(java.util.Arrays.asList(2, 4), rels(q).stream().map(Rel::geteNum).collect(Collectors.toList()));
        List<String> tags = AsgQueryUtil.elements(q, ETyped.class).stream()
                .map(e -> ((ETyped) e.geteBase()).geteTag()).collect(Collectors.toList());
        assertEquals(java.util.Arrays.asList("a", "Node_#3", "b"), tags);
    }

    @Test
    public void testRelationshipPropertiesBecomeARelPropGroup() {
        AsgQuery q = translate("MATCH (a:Person)-[k:knows {since: 2000}]->(b:Person) RETURN *");
        assertEquals(1, AsgQueryUtil.elements(q, RelPropGroup.class).size());
    }
}
