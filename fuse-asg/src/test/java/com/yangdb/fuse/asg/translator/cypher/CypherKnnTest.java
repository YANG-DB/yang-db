package com.yangdb.fuse.asg.translator.cypher;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.properties.constraint.KnnValue;
import com.yangdb.fuse.model.query.QueryInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.TYPE_CYPHERQL;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * ROADMAP F16: {@code knn(d.embedding, $v, k)} in a Cypher WHERE becomes a knn constraint on the node, with the
 * vector from a query parameter or a list literal; the forms it can't run are refused with a message.
 */
public class CypherKnnTest {
    private CypherTranslator translator;

    @Before
    public void setUp() throws Exception {
        StringWriter writer = new StringWriter();
        IOUtils.copy(Thread.currentThread().getContextClassLoader().getResourceAsStream("Dragons_Ontology.json"), writer);
        CypherTestUtils utils = new CypherTestUtils().setUp(writer.toString());
        translator = new CypherTranslator(() -> Collections.singleton(utils.match));
    }

    private AsgQuery translate(String cypher, Map<String, Object> parameters) {
        return translator.translate(new QueryInfo<>(cypher, "q", TYPE_CYPHERQL, "Dragons").parameters(parameters));
    }

    private AsgQuery translate(String cypher) {
        return translate(cypher, Collections.emptyMap());
    }

    private List<EProp> knnProps(AsgQuery query) {
        return AsgQueryUtil.elements(query, EPropGroup.class).stream()
                .flatMap(g -> ((EPropGroup) g.geteBase()).getProps().stream())
                .filter(p -> p.getCon() != null && p.getCon().getOp() == ConstraintOp.knn)
                .collect(Collectors.toList());
    }

    private void refused(String cypher, Map<String, Object> parameters, String... mentions) {
        try {
            translate(cypher, parameters);
            fail("expected a refusal for " + cypher);
        } catch (FuseError.FuseErrorException e) {
            assertTrue(e.getError() instanceof FuseError.Refusal);
            String description = e.getError().getErrorDescription();
            for (String m : mentions) {
                assertTrue(description, description.contains(m));
            }
        }
    }

    @Test
    public void testKnnWithAParameterIsAKnnConstraintOnTheNode() {
        AsgQuery q = translate("MATCH (g:Guild) WHERE knn(g.embedding, $v, 3) RETURN g",
                Collections.singletonMap("v", Arrays.asList(0.1, -0.2, 1)));
        List<EProp> props = knnProps(q);
        assertEquals(1, props.size());
        assertEquals("embedding", props.get(0).getpType());
        assertEquals(3, KnnValue.k(props.get(0).getCon().getExpr()));
        assertArrayEquals(new float[]{0.1f, -0.2f, 1f}, KnnValue.vector(props.get(0).getCon().getExpr()), 0f);
        AsgEBase<?> group = AsgQueryUtil.elements(q, EPropGroup.class).get(0);
        assertEquals("g", ((com.yangdb.fuse.model.query.entity.EEntityBase) AsgQueryUtil.ancestor(group,
                com.yangdb.fuse.model.query.entity.EEntityBase.class).get().geteBase()).geteTag());
    }

    @Test
    public void testKnnWithAListLiteralAndTheSearchNamespace() {
        AsgQuery q = translate("MATCH (g:Guild) WHERE search.knn(g.embedding, [0.5, -1.5, 2], 10) RETURN g");
        List<EProp> props = knnProps(q);
        assertEquals(1, props.size());
        assertArrayEquals(new float[]{0.5f, -1.5f, 2f}, KnnValue.vector(props.get(0).getCon().getExpr()), 0f);
        assertEquals(10, KnnValue.k(props.get(0).getCon().getExpr()));
    }

    @Test
    public void testKnnWithExpansionAndOtherFilters() {
        AsgQuery q = translate("MATCH (g:Guild)<-[:MemberOf]-(p:Person) WHERE knn(g.embedding, [1, 0], 5) "
                + "AND g.name STARTS WITH 'B' AND p.firstName = 'x' RETURN g, p");
        assertEquals(1, knnProps(q).size());
        assertEquals(1, AsgQueryUtil.elements(q, com.yangdb.fuse.model.query.Rel.class).size());
    }

    @Test
    public void testScoreOrderAcceptsKnnAsTheSearchPredicate() {
        AsgQuery q = translate("MATCH (g:Guild) WHERE knn(g.embedding, [1, 0], 5) RETURN g ORDER BY search.score(g) DESC LIMIT 3");
        assertEquals(Long.valueOf(3), q.getScoreOrder());
    }

    @Test
    public void testRefusedForms() {
        Map<String, Object> none = Collections.emptyMap();
        refused("MATCH (g:Guild) WHERE knn(g.embedding, $v, 3) RETURN g", none, "no parameter 'v'", "parameters");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, $v, 3) RETURN g", Collections.singletonMap("v", "abc"), "list of numbers");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, $v, 3) RETURN g",
                Collections.singletonMap("v", Arrays.asList(1, "a")), "list of numbers");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [1, 'a'], 3) RETURN g", none, "numbers only");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [], 3) RETURN g", none, "non-empty");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, 'x', 3) RETURN g", none, "$parameter or a list");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [1], 0) RETURN g", none, "between 1 and");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [1], 10001) RETURN g", none, "between 1 and");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [1], 2.5) RETURN g", none, "integer");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [1]) RETURN g", none, "three arguments");
        refused("MATCH (g:Guild) WHERE knn(g, [1], 2) RETURN g", none, "vector property");
        refused("MATCH (g:Guild) WHERE NOT knn(g.embedding, [1], 2) RETURN g", none, "negated");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [1], 2) OR g.name = 'a' RETURN g", none, "OR");
        refused("MATCH (g:Guild) WHERE knn(g.embedding, [1], 2) AND knn(g.other, [1], 2) RETURN g", none, "only one knn");
        refused("MATCH (g:Guild)<-[m:MemberOf]-(p:Person) WHERE knn(m.embedding, [1], 2) RETURN g", none, "relationship");
    }
}
