package com.yangdb.fuse.unipop.controller.discrete;

import com.codahale.metrics.MetricRegistry;
import com.google.common.collect.ImmutableSet;
import com.yangdb.fuse.model.GlobalConstants;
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
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.SearchType;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.strategyregistrar.StrategyProvider;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;
import org.unipop.structure.UniGraph;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;

/**
 * ROADMAP F51.1 in the loader layout (a {@code type} field, relationship documents with stored end types):
 * {@code BlackDragon}, the dragons with {@code color: BLACK}, against its twin {@code Dragon {color: 'BLACK'}}. The
 * edge schemas are what {@code GraphElementSchemaProviderJsonFactory} generates for the pairs (Person)-[Own]->(Dragon)
 * and (Person)-[Own]->(BlackDragon): the Filter entity's pair is read from the Filter entity only, with the stored
 * type of its end the base's.
 */
public class FilterEntityLoaderLayoutTraversalTest {
    private static final String CLUSTER_NAME = "knowledge";
    private static final String PEOPLE = "f51_people", DRAGONS = "f51_dragons", OWN = "f51_own";
    /** dragon -> color */
    private static final Map<String, String> COLORS = new LinkedHashMap<>();
    /** person -> dragons owned */
    private static final Map<String, List<String>> OWNS = new LinkedHashMap<>();
    private static UniGraph graph;
    private FuseGraphTraversalSource g;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(CLUSTER_NAME);
        Client client = getClient(CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);
        String[] colors = {"BLACK", "RED", "BLACK", "GREEN", "BLACK", "RED"};
        for (int i = 0; i < colors.length; i++) {
            COLORS.put("d" + i, colors[i]);
        }
        OWNS.put("p0", Arrays.asList("d0", "d1"));
        OWNS.put("p1", Arrays.asList("d2", "d3", "d4"));
        OWNS.put("p2", Collections.singletonList("d5"));
        for (String index : Arrays.asList(PEOPLE, DRAGONS, OWN)) {
            if (client.admin().indices().prepareExists(index).get().isExists()) {
                client.admin().indices().prepareDelete(index).get();
            }
        }
        client.admin().indices().prepareCreate(PEOPLE).setMapping("type", "type=keyword").get();
        client.admin().indices().prepareCreate(DRAGONS).setMapping("type", "type=keyword", "color", "type=keyword").get();
        client.admin().indices().prepareCreate(OWN).setMapping("type", "type=keyword", "direction", "type=keyword",
                "entityA.id", "type=keyword", "entityA.type", "type=keyword",
                "entityB.id", "type=keyword", "entityB.type", "type=keyword").get();
        BulkRequestBuilder bulk = client.prepareBulk();
        OWNS.keySet().forEach(p -> bulk.add(client.prepareIndex(PEOPLE).setId(p).setSource("type", "Person", "name", p)));
        COLORS.forEach((d, c) -> bulk.add(client.prepareIndex(DRAGONS).setId(d).setSource("type", "Dragon", "color", c, "name", d)));
        int n = 0;
        for (Map.Entry<String, List<String>> owner : OWNS.entrySet()) {
            for (String d : owner.getValue()) {
                bulk.add(client.prepareIndex(OWN).setId("own" + n + ".out").setSource(relationship("Own", "out", owner.getKey(), "Person", d, "Dragon")));
                bulk.add(client.prepareIndex(OWN).setId("own" + n + ".in").setSource(relationship("Own", "in", d, "Dragon", owner.getKey(), "Person")));
                n++;
            }
        }
        Assert.assertFalse(bulk.get().buildFailureMessage(), bulk.get().hasFailures());
        for (String index : Arrays.asList(PEOPLE, DRAGONS, OWN)) {
            client.admin().indices().prepareRefresh(index).get();
        }

        graph = graph(client, schema(), new DiscreteTraversalTest.NewStandardStrategyProvider());
    }

    /** a graph over the discrete controllers on the embedded node */
    public static UniGraph graph(Client client, GraphElementSchemaProvider schemaProvider, StrategyProvider strategies) throws Exception {
        OpensearchGraphConfiguration configuration = new OpensearchGraphConfiguration();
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
        return new FuseUniGraph(uniGraphConfiguration, uniGraph -> new ControllerManager() {
            @Override
            public Set<UniQueryController> getControllers() {
                return ImmutableSet.of(
                        new ElementController(new DiscreteElementVertexController(client, configuration, uniGraph, schemaProvider, orderProvider, registry), null),
                        new DiscreteVertexController(client, configuration, uniGraph, schemaProvider, orderProvider, registry),
                        new DiscreteVertexFilterController(client, configuration, uniGraph, schemaProvider, orderProvider, registry),
                        new DiscreteElementReduceController(client, configuration, uniGraph, schemaProvider, registry));
            }

            @Override
            public void close() {
            }
        }, strategies);
    }

    /** a relationship document as the loader writes it (one per direction) */
    public static Map<String, Object> relationship(String type, String direction, String a, String aType, String b, String bType) {
        Map<String, Object> entityA = new HashMap<>();
        entityA.put("id", a);
        entityA.put("type", aType);
        Map<String, Object> entityB = new HashMap<>();
        entityB.put("id", b);
        entityB.put("type", bType);
        Map<String, Object> doc = new HashMap<>();
        doc.put("type", type);
        doc.put("direction", direction);
        doc.put("entityA", entityA);
        doc.put("entityB", entityB);
        return doc;
    }

    private static GraphElementSchemaProvider schema() {
        List<GraphElementPropertySchema> dragonProperties = Arrays.asList(
                new GraphElementPropertySchema.Impl("color", "string"), new GraphElementPropertySchema.Impl("name", "string"));
        GraphVertexSchema person = new GraphVertexSchema.Impl("Person", new StaticIndexPartitions(PEOPLE),
                Collections.singletonList(new GraphElementPropertySchema.Impl("name", "string")));
        GraphVertexSchema dragon = new GraphVertexSchema.Impl("Dragon", new StaticIndexPartitions(DRAGONS), dragonProperties);
        GraphVertexSchema blackDragon = new FilterVertexSchema("BlackDragon", "Dragon", QueryBuilders.termQuery("color", "BLACK"),
                new GraphElementConstraint.Impl(__.and(__.has(T.label, "Dragon"),
                        __.has(GlobalConstants.HasKeys.FILTER_QUERY, FilterQueryP.of(QueryBuilders.termQuery("color", "BLACK"))))),
                Optional.empty(), Optional.of(new StaticIndexPartitions(DRAGONS)), dragonProperties, Optional.empty());
        StaticIndexPartitions own = new StaticIndexPartitions(OWN);
        return new GraphElementSchemaProvider.Impl(
                Arrays.asList(person, dragon, blackDragon),
                Arrays.asList(
                        relationshipSchema("Own", end("entityA.id", "Person", null), end("entityB.id", "Dragon", null), Direction.OUT, own),
                        relationshipSchema("Own", end("entityA.id", "Dragon", null), end("entityB.id", "Person", null), Direction.IN, own),
                        // (Person)-[Own]->(BlackDragon) from the BlackDragon side; its documents store Dragon
                        relationshipSchema("Own", end("entityA.id", "BlackDragon", "Dragon"), end("entityB.id", "Person", null), Direction.IN, own)));
    }

    public static GraphEdgeSchema.End end(String idField, String label, String storedType) {
        List<GraphRedundantPropertySchema> redundant = Collections.singletonList(
                new GraphRedundantPropertySchema.Impl("id", idField, "string"));
        return storedType == null ?
                new GraphEdgeSchema.End.Impl(Collections.singletonList(idField), Optional.of(label), redundant) :
                new GraphEdgeSchema.End.Impl(Collections.singletonList(idField), Optional.of(label), redundant,
                        Optional.empty(), Optional.empty(), Optional.of(storedType));
    }

    /** an edge schema as the factory generates it for a loader-layout relationship */
    public static GraphEdgeSchema relationshipSchema(String type, GraphEdgeSchema.End a, GraphEdgeSchema.End b, Direction direction, StaticIndexPartitions index) {
        return new GraphEdgeSchema.Impl(type, new GraphElementConstraint.Impl(__.has(T.label, type)),
                Optional.of(a), Optional.of(b), direction,
                Optional.of(new GraphEdgeSchema.DirectionSchema.Impl("direction", "out", "in")),
                Optional.empty(), Optional.of(index), Collections.emptyList(),
                // as the factory generates them: each schema is read from its endA only
                Collections.singleton(GraphEdgeSchema.Application.endA));
    }

    @Before
    public void before() {
        g = (FuseGraphTraversalSource) graph.traversal();
    }

    private static Set<String> ids(Collection<? extends org.apache.tinkerpop.gremlin.structure.Element> elements) {
        return elements.stream().map(e -> e.id().toString()).collect(Collectors.toSet());
    }

    private static Set<String> labels(Collection<? extends org.apache.tinkerpop.gremlin.structure.Element> elements) {
        return elements.stream().map(org.apache.tinkerpop.gremlin.structure.Element::label).collect(Collectors.toSet());
    }

    private static Set<String> black() {
        return COLORS.entrySet().stream().filter(e -> e.getValue().equals("BLACK")).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private GraphTraversal<Vertex, Vertex> start(Traversal constraint) {
        return g.V().has(CONSTRAINT, Constraint.by(constraint));
    }

    private static GraphTraversal<Vertex, Vertex> check(GraphTraversal<Vertex, Vertex> traversal, Traversal constraint) {
        return traversal.outE(GlobalConstants.Labels.PROMISE_FILTER).has(CONSTRAINT, Constraint.by(constraint)).otherV();
    }

    @Test
    public void testTheStartScanIsTheBlackDragonsAndTheBaseIsUnchanged() {
        List<Vertex> found = start(__.has(T.label, "BlackDragon")).toList();
        Assert.assertEquals(black(), ids(found));
        Assert.assertEquals(Collections.singleton("BlackDragon"), labels(found));
        Assert.assertEquals(black(), ids(start(__.and(__.has(T.label, "Dragon"), __.has("color", "BLACK"))).toList()));
        List<Vertex> dragons = start(__.has(T.label, "Dragon")).toList();
        Assert.assertEquals(COLORS.keySet(), ids(dragons));
        Assert.assertEquals(Collections.singleton("Dragon"), labels(dragons));
        Assert.assertEquals(black().size(), (long) start(__.has(T.label, "BlackDragon")).count().next());
    }

    @Test
    public void testPersonOwnsBlackDragonIsCheckedAtTheFarEnd() {
        // (p:Person)-[:Own]->(d:BlackDragon)
        List<Vertex> found = check(start(__.has(T.label, "Person")).out("Own"), __.has(T.label, "BlackDragon")).toList();
        Assert.assertEquals(black(), ids(found));
        Assert.assertEquals(Collections.singleton("BlackDragon"), labels(found));
        Assert.assertEquals(black(), ids(check(start(__.has(T.label, "Person")).out("Own"),
                __.and(__.has(T.label, "Dragon"), __.has("color", "BLACK"))).toList()));
        // checked with another label beside it, the Filter entity's query still applies
        List<Vertex> mixed = check(start(__.has(T.label, "Person")).out("Own"),
                __.has(T.label, org.apache.tinkerpop.gremlin.process.traversal.P.within("BlackDragon", "Person"))).toList();
        Assert.assertEquals(black(), ids(mixed));
        Assert.assertEquals(Collections.singleton("BlackDragon"), labels(mixed));
        // (p:Person)-[:Own]->(d:Dragon) still returns every owned dragon, once
        List<Vertex> dragons = check(start(__.has(T.label, "Person")).out("Own"), __.has(T.label, "Dragon")).toList();
        Assert.assertEquals(COLORS.keySet(), ids(dragons));
        Assert.assertEquals(COLORS.size(), dragons.size());
    }

    @Test
    public void testAnUntypedFarEndIsTheBase() {
        // (p:Person)-[:Own]->(n): each owned dragon once, as a Dragon
        List<Vertex> owned = start(__.has(T.label, "Person")).out("Own").toList();
        Assert.assertEquals(COLORS.size(), owned.size());
        Assert.assertEquals(Collections.singleton("Dragon"), labels(owned));
    }

    @Test
    public void testBlackDragonOwnedByPersonReadsTheStoredBaseType() {
        // (d:BlackDragon)<-[:Own]-(p:Person): the relationship documents store entityA.type = Dragon
        Set<String> owners = OWNS.entrySet().stream().filter(e -> e.getValue().stream().anyMatch(black()::contains))
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        List<Vertex> found = start(__.has(T.label, "BlackDragon")).in("Own").toList();
        Assert.assertEquals(owners, ids(found));
        Assert.assertEquals(Collections.singleton("Person"), labels(found));
        Assert.assertEquals(black().size(), found.size());
        Assert.assertEquals(owners, ids(start(__.and(__.has(T.label, "Dragon"), __.has("color", "BLACK"))).in("Own").toList()));
    }
}
