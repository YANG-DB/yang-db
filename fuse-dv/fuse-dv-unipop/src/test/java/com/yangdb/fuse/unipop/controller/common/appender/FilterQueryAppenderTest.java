package com.yangdb.fuse.unipop.controller.common.appender;

import com.fasterxml.jackson.databind.JsonNode;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.query.properties.constraint.KnnValue;
import com.yangdb.fuse.unipop.controller.common.context.CompositeControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteElementControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteVertexFilterControllerContext;
import com.yangdb.fuse.unipop.controller.search.QueryDslAssert;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.*;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.fuse.unipop.structure.ElementType;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.Assert;
import org.junit.Test;
import org.opensearch.index.query.QueryBuilders;
import org.unipop.process.predicate.ExistsP;
import org.unipop.process.predicate.Text;
import org.unipop.query.StepDescriptor;
import org.unipop.structure.UniGraph;

import java.util.*;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ROADMAP F51.1: every vertex search of a Filter entity carries its query, in filter context (R1, R2), also around a
 * knn query (R8). The searches are built by {@link ConstraintSearchAppender}, the one place the vertex schemas'
 * constraints are added: the start search and counts (an element context) and the far-end check after a hop (a
 * vertex filter context). Relationship searches use the edge schemas' constraints.
 */
public class FilterQueryAppenderTest {
    static final org.opensearch.index.query.QueryBuilder CANCELLED = QueryBuilders.termQuery("Cancelled", true);

    static GraphElementSchemaProvider schema() {
        StaticIndexPartitions flights = new StaticIndexPartitions("flights");
        GraphVertexSchema flight = new GraphVertexSchema.Impl("Flight",
                new GraphElementConstraint.Impl(__.has("FlightNum", new ExistsP<>())),
                Optional.empty(), Optional.of(flights),
                Arrays.asList(new GraphElementPropertySchema.Impl("embedding", "knn_vector"),
                        new GraphElementPropertySchema.Impl("price", "float")), Optional.of("FlightNum"));
        GraphVertexSchema cancelled = new FilterVertexSchema("CancelledFlight", "Flight", CANCELLED,
                new GraphElementConstraint.Impl(__.and(__.has("FlightNum", new ExistsP<>()),
                        __.has(GlobalConstants.HasKeys.FILTER_QUERY, FilterQueryP.of(CANCELLED)))),
                Optional.empty(), Optional.of(flights), flight.getProperties(), Optional.of("FlightNum"));
        GraphVertexSchema dragon = new GraphVertexSchema.Impl("Dragon", new StaticIndexPartitions("dragons"), Collections.emptyList());
        return new GraphElementSchemaProvider.Impl(Arrays.asList(flight, cancelled, dragon), Collections.emptyList());
    }

    static StepDescriptor noStep() {
        StepDescriptor step = mock(StepDescriptor.class);
        when(step.getDescription()).thenReturn(Optional.empty());
        return step;
    }

    /** the start search and the counts: an element context */
    static JsonNode startSearch(Traversal constraint, boolean scoring) {
        CompositeControllerContext context = new CompositeControllerContext.Impl(
                new DiscreteElementControllerContext(mock(UniGraph.class), noStep(), ElementType.vertex, schema(),
                        Optional.of(Constraint.by(constraint)), Collections.emptyList(), 100), null);
        SearchBuilder searchBuilder = new SearchBuilder();
        searchBuilder.setScoring(scoring);
        new ConstraintSearchAppender().append(searchBuilder, context);
        return QueryDslAssert.parse(searchBuilder.getQueryBuilder().getQuery().toString());
    }

    /** the far-end check after a hop: flights reached over a relationship, checked as {@code label} */
    static JsonNode farEndSearch(String label) {
        UniGraph graph = mock(UniGraph.class);
        CompositeControllerContext context = new CompositeControllerContext.Impl(null,
                new DiscreteVertexFilterControllerContext(graph, noStep(),
                        Collections.singletonList(new DiscreteVertex("F1", "Flight", graph, Collections.emptyMap())),
                        Optional.of(Constraint.by(__.has(T.label, label))), Collections.emptyList(), schema(), 100));
        SearchBuilder searchBuilder = new SearchBuilder();
        new ConstraintSearchAppender().append(searchBuilder, context);
        return QueryDslAssert.parse(searchBuilder.getQueryBuilder().getQuery().toString());
    }

    /** the paths (by clause name) from the root to every {@code term} on Cancelled */
    static List<List<String>> fragmentPaths(JsonNode node) {
        List<List<String>> paths = new ArrayList<>();
        walk(node, new ArrayList<>(), paths);
        return paths;
    }

    private static void walk(JsonNode node, List<String> path, List<List<String>> paths) {
        if (node.isObject()) {
            if (node.has("term") && node.get("term").has("Cancelled")) {
                paths.add(new ArrayList<>(path));
            }
            node.fields().forEachRemaining(e -> {
                path.add(e.getKey());
                walk(e.getValue(), path, paths);
                path.remove(path.size() - 1);
            });
        } else if (node.isArray()) {
            node.forEach(child -> walk(child, path, paths));
        }
    }

    static void assertInFilterContext(JsonNode query) {
        List<List<String>> paths = fragmentPaths(query);
        Assert.assertEquals(query.toString(), 1, paths.size());
        Assert.assertTrue("not in a filter: " + paths.get(0), paths.get(0).contains("filter"));
        Assert.assertFalse("in a should: " + paths.get(0), paths.get(0).contains("should"));
    }

    @Test
    public void testTheStartSearchCarriesTheQueryInFilterContext() {
        JsonNode query = startSearch(__.has(T.label, "CancelledFlight"), false);
        assertInFilterContext(query);
        Assert.assertTrue(query.toString(), query.toString().contains("FlightNum"));
        // the type term is not the Filter entity's (an event index has none)
        Assert.assertFalse(query.toString(), query.toString().contains("CancelledFlight"));
    }

    @Test
    public void testTheStartSearchByIdAndPropertyCarriesTheQuery() {
        assertInFilterContext(startSearch(__.has(T.label, "CancelledFlight").has(T.id, "F1"), false));
        assertInFilterContext(startSearch(__.and(__.has(T.label, "CancelledFlight"), __.has("price", P.gt(500))), false));
    }

    @Test
    public void testAScoringSearchKeepsTheQueryOutOfTheScore() {
        // F34.4: the match goes to must, the Filter entity's query stays in filter
        JsonNode query = startSearch(__.and(__.has(T.label, "CancelledFlight"), __.has("Carrier", Text.match("Air"))), true);
        assertInFilterContext(query);
    }

    @Test
    public void testTheBaseSearchDoesNotCarryTheQuery() {
        Assert.assertTrue(fragmentPaths(startSearch(__.has(T.label, "Flight"), false)).isEmpty());
        Assert.assertTrue(fragmentPaths(farEndSearch("Flight")).isEmpty());
    }

    @Test
    public void testTheFarEndCheckCarriesTheQuery() {
        assertInFilterContext(farEndSearch("CancelledFlight"));
    }

    @Test
    public void testAnUntypedSearchIsTheBaseOnly() {
        // no label: every type but the Filter entities, whose documents are their bases'
        JsonNode query = startSearch(__.has("price", P.gt(500)), false);
        Assert.assertTrue(query.toString(), fragmentPaths(query).isEmpty());
    }

    @Test
    public void testKnnReturnsTheKNearestInsideTheSubset() {
        // R8: the query is inside the knn query's filter, so k matches come back, not k of the base then filtered
        JsonNode query = startSearch(__.and(__.has(T.label, "CancelledFlight"),
                __.has("embedding", Text.knn(KnnValue.of(Arrays.asList(0.5f, 1f), 3)))), true);
        Assert.assertTrue(query.toString(), query.has("knn"));
        Assert.assertEquals(query.toString(), 1, query.size());
        Assert.assertEquals(query.toString(), 1, fragmentPaths(query.get("knn").get("embedding").get("filter")).size());
    }

    @Test
    public void testTheFilterQueryTranslatorAddsTheParsedQueryAsItIs() {
        JsonNode query = startSearch(__.has(GlobalConstants.HasKeys.FILTER_QUERY,
                FilterQueryP.of(QueryBuilders.rangeQuery("AvgTicketPrice").gte(500))), false);
        Assert.assertTrue(query.toString(), query.toString().contains("\"range\":{\"AvgTicketPrice\""));
        Assert.assertFalse(query.toString(), query.toString().contains("filterQuery"));
    }

    @Test
    public void testFilterQueriesParsesTheProvidersJson() throws Exception {
        Object json = new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                "{\"bool\":{\"filter\":[{\"term\":{\"Cancelled\":true}},{\"match\":{\"Carrier\":\"Air\"}}]}}", Object.class);
        org.opensearch.index.query.QueryBuilder parsed = FilterQueries.parse(json);
        Assert.assertTrue(parsed instanceof org.opensearch.index.query.BoolQueryBuilder);
        Assert.assertEquals(2, ((org.opensearch.index.query.BoolQueryBuilder) parsed).filter().size());
        try {
            FilterQueries.parse(new com.fasterxml.jackson.databind.ObjectMapper().readValue("{\"term\":{}}", Object.class));
            Assert.fail("expected a parse error");
        } catch (IllegalArgumentException expected) {
            Assert.assertTrue(expected.getMessage().contains("can't be parsed"));
        }
    }
}
