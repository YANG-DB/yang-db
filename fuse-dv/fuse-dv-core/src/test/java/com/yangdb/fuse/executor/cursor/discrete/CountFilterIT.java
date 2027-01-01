package com.yangdb.fuse.executor.cursor.discrete;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.executor.ontology.discrete.M1ElasticUniGraphProvider;
import com.yangdb.fuse.executor.opensearch.CountingClient;
import com.yangdb.fuse.executor.opensearch.PointInTimeCursorDriver;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.opensearch.client.ClientFactory;
import com.yangdb.fuse.test.framework.index.ElasticEmbeddedNode;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProvider;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import com.yangdb.test.BaseITMarker;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.opensearch.action.admin.indices.delete.DeleteIndexRequest;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.CreatePitAction;
import org.opensearch.action.search.CreatePitRequest;
import org.opensearch.action.search.DeletePitAction;
import org.opensearch.action.search.DeletePitRequest;
import org.opensearch.action.search.SearchType;
import org.opensearch.action.support.IndicesOptions;
import org.opensearch.action.support.WriteRequest;
import org.opensearch.common.settings.Settings;
import org.opensearch.common.unit.TimeValue;
import org.opensearch.common.xcontent.XContentType;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.transport.client.Client;
import org.unipop.configuration.UniGraphConfiguration;
import org.unipop.process.predicate.CountFilterP;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

import static com.yangdb.fuse.dispatcher.driver.CursorDriverBase.CONTEXT;
import static com.yangdb.fuse.executor.TestSuiteIndexProviderSuite.client;
import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static org.junit.Assert.*;

/**
 * {@code (p:Person)-[k:Know]->(:Person) WHERE count(k) > 1} on relationship documents in the engine's layout: its first
 * search groups them by {@code entityA.id} and keeps the persons of the groups, its second reads those persons' matches.
 */
public class CountFilterIT implements BaseITMarker {
    private static final String INDEX = "count_filter_it";
    private static final String OPEN = "count_filter_open_it";
    private static final String OTHER = "count_filter_other_it";
    private static final String CURSOR = PointInTimes.cursorContext("countFilterQuery", "1");

    private static Client rest;
    private int bulk = 1000;
    /** where the relationships are read from */
    private String relationships = INDEX;

    @BeforeClass
    public static void connect() {
        rest = ClientFactory.remote(new String[]{"localhost"}, ElasticEmbeddedNode.HTTP_PORT, Settings.EMPTY);
    }

    @AfterClass
    public static void disconnect() {
        rest.close();
    }

    @After
    public void tearDown() {
        PointInTimes.release(CURSOR);
        client.admin().indices().delete(new DeleteIndexRequest(INDEX)).actionGet();
    }

    //region the graph
    /** persons 1 to this many, without relationships; {@code entityA.id} is a field of this type */
    private static void persons(String idType, int count) {
        client.admin().indices().prepareDelete(INDEX).setIndicesOptions(IndicesOptions.lenientExpandOpen()).get();
        client.admin().indices().prepareCreate(INDEX).setSettings(Settings.builder().put("number_of_shards", 3)
                .put("number_of_replicas", 0).build()).setMapping(("{'properties':{'type':{'type':'keyword'},'direction':{'type':'keyword'},"
                + "'entityA':{'properties':{'id':{'type':'" + idType + "'},'type':{'type':'keyword'}}},"
                + "'entityB':{'properties':{'id':{'type':'" + idType + "'},'type':{'type':'keyword'}}}}}").replace('\'', '"')).get();
        BulkRequestBuilder persons = client.prepareBulk().setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE);
        for (int i = 1; i <= count; i++) {
            persons.add(client.prepareIndex(INDEX).setId(String.valueOf(i)).setSource("type", "Person"));
        }
        assertFalse(persons.get().hasFailures());
    }

    /** the ids as the documents write them: {@code 5} or {@code '5'} */
    private static void knows(String from, String... to) {
        for (String end : to) {
            client.prepareIndex(INDEX).setId(from + "-" + end).setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE)
                    .setSource(("{'type':'Know','direction':'out','entityA':{'id':" + from + ",'type':'Person'},"
                            + "'entityB':{'id':" + end + ",'type':'Person'}}").replace('\'', '"'), XContentType.JSON).get();
        }
    }

    private static void forgets(String from, String to) {
        client.prepareDelete(INDEX, from + "-" + to).setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE).get();
    }

    private GraphElementSchemaProvider schema() {
        StaticIndexPartitions index = new StaticIndexPartitions(INDEX);
        return new GraphElementSchemaProvider.Impl(Collections.singletonList(new GraphVertexSchema.Impl("Person", index)),
                Collections.singletonList(new GraphEdgeSchema.Impl("Know", Optional.of(end("entityA.id")), Optional.of(end("entityB.id")),
                        Direction.OUT, Optional.of(new GraphEdgeSchema.DirectionSchema.Impl("direction", "out", "in")), new StaticIndexPartitions(relationships))));
    }

    private static GraphEdgeSchema.End end(String idField) {
        return new GraphEdgeSchema.End.Impl(Collections.singletonList(idField), Optional.of("Person"));
    }

    /** the relationships of the persons who have more than one, as the planner asks for them */
    private GraphTraversal<?, Edge> knowMoreThanOne(Client client) throws Exception {
        OpensearchGraphConfiguration configuration = new OpensearchGraphConfiguration();
        configuration.setElasticGraphDefaultSearchSize(10_000);
        configuration.setElasticGraphMaxSearchSize(10_000);
        configuration.setElasticGraphScrollSize(1000);
        configuration.setElasticGraphScrollTime(60_000);
        UniGraphConfiguration bulks = new UniGraphConfiguration();
        bulks.setBulkMax(bulk);
        bulks.setBulkStart(bulk);
        GraphElementSchemaProvider schema = schema();
        GraphTraversal<?, Edge> traversal = new M1ElasticUniGraphProvider(client, configuration, bulks, o -> schema,
                c -> SearchOrderProvider.of(SearchOrderProvider.EMPTY, SearchType.DEFAULT), new MetricRegistry())
                .getGraph(new Ontology()).traversal().V().has(CONSTRAINT, Constraint.by(__.start().has(T.label, "Person")))
                .outE().has(CONSTRAINT, Constraint.by(__.start().and(__.start().has(T.label, "Know"),
                        __.start().has(GlobalConstants.EdgeSchema.SOURCE_ID, CountFilterP.gt(1)))));
        traversal.asAdmin().getSideEffects().register(CONTEXT, () -> CURSOR, null);
        return traversal;
    }

    private static String match(Edge know) {
        return know.outVertex().id() + "-" + know.inVertex().id();
    }

    private static String matches(GraphTraversal<?, Edge> traversal) {
        TreeSet<String> matches = new TreeSet<>();
        traversal.forEachRemaining(know -> assertTrue("no match twice", matches.add(match(know))));
        return matches.toString();
    }

    private static void openPointInTime(String... indices) {
        String pit = client.execute(CreatePitAction.INSTANCE, new CreatePitRequest(TimeValue.timeValueMinutes(1), false, indices))
                .actionGet().getId();
        PointInTimes.register(CURSOR, new PointInTimes.Handle(pit, 60_000, answered -> { },
                () -> client.execute(DeletePitAction.INSTANCE, new DeletePitRequest(pit)).actionGet()));
    }
    //endregion

    /** Q134 */
    @Test
    public void testACountFilterFindsTheNodesWhoseIdIsInAFieldOfAnyType() throws Exception {
        for (String type : Arrays.asList("keyword", "long", "integer", "double")) {
            for (String quote : Arrays.asList("'", "")) {
                persons(type, 6);
                knows(quote + "5" + quote, quote + "1" + quote, quote + "2" + quote);
                knows(quote + "6" + quote, quote + "1" + quote);
                assertEquals(type + " " + quote, "[5-1, 5-2]", matches(knowMoreThanOne(rest)));
            }
        }
    }

    /** the Point in Time of a query over several indices, whose id fields may be of different types */
    @Test
    public void testACountFilterOnAPointInTimeIsOfItsOwnIndexOnly() throws Exception {
        persons("keyword", 2);
        knows("'1'", "'1'", "'2'");
        knows("'2'", "'1'");
        try {
            client.admin().indices().prepareCreate(OTHER).setSettings(Settings.builder().put("number_of_shards", 3).build())
                    .setMapping("{\"properties\":{\"type\":{\"type\":\"keyword\"},\"entityA\":{\"properties\":{\"id\":{\"type\":\"long\"}}}}}").get();
            for (int i = 0; i < 9; i++) {
                client.prepareIndex(OTHER).setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE)
                        .setSource("{\"type\":\"Know\",\"direction\":\"out\",\"entityA\":{\"id\":2}}", XContentType.JSON).get();
            }
            openPointInTime(INDEX, OTHER);
            for (int i = 0; i < 20; i++) {
                assertEquals("[1-1, 1-2]", matches(knowMoreThanOne(rest)));
            }
        } finally {
            client.admin().indices().delete(new DeleteIndexRequest(OTHER)).actionGet();
        }
    }

    /** Q151: the persons are of the index, their relationships of an alias that hides some */
    @Test
    public void testACountFilterOnAPointInTimeCountsThroughTheFilterOfAnAlias() throws Exception {
        persons("keyword", 2);
        knows("'1'", "'1'", "'9'");
        knows("'2'", "'1'", "'2'", "'9'");
        client.admin().indices().prepareAliases()
                .addAlias(INDEX, OPEN, QueryBuilders.boolQuery().mustNot(QueryBuilders.termQuery("entityB.id", "9"))).get();
        relationships = OPEN;
        assertEquals("[2-1, 2-2]", matches(knowMoreThanOne(rest)));
        EntityOp person = new EntityOp(new AsgEBase<>(new ETyped(1, "p", "Person", 0)));
        PointInTimeCursorDriver.open(rest, schema(), "countFilterQuery",
                new Plan(person, new RelationOp(new AsgEBase<>(new Rel(2, "Know", Rel.Direction.R, "k", 3))), person));
        assertTrue(PointInTimes.get(CURSOR).isPresent());
        forgets("'2'", "'2'");
        assertEquals("[2-1, 2-2]", matches(knowMoreThanOne(rest)));
    }

    @Test
    public void testACountFilterThatNoNodePassesHasNoMatches() throws Exception {
        persons("keyword", 3);
        knows("'1'", "'2'");
        knows("'2'", "'3'");
        assertEquals("[]", matches(knowMoreThanOne(rest)));
    }

    /** Q132 */
    @Test
    public void testPagesOfAConsistentCursorKeepTheirCountsWhileDocumentsChange() throws Exception {
        List<String> persons = Arrays.asList("1", "2", "3", "4");
        persons("keyword", 4);
        for (String person : persons) {
            knows("'" + person + "'", "'1'", "'2'");
        }
        openPointInTime(INDEX);
        bulk = 1; // the persons of one search, so every page counts again
        GraphTraversal<?, Edge> cursor = knowMoreThanOne(rest);
        TreeSet<String> read = new TreeSet<>();
        read.add(match(cursor.next()));
        for (String person : persons) {
            forgets("'" + person + "'", "'2'"); // no person has more than one any more
        }
        cursor.forEachRemaining(know -> read.add(match(know)));
        assertEquals("the matches of the moment the cursor was opened", "[1-1, 1-2, 2-1, 2-2, 3-1, 3-2, 4-1, 4-2]", read.toString());

        PointInTimes.release(CURSOR);
        assertEquals("a cursor without a Point in Time sees the change", "[]", matches(knowMoreThanOne(rest)));
    }
}
