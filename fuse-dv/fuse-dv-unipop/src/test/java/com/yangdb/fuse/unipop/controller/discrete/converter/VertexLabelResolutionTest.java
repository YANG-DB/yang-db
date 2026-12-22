package com.yangdb.fuse.unipop.controller.discrete.converter;

import com.yangdb.fuse.unipop.controller.common.converter.DataItem;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteElementControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteVertexControllerContext;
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
import org.opensearch.search.SearchHit;
import org.opensearch.search.SearchShardTarget;
import org.unipop.process.Profiler;
import org.unipop.process.predicate.ExistsP;
import org.unipop.query.StepDescriptor;
import org.unipop.structure.UniGraph;

import java.util.*;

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
        VertexSchemaLabels labels = new VertexSchemaLabels(schema);
        Assert.assertEquals("Dragon", labels.schemaOf("Dragon", "anything").get().getLabel());
        Assert.assertEquals("Horse", labels.schemaOf("Horse", null).get().getLabel());
    }

    @Test
    public void testLabelFromTheIndexWhenTheDocumentHasNoTypeField() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), loader("Dragon", "dragons")), Collections.emptyList());
        VertexSchemaLabels labels = new VertexSchemaLabels(schema);
        Assert.assertEquals("Flight", labels.schemaOf(null, FLIGHTS).get().getLabel());
        Assert.assertFalse(labels.schemaOf(null, "unknown").isPresent());
    }

    @Test
    public void testAnIndexWithTwoSchemasCannotBeResolvedByIndex() {
        GraphVertexSchema other = new GraphVertexSchema.Impl("Delay",
                new GraphElementConstraint.Impl(__.has("FlightDelayMin", new ExistsP<>())),
                Optional.empty(), Optional.of(new StaticIndexPartitions(FLIGHTS)), Collections.emptyList());
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(flight(), other), Collections.emptyList());
        Assert.assertFalse(new VertexSchemaLabels(schema).schemaOf(null, FLIGHTS).isPresent());
    }

    @Test
    public void testConverterReadsTheIdFieldAndTheIndexLabel() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Collections.singletonList(flight()), Collections.emptyList());
        DiscreteVertexConverter<Vertex> converter = new DiscreteVertexConverter<>(vertexSearch(schema, "Flight"), Profiler.Noop.instance);
        Vertex vertex = converter.convert(hit("doc1", FLIGHTS, "{\"FlightNum\":\"F1\",\"Cancelled\":true}")).iterator().next();
        Assert.assertEquals("Flight", vertex.label());
        Assert.assertEquals("F1", vertex.id());
    }

    @Test
    public void testConverterReadsTheTypeField() {
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
                Arrays.asList(loader("Dragon", "dragons"), loader("Horse", "dragons")), Collections.emptyList());
        DiscreteVertexConverter<Vertex> converter = new DiscreteVertexConverter<>(vertexSearch(schema), Profiler.Noop.instance);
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
}
