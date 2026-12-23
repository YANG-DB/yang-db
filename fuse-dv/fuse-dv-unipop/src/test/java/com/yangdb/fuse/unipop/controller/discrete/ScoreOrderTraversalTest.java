package com.yangdb.fuse.unipop.controller.discrete;

import com.codahale.metrics.MetricRegistry;
import com.google.common.collect.ImmutableSet;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.index.GlobalElasticEmbeddedNode;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.common.ElementController;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProvider;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProviderFactory;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.FuseGraphTraversalSource;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.*;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.structure.FuseUniGraph;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.SearchType;
import org.opensearch.common.xcontent.XContentType;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;
import org.opensearch.search.sort.SortOrder;
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.predicate.ExistsP;
import org.unipop.process.predicate.Text;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;
import org.unipop.structure.UniGraph;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;

/**
 * F34.4: a start search with the {@code scoreOrder} step returns the top matches, best first, from one scoring search:
 * the same ids in the same order as OpenSearch's own {@code match} query sorted by score, filters on the same entity
 * not changing the score.
 */
public class ScoreOrderTraversalTest {
    private static final String CLUSTER_NAME = "knowledge";
    private static final String INDEX = "score_order";
    private static UniGraph graph;
    private static Client client;
    private static OpensearchGraphConfiguration configuration;

    private static final String[][] DOCS = {
            {"d1", "dragon", "red"}, {"d2", "dragon dragon fire", "red"}, {"d3", "a long story about a tall mountain and a dragon of the north", "blue"},
            {"d4", "fire only", "red"}, {"d5", "dragon fire dragon dragon", "blue"}, {"d6", "dragon", "blue"},
            {"d7", "the dragon sleeps", "red"}, {"d8", "nothing here", "red"}};

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(CLUSTER_NAME);
        client = getClient(CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);
        if (client.admin().indices().prepareExists(INDEX).get().isExists()) {
            client.admin().indices().prepareDelete(INDEX).get();
        }
        client.admin().indices().prepareCreate(INDEX)
                .setSettings(org.opensearch.common.settings.Settings.builder().put("index.number_of_shards", 1))
                .setMapping("docId", "type=keyword", "description", "type=text", "color", "type=keyword").get();
        BulkRequestBuilder bulk = client.prepareBulk();
        for (String[] doc : DOCS) {
            bulk.add(client.prepareIndex(INDEX).setId(UUID.randomUUID().toString()).setSource(
                    "{\"docId\":\"" + doc[0] + "\",\"description\":\"" + doc[1] + "\",\"color\":\"" + doc[2] + "\"}", XContentType.JSON));
        }
        Assert.assertFalse(bulk.get().hasFailures());
        client.admin().indices().prepareRefresh(INDEX).get();

        StaticIndexPartitions index = new StaticIndexPartitions(INDEX);
        GraphElementConstraint isDoc = new GraphElementConstraint.Impl(__.has("docId", new ExistsP<>()));
        GraphVertexSchema doc = new GraphVertexSchema.Impl("Doc", isDoc, Optional.empty(), Optional.of(index),
                Arrays.asList(new GraphElementPropertySchema.Impl("description", "string"), new GraphElementPropertySchema.Impl("color", "string")),
                Optional.of("docId"));
        GraphElementSchemaProvider schemaProvider = new GraphElementSchemaProvider.Impl(Collections.singletonList(doc), Collections.emptyList());

        configuration = new OpensearchGraphConfiguration();
        configuration.setClusterName(CLUSTER_NAME);
        configuration.setElasticGraphScrollSize(1000);
        configuration.setElasticGraphMaxSearchSize(1000);
        configuration.setElasticGraphDefaultSearchSize(1000);
        configuration.setElasticGraphScrollTime(600000);
        UniGraphConfiguration uniGraphConfiguration = new UniGraphConfiguration();
        uniGraphConfiguration.setBulkMax(1000);
        uniGraphConfiguration.setBulkStart(1000);
        MetricRegistry registry = new MetricRegistry();
        SearchOrderProviderFactory orderProvider = context -> SearchOrderProvider.of(SearchOrderProvider.EMPTY, SearchType.DEFAULT);
        graph = new FuseUniGraph(uniGraphConfiguration, uniGraph -> new ControllerManager() {
            @Override
            public Set<UniQueryController> getControllers() {
                return ImmutableSet.of(
                        new ElementController(new DiscreteElementVertexController(client, configuration, uniGraph, schemaProvider, orderProvider, registry), null));
            }

            @Override
            public void close() {
            }
        }, new DiscreteTraversalTest.NewStandardStrategyProvider());
    }

    private FuseGraphTraversalSource g() {
        return (FuseGraphTraversalSource) graph.traversal();
    }

    /** the engine's start search of Doc with a match on the description (and optionally a color filter) */
    private List<String> top(long k, String color) {
        org.apache.tinkerpop.gremlin.process.traversal.Traversal[] conditions = color == null
                ? new org.apache.tinkerpop.gremlin.process.traversal.Traversal[]{__.start().has(T.label, "Doc"),
                __.start().has("description", Text.match("dragon"))}
                : new org.apache.tinkerpop.gremlin.process.traversal.Traversal[]{__.start().has(T.label, "Doc"),
                __.start().and(__.start().has("description", Text.match("dragon")), __.start().has("color", color))};
        return g().V().has(CONSTRAINT, Constraint.by(__.start().and(conditions)))
                .has(GlobalConstants.HasKeys.SCORE_ORDER, k)
                .toList().stream().map(v -> v.id().toString()).collect(Collectors.toList());
    }

    /** OpenSearch's own answer: the match query, best first (then index and id, as the engine's sort) */
    private List<String> opensearch(int size, String color) {
        org.opensearch.index.query.BoolQueryBuilder query = QueryBuilders.boolQuery().must(QueryBuilders.matchQuery("description", "dragon"));
        if (color != null) query.filter(QueryBuilders.termQuery("color", color));
        List<String> ids = new ArrayList<>();
        for (SearchHit hit : client.prepareSearch(INDEX).setQuery(query).setSize(size).addSort("_score", SortOrder.DESC)
                .addSort("_index", SortOrder.ASC).addSort("_id", SortOrder.ASC).setFetchSource(true).get().getHits().getHits()) {
            ids.add((String) hit.getSourceAsMap().get("docId"));
        }
        return ids;
    }

    @Test
    public void topThreeInOpenSearchOrder() {
        List<String> expected = opensearch(3, null);
        Assert.assertEquals(3, expected.size());
        Assert.assertEquals(expected, top(3, null));
    }

    @Test
    public void everyMatchWhenTheLimitIsLarger() {
        List<String> expected = opensearch(100, null);
        Assert.assertEquals(6, expected.size());
        Assert.assertEquals(expected, top(100, null));
        Assert.assertEquals(expected, top(-1, null));
    }

    @Test
    public void aFilterOnTheSameEntityOnlyFilters() {
        List<String> expected = opensearch(2, "blue");
        Assert.assertEquals(2, expected.size());
        Assert.assertEquals(expected, top(2, "blue"));
    }

    @Test
    public void testALimitAboveTheEnginesCapReturnsTheCapFlaggedOnlyWhenRowsAreLeftOut() {
        // Q73: 6 matches; the cap is opensearch.max_search_size
        try {
            configuration.setProperty(OpensearchGraphConfiguration.ELASTIC_GRAPH_MAX_SEARCH_SIZE, 2);
            Assert.assertEquals(opensearch(2, null), top(4, null));
            BudgetScope scope = new BudgetScope(new TraversalBudget());
            Assert.assertEquals(opensearch(2, null), scope.run(() -> top(4, null)));
            Assert.assertEquals(BudgetBreach.LIMIT_CAP, scope.getFlagged().getBudget());
            Assert.assertEquals(2, scope.getFlagged().getLimit());
            scope = new BudgetScope(new TraversalBudget());
            Assert.assertEquals("no LIMIT asks for the best 10,000", 2, scope.run(() -> top(-1, null)).size());
            Assert.assertNotNull(scope.getFlagged());
            scope = new BudgetScope(new TraversalBudget());
            Assert.assertEquals(2, scope.run(() -> top(2, null)).size());
            Assert.assertNull("the size the query asked for", scope.getFlagged());
            configuration.setProperty(OpensearchGraphConfiguration.ELASTIC_GRAPH_MAX_SEARCH_SIZE, 6);
            scope = new BudgetScope(new TraversalBudget());
            Assert.assertEquals(6, scope.run(() -> top(10, null)).size());
            Assert.assertNull("every match is returned", scope.getFlagged());
        } finally {
            configuration.setProperty(OpensearchGraphConfiguration.ELASTIC_GRAPH_MAX_SEARCH_SIZE, 1000);
        }
    }
}
