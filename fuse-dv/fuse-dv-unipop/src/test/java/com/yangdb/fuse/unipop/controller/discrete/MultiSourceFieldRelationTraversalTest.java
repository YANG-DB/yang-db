package com.yangdb.fuse.unipop.controller.discrete;

import com.codahale.metrics.MetricRegistry;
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
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.predicate.ExistsP;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;
import org.unipop.structure.UniGraph;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode.getClient;
import static com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema.Application.endA;
import static com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema.Application.endB;

/**
 * Q25: one relationship type stored in the documents of several types.
 * <p>
 * Spans and logs, in two event indices, both name their service in {@code serviceName}. {@code HasService} has two
 * pairs, Span &rarr; Service and Log &rarr; Service, each read from its own index; {@code Service} is derived from the
 * values. From the source end each pair has one schema. From a Service, going back over {@code HasService} must read
 * both indices: before the fix only the first pair's index was searched.
 */
public class MultiSourceFieldRelationTraversalTest {
    private static final String CLUSTER_NAME = "knowledge";
    private static final String SPANS = "q25_spans";
    private static final String LOGS = "q25_logs";
    private static final List<String> SERVICES = Arrays.asList("cart", "checkout", "payment");

    /** id -> service */
    private static final Map<String, String> spans = new LinkedHashMap<>();
    private static final Map<String, String> logs = new LinkedHashMap<>();
    private static UniGraph graph;
    private FuseGraphTraversalSource g;

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(CLUSTER_NAME);
        Client client = getClient(CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);

        // 12 spans and 7 logs; payment has spans only, so the two pairs don't hold the same services
        for (int i = 0; i < 12; i++) spans.put("s" + i, SERVICES.get(i % 3));
        for (int i = 0; i < 7; i++) logs.put("l" + i, SERVICES.get(i % 2));
        index(client, SPANS, "spanId", spans);
        index(client, LOGS, "logId", logs);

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
                        new DiscreteElementReduceController(client, configuration, uniGraph, schemaProvider, registry));
            }

            @Override
            public void close() {
            }
        }, new DiscreteTraversalTest.NewStandardStrategyProvider());
    }

    private static void index(Client client, String index, String idField, Map<String, String> docs) {
        if (client.admin().indices().prepareExists(index).get().isExists()) {
            client.admin().indices().prepareDelete(index).get();
        }
        client.admin().indices().prepareCreate(index)
                .setMapping(idField, "type=keyword", "serviceName", "type=keyword")
                .get();
        BulkRequestBuilder bulk = client.prepareBulk();
        docs.forEach((id, service) -> bulk.add(client.prepareIndex(index).setId(id)
                .setSource(idField, id, "serviceName", service)));
        Assert.assertFalse(bulk.get().buildFailureMessage(), bulk.get().hasFailures());
        client.admin().indices().prepareRefresh(index).get();
    }

    private static GraphElementSchemaProvider schema() {
        StaticIndexPartitions spansIndex = new StaticIndexPartitions(SPANS);
        StaticIndexPartitions logsIndex = new StaticIndexPartitions(LOGS);
        GraphElementConstraint isSpan = new GraphElementConstraint.Impl(__.has("spanId", new ExistsP<>()));
        GraphElementConstraint isLog = new GraphElementConstraint.Impl(__.has("logId", new ExistsP<>()));

        GraphVertexSchema span = new GraphVertexSchema.Impl("Span", isSpan, Optional.empty(), Optional.of(spansIndex),
                Collections.singletonList(new GraphElementPropertySchema.Impl("serviceName", "string")));
        GraphVertexSchema log = new GraphVertexSchema.Impl("Log", isLog, Optional.empty(), Optional.of(logsIndex),
                Collections.singletonList(new GraphElementPropertySchema.Impl("serviceName", "string")));

        return new GraphElementSchemaProvider.Impl(
                Arrays.asList(span, log),
                Arrays.asList(hasService("Span", spansIndex, isSpan), hasService("Log", logsIndex, isLog)));
    }

    /** (source)-[HasService]->(Service), stored once in the source document; the service id is serviceName */
    private static GraphEdgeSchema hasService(String source, StaticIndexPartitions index, GraphElementConstraint isSource) {
        return new GraphEdgeSchema.Impl(
                "HasService",
                isSource,
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("_id"), Optional.of(source),
                        Collections.emptyList(), Optional.empty(), Optional.of(index))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("serviceName"), Optional.of("Service"),
                        Collections.emptyList(), Optional.empty(), Optional.empty())),
                Direction.OUT,
                Optional.empty(),
                Optional.empty(),
                Optional.of(index),
                Collections.emptyList(),
                new HashSet<>(Arrays.asList(endA, endB)));
    }

    @Before
    public void before() {
        g = (FuseGraphTraversalSource) graph.traversal();
    }

    private static Set<String> where(Map<String, String> docs, String service) {
        return docs.entrySet().stream().filter(e -> e.getValue().equals(service)).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private static Set<String> ids(Collection<? extends org.apache.tinkerpop.gremlin.structure.Element> elements) {
        return elements.stream().map(e -> e.id().toString()).collect(Collectors.toSet());
    }

    private Vertex service(String id) {
        return g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, id).has(T.label, "Service"))).next();
    }

    // ---------------------------------------------------------------- from the source end: one schema each

    @Test
    public void fromASpanToItsService() {
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, "s4").has(T.label, "Span"))).out("HasService").toList();
        Assert.assertEquals(Collections.singleton(spans.get("s4")), ids(found));
    }

    @Test
    public void fromALogToItsService() {
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, "l3").has(T.label, "Log"))).out("HasService").toList();
        Assert.assertEquals(Collections.singleton(logs.get("l3")), ids(found));
    }

    // ---------------------------------------------------------------- from the target end: every pair

    @Test
    public void everyServiceOnce() {
        Assert.assertEquals(SERVICES.size(), (long) g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Service"))).count().next());
    }

    @Test
    public void fromAServiceToEverySource() {
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, "checkout").has(T.label, "Service")))
                .in("HasService").toList();
        Set<String> expected = new HashSet<>(where(spans, "checkout"));
        expected.addAll(where(logs, "checkout"));
        Assert.assertEquals(expected, ids(found));
        Assert.assertEquals(expected.size(), found.size());
        Assert.assertEquals(new HashSet<>(Arrays.asList("Span", "Log")), found.stream().map(Vertex::label).collect(Collectors.toSet()));
    }

    @Test
    public void fromAServiceToItsSpans() {
        // the shape of MATCH (a:Span)-[:HasService]->(b:Service): the hop back from the service, keeping spans
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, "cart").has(T.label, "Service")))
                .in("HasService").toList();
        found.removeIf(v -> !v.label().equals("Span"));
        Assert.assertEquals(where(spans, "cart"), ids(found));
    }

    @Test
    public void fromAServiceToItsLogs() {
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, "cart").has(T.label, "Service")))
                .in("HasService").toList();
        found.removeIf(v -> !v.label().equals("Log"));
        Assert.assertEquals(where(logs, "cart"), ids(found));
    }

    @Test
    public void aServiceWithSpansOnly() {
        // payment is in the spans index only: the logs' pair finds nothing, the spans' pair everything
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, "payment").has(T.label, "Service")))
                .in("HasService").toList();
        Assert.assertEquals(where(spans, "payment"), ids(found));
    }

    @Test
    public void edgesFromEveryServiceKeepTheirSourceType() {
        List<Edge> edges = g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Service"))).inE("HasService").toList();
        Assert.assertEquals(spans.size() + logs.size(), edges.size());
        Map<String, Long> bySource = edges.stream().collect(Collectors.groupingBy(e -> e.outVertex().label(), Collectors.counting()));
        Assert.assertEquals(Long.valueOf(spans.size()), bySource.get("Span"));
        Assert.assertEquals(Long.valueOf(logs.size()), bySource.get("Log"));
    }

    @Test
    public void spansToTheirServiceAndBackToItsLogs() {
        // span -> its service -> the logs of that service: the second hop needs the logs' pair
        List<Vertex> found = g.V().has(CONSTRAINT, Constraint.by(__.has(T.id, "s1").has(T.label, "Span")))
                .out("HasService")
                .in("HasService").toList();
        found.removeIf(v -> !v.label().equals("Log"));
        Assert.assertEquals(where(logs, spans.get("s1")), ids(found));
    }
}
