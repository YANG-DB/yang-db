package com.yangdb.fuse.unipop.controller.discrete;

import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.test.framework.index.GlobalElasticEmbeddedNode;
import com.yangdb.fuse.unipop.process.traversal.strategy.FuseStandardStrategyProvider;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.Traverser;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.transport.client.Client;
import org.opensearch.transport.client.FilterClient;
import org.unipop.structure.UniGraph;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.unipop.controller.discrete.FilterEntityLoaderLayoutTraversalTest.*;

/**
 * F2.2 spike (docs/revival/F2_2_VARIABLE_PATHS.md, option B): the bounded {@code repeat()} the GTA will build for a
 * variable-length step, run on the discrete controllers with the production strategies, in the loader layout. Six
 * dragons; each fires on the next two (mod 6) and freezes the one opposite, so a Fire hop from one dragon reaches 2,
 * then 4, then 8 paths, and a Fire constraint that leaked would show the Freeze relationships.
 */
public class VariableLengthRepeatTraversalTest {
    private static final String DRAGONS = "f22_dragons", RELATIONS = "f22_relations";
    private static final int SIZE = 6;
    /** the hop's label (RelationOpTranslationStrategy's {@code prevTag-->nextTag}) and the label of its far end */
    private static final String REL = "A-->B", NODE = "A-->B_n";
    private static SearchCountingClient client;
    private static UniGraph graph;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance("knowledge");
        Client node = ElasticEmbeddedNode.getClient("knowledge", ElasticEmbeddedNode.TRANSPORT_PORT);
        for (String index : Arrays.asList(DRAGONS, RELATIONS)) {
            if (node.admin().indices().prepareExists(index).get().isExists()) {
                node.admin().indices().prepareDelete(index).get();
            }
        }
        node.admin().indices().prepareCreate(DRAGONS).setMapping("type", "type=keyword").get();
        node.admin().indices().prepareCreate(RELATIONS).setMapping("type", "type=keyword", "direction", "type=keyword",
                "entityA.id", "type=keyword", "entityA.type", "type=keyword",
                "entityB.id", "type=keyword", "entityB.type", "type=keyword").get();
        BulkRequestBuilder bulk = node.prepareBulk();
        for (int i = 0; i < SIZE; i++) {
            bulk.add(node.prepareIndex(DRAGONS).setId("d" + i).setSource("type", "Dragon", "name", "d" + i));
            relationship(node, bulk, "Fire", i, (i + 1) % SIZE);
            relationship(node, bulk, "Fire", i, (i + 2) % SIZE);
            relationship(node, bulk, "Freeze", i, (i + 3) % SIZE);
        }
        Assert.assertFalse(bulk.get().buildFailureMessage(), bulk.get().hasFailures());
        node.admin().indices().prepareRefresh(DRAGONS, RELATIONS).get();

        client = new SearchCountingClient(node);
        StaticIndexPartitions relations = new StaticIndexPartitions(RELATIONS);
        GraphElementSchemaProvider schemaProvider = new GraphElementSchemaProvider.Impl(
                Collections.singletonList(new GraphVertexSchema.Impl("Dragon", new StaticIndexPartitions(DRAGONS),
                        Collections.singletonList(new GraphElementPropertySchema.Impl("name", "string")))),
                Arrays.asList(
                        relationshipSchema("Fire", end("entityA.id", "Dragon", null), end("entityB.id", "Dragon", null), Direction.OUT, relations),
                        relationshipSchema("Fire", end("entityA.id", "Dragon", null), end("entityB.id", "Dragon", null), Direction.IN, relations),
                        relationshipSchema("Freeze", end("entityA.id", "Dragon", null), end("entityB.id", "Dragon", null), Direction.OUT, relations),
                        relationshipSchema("Freeze", end("entityA.id", "Dragon", null), end("entityB.id", "Dragon", null), Direction.IN, relations)));
        graph = graph(client, schemaProvider, new FuseStandardStrategyProvider());
    }

    /** one relationship, stored once per direction as the loader does: {@code <id>.out} and {@code <id>.in} */
    private static void relationship(Client node, BulkRequestBuilder bulk, String type, int from, int to) {
        String id = type + from + "_" + to;
        bulk.add(node.prepareIndex(RELATIONS).setId(id + ".out").setSource(
                FilterEntityLoaderLayoutTraversalTest.relationship(type, "out", "d" + from, "Dragon", "d" + to, "Dragon")));
        bulk.add(node.prepareIndex(RELATIONS).setId(id + ".in").setSource(
                FilterEntityLoaderLayoutTraversalTest.relationship(type, "in", "d" + to, "Dragon", "d" + from, "Dragon")));
    }

    @Before
    public void before() {
        client.actions.clear();
    }

    /**
     * {@code (a:Dragon {ids})-[:Fire*n..m]->(b)} as the GTA will build it: repeat the one-hop body of
     * RelationOpTranslationStrategy (the hop labelled, then its type constraint) and the far end, labelled; with
     * {@code typeCheck}, the far end's type check (a promise-filter step) too; emit from level n, stop at level m
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static GraphTraversal<Vertex, Path> fire(String direction, int n, int m, boolean typeCheck, String... ids) {
        GraphTraversal hop = "both".equals(direction) ? __.bothE() : __.outE();
        hop.as(REL).has(CONSTRAINT, Constraint.by(__.start().has(T.label, P.eq("Fire")))).otherV();
        if (typeCheck) {
            hop.outE(GlobalConstants.Labels.PROMISE_FILTER)
                    .has(CONSTRAINT, Constraint.by(__.start().has(T.label, P.eq("Dragon")))).otherV();
        }
        hop.as(NODE);
        Predicate<Traverser<Vertex>> fromLevel = t -> t.loops() >= n;
        return graph.traversal().V().as("A")
                .has(CONSTRAINT, Constraint.by(__.and(__.has(T.id, P.within((Object[]) ids)), __.has(T.label, "Dragon"))))
                .repeat(hop).emit(fromLevel).times(m)
                .path();
    }

    private static String[] all() {
        String[] ids = new String[SIZE];
        for (int i = 0; i < SIZE; i++) {
            ids[i] = "d" + i;
        }
        return ids;
    }

    private static List<Edge> edges(Path path) {
        return path.objects().stream().filter(o -> o instanceof Edge).map(o -> (Edge) o).collect(Collectors.toList());
    }

    @Test
    public void testFireConstraintIsFoldedIntoTheHopSearchAtEveryLevel() {
        List<Path> paths = fire("out", 1, 3, false, "d0").toList();
        // 2 + 4 + 8 paths; a Freeze relationship (a constraint left out of the search) would add one at each dragon
        Assert.assertEquals(14, paths.size());
        Assert.assertTrue(paths.stream().flatMap(p -> edges(p).stream()).allMatch(e -> e.label().equals("Fire")));
        List<SearchRequest> hops = client.searches().subList(1, client.searches().size());
        Assert.assertEquals(3, hops.size());
        for (SearchRequest hop : hops) {
            String query = hop.source().query().toString();
            Assert.assertTrue(query, query.contains("\"Fire\"") && !query.contains("Freeze"));
        }
    }

    @Test
    public void testOneSearchPerLevelWhateverTheNumberOfTraversers() {
        Assert.assertEquals(14, fire("out", 1, 3, false, "d0").toList().size());
        // the start, then one hop search per level, for 1, 2 and 4 traversers (1, 2 and 3 distinct dragons)
        Assert.assertEquals(4, client.searches().size());

        client.actions.clear();
        // six starts: 12, 24 and 48 traversers, still one search per level
        Assert.assertEquals(12 + 24 + 48, fire("out", 1, 3, false, all()).toList().size());
        Assert.assertEquals(4, client.searches().size());

        client.actions.clear();
        // the far end's type check in the body: one promise-filter search more per level
        Assert.assertEquals(12 + 24 + 48, fire("out", 1, 3, true, all()).toList().size());
        Assert.assertEquals(1 + 2 * 3, client.searches().size());
    }

    @Test
    public void testEachLevelKeepsItsRelationshipAndNodeInOrder() {
        List<Path> paths = fire("out", 2, 3, false, "d0").toList();
        Assert.assertEquals(4 + 8, paths.size());
        for (Path path : paths) {
            int levels = edges(path).size();
            List<Set<String>> labels = path.labels();
            Assert.assertEquals(labels.toString(), 1 + 2 * levels, labels.size());
            Assert.assertEquals(Collections.singleton("A"), labels.get(0));
            for (int level = 1; level <= levels; level++) {
                // the same labels at every level: the position in the path is the level (read path.labels() by
                // index, as the discrete cursors do; Path.get(Pop.all, label) gives one element here, not every level)
                Assert.assertEquals(labels.toString(), Collections.singleton(REL), labels.get(2 * level - 1));
                Assert.assertEquals(labels.toString(), Collections.singleton(NODE), labels.get(2 * level));
                Edge edge = (Edge) path.objects().get(2 * level - 1);
                Assert.assertEquals(((Vertex) path.objects().get(2 * level - 2)).id(), edge.outVertex().id());
                Assert.assertEquals(((Vertex) path.objects().get(2 * level)).id(), edge.inVertex().id());
            }
        }
    }

    @Test
    public void testBothDocumentsOfAnUndirectedRelationshipHaveOneId() {
        List<Path> paths = fire("both", 2, 2, false, "d0").toList();
        // d0 has 4 Fire relationships (to d1 and d2, from d4 and d5), and each of those dragons has 4: 16 paths
        Assert.assertEquals(16, paths.size());
        List<Path> back = paths.stream().filter(p -> edges(p).get(0).id().equals(edges(p).get(1).id()))
                .collect(Collectors.toList());
        // the walk back over the relationship it came by, read from the other end's document: the same id, so
        // relationship uniqueness (DistinctMatches.usesEachRelationshipOnce: type and id) drops these 4
        Assert.assertEquals(4, back.size());
        for (Path path : back) {
            Assert.assertEquals("d0", ((Vertex) path.objects().get(4)).id());
            Assert.assertTrue(edges(path).get(0).id().toString(), edges(path).get(0).id().toString().matches("Fire:Fire\\d_\\d"));
        }
    }

    @Test
    public void testBudgetCountsEveryLevel() {
        // nodes: the start, then the relationships read at each level from 1, 2 and 3 distinct dragons: 1 + 2 + 4 + 6;
        // the frontier adds up over the levels of the one hop: 1 + 2 + 3
        Assert.assertEquals(14, new BudgetScope(new TraversalBudget(13L, 6L, null, null, null))
                .run(() -> fire("out", 1, 3, false, "d0").toList()).size());
        BudgetBreach nodes = breach(new TraversalBudget(12L, null, null, null, null));
        Assert.assertEquals(TraversalBudget.MAX_NODES, nodes.getBudget());
        Assert.assertEquals(REL, nodes.getHop());
        BudgetBreach frontier = breach(new TraversalBudget(null, 5L, null, null, null));
        Assert.assertEquals(TraversalBudget.MAX_FRONTIER, frontier.getBudget());
        Assert.assertEquals(REL, frontier.getHop());
    }

    private static BudgetBreach breach(TraversalBudget budget) {
        try {
            new BudgetScope(budget).run(() -> fire("out", 1, 3, false, "d0").toList());
        } catch (BudgetExceededException e) {
            return e.getBreach();
        }
        Assert.fail("expected the budget to be exceeded");
        return null;
    }

    /** keeps what the controllers send (fuse-dv-core's ProfilingClient counts the same, one layer up) */
    static final class SearchCountingClient extends FilterClient {
        final List<ActionRequest> actions = new ArrayList<>();

        SearchCountingClient(Client in) {
            super(in);
        }

        @Override
        protected <Request extends ActionRequest, Response extends ActionResponse> void doExecute(
                ActionType<Response> action, Request request, ActionListener<Response> listener) {
            actions.add(request);
            super.doExecute(action, request, listener);
        }

        List<SearchRequest> searches() {
            return actions.stream().filter(r -> r instanceof SearchRequest).map(r -> (SearchRequest) r)
                    .collect(Collectors.toList());
        }
    }
}
