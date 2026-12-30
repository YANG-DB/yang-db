package com.yangdb.fuse.unipop.controller.discrete;

import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.index.GlobalElasticEmbeddedNode;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.transport.client.Client;
import org.unipop.process.predicate.ExistsP;
import org.unipop.process.predicate.Text;
import org.unipop.structure.UniGraph;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;

/**
 * KNOWN_ISSUES Q90: every filter form on the id of an entity in the loader layout, whose documents hold the id twice, as
 * the document {@code _id} and in the {@code id} field. Ids compare as text ("9" is after "19").
 */
public class IdFilterTraversalTest {
    private static final String CLUSTER_NAME = "knowledge";
    private static final String HORSES = "q90_horses";
    private static final List<String> IDS = IntStream.range(0, 40).mapToObj(String::valueOf).collect(Collectors.toList());
    private static UniGraph graph;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(CLUSTER_NAME);
        Client client = getClient(CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);
        if (client.admin().indices().prepareExists(HORSES).get().isExists()) {
            client.admin().indices().prepareDelete(HORSES).get();
        }
        client.admin().indices().prepareCreate(HORSES).setMapping("type", "type=keyword", "id", "type=keyword").get();
        BulkRequestBuilder bulk = client.prepareBulk();
        IDS.forEach(id -> bulk.add(client.prepareIndex(HORSES).setId(id).setSource("type", "Horse", "id", id, "name", "horse " + id)));
        Assert.assertFalse(bulk.get().buildFailureMessage(), bulk.get().hasFailures());
        client.admin().indices().prepareRefresh(HORSES).get();

        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Collections.singletonList(new GraphVertexSchema.Impl("Horse", new StaticIndexPartitions(HORSES),
                        Collections.singletonList(new GraphElementPropertySchema.Impl("name", "string")))),
                Collections.emptyList());
        graph = FilterEntityLoaderLayoutTraversalTest.graph(client, schema, new DiscreteTraversalTest.NewStandardStrategyProvider());
    }

    private static void assertFinds(P<?> filter, Predicate<String> expected) {
        List<String> found = graph.traversal().V()
                .has(CONSTRAINT, Constraint.by(__.and(__.has(T.label, "Horse"), __.has("id", filter)))).toList()
                .stream().map(vertex -> vertex.id().toString()).sorted().collect(Collectors.toList());
        Assert.assertEquals(filter.toString(), IDS.stream().filter(expected).sorted().collect(Collectors.toList()), found);
    }

    @Test
    public void testEqualsAndNotEqualsOnIdCompareTheWholeId() {
        assertFinds(P.eq("12"), id -> id.equals("12"));
        assertFinds(P.neq("12"), id -> !id.equals("12"));
    }

    @Test
    public void testInAndNotInOnIdCompareTheWholeId() {
        assertFinds(P.within("12", "30", "none"), id -> Arrays.asList("12", "30").contains(id));
        assertFinds(P.without("12", "30"), id -> !Arrays.asList("12", "30").contains(id));
    }

    @Test
    public void testEveryDocumentHasAnId() {
        assertFinds(new ExistsP<>(), id -> true);
    }

    @Test
    public void testRangesOnIdCompareAsText() {
        assertFinds(P.lt("20"), id -> id.compareTo("20") < 0);
        assertFinds(P.lte("20"), id -> id.compareTo("20") <= 0);
        assertFinds(P.gt("20"), id -> id.compareTo("20") > 0);
        assertFinds(P.gte("20"), id -> id.compareTo("20") >= 0);
    }

    @Test
    public void testBetweenAndOutsideOnId() {
        assertFinds(P.between("12", "20"), id -> id.compareTo("12") >= 0 && id.compareTo("20") < 0);
        assertFinds(P.outside("12", "20"), id -> id.compareTo("12") < 0 || id.compareTo("20") > 0);
    }

    @Test
    public void testAWholeIdCombinedWithARangeInOnePredicate() {
        assertFinds(P.eq("30").or(P.lt("12")), id -> id.equals("30") || id.compareTo("12") < 0);
        assertFinds(P.neq("15").and(P.lt("2")), id -> !id.equals("15") && id.compareTo("2") < 0);
    }

    @Test
    public void testPrefixAndNotPrefixOnId() {
        assertFinds(Text.prefix("1"), id -> id.startsWith("1"));
        assertFinds(Text.unprefix("1"), id -> !id.startsWith("1"));
    }

    @Test
    public void testFullTextOperatorsOnIdMatchTheWholeId() {
        assertFinds(Text.match("12"), id -> id.equals("12"));
        assertFinds(Text.queryString("12"), id -> id.equals("12"));
    }

    @Test
    public void testWildcardAndRegularExpressionOnId() {
        assertFinds(Text.like("*2"), id -> id.endsWith("2"));
        assertFinds(Text.unlike("*2*"), id -> !id.contains("2"));
        assertFinds(Text.regexp("[12]5"), id -> id.matches("[12]5"));
    }
}
