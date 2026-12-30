package com.yangdb.fuse.unipop.controller.discrete;

import com.codahale.metrics.MetricRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableSet;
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
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.SearchType;
import org.opensearch.common.xcontent.XContentType;
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.predicate.ExistsP;
import org.unipop.process.predicate.Text;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;
import org.unipop.structure.UniGraph;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;
import static com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema.Application.endA;
import static com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema.Application.endB;

/**
 * F21.0 spike (docs/revival/F21_EVENT_INDICES.md): query an event index as a graph without reshaping it.
 * <p>
 * 200 documents of OpenSearch Dashboards' flight sample are indexed exactly as they ship: one document per flight,
 * with both airports inline ({@code OriginAirportID}, {@code DestAirportID}), no {@code type} field and no
 * {@code entityA}/{@code entityB}/{@code direction} fields. The schema is built by hand:
 * <ul>
 *   <li>{@code Flight}: a vertex per document (id = document id = FlightNum);</li>
 *   <li>{@code DepartsFrom} / {@code ArrivesAt}: relationships stored once, in the flight document itself: end A is
 *       the document ({@code _id}), end B the airport field. {@code Application {endA, endB}} registers each schema
 *       for both directions, so the same document answers Flight&rarr;Airport and Airport&rarr;Flight;</li>
 *   <li>{@code Airport}: no documents of its own (a derived entity); it appears only as the other end of a
 *       relationship, with properties copied from the flight document's side fields (redundant properties).</li>
 * </ul>
 * Expected values are computed from the fixture itself.
 */
public class FlightsEventIndexIdFieldTest {
    private static final String CLUSTER_NAME = "knowledge";
    private static final String INDEX = "flights_raw_idfield";

    private static List<Map<String, Object>> flights;
    private static UniGraph graph;
    private FuseGraphTraversalSource g;

    @BeforeClass
    @SuppressWarnings("unchecked")
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(CLUSTER_NAME);
        Client client = getClient(CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);

        // the sample documents, unchanged
        ObjectMapper mapper = new ObjectMapper();
        flights = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                FlightsEventIndexIdFieldTest.class.getResourceAsStream("/flights/flights-sample-200.ndjson"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (!line.isBlank()) flights.add(mapper.readValue(line, Map.class));
            }
        }

        // string fields as keyword, as an existing log index usually maps its ids
        if (client.admin().indices().prepareExists(INDEX).get().isExists()) {
            client.admin().indices().prepareDelete(INDEX).get();
        }
        // the id and label fields as keyword, as an existing log index usually maps them. Explicit properties, not a
        // dynamic template: other test classes install an index template for "*" that applies to this index too
        List<String> keywordFields = new ArrayList<>();
        for (String field : Arrays.asList("FlightNum", "Carrier", "OriginAirportID", "DestAirportID", "OriginCityName",
                "DestCityName", "OriginCountry", "DestCountry", "OriginWeather", "DestWeather")) {
            keywordFields.add(field);
            keywordFields.add("type=keyword");
        }
        client.admin().indices().prepareCreate(INDEX)
                .setMapping(keywordFields.toArray(new String[0]))   // field / definition pairs
                .get();
        Object airportIdType = ((Map<String, Object>) ((Map<String, Object>) client.admin().indices().prepareGetMappings(INDEX).get()
                .mappings().get(INDEX).sourceAsMap().get("properties")).get("OriginAirportID")).get("type");
        Assert.assertEquals("OriginAirportID must be a keyword field", "keyword", airportIdType);
        BulkRequestBuilder bulk = client.prepareBulk();
        for (Map<String, Object> f : flights) {
            bulk.add(client.prepareIndex(INDEX).setId(java.util.UUID.randomUUID().toString()).setSource(mapper.writeValueAsString(f), XContentType.JSON));
        }
        Assert.assertFalse(bulk.get().buildFailureMessage(), bulk.get().hasFailures());
        client.admin().indices().prepareRefresh(INDEX).get();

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
        GraphElementSchemaProvider schemaProvider = schema();

        graph = new FuseUniGraph(uniGraphConfiguration, uniGraph -> new ControllerManager() {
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

    /** the hand-built schema: the shape F21.2 would generate from an index-provider mapping */
    private static GraphElementSchemaProvider schema() {
        StaticIndexPartitions flightsIndex = new StaticIndexPartitions(INDEX);
        // every document in the index is a flight: there is no type field to match, so match what flights have
        GraphElementConstraint isFlight = new GraphElementConstraint.Impl(__.has("FlightNum", new ExistsP<>()));

        GraphVertexSchema flight = new GraphVertexSchema.Impl("Flight", isFlight, Optional.empty(), Optional.of(flightsIndex),
                Arrays.asList(
                        new GraphElementPropertySchema.Impl("Carrier", "string"),
                        new GraphElementPropertySchema.Impl("OriginWeather", "string"),
                        new GraphElementPropertySchema.Field("price", "float", "AvgTicketPrice")),
                Optional.of("FlightNum"));

        return new GraphElementSchemaProvider.Impl(
                Collections.singletonList(flight),
                Arrays.asList(airportEdge("DepartsFrom", "Origin", flightsIndex, isFlight),
                        airportEdge("ArrivesAt", "Dest", flightsIndex, isFlight)));
    }

    /** (Flight)-[label]->(Airport), stored once in the flight document; the airport id is in {@code <side>AirportID} */
    private static GraphEdgeSchema airportEdge(String label, String side, StaticIndexPartitions index, GraphElementConstraint isFlight) {
        return new GraphEdgeSchema.Impl(
                label,
                isFlight,
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("FlightNum"), Optional.of("Flight"),
                        Collections.emptyList(), Optional.empty(), Optional.of(index))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList(side + "AirportID"), Optional.of("Airport"),
                        Arrays.asList(
                                new GraphRedundantPropertySchema.Impl("city", side + "CityName", "string"),
                                new GraphRedundantPropertySchema.Impl("country", side + "Country", "string")),
                        Optional.empty(), Optional.empty())),
                Direction.OUT,
                Optional.empty(),           // no direction field: the document is stored once
                Optional.empty(),
                Optional.of(index),
                Collections.emptyList(),
                new HashSet<>(Arrays.asList(endA, endB)));   // usable from the flight and from the airport
    }

    @Before
    public void before() {
        g = (FuseGraphTraversalSource) graph.traversal();
    }

    private static Map<String, Object> flight(int i) {
        return flights.get(i);
    }

    private static Set<String> flightsWhere(String field, Object value) {
        return flights.stream().filter(f -> value.equals(f.get(field))).map(f -> (String) f.get("FlightNum")).collect(Collectors.toSet());
    }

    private static Set<String> ids(Collection<? extends org.apache.tinkerpop.gremlin.structure.Element> elements) {
        return elements.stream().map(e -> e.id().toString()).collect(Collectors.toSet());
    }

    // ---------------------------------------------------------------- vertices straight from the event index

    @Test
    public void everyDocumentIsAFlight() {
        Assert.assertEquals(flights.size(), (long) g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Flight"))).count().next());
    }

    @Test
    public void flightById() {
        String id = (String) flight(0).get("FlightNum");
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, id).has(T.label, "Flight"))).toList();
        Assert.assertEquals(Collections.singleton(id), ids(found));
    }

    @Test
    public void flightByIdWithTheLabelFirst() {
        // has(label).has(id) folds into one has-step; only the label may be replaced by the schema constraint
        String id = (String) flight(2).get("FlightNum");
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Flight").has(T.id, id))).toList();
        Assert.assertEquals(Collections.singleton(id), ids(found));
    }

    // ---------------------------------------------------------------- Flight -> Airport: read from the document

    @Test
    public void flightToItsOriginAirport() {
        Map<String, Object> f = flight(0);
        List<Vertex> airports = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, f.get("FlightNum")).has(T.label, "Flight")))
                .out("DepartsFrom").toList();
        Assert.assertEquals(Collections.singleton(f.get("OriginAirportID")), ids(airports));
        Assert.assertEquals("Airport", airports.get(0).label());
    }

    @Test
    public void flightToBothAirports() {
        Map<String, Object> f = flight(1);
        Object id = f.get("FlightNum");
        Assert.assertEquals(Collections.singleton(f.get("DestAirportID")),
                ids(g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, id).has(T.label, "Flight"))).out("ArrivesAt").toList()));
        List<Edge> edges = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, id).has(T.label, "Flight"))).outE("DepartsFrom").toList();
        Assert.assertEquals(1, edges.size());
    }

    // ---------------------------------------------------------------- Airport -> Flights: the same documents, the other way

    @Test
    public void airportToItsDepartingFlights() {
        // the airport with the most departures in the fixture; reached from one of its flights, then back
        Map<String, Long> byOrigin = flights.stream().collect(Collectors.groupingBy(f -> (String) f.get("OriginAirportID"), Collectors.counting()));
        String hub = Collections.max(byOrigin.entrySet(), Map.Entry.comparingByValue()).getKey();
        String someFlight = flightsWhere("OriginAirportID", hub).iterator().next();

        List<Vertex> departing = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, someFlight).has(T.label, "Flight")))
                .out("DepartsFrom")
                .in("DepartsFrom").toList();
        Assert.assertEquals(flightsWhere("OriginAirportID", hub), ids(departing));
    }

    @Test
    public void renamedPropertyAndIdFromField() {
        Map<String, Object> f = flight(0);
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, f.get("FlightNum")).has(T.label, "Flight")))
                .has("price", com.yangdb.fuse.unipop.predicates.SelectP.raw("price")).toList();
        Assert.assertEquals(Collections.singleton(f.get("FlightNum")), ids(found));
        Assert.assertEquals(((Number) f.get("AvgTicketPrice")).doubleValue(), ((Number) found.get(0).value("price")).doubleValue(), 0.001);
        long cheap = flights.stream().filter(x -> ((Number) x.get("AvgTicketPrice")).doubleValue() < 300).count();
        Assert.assertEquals(cheap, (long) g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Flight").has("price", org.apache.tinkerpop.gremlin.process.traversal.P.lt(300.0)))).count().next());
    }

    @Test
    public void flightsReachedFromAnAirportPassTheTypeFilter() {
        // the planner checks the type of an entity reached through a relationship with outE(promiseFilter)
        String hub = (String) flight(0).get("OriginAirportID");
        List<Vertex> departing = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, hub).has(T.label, "Airport")))
                .in("DepartsFrom")
                .outE(com.yangdb.fuse.model.GlobalConstants.Labels.PROMISE_FILTER)
                .has(CONSTRAINT, Constraint.by(__.has(T.label, "Flight")))
                .otherV().toList();
        Assert.assertEquals(flightsWhere("OriginAirportID", hub), ids(departing));
    }

    // ---------------------------------------------------------------- starting at an airport (F21.4)

    @Test
    public void airportById() {
        String hub = (String) flight(0).get("OriginAirportID");
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, hub).has(T.label, "Airport"))).toList();
        Assert.assertEquals(Collections.singleton(hub), ids(found));
        Assert.assertEquals("Airport", found.get(0).label());
        Assert.assertEquals(flight(0).get("OriginCityName"), found.get(0).value("city"));
    }

    @Test
    public void airportsByCity() {
        Map<String, Object> f = flight(0);
        Set<String> expected = flights.stream()
                .flatMap(x -> java.util.stream.Stream.of(
                        f.get("OriginCityName").equals(x.get("OriginCityName")) ? (String) x.get("OriginAirportID") : null,
                        f.get("OriginCityName").equals(x.get("DestCityName")) ? (String) x.get("DestAirportID") : null))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Airport").has("city", f.get("OriginCityName")))).toList();
        Assert.assertEquals(expected, ids(found));
    }

    @Test
    public void everyAirportOnce() {
        Set<Object> expected = new HashSet<>();
        flights.forEach(x -> { expected.add(x.get("OriginAirportID")); expected.add(x.get("DestAirportID")); });
        Assert.assertEquals(expected.size(), (long) g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Airport"))).count().next());
    }

    @Test
    public void fromAnAirportToItsDepartures() {
        String hub = (String) flight(0).get("OriginAirportID");
        List<Vertex> departing = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, hub).has(T.label, "Airport")))
                .in("DepartsFrom").toList();
        Assert.assertEquals(flightsWhere("OriginAirportID", hub), ids(departing));
    }

    // ---------------------------------------------------------------- range and prefix filters on an id (Q90)

    @Test
    public void testRangeAndPrefixFiltersOnTheIdFieldOfAnEventIndex() {
        String middle = (String) flight(0).get("FlightNum");
        String prefix = middle.substring(0, 1);
        Set<String> all = flights.stream().map(f -> (String) f.get("FlightNum")).collect(Collectors.toSet());
        Assert.assertEquals(all.stream().filter(id -> id.compareTo(middle) >= 0).collect(Collectors.toSet()),
                ids(g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Flight").has("id", P.gte(middle)))).toList()));
        Assert.assertEquals(all.stream().filter(id -> id.startsWith(prefix)).collect(Collectors.toSet()),
                ids(g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Flight").has("id", Text.prefix(prefix)))).toList()));
    }

    @Test
    public void testRangeAndPrefixFiltersOnTheIdOfADerivedEntity() {
        String middle = (String) flight(0).get("OriginAirportID");
        String prefix = middle.substring(0, 1);
        Set<String> all = flights.stream().flatMap(f -> java.util.stream.Stream.of("OriginAirportID", "DestAirportID").map(f::get))
                .map(Object::toString).collect(Collectors.toSet());
        Assert.assertEquals(all.stream().filter(id -> id.compareTo(middle) >= 0).collect(Collectors.toSet()),
                ids(g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Airport").has("id", P.gte(middle)))).toList()));
        Assert.assertEquals(all.stream().filter(id -> id.startsWith(prefix)).collect(Collectors.toSet()),
                ids(g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Airport").has("id", Text.prefix(prefix)))).toList()));
    }

    // ---------------------------------------------------------------- two hops: connections at the destination

    @Test
    public void connectingFlightsAtTheDestination() {
        // a flight whose destination has departures in the fixture
        Map<String, Object> f = flights.stream()
                .filter(x -> !flightsWhere("OriginAirportID", x.get("DestAirportID")).isEmpty())
                .findFirst().orElseThrow();
        List<Vertex> connections = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, f.get("FlightNum")).has(T.label, "Flight")))
                .out("ArrivesAt")
                .in("DepartsFrom").toList();
        Assert.assertEquals(flightsWhere("OriginAirportID", f.get("DestAirportID")), ids(connections));
    }
}
