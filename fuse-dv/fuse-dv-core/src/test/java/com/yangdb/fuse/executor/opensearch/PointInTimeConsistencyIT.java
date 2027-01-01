package com.yangdb.fuse.executor.opensearch;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.provision.ScrollProvisioning;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProvider;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import com.yangdb.test.BaseITMarker;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.unipop.controller.discrete.DerivedVertexSearch;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.opensearch.OpenSearchStatusException;
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.admin.indices.get.GetIndexAction;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.core.rest.RestStatus;
import org.opensearch.transport.client.Client;
import org.opensearch.transport.client.FilterClient;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.action.admin.indices.delete.DeleteIndexRequest;
import org.opensearch.action.admin.indices.exists.indices.IndicesExistsRequest;
import org.opensearch.action.bulk.BulkRequestBuilder;
import org.opensearch.action.search.CreatePitAction;
import org.opensearch.action.search.CreatePitRequest;
import org.opensearch.action.search.DeletePitAction;
import org.opensearch.action.search.DeletePitRequest;
import org.opensearch.action.search.SearchType;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.support.IndicesOptions;
import org.opensearch.action.support.WriteRequest;
import org.opensearch.common.settings.Settings;
import org.opensearch.common.unit.TimeValue;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static com.yangdb.fuse.executor.TestSuiteIndexProviderSuite.client;

/**
 * ROADMAP 7.8: the searches of a consistent cursor all read its Point in Time, so a write between two of them is not
 * seen; without one, the later search sees it. Runs against the suite's OpenSearch through the REST bridge (which
 * forwards the PIT actions) and the engine's own search iterator, paging with search_after.
 */
public class PointInTimeConsistencyIT implements BaseITMarker {
    private static final String INDEX = "pit_consistency_it";
    private static final String FLIGHTS = "pit_flights_it";
    private static final String OPEN_FLIGHTS = "pit_open_flights_it";
    private static final String WEATHER = "pit_weather_it";
    private static final String CONSISTENT = PointInTimes.cursorContext("pitQuery", "1");
    private static final String NOT_CONSISTENT = PointInTimes.cursorContext("scrollQuery", "1");

    @Before
    public void setUp() {
        dropIndex();
        write(0, 30);
    }

    @After
    public void tearDown() {
        PointInTimes.releaseQuery("pitQuery");
        dropIndex();
    }

    @Test
    public void aConsistentCursorDoesNotSeeWritesMadeBetweenItsSearches() {
        String pit = client.execute(CreatePitAction.INSTANCE,
                new CreatePitRequest(TimeValue.timeValueMinutes(1), false, INDEX)).actionGet().getId();
        PointInTimes.register(CONSISTENT, new PointInTimes.Handle(pit, 60_000, answered -> { },
                () -> client.execute(DeletePitAction.INSTANCE, new DeletePitRequest(pit)).actionGet()));

        // page size 7: several search_after pages per search
        Assert.assertEquals("first search of the cursor", 30, read(CONSISTENT).size());

        write(30, 35); // five more documents, visible to new searches at once (refreshed)

        Set<String> again = read(CONSISTENT);
        Assert.assertEquals("a later search of the same consistent cursor sees its snapshot", 30, again.size());
        Assert.assertFalse(again.contains("30"));
        Assert.assertEquals("a cursor without a Point in Time sees the write", 35, read(NOT_CONSISTENT).size());

        PointInTimes.release(CONSISTENT);
        Assert.assertFalse(PointInTimes.get(CONSISTENT).isPresent());
    }

    /** Q132: an Airport is derived from two indices, whose ids are of different types */
    @Test
    public void testADerivedEntityIsReadFromTheSnapshotOfAllItsIndices() {
        try {
            airports(FLIGHTS, "keyword", "1", "2");
            airports(WEATHER, "long", "2", "3");
            GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(Collections.emptyList(),
                    Arrays.asList(airportOf("To", FLIGHTS), airportOf("Of", WEATHER)));
            String pit = client.execute(CreatePitAction.INSTANCE,
                    new CreatePitRequest(TimeValue.timeValueMinutes(1), false, FLIGHTS, WEATHER)).actionGet().getId();
            PointInTimes.register(CONSISTENT, new PointInTimes.Handle(pit, 60_000, answered -> { },
                    () -> client.execute(DeletePitAction.INSTANCE, new DeletePitRequest(pit)).actionGet()));
            client.prepareDelete(WEATHER, "3").setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE).get();
            for (int i = 0; i < 20; i++) {
                Assert.assertEquals("[1, 2, 3]", airports(schema, CONSISTENT));
            }
            Assert.assertEquals("[1, 2]", airports(schema, NOT_CONSISTENT));
        } finally {
            client.admin().indices().prepareDelete(FLIGHTS, WEATHER).setIndicesOptions(IndicesOptions.lenientExpandOpen()).get();
        }
    }

    /** Q151: OpenSearch drops the filter of an alias when the Point in Time is opened on its index too */
    @Test
    public void testADerivedEntityIsReadThroughTheFilterOfAnAlias() {
        try {
            airports(FLIGHTS, "keyword", "1", "9");
            client.prepareIndex(FLIGHTS).setId("of").setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE)
                    .setSource("type", "Of", "airport", "2").get();
            client.admin().indices().prepareAliases()
                    .addAlias(FLIGHTS, OPEN_FLIGHTS, QueryBuilders.boolQuery().mustNot(QueryBuilders.termQuery("airport", "9"))).get();
            GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(Collections.emptyList(),
                    Arrays.asList(airportOf("To", OPEN_FLIGHTS), airportOf("Of", FLIGHTS)));
            Assert.assertEquals("[1, 2]", airports(schema, NOT_CONSISTENT));
            Plan plan = new Plan(new EntityOp(new AsgEBase<>(new ETyped(1, "a", "Airport", 0))));
            PointInTimeCursorDriver.open(client, schema, "pitQuery", plan);
            Assert.assertTrue(PointInTimes.get(CONSISTENT).isPresent());
            client.prepareDelete(FLIGHTS, "1").setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE).get();
            Assert.assertEquals("[1, 2]", airports(schema, CONSISTENT));
            String pit = PointInTimes.get(CONSISTENT).get().getId();
            PointInTimes.forget(CONSISTENT);
            PointInTimeCursorDriver.resume(client, schema, "pitQuery", plan, pit);
            Assert.assertEquals("in another engine task", "[1, 2]", airports(schema, CONSISTENT));
        } finally {
            client.admin().indices().prepareDelete(FLIGHTS).setIndicesOptions(IndicesOptions.lenientExpandOpen()).get();
        }
    }

    /** a role that may not read the aliases: no rows are better than those an alias hides, and nothing stays open */
    @Test
    public void testNoPointInTimeStaysOpenWhenTheAliasesAreRefused() {
        List<ActionType<?>> sent = new ArrayList<>();
        Client refusing = new FilterClient(client) {
            @Override
            protected <Q extends ActionRequest, R extends ActionResponse> void doExecute(ActionType<R> action, Q request, ActionListener<R> listener) {
                sent.add(action);
                listener.onFailure(new OpenSearchStatusException("no permissions for [" + action.name() + "]", RestStatus.FORBIDDEN));
            }
        };
        GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(Collections.emptyList(),
                Arrays.asList(airportOf("To", FLIGHTS), airportOf("Of", WEATHER)));
        try {
            PointInTimeCursorDriver.open(refusing, schema, "pitQuery", new Plan(new EntityOp(new AsgEBase<>(new ETyped(1, "a", "Airport", 0)))));
            Assert.fail("the aliases were refused");
        } catch (OpenSearchStatusException e) {
            Assert.assertEquals(RestStatus.FORBIDDEN, e.status());
        }
        Assert.assertEquals(Collections.singletonList(GetIndexAction.INSTANCE), sent);
        Assert.assertFalse(PointInTimes.get(CONSISTENT).isPresent());
    }

    /** two aliases of two indices, each with its own filter, and names that are no alias */
    @Test
    public void testEveryAliasKeepsItsOwnFilter() {
        try {
            airports(FLIGHTS, "keyword", "1", "2", "3", "9");
            airports(WEATHER, "keyword", "4", "9");
            client.admin().indices().prepareAliases().addAlias(new String[]{FLIGHTS, WEATHER}, OPEN_FLIGHTS,
                            QueryBuilders.boolQuery().mustNot(QueryBuilders.termQuery("airport", "9")))
                    .addAlias(FLIGHTS, "pit_first_flight_it", QueryBuilders.termQuery("airport", "1")).get();
            GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(Collections.emptyList(), Arrays.asList(
                    airportOf("To", OPEN_FLIGHTS), airportOf("Of", "pit_first_flight_it"), airportOf("No", "pit_weath*"), airportOf("No", "pit_missing_it")));
            PointInTimeCursorDriver.open(client, schema, "pitQuery", new Plan(new EntityOp(new AsgEBase<>(new ETyped(1, "a", "Airport", 0)))));
            Assert.assertEquals("[1, 2, 3]", airports(schema, CONSISTENT));
            PointInTimes.Handle pit = PointInTimes.get(CONSISTENT).get();
            Assert.assertEquals(new TreeSet<>(Arrays.asList(OPEN_FLIGHTS, "pit_first_flight_it")), new TreeSet<>(pit.getAliasQueries().keySet()));
            Assert.assertEquals(4, throughThePointInTime(pit, OPEN_FLIGHTS));
            Assert.assertEquals(1, throughThePointInTime(pit, "pit_first_flight_it"));
            Assert.assertEquals(2, throughThePointInTime(pit, "pit_weath*"));
        } finally {
            client.admin().indices().prepareDelete(FLIGHTS, WEATHER).setIndicesOptions(IndicesOptions.lenientExpandOpen()).get();
        }
    }

    private static int throughThePointInTime(PointInTimes.Handle pit, String name) {
        SearchRequestBuilder search = client.prepareSearch(name).setQuery(QueryBuilders.matchAllQuery());
        SearchHitScrollIterable.readPointInTime(search, pit);
        return search.get().getHits().getHits().length;
    }

    private static void airports(String index, String idType, String... ids) {
        client.admin().indices().prepareCreate(index).setSettings(Settings.builder().put("number_of_shards", 3).build())
                .setMapping("{\"properties\":{\"type\":{\"type\":\"keyword\"},\"airport\":{\"type\":\"" + idType + "\"}}}").get();
        for (String id : ids) {
            client.prepareIndex(index).setId(id).setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE)
                    .setSource("type", index.equals(FLIGHTS) ? "To" : "Of", "airport", id).get();
        }
    }

    private static GraphEdgeSchema airportOf(String label, String index) {
        return new GraphEdgeSchema.Impl(label, Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("_id"), Optional.of(label))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("airport"), Optional.of("Airport"))),
                Direction.OUT, Optional.empty(), new StaticIndexPartitions(index));
    }

    private static String airports(GraphElementSchemaProvider schema, String cursorContext) {
        Set<String> ids = new TreeSet<>();
        new DerivedVertexSearch(client, null, schema, PointInTimes.get(cursorContext))
                .search(Collections.singleton("Airport"), Optional.empty(), 0).forEachRemaining(airport -> ids.add(airport.id().toString()));
        return ids.toString();
    }

    private Set<String> read(String cursorContext) {
        Set<String> ids = new HashSet<>();
        SearchHitScrollIterable hits = new SearchHitScrollIterable(
                client,
                new ScrollProvisioning.MetricRegistryScrollProvisioning(new MetricRegistry(), cursorContext),
                client.prepareSearch(INDEX).setQuery(QueryBuilders.matchAllQuery()),
                SearchOrderProvider.of(SearchOrderProvider.EMPTY, SearchType.DEFAULT),
                Long.MAX_VALUE, 7, 60_000);
        for (SearchHit hit : hits) {
            Assert.assertTrue("no hit twice: " + hit.getId(), ids.add(hit.getId()));
        }
        return ids;
    }

    private static void write(int from, int to) {
        BulkRequestBuilder bulk = client.prepareBulk().setRefreshPolicy(WriteRequest.RefreshPolicy.IMMEDIATE);
        for (int i = from; i < to; i++) {
            bulk.add(client.prepareIndex(INDEX).setId(String.valueOf(i))
                    .setSource(Collections.singletonMap("type", "Dragon")));
        }
        Assert.assertFalse(bulk.get().hasFailures());
    }

    private static void dropIndex() {
        if (client.admin().indices().exists(new IndicesExistsRequest(INDEX)).actionGet().isExists()) {
            client.admin().indices().delete(new DeleteIndexRequest(INDEX)).actionGet();
        }
    }
}
