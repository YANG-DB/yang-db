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
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.SearchType;
import org.opensearch.common.xcontent.XContentType;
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
 * A relationship between two entities of the same kind stored in one of them (ROADMAP S2: span -> parent span by
 * parentSpanId), with the vertex id in a document field (spanId) and random document _ids. Reading it from the
 * parent's side must search for the children: the parent has the far end's id field (spanId) too, as its own id.
 */
public class SpanTreeTraversalTest {
    private static final String CLUSTER_NAME = "knowledge";
    private static final String INDEX = "span_tree";
    private static UniGraph graph;

    //   root
    //   ├── a
    //   │   └── a1
    //   └── b
    private static final String[][] SPANS = {{"root", ""}, {"a", "root"}, {"b", "root"}, {"a1", "a"}};

    @BeforeClass
    public static void setup() throws Exception {
        GlobalElasticEmbeddedNode.getInstance(CLUSTER_NAME);
        Client client = getClient(CLUSTER_NAME, ElasticEmbeddedNode.TRANSPORT_PORT);
        if (client.admin().indices().prepareExists(INDEX).get().isExists()) {
            client.admin().indices().prepareDelete(INDEX).get();
        }
        client.admin().indices().prepareCreate(INDEX).setMapping("spanId", "type=keyword", "parentSpanId", "type=keyword", "serviceName", "type=keyword").get();
        BulkRequestBuilder bulk = client.prepareBulk();
        for (String[] span : SPANS) {
            bulk.add(client.prepareIndex(INDEX).setId(UUID.randomUUID().toString()).setSource(
                    "{\"spanId\":\"" + span[0] + "\",\"parentSpanId\":\"" + span[1] + "\",\"serviceName\":\"svc-" + span[0] + "\"}", XContentType.JSON));
        }
        Assert.assertFalse(bulk.get().hasFailures());
        client.admin().indices().prepareRefresh(INDEX).get();

        StaticIndexPartitions index = new StaticIndexPartitions(INDEX);
        GraphElementConstraint isSpan = new GraphElementConstraint.Impl(__.has("spanId", new ExistsP<>()));
        GraphVertexSchema span = new GraphVertexSchema.Impl("Span", isSpan, Optional.empty(), Optional.of(index),
                Collections.singletonList(new GraphElementPropertySchema.Impl("serviceName", "string")), Optional.of("spanId"));
        GraphEdgeSchema childOf = new GraphEdgeSchema.Impl("ChildOf", isSpan,
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("spanId"), Optional.of("Span"), Collections.emptyList(), Optional.empty(), Optional.of(index))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("parentSpanId"), Optional.of("Span"), Collections.emptyList(), Optional.empty(), Optional.empty())),
                Direction.OUT, Optional.empty(), Optional.empty(), Optional.of(index), Collections.emptyList(),
                new HashSet<>(Arrays.asList(endA, endB)));
        GraphElementSchemaProvider schemaProvider = new GraphElementSchemaProvider.Impl(Collections.singletonList(span), Collections.singletonList(childOf));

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

    private static Set<String> ids(List<Vertex> vertices) {
        return vertices.stream().map(v -> v.id().toString()).collect(Collectors.toSet());
    }

    private FuseGraphTraversalSource g() {
        return (FuseGraphTraversalSource) graph.traversal();
    }

    @Test
    public void childrenOfASpan() {
        // the span was fetched with its properties (spanId among them), as the planner's type filter does
        List<Vertex> children = g().V().has(CONSTRAINT, Constraint.by(__.has(T.id, "root").has(T.label, "Span")))
                .has("serviceName", com.yangdb.fuse.unipop.predicates.SelectP.raw("serviceName"))
                .in("ChildOf").toList();
        Assert.assertEquals(new HashSet<>(Arrays.asList("a", "b")), ids(children));
    }

    @Test
    public void grandchildren() {
        Assert.assertEquals(Collections.singleton("a1"),
                ids(g().V().has(CONSTRAINT, Constraint.by(__.has(T.id, "root").has(T.label, "Span"))).in("ChildOf").in("ChildOf").toList()));
    }

    @Test
    public void parentOfASpan() {
        Assert.assertEquals(Collections.singleton("a"),
                ids(g().V().has(CONSTRAINT, Constraint.by(__.has(T.id, "a1").has(T.label, "Span"))).out("ChildOf").toList()));
    }
}
