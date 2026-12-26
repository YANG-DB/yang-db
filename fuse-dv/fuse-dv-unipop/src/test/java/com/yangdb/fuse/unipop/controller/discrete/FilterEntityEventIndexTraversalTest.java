package com.yangdb.fuse.unipop.controller.discrete;

import com.codahale.metrics.MetricRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.apache.tinkerpop.gremlin.process.traversal.P;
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
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.SearchRequest;
import org.opensearch.action.search.SearchType;
import org.opensearch.common.xcontent.XContentType;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.transport.client.Client;
import org.opensearch.transport.client.FilterClient;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.predicate.ExistsP;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;
import org.unipop.structure.UniGraph;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;
import static com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema.Application.endA;
import static com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema.Application.endB;

/**
 * ROADMAP F51.1 on an existing event index (an Event base): {@code CancelledFlight}, the flights of the 200-flight
 * sample with {@code Cancelled: true}, against its property-filter twin {@code Flight {Cancelled: true}}. The schema is
 * what {@code GraphElementSchemaProviderJsonFactory} generates for it (see its FilterEntitySchemaTest); expected rows
 * come from the fixture.
 */
public class FilterEntityEventIndexTraversalTest {
    private static final String CLUSTER_NAME = "knowledge";
    private static final String INDEX = "flights_f51_filter";
    private static List<Map<String, Object>> flights;
    /** the searches sent by the graphs, in order */
    private static final List<SearchRequest> searches = new CopyOnWriteArrayList<>();
    private static UniGraph graph;
    /** the same index and relationships, without the Filter entity */
    private static UniGraph graphWithoutFilter;
    private FuseGraphTraversalSource g;

    @BeforeClass
    @SuppressWarnings("unchecked")
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(CLUSTER_NAME);
        Client client = getClient(CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);
        ObjectMapper mapper = new ObjectMapper();
        flights = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                FilterEntityEventIndexTraversalTest.class.getResourceAsStream("/flights/flights-sample-200.ndjson"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (!line.isBlank()) flights.add(mapper.readValue(line, Map.class));
            }
        }
        if (client.admin().indices().prepareExists(INDEX).get().isExists()) {
            client.admin().indices().prepareDelete(INDEX).get();
        }
        List<String> mapping = new ArrayList<>();
        for (String field : Arrays.asList("FlightNum", "Carrier", "OriginAirportID", "DestAirportID")) {
            mapping.add(field);
            mapping.add("type=keyword");
        }
        mapping.add("Cancelled");
        mapping.add("type=boolean");
        client.admin().indices().prepareCreate(INDEX).setMapping(mapping.toArray(new String[0])).get();
        BulkRequestBuilder bulk = client.prepareBulk();
        for (Map<String, Object> f : flights) {
            bulk.add(client.prepareIndex(INDEX).setId((String) f.get("FlightNum")).setSource(mapper.writeValueAsString(f), XContentType.JSON));
        }
        Assert.assertFalse(bulk.get().buildFailureMessage(), bulk.get().hasFailures());
        client.admin().indices().prepareRefresh(INDEX).get();

        Client recording = new FilterClient(client) {
            @Override
            protected <Request extends ActionRequest, Response extends ActionResponse> void doExecute(
                    ActionType<Response> action, Request request, ActionListener<Response> listener) {
                if (request instanceof SearchRequest) searches.add((SearchRequest) request);
                super.doExecute(action, request, listener);
            }
        };
        graph = graph(recording, schema(true));
        graphWithoutFilter = graph(recording, schema(false));
    }

    private static UniGraph graph(Client client, GraphElementSchemaProvider schemaProvider) throws Exception {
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
        }, new DiscreteTraversalTest.NewStandardStrategyProvider());
    }

    /** Flight (Event: FlightNum exists), CancelledFlight (Filter of Flight), DepartsFrom and ArrivesAt stored in the flight */
    private static GraphElementSchemaProvider schema(boolean withFilter) {
        StaticIndexPartitions index = new StaticIndexPartitions(INDEX);
        List<GraphElementPropertySchema> properties = Arrays.asList(
                new GraphElementPropertySchema.Impl("Carrier", "string"),
                new GraphElementPropertySchema.Impl("Cancelled", "boolean"),
                new GraphElementPropertySchema.Impl("AvgTicketPrice", "float"));
        GraphVertexSchema flight = new GraphVertexSchema.Impl("Flight", isFlight(), Optional.empty(), Optional.of(index),
                properties, Optional.of("FlightNum"));
        GraphVertexSchema cancelled = new FilterVertexSchema("CancelledFlight", "Flight", QueryBuilders.termQuery("Cancelled", true),
                isCancelledFlight(), Optional.empty(), Optional.of(index), properties, Optional.of("FlightNum"));
        List<GraphVertexSchema> vertices = new ArrayList<>(Collections.singletonList(flight));
        List<GraphEdgeSchema> edges = new ArrayList<>();
        for (String[] relation : new String[][]{{"DepartsFrom", "Origin"}, {"ArrivesAt", "Dest"}}) {
            edges.add(airportOf(relation[0], relation[1], "Flight", isFlight(), index, new HashSet<>(Arrays.asList(endA, endB))));
            if (withFilter) {
                // the Filter entity's pair: its documents only, usable from the Filter entity only
                edges.add(airportOf(relation[0], relation[1], "CancelledFlight", isCancelledFlight(), index, Collections.singleton(endA)));
            }
        }
        if (withFilter) {
            vertices.add(cancelled);
        }
        return new GraphElementSchemaProvider.Impl(vertices, edges);
    }

    private static GraphElementConstraint isFlight() {
        return new GraphElementConstraint.Impl(__.has("FlightNum", new ExistsP<>()));
    }

    private static GraphElementConstraint isCancelledFlight() {
        return new GraphElementConstraint.Impl(__.and(__.has("FlightNum", new ExistsP<>()),
                __.has(GlobalConstants.HasKeys.FILTER_QUERY, FilterQueryP.of(QueryBuilders.termQuery("Cancelled", true)))));
    }

    private static GraphEdgeSchema airportOf(String relation, String side, String source, GraphElementConstraint constraint,
                                             StaticIndexPartitions index, Set<GraphEdgeSchema.Application> applications) {
        return new GraphEdgeSchema.Impl(
                relation,
                constraint,
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("FlightNum"), Optional.of(source),
                        Collections.emptyList(), Optional.empty(), Optional.of(index))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList(side + "AirportID"), Optional.of("Airport"),
                        Collections.singletonList(new GraphRedundantPropertySchema.Impl("city", side + "CityName", "string")),
                        Optional.empty(), Optional.empty())),
                Direction.OUT,
                Optional.empty(),
                Optional.empty(),
                Optional.of(index),
                Collections.emptyList(),
                applications);
    }

    @Before
    public void before() {
        g = (FuseGraphTraversalSource) graph.traversal();
    }

    private static Set<String> flightsWhere(java.util.function.Predicate<Map<String, Object>> predicate) {
        return flights.stream().filter(predicate).map(f -> (String) f.get("FlightNum")).collect(Collectors.toSet());
    }

    private static boolean cancelled(Map<String, Object> f) {
        return Boolean.TRUE.equals(f.get("Cancelled"));
    }

    private static Set<String> ids(Collection<? extends org.apache.tinkerpop.gremlin.structure.Element> elements) {
        return elements.stream().map(e -> e.id().toString()).collect(Collectors.toSet());
    }

    private static Set<String> labels(Collection<? extends org.apache.tinkerpop.gremlin.structure.Element> elements) {
        return elements.stream().map(org.apache.tinkerpop.gremlin.structure.Element::label).collect(Collectors.toSet());
    }

    private GraphTraversal<Vertex, Vertex> start(Traversal constraint) {
        return g.V().has(CONSTRAINT, Constraint.by(constraint));
    }

    /** the far-end check the planner's translation appends after a hop into a typed node */
    private static GraphTraversal<Vertex, Vertex> check(GraphTraversal<Vertex, Vertex> traversal, Traversal constraint) {
        return traversal.outE(GlobalConstants.Labels.PROMISE_FILTER).has(CONSTRAINT, Constraint.by(constraint)).otherV();
    }

    @Test
    public void testTheStartScanIsTheFragmentsHitsAndEqualsItsTwin() {
        Set<String> expected = flightsWhere(FilterEntityEventIndexTraversalTest::cancelled);
        Assert.assertFalse(expected.isEmpty());
        List<Vertex> found = start(__.has(T.label, "CancelledFlight")).toList();
        Assert.assertEquals(expected, ids(found));
        Assert.assertEquals(Collections.singleton("CancelledFlight"), labels(found));
        Assert.assertEquals(expected, ids(start(__.and(__.has(T.label, "Flight"), __.has("Cancelled", true))).toList()));
    }

    @Test
    public void testTheBaseIsUnchangedByItsFilterEntity() {
        List<Vertex> found = start(__.has(T.label, "Flight")).toList();
        Assert.assertEquals(flights.size(), found.size());
        Assert.assertEquals(Collections.singleton("Flight"), labels(found));
    }

    @Test
    public void testCountIsTheFragmentsCount() {
        Assert.assertEquals(flightsWhere(FilterEntityEventIndexTraversalTest::cancelled).size(),
                (long) start(__.has(T.label, "CancelledFlight")).count().next());
        Assert.assertEquals(flights.size(), (long) start(__.has(T.label, "Flight")).count().next());
    }

    @Test
    public void testByIdOutsideTheFragmentIsNoRow() {
        String in = flightsWhere(FilterEntityEventIndexTraversalTest::cancelled).iterator().next();
        String out = flightsWhere(f -> !cancelled(f)).iterator().next();
        Assert.assertEquals(Collections.singleton(in), ids(start(__.has(T.id, in).has(T.label, "CancelledFlight")).toList()));
        Assert.assertTrue(start(__.has(T.id, out).has(T.label, "CancelledFlight")).toList().isEmpty());
        Assert.assertEquals(Collections.singleton(out), ids(start(__.has(T.id, out).has(T.label, "Flight")).toList()));
    }

    @Test
    public void testAPropertyFilterIsAndedWithTheFragment() {
        double median = flights.stream().mapToDouble(f -> ((Number) f.get("AvgTicketPrice")).doubleValue()).sorted()
                .skip(flights.size() / 2).findFirst().getAsDouble();
        Set<String> expected = flightsWhere(f -> cancelled(f) && ((Number) f.get("AvgTicketPrice")).doubleValue() > median);
        Assert.assertEquals(expected, ids(start(__.and(__.has(T.label, "CancelledFlight"), __.has("AvgTicketPrice", P.gt(median)))).toList()));
    }

    @Test
    public void testAnUntypedSearchReturnsEachDocumentOnceUnderItsBase() {
        // R6: (n) is a Flight; CancelledFlight is a view of it, asked for by name
        List<Vertex> found = start(__.has(T.label, P.within("Flight", "CancelledFlight"))).toList();
        Assert.assertEquals(flights.size(), found.size());
        Assert.assertEquals(Collections.singleton("Flight"), labels(found));
        Assert.assertEquals(flights.size(), (long) start(__.has("FlightNum", new ExistsP<>())).count().next());
    }

    /** the airport most cancelled flights depart from */
    private static String hub() {
        return flights.stream().filter(FilterEntityEventIndexTraversalTest::cancelled)
                .collect(Collectors.groupingBy(f -> (String) f.get("OriginAirportID"), Collectors.counting()))
                .entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
    }

    @Test
    public void testAHopIntoTheFilterEntityIsCheckedAtTheFarEnd() {
        // (a:Airport {id: hub})<-[:DepartsFrom]-(f:CancelledFlight), reached from one of the hub's flights
        String hub = hub();
        String someFlight = flightsWhere(f -> hub.equals(f.get("OriginAirportID"))).iterator().next();
        Set<String> expected = flightsWhere(f -> hub.equals(f.get("OriginAirportID")) && cancelled(f));
        List<Vertex> found = check(start(__.has(T.id, someFlight).has(T.label, "Flight")).out("DepartsFrom").in("DepartsFrom"),
                __.has(T.label, "CancelledFlight")).toList();
        Assert.assertEquals(expected, ids(found));
        Assert.assertEquals(Collections.singleton("CancelledFlight"), labels(found));
        // the twin
        Assert.assertEquals(expected, ids(check(start(__.has(T.id, someFlight).has(T.label, "Flight")).out("DepartsFrom").in("DepartsFrom"),
                __.and(__.has(T.label, "Flight"), __.has("Cancelled", true))).toList()));
    }

    @Test
    public void testAHopFromTheFilterEntityReadsItsDocumentsOnly() {
        // (f:CancelledFlight)-[:DepartsFrom]->(a:Airport)
        Set<String> expected = flights.stream().filter(FilterEntityEventIndexTraversalTest::cancelled)
                .map(f -> (String) f.get("OriginAirportID")).collect(Collectors.toSet());
        List<Vertex> airports = start(__.has(T.label, "CancelledFlight")).out("DepartsFrom").toList();
        Assert.assertEquals(expected, ids(airports));
        Assert.assertEquals(flightsWhere(FilterEntityEventIndexTraversalTest::cancelled).size(), airports.size());
        Assert.assertEquals(expected, ids(start(__.and(__.has(T.label, "Flight"), __.has("Cancelled", true))).out("DepartsFrom").toList()));
    }

    @Test
    public void testTheTwoHopHubQueryWithACancelledSecondFlight() {
        // (f1:Flight {id})-[:DepartsFrom]->(a)<-[:DepartsFrom]-(f2:CancelledFlight): the same rows as its twin
        String hub = hub();
        for (String first : flightsWhere(f -> hub.equals(f.get("OriginAirportID")))) {
            Set<String> filtered = ids(check(start(__.has(T.id, first).has(T.label, "Flight")).out("DepartsFrom").in("DepartsFrom"),
                    __.has(T.label, "CancelledFlight")).toList());
            Set<String> twin = ids(check(start(__.has(T.id, first).has(T.label, "Flight")).out("DepartsFrom").in("DepartsFrom"),
                    __.and(__.has(T.label, "Flight"), __.has("Cancelled", true))).toList());
            Assert.assertEquals(twin, filtered);
            Assert.assertFalse(filtered.isEmpty());
        }
    }

    /** the airports a traversal starts at, as id to city */
    private static Map<String, Object> airports(UniGraph graph) {
        return ((FuseGraphTraversalSource) graph.traversal()).V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Airport")))
                .toList().stream().collect(Collectors.toMap(v -> v.id().toString(), v -> v.value("city")));
    }

    private static long countAirports(UniGraph graph) {
        return ((FuseGraphTraversalSource) graph.traversal()).V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Airport")))
                .count().next();
    }

    /** the bodies of the searches an action sends */
    private static List<String> searchesOf(Runnable action) {
        searches.clear();
        action.run();
        return searches.stream().map(search -> search.source().toString()).collect(Collectors.toList());
    }

    @Test
    public void testADerivedEntityIsReadOncePerRelationshipWithAFilterEntityRegistered() {
        // KNOWN_ISSUES Q89: CancelledFlight's own DepartsFrom and ArrivesAt were searched too, with the base's request
        Set<String> expected = flights.stream()
                .flatMap(f -> java.util.stream.Stream.of((String) f.get("OriginAirportID"), (String) f.get("DestAirportID")))
                .collect(Collectors.toSet());
        Assert.assertEquals(expected, airports(graph).keySet());
        Assert.assertEquals(airports(graphWithoutFilter), airports(graph));
        Assert.assertEquals(expected.size(), countAirports(graph));

        // executing: one terms aggregation per relationship, the ones sent without the Filter entity
        List<String> executed = searchesOf(() -> airports(graph));
        Assert.assertEquals(executed.toString(), 2, executed.size());
        Assert.assertEquals(searchesOf(() -> airports(graphWithoutFilter)), executed);
        // planning: the count of the cost estimate
        List<String> planned = searchesOf(() -> countAirports(graph));
        Assert.assertEquals(planned.toString(), 2, planned.size());
        Assert.assertEquals(searchesOf(() -> countAirports(graphWithoutFilter)), planned);
    }
}
