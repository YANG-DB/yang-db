package com.yangdb.fuse.unipop.controller.discrete.converter;

import com.yangdb.fuse.unipop.controller.common.converter.DataItem;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteElementControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteVertexControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteVertexFilterControllerContext;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.*;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.structure.ElementType;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;
import org.opensearch.action.OriginalIndices;
import org.opensearch.core.common.bytes.BytesArray;
import org.opensearch.core.index.shard.ShardId;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;
import org.opensearch.search.SearchShardTarget;
import org.unipop.process.Profiler;
import org.unipop.process.predicate.ExistsP;
import org.unipop.query.StepDescriptor;
import org.unipop.structure.UniGraph;

import java.util.*;
import java.util.function.Function;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Characterization of how a stored document gets its type: the label of a vertex read from a search hit
 * ({@link VertexSchemaLabels}, {@link DiscreteVertexConverter}) and the pair of a relationship read from an edge
 * document ({@link DiscreteEdgeConverter}). Written before F51.1 changed them.
 */
public class VertexLabelResolutionTest {
    static final String FLIGHTS = "flights";

    /** an event index: no type field, the vertex is matched by its id field */
    static GraphVertexSchema flight() {
        return new GraphVertexSchema.Impl("Flight",
                new GraphElementConstraint.Impl(__.has("FlightNum", new ExistsP<>())),
                Optional.empty(), Optional.of(new StaticIndexPartitions(FLIGHTS)), Collections.emptyList(),
                Optional.of("FlightNum"));
    }

    private static final Function<String, Set<String>> NO_ALIAS = name -> Collections.emptySet();

    /** an existing index mapped as an Event entity */
    static GraphVertexSchema event(String type, String index) {
        return new GraphVertexSchema.Impl(type, new GraphElementConstraint.Impl(__.has("key", new ExistsP<>())),
                Optional.empty(), Optional.of(new StaticIndexPartitions(index)), Collections.emptyList(), Optional.of("key"));
    }

    /** the loader layout: a type field, one schema per index */
    static GraphVertexSchema loader(String type, String index) {
        return new GraphVertexSchema.Impl(type, new StaticIndexPartitions(index), Collections.emptyList());
    }

    static SearchHit hit(String id, String index, String json) {
        SearchHit hit = new SearchHit(0, id, null, null);
        hit.sourceRef(new BytesArray(json));
        hit.shard(new SearchShardTarget("node", new ShardId(index, "uuid", 0), null, OriginalIndices.NONE));
        return hit;
    }

    static StepDescriptor noStep() {
        StepDescriptor step = mock(StepDescriptor.class);
        when(step.getDescription()).thenReturn(Optional.empty());
        return step;
    }

    static DiscreteElementControllerContext vertexSearch(GraphElementSchemaProvider schema, String... labels) {
        Optional<TraversalConstraint> constraint = labels.length == 0 ? Optional.empty() :
                Optional.of(Constraint.by(labels.length == 1 ? __.has(T.label, labels[0])
                        : __.has(T.label, org.apache.tinkerpop.gremlin.process.traversal.P.within(labels))));
        return new DiscreteElementControllerContext(mock(UniGraph.class), noStep(), ElementType.vertex, schema,
                constraint, Collections.emptyList(), 100);
    }

    @Test
    public void testLabelFromTheTypeFieldInTheLoaderLayout() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Dragon", "dragons"), loader("Horse", "horses")), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, NO_ALIAS);
        Assert.assertEquals("Dragon", labels.schemaOf("Dragon", "anything").get().getLabel());
        Assert.assertEquals("Horse", labels.schemaOf("Horse", null).get().getLabel());
    }

    @Test
    public void testLabelFromTheIndexWhenTheDocumentHasNoTypeField() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), loader("Dragon", "dragons")), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, NO_ALIAS);
        Assert.assertEquals("Flight", labels.schemaOf(null, FLIGHTS).get().getLabel());
        Assert.assertFalse(labels.schemaOf(null, "unknown").isPresent());
    }

    /** KNOWN_ISSUES Q129: a hit names its concrete index, the mapping an alias or a pattern */
    @Test
    public void testAnIndexMappedByAnAliasIsResolvedForAnUntypedSearch() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), loader("Dragon", "dragons")), Collections.emptyList());
        List<String> asked = new ArrayList<>();
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, name -> {
            asked.add(name);
            return Collections.singleton(name + "-000002");
        });
        Set<String> both = new HashSet<>(Arrays.asList("Flight", "Dragon"));
        Assert.assertEquals("Flight", labels.schemaOf(null, FLIGHTS + "-000002", both).get().getLabel());
        Assert.assertEquals("Flight", labels.schemaOf(null, FLIGHTS + "-000002", Collections.emptySet()).get().getLabel());
        Assert.assertEquals("one question per name, and none about the loader's", Collections.singletonList(FLIGHTS), asked);
        Assert.assertFalse(labels.schemaOf(null, FLIGHTS + "-000001", both).isPresent());
        Assert.assertEquals("not asked again for another index", Collections.singletonList(FLIGHTS), asked);
    }

    @Test
    public void testAnIndexMappedByItsNameOrFoundByTypeAsksNothingOfTheCluster() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), loader("Dragon", "dragons")), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, name -> {
            throw new AssertionError("asked for " + name);
        });
        Assert.assertEquals("Flight", labels.schemaOf(null, FLIGHTS).get().getLabel());
        Assert.assertEquals("Dragon", labels.schemaOf("Dragon", "dragons-000002").get().getLabel());
        Assert.assertEquals("Flight", labels.schemaOf(null, FLIGHTS + "-000002", Collections.singleton("Flight")).get().getLabel());
    }

    @Test
    public void testAnIndexMappedByAPatternIsResolvedForAnUntypedSearch() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(event("Span", "spans-*"), event("Log", "logs-*")), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, NO_ALIAS);
        Assert.assertEquals("Span", labels.schemaOf(null, "spans-2026").get().getLabel());
        Assert.assertEquals("Log", labels.schemaOf(null, "logs-2026").get().getLabel());
        Assert.assertFalse(labels.schemaOf(null, "metrics-2026").isPresent());
    }

    @Test
    public void testAnIndexTwoTypesNameIsNotGuessedThroughTheCluster() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(event("Span", "spans"), loader("Dragon", "spans")), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, Collections::singleton);
        Assert.assertFalse(labels.schemaOf(null, "spans").isPresent());
    }

    @Test
    public void testAnIndexTwoTypesCoverIsNotGuessed() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(event("Span", "spans-*"), event("Error", "errors")), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, name -> Collections.singleton("spans-2026"));
        Assert.assertFalse(labels.schemaOf(null, "spans-2026").isPresent());
    }

    @Test
    public void testAnIndexWithTwoSchemasCannotBeResolvedByIndex() {
        GraphVertexSchema other = new GraphVertexSchema.Impl("Delay",
                new GraphElementConstraint.Impl(__.has("FlightDelayMin", new ExistsP<>())),
                Optional.empty(), Optional.of(new StaticIndexPartitions(FLIGHTS)), Collections.emptyList());
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), other), Collections.emptyList());
        Assert.assertFalse(new VertexSchemaLabels(schema, NO_ALIAS).schemaOf(null, FLIGHTS).isPresent());
    }

    @Test
    public void testConverterReadsTheIdFieldAndTheIndexLabel() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Collections.singletonList(flight()), Collections.emptyList());
        DiscreteVertexConverter<Vertex> converter = new DiscreteVertexConverter<>(vertexSearch(schema, "Flight"), Profiler.Noop.instance, NO_ALIAS);
        Vertex vertex = converter.convert(hit("doc1", FLIGHTS, "{\"FlightNum\":\"F1\",\"Cancelled\":true}")).iterator().next();
        Assert.assertEquals("Flight", vertex.label());
        Assert.assertEquals("F1", vertex.id());
    }

    @Test
    public void testConverterReadsTheTypeField() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Dragon", "dragons"), loader("Horse", "dragons")), Collections.emptyList());
        DiscreteVertexConverter<Vertex> converter = new DiscreteVertexConverter<>(vertexSearch(schema), Profiler.Noop.instance, NO_ALIAS);
        Vertex vertex = converter.convert(hit("d1", "dragons", "{\"type\":\"Horse\",\"name\":\"h\"}")).iterator().next();
        Assert.assertEquals("Horse", vertex.label());
        Assert.assertEquals("d1", vertex.id());
    }

    // ---------------------------------------------------------------- relationships: the stored end types pick the pair

    /** (Person)-[Own]->(type), the loader layout's edge documents, from the Person side */
    static GraphEdgeSchema own(String type) {
        return new GraphEdgeSchema.Impl("Own",
                new GraphElementConstraint.Impl(__.has(T.label, "Own")),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("entityA.id"), Optional.of("Person"))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("entityB.id"), Optional.of(type))),
                Direction.OUT,
                Optional.of(new GraphEdgeSchema.DirectionSchema.Impl("direction", "out", "in")),
                Optional.empty(),
                Optional.of(new StaticIndexPartitions("own")),
                Collections.emptyList());
    }

    static DataItem ownDocument(String id, String person, String target, String targetType) {
        Map<String, Object> entityA = new HashMap<>();
        entityA.put("id", person);
        entityA.put("type", "Person");
        Map<String, Object> entityB = new HashMap<>();
        entityB.put("id", target);
        entityB.put("type", targetType);
        Map<String, Object> properties = new HashMap<>();
        properties.put("entityA", entityA);
        properties.put("entityB", entityB);
        properties.put("direction", "out");
        return new DataItem() {
            @Override
            public Object id() {
                return id;
            }

            @Override
            public Map<String, Object> properties() {
                return properties;
            }
        };
    }

    static List<Edge> convertOwn(GraphElementSchemaProvider schema, DataItem document) {
        UniGraph graph = mock(UniGraph.class);
        Vertex person = new DiscreteVertex("p1", "Person", graph, Collections.emptyMap());
        DiscreteVertexControllerContext context = new DiscreteVertexControllerContext(graph, noStep(), schema,
                Optional.of(Constraint.by(__.has(T.label, "Own"))), Collections.emptyList(), 100, Direction.OUT,
                Collections.singletonList(person));
        List<Edge> edges = new ArrayList<>();
        new DiscreteEdgeConverter<Edge>(context, Profiler.Noop.instance).convert(document).forEach(edges::add);
        return edges;
    }

    @Test
    public void testEdgeConverterPicksThePairOfTheStoredType() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Person", "people"), loader("Dragon", "dragons"), loader("Horse", "horses")),
                Arrays.asList(own("Dragon"), own("Horse")));
        List<Edge> edges = convertOwn(schema, ownDocument("own1.out", "p1", "h7", "Horse"));
        Assert.assertEquals(1, edges.size());
        Assert.assertEquals("Horse", edges.get(0).inVertex().label());
        Assert.assertEquals("h7", edges.get(0).inVertex().id());
    }

    @Test
    public void testEdgeConverterSkipsADocumentOfAnotherPair() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Person", "people"), loader("Dragon", "dragons")),
                Collections.singletonList(own("Dragon")));
        Assert.assertTrue(convertOwn(schema, ownDocument("own2.out", "p1", "h7", "Horse")).isEmpty());
    }

    /** the dragon of an Own document read with name, color and tags declared as copies on its side */
    static List<Edge> convertOwnWithCopies(DataItem document) {
        GraphEdgeSchema.End dragon = new GraphEdgeSchema.End.Impl(Collections.singletonList("entityB.id"), Optional.of("Dragon"),
                Arrays.asList(new GraphRedundantPropertySchema.Impl("id", "entityB.id", "string"),
                        new GraphRedundantPropertySchema.Impl("name", "entityB.name", "string"),
                        new GraphRedundantPropertySchema.Impl("color", "entityB.color", "string"),
                        new GraphRedundantPropertySchema.Impl("tags", "dragonTags", "string")));
        GraphEdgeSchema own = new GraphEdgeSchema.Impl("Own", new GraphElementConstraint.Impl(__.has(T.label, "Own")),
                own("Dragon").getEndA(), Optional.of(dragon), Direction.OUT, own("Dragon").getDirectionSchema(),
                Optional.empty(), Optional.of(new StaticIndexPartitions("own")), Collections.emptyList());
        return convertOwn(new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Person", "people"), loader("Dragon", "dragons")), Collections.singletonList(own)), document);
    }

    @Test
    public void testTheFarNodeGetsThePropertiesItsRelationshipDocumentHolds() {
        DataItem document = ownDocument("own3.out", "p1", "d1", "Dragon");
        ((Map<String, Object>) document.properties().get("entityB")).put("name", "Vermithrax");
        document.properties().put("dragonTags", Collections.singletonList("old"));

        Vertex far = convertOwnWithCopies(document).get(0).inVertex();
        Assert.assertEquals("Vermithrax", far.value("name"));
        Assert.assertEquals("a flat field is returned as stored", Collections.singletonList("old"), far.value("tags"));
        // color is not in the document, and the id is the node's id only
        Assert.assertEquals(new HashSet<>(Arrays.asList("name", "tags")), far.keys());
    }

    @Test
    public void testTheTargetsOfOneDocumentDoNotGetEachOthersProperties() {
        DataItem document = ownDocument("own4.out", "p1", "d1", "Dragon");
        List<Map<String, Object>> dragons = new ArrayList<>();
        for (String id : Arrays.asList("d1", "d2")) {
            Map<String, Object> dragon = new HashMap<>();
            dragon.put("id", id);
            dragon.put("type", "Dragon");
            dragon.put("name", "name of " + id);
            dragons.add(dragon);
        }
        document.properties().put("entityB", dragons);

        List<Edge> edges = convertOwnWithCopies(document);
        Assert.assertEquals(2, edges.size());
        edges.forEach(edge -> Assert.assertTrue(edge.inVertex().keys().isEmpty()));
    }

    // ---------------------------------------------------------------- F51.1: a Filter entity over the same documents

    static GraphVertexSchema cancelled() {
        return new FilterVertexSchema("CancelledFlight", "Flight", QueryBuilders.termQuery("Cancelled", true),
                new GraphElementConstraint.Impl(__.and(__.has("FlightNum", new ExistsP<>()),
                        __.has(GlobalConstants.HasKeys.FILTER_QUERY, FilterQueryP.of(QueryBuilders.termQuery("Cancelled", true))))),
                Optional.empty(), Optional.of(new StaticIndexPartitions(FLIGHTS)), Collections.emptyList(),
                Optional.of("FlightNum"));
    }

    static GraphVertexSchema blackDragon() {
        return new FilterVertexSchema("BlackDragon", "Dragon", QueryBuilders.termQuery("color", "BLACK"),
                new GraphElementConstraint.Impl(__.and(__.has(T.label, "Dragon"),
                        __.has(GlobalConstants.HasKeys.FILTER_QUERY, FilterQueryP.of(QueryBuilders.termQuery("color", "BLACK"))))),
                Optional.empty(), Optional.of(new StaticIndexPartitions("dragons")), Collections.emptyList(), Optional.empty());
    }

    static String label(GraphElementSchemaProvider schema, SearchHit hit, String... searched) {
        return new DiscreteVertexConverter<Vertex>(vertexSearch(schema, searched), Profiler.Noop.instance, NO_ALIAS)
                .convert(hit).iterator().next().label();
    }

    @Test
    public void testAFilterEntityOnAnEventIndexDoesNotBreakItsBase() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), cancelled()), Collections.emptyList());
        SearchHit hit = hit("doc1", FLIGHTS, "{\"FlightNum\":\"F1\",\"Cancelled\":true}");
        Assert.assertEquals("Flight", label(schema, hit, "Flight"));
        Assert.assertEquals("CancelledFlight", label(schema, hit, "CancelledFlight"));
        // an untyped search, or one for both: a document is its base's
        Assert.assertEquals("Flight", label(schema, hit));
        Assert.assertEquals("Flight", label(schema, hit, "Flight", "CancelledFlight"));
        Assert.assertEquals("CancelledFlight", label(schema, hit, "CancelledFlight", "Dragon"));
        Assert.assertEquals("Flight", new VertexSchemaLabels(schema, NO_ALIAS).schemaOf(null, FLIGHTS).get().getLabel());
    }

    @Test
    public void testAFilterEntityInTheLoaderLayoutDoesNotRelabelItsBase() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Dragon", "dragons"), blackDragon()), Collections.emptyList());
        SearchHit hit = hit("d1", "dragons", "{\"type\":\"Dragon\",\"color\":\"BLACK\"}");
        Assert.assertEquals("Dragon", label(schema, hit, "Dragon"));
        Assert.assertEquals("BlackDragon", label(schema, hit, "BlackDragon"));
        Assert.assertEquals("Dragon", label(schema, hit));
        Assert.assertEquals("Dragon", new VertexSchemaLabels(schema, NO_ALIAS).schemaOf("Dragon", "dragons").get().getLabel());
    }

    /** a document of another type, found by a search for one label, keeps the type it stores */
    @Test
    public void testADocumentOfAnotherTypeKeepsItsStoredType() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Dragon", "shared"), loader("Horse", "shared"), blackDragon()), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, NO_ALIAS);
        Set<String> dragon = Collections.singleton("Dragon");
        Assert.assertEquals("Horse", labels.schemaOf("Horse", "shared", dragon).get().getLabel());
        Assert.assertEquals("Horse", labels.schemaOf("Horse", "shared", Collections.singleton("BlackDragon")).get().getLabel());
        Assert.assertEquals("Dragon", labels.schemaOf("Dragon", "shared", dragon).get().getLabel());
        Assert.assertEquals("BlackDragon", labels.schemaOf("Dragon", "shared", Collections.singleton("BlackDragon")).get().getLabel());
    }

    /** (n:BlackDragon|Horse): a dragon the search returned for it is the Filter entity; a horse stays a horse */
    @Test
    public void testAFilterEntityCheckedWithAnotherLabelIsStillTheFilterEntity() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Dragon", "dragons"), loader("Horse", "horses"), blackDragon()), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema, NO_ALIAS);
        Set<String> searched = new HashSet<>(Arrays.asList("BlackDragon", "Horse"));
        Assert.assertEquals("BlackDragon", labels.schemaOf("Dragon", "dragons", searched).get().getLabel());
        Assert.assertEquals("Horse", labels.schemaOf("Horse", "horses", searched).get().getLabel());
    }

    /** two Filter entities of one base in one node: which query a document matched is unknown, so it is refused */
    @Test
    public void testTwoFilterEntitiesOfOneBaseInOneNodeAreRefusedNotGuessed() {
        GraphVertexSchema redDragon = new FilterVertexSchema("RedDragon", "Dragon", QueryBuilders.termQuery("color", "RED"),
                new GraphElementConstraint.Impl(__.and(__.has(T.label, "Dragon"),
                        __.has(GlobalConstants.HasKeys.FILTER_QUERY, FilterQueryP.of(QueryBuilders.termQuery("color", "RED"))))),
                Optional.empty(), Optional.of(new StaticIndexPartitions("dragons")), Collections.emptyList(), Optional.empty());
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Dragon", "dragons"), blackDragon(), redDragon), Collections.emptyList());
        try {
            new VertexSchemaLabels(schema, NO_ALIAS).schemaOf("Dragon", "dragons", new HashSet<>(Arrays.asList("BlackDragon", "RedDragon")));
            Assert.fail("a document was labelled with one of two Filter entities without knowing which it matched");
        } catch (IllegalArgumentException expected) {
            Assert.assertTrue(expected.getMessage(), expected.getMessage().contains("query each of them separately"));
        }
    }

    @Test
    public void testTheFarEndCheckTurnsTheBasesVertexIntoTheFilterEntitys() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), cancelled()), Collections.emptyList());
        UniGraph graph = mock(UniGraph.class);
        Vertex reached = new DiscreteVertex("F1", "Flight", graph, Collections.emptyMap());
        DiscreteVertexFilterControllerContext context = new DiscreteVertexFilterControllerContext(graph, noStep(),
                Collections.singletonList(reached), Optional.of(Constraint.by(__.has(T.label, "CancelledFlight"))),
                Collections.emptyList(), schema, 100);
        List<Edge> edges = new ArrayList<>();
        new DiscreteVertexFilterConverter(context, Profiler.Noop.instance, NO_ALIAS)
                .convert(hit("doc1", FLIGHTS, "{\"FlightNum\":\"F1\",\"Cancelled\":true}")).forEach(edges::add);
        Assert.assertEquals(1, edges.size());
        // leaves the traverser's vertex (keyed by type and id), arrives at the Filter entity's
        Assert.assertSame(reached, edges.get(0).outVertex());
        Assert.assertEquals("CancelledFlight", edges.get(0).inVertex().label());
        Assert.assertEquals("CancelledFlight", ((org.unipop.structure.UniEdge) edges.get(0)).otherVertex().label());
        Assert.assertEquals("F1", edges.get(0).inVertex().id());
    }

    @Test
    public void testTheFarEndCheckOfTheBaseIsUnchanged() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), cancelled()), Collections.emptyList());
        UniGraph graph = mock(UniGraph.class);
        Vertex reached = new DiscreteVertex("F1", "Flight", graph, Collections.emptyMap());
        DiscreteVertexFilterControllerContext context = new DiscreteVertexFilterControllerContext(graph, noStep(),
                Collections.singletonList(reached), Optional.of(Constraint.by(__.has(T.label, "Flight"))),
                Collections.emptyList(), schema, 100);
        List<Edge> edges = new ArrayList<>();
        new DiscreteVertexFilterConverter(context, Profiler.Noop.instance, NO_ALIAS)
                .convert(hit("doc1", FLIGHTS, "{\"FlightNum\":\"F1\"}")).forEach(edges::add);
        Assert.assertEquals("Flight", edges.get(0).outVertex().label());
        Assert.assertEquals("Flight", edges.get(0).inVertex().label());
    }

    /** (BlackDragon)<-[Own]-(Person), read from the dragon's side: the documents store entityA.type = Dragon */
    static GraphEdgeSchema ownedBlackDragon(boolean storedType) {
        GraphEdgeSchema.End dragonEnd = storedType ?
                new GraphEdgeSchema.End.Impl(Collections.singletonList("entityA.id"), Optional.of("BlackDragon"),
                        Collections.emptyList(), Optional.empty(), Optional.empty(), Optional.of("Dragon")) :
                new GraphEdgeSchema.End.Impl(Collections.singletonList("entityA.id"), Optional.of("BlackDragon"));
        return new GraphEdgeSchema.Impl("Own",
                new GraphElementConstraint.Impl(__.has(T.label, "Own")),
                Optional.of(dragonEnd),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("entityB.id"), Optional.of("Person"))),
                Direction.IN,
                Optional.of(new GraphEdgeSchema.DirectionSchema.Impl("direction", "out", "in")),
                Optional.empty(),
                Optional.of(new StaticIndexPartitions("own")),
                Collections.emptyList());
    }

    static List<Edge> convertFromBlackDragon(GraphElementSchemaProvider schema) {
        UniGraph graph = mock(UniGraph.class);
        Vertex dragon = new DiscreteVertex("d1", "BlackDragon", graph, Collections.emptyMap());
        DiscreteVertexControllerContext context = new DiscreteVertexControllerContext(graph, noStep(), schema,
                Optional.of(Constraint.by(__.has(T.label, "Own"))), Collections.emptyList(), 100, Direction.IN,
                Collections.singletonList(dragon));
        Map<String, Object> entityA = new HashMap<>();
        entityA.put("id", "d1");
        entityA.put("type", "Dragon");
        Map<String, Object> entityB = new HashMap<>();
        entityB.put("id", "p1");
        entityB.put("type", "Person");
        Map<String, Object> properties = new HashMap<>();
        properties.put("entityA", entityA);
        properties.put("entityB", entityB);
        properties.put("direction", "in");
        List<Edge> edges = new ArrayList<>();
        new DiscreteEdgeConverter<Edge>(context, Profiler.Noop.instance).convert(new DataItem() {
            @Override
            public Object id() {
                return "own1.in";
            }

            @Override
            public Map<String, Object> properties() {
                return properties;
            }
        }).forEach(edges::add);
        return edges;
    }

    @Test
    public void testAFilterEntitysEndMatchesTheBaseTypeItsDocumentsStore() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Person", "people"), loader("Dragon", "dragons"), blackDragon()),
                Collections.singletonList(ownedBlackDragon(true)));
        List<Edge> edges = convertFromBlackDragon(schema);
        Assert.assertEquals(1, edges.size());
        Assert.assertEquals("p1", edges.get(0).outVertex().id());
        Assert.assertEquals("Person", edges.get(0).outVertex().label());
        Assert.assertEquals("BlackDragon", edges.get(0).inVertex().label());
    }

    @Test
    public void testWithoutTheStoredTypeEveryRelationshipOfAFilterEntityWouldBeSkipped() {
        // the breakage the design note found: the end's label alone never matches the stored entityA.type
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Person", "people"), loader("Dragon", "dragons"), blackDragon()),
                Collections.singletonList(ownedBlackDragon(false)));
        Assert.assertTrue(convertFromBlackDragon(schema).isEmpty());
    }
}
