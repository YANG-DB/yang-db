package com.yangdb.fuse.executor.resource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.driver.CursorDriverBase;
import com.yangdb.fuse.dispatcher.driver.PageDriverBase;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStoreFactory;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.CsvQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.dispatcher.resource.store.SystemResourceKind;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.executor.projection.ProjectionReader;
import com.yangdb.test.BaseITMarker;
import org.junit.After;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.OpenSearchException;
import org.opensearch.action.ActionRequest;
import org.opensearch.action.ActionType;
import org.opensearch.action.admin.indices.delete.DeleteIndexRequest;
import org.opensearch.action.admin.indices.exists.indices.IndicesExistsRequest;
import org.opensearch.action.update.UpdateRequest;
import org.opensearch.core.action.ActionListener;
import org.opensearch.core.action.ActionResponse;
import org.opensearch.transport.client.Client;
import org.opensearch.transport.client.FilterClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.yangdb.fuse.dispatcher.cursor.CompositeCursorFactory;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.CursorLease;
import com.yangdb.fuse.dispatcher.resource.CursorPosition;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.StorageType;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;

import static com.yangdb.fuse.executor.TestSuiteIndexProviderSuite.client;
import static com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.StorageType._stored;

/**
 * The stored-query system index ({@code fuse_system}) on an untyped (OpenSearch 2.x) cluster: query documents carry
 * {@link SystemResourceKind#FIELD} = {@link SystemResourceKind#QUERY}, reads only return that kind, and documents
 * written by a 1.3-era YANG-DB (no kind field; they had the mapping type "resource") are still read.
 */
public class PersistentResourceStoreIT implements BaseITMarker {

    private PersistentResourceStore store;

    @Before
    public void setUp() {
        dropSystemIndex();
        store = new PersistentResourceStore(() -> client, new ObjectMapper(), Collections.emptySet());
    }

    @After
    public void tearDown() {
        dropSystemIndex();
    }

    @Test
    public void storedQueryRoundTripsWithKind() {
        //the first call creates the system index (with the kind mapping)
        Assert.assertTrue(store.getQueryResources().isEmpty());
        Assert.assertTrue(store.addQueryResource(queryResource("q1", "first")));
        refresh();

        Map<String, Object> source = client.prepareGet(PersistentResourceStore.SYSTEM, "q1").get().getSource();
        Assert.assertEquals(SystemResourceKind.QUERY, source.get(SystemResourceKind.FIELD));

        Optional<QueryResource> found = store.getQueryResource("q1");
        Assert.assertTrue(found.isPresent());
        Assert.assertEquals("first", found.get().getQueryMetadata().getName());
        Assert.assertEquals(1, store.getQueryResources().size());

        Assert.assertTrue(store.deleteQueryResource("q1"));
        refresh();
        Assert.assertFalse(store.getQueryResource("q1").isPresent());
    }

    @Test
    public void otherKindsAreIgnored() {
        store.getQueryResources();
        Assert.assertTrue(store.addQueryResource(queryResource("q1", "first")));
        Map<String, Object> other = new HashMap<>();
        other.put(SystemResourceKind.FIELD, SystemResourceKind.NODE);
        other.put(PersistentResourceStore.NAME, "not a query");
        client.prepareIndex(PersistentResourceStore.SYSTEM).setId("n1").setSource(other).get();
        refresh();

        Assert.assertEquals(1, store.getQueryResources().size());
        Assert.assertFalse(store.getQueryResource("n1").isPresent());
        Assert.assertFalse("a document of another kind is not deleted", store.deleteQueryResource("n1"));
        Assert.assertTrue(client.prepareGet(PersistentResourceStore.SYSTEM, "n1").get().isExists());
    }

    @Test
    public void legacyDocumentWithoutKindIsStillRead() throws Exception {
        store.getQueryResources();
        ObjectMapper mapper = new ObjectMapper();
        QueryResource resource = queryResource("legacy", "old");
        Map<String, Object> legacy = new HashMap<>();
        legacy.put(PersistentResourceStore.NAME, "old");
        legacy.put(PersistentResourceStore.TTL, 1000L);
        legacy.put(PersistentResourceStore.CREATION_TIME, 1L);
        legacy.put(PersistentResourceStore.REQUEST, mapper.writeValueAsString(resource.getRequest()));
        legacy.put(PersistentResourceStore.QUERY, mapper.writeValueAsString(resource.getQuery()));
        legacy.put(PersistentResourceStore.ASG, "null");
        client.prepareIndex(PersistentResourceStore.SYSTEM).setId("legacy").setSource(legacy).get();
        refresh();

        Assert.assertTrue(store.getQueryResource("legacy").isPresent());
        Assert.assertEquals(1, store.getQueryResources().size());
    }

    /** a restarted service: a new store (and mapper) over the same index */
    private PersistentResourceStore restarted() {
        return new PersistentResourceStore(() -> client, new ObjectMapper(), Collections.singleton(
                new CompositeCursorFactory.Binding(CreatePathsCursorRequest.CursorType, CreatePathsCursorRequest.class, null)));
    }

    @Test
    public void testVolatileQueryAndItsCursorSurviveARestart() {
        store.getQueryResources();
        QueryResource volatileQuery = queryResource("v1", "volatile", StorageType._volatile);
        Assert.assertTrue(store.addQueryResource(volatileQuery));
        Assert.assertTrue(store.addCursorResource("v1", new CursorResource("1", null, null, new CreatePathsCursorRequest(new CreatePageRequest(7)))));
        refresh();

        PersistentResourceStore afterRestart = restarted();
        Optional<QueryResource> found = afterRestart.getQueryResource("v1");
        Assert.assertTrue(found.isPresent());
        Assert.assertEquals(StorageType._volatile, found.get().getQueryMetadata().getStorageType());
        Assert.assertEquals(1, afterRestart.getQueryResources().size());

        Optional<PersistentResourceStore.CursorDefinition> cursor = afterRestart.getCursorDefinition("v1", "1");
        Assert.assertTrue(cursor.isPresent());
        Assert.assertEquals("open", cursor.get().getState());
        Assert.assertTrue(cursor.get().getRequest() instanceof CreatePathsCursorRequest);
        Assert.assertEquals(1, afterRestart.getCursorDefinitions("v1").size());
        //cursor documents are not queries
        Assert.assertEquals(1, afterRestart.getQueryResources().size());
        Assert.assertFalse(afterRestart.getQueryResource("v1/1").isPresent());
    }

    @Test
    public void testSystemIndexMappingIsVersioned() {
        store.getQueryResources();
        Object meta = client.admin().indices().prepareGetMappings(PersistentResourceStore.SYSTEM).get()
                .mappings().get(PersistentResourceStore.SYSTEM).sourceAsMap().get("_meta");
        Assert.assertEquals(SystemResourceKind.MAPPING_VERSION,
                ((Map<?, ?>) meta).get(SystemResourceKind.MAPPING_VERSION_FIELD));
    }

    @Test
    public void testExpiredVolatileQueryIsNotServed() {
        store.getQueryResources();
        Query query = Query.Builder.instance().withName("old").withOnt("Dragons").build();
        QueryMetadata metadata = new QueryMetadata(StorageType._volatile, "old", "old", false, 1L, 10L);
        store.addQueryResource(new QueryResource(new CreateQueryRequest("old", "old", query), query, null, metadata, PlanWithCost.EMPTY_PLAN));
        refresh();
        Assert.assertFalse(store.getQueryResource("old").isPresent());
        Assert.assertTrue(store.getQueryResources().isEmpty());
    }

    @Test
    public void testCursorDeleteAndMissingCursor() {
        store.getQueryResources();
        store.addQueryResource(queryResource("v1", "volatile", StorageType._volatile));
        store.addCursorResource("v1", new CursorResource("1", null, null, new CreatePathsCursorRequest(new CreatePageRequest(7))));
        Assert.assertTrue(restarted().deleteCursorResource("v1", "1"));
        Assert.assertFalse(restarted().deleteCursorResource("v1", "1"));
        Assert.assertFalse(restarted().getCursorDefinition("v1", "nope").isPresent());
    }

    /** an engine task: its own stores (memory first, then the system index) and page driver, on the shared node */
    private static final class Engine {
        final ResourceStoreFactory store;
        final PageDriverBase pages;
        final CursorDriverBase cursors;

        Engine(PersistentResourceStore persistent) {
            store = new ResourceStoreFactory(persistent);
            pages = new PageDriverBase(store, new DefaultAppUrlSupplier("/fuse"), null) {
                @Override
                protected PageResource<QueryResultBase> createResource(QueryResource queryResource, CursorResource cursorResource, String pageId, int pageSize) {
                    AssignmentsQueryResult rows = AssignmentsQueryResult.Builder.instance()
                            .withAssignment(Assignment.Builder.instance().withEntity(Entity.Builder.instance()
                                    .withEType("Dragon").withEID("Dragon_" + pageId)
                                    .withETag(new java.util.HashSet<>(Collections.singleton("A"))).build()).build())
                            .build();
                    return new PageResource<QueryResultBase>(pageId, rows, pageSize, 12).withActualSize(1).available();
                }
            };
            final PageDriverBase enginePages = pages;
            cursors = new CursorDriverBase(new com.codahale.metrics.MetricRegistry(), store, new DefaultAppUrlSupplier("/fuse")) {
                {
                    this.pageDriver = enginePages;
                }

                @Override
                protected CursorResource createResource(QueryResource queryResource, String cursorId, CreateCursorRequest cursorRequest) {
                    return new CursorResource(cursorId, CURSOR, null, cursorRequest);
                }

                @Override
                public CursorResource resume(QueryResource query, CursorResource saved) {
                    return new CursorResource(saved.getCursorId(), CURSOR, null, saved.getCursorRequest());
                }

                @Override
                public Optional<org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal> traversal(PlanWithCost plan, String ontology) {
                    return Optional.empty();
                }
            };
        }

        /** a query with one open cursor, created on this engine */
        void query(String id, StorageType type, long ttl) {
            Query query = Query.Builder.instance().withName(id).withOnt("Dragons").build();
            store.addQueryResource(new QueryResource(new CreateQueryRequest(id, id, query), query, null,
                    new QueryMetadata(type, id, id, false, System.currentTimeMillis(), ttl), PlanWithCost.EMPTY_PLAN));
            //the id "1" is taken, as the cursor driver would take it
            store.getQueryResource(id).get().getNextCursorId();
            store.addCursorResource(id, new CursorResource("1", CURSOR, null, new CreatePathsCursorRequest(new CreatePageRequest(5))));
        }
    }

    /** its pages are made by the engine's page driver above; the end of a cursor is the interface's default */
    private static final com.yangdb.fuse.dispatcher.cursor.Cursor<?> CURSOR = org.mockito.Mockito.mock(
            com.yangdb.fuse.dispatcher.cursor.Cursor.class, org.mockito.Mockito.CALLS_REAL_METHODS);

    /** a restarted engine task: new stores over the same index; the lease has passed since the old task's last page */
    private static Engine restartedEngine() {
        PersistentResourceStore persistent = new PersistentResourceStore(() -> client, new ObjectMapper(), Collections.singleton(
                new CompositeCursorFactory.Binding(CreatePathsCursorRequest.CursorType, CreatePathsCursorRequest.class, null)));
        persistent.setCursorLeaseMillis(0L);
        return new Engine(persistent);
    }

    @Test
    public void testQueryCursorsAndPagesSurviveARestartWithTheirState() throws Exception {
        Engine a = new Engine(store);
        a.query("r1", StorageType._volatile, 100000L);
        //cursor 2 is read to its end: its page of 5 has 1 row
        Assert.assertEquals("2", a.cursors.create("r1", new CreatePathsCursorRequest(new CreatePageRequest(5))).get().getResourceId());
        String first = a.pages.create("r1", "1", 1).get().getResourceId();
        String last = a.pages.create("r1", "2", 5).get().getResourceId();
        Object firstRows = a.pages.getData("r1", "1", first).get();
        refresh();

        Engine b = restartedEngine();
        //the query and both cursors are listed and described
        Assert.assertTrue(b.store.getQueryResources().stream().anyMatch(q -> q.getQueryMetadata().getId().equals("r1")));
        Assert.assertEquals(2, javaslang.collection.Stream.ofAll(b.cursors.getInfo("r1").get().getResourceUrls()).size());
        Assert.assertEquals(CursorResource.INTERRUPTED, b.cursors.getInfo("r1", "1").get().getState());
        Assert.assertEquals(CursorResource.DONE, b.cursors.getInfo("r1", "2").get().getState());
        Assert.assertTrue(b.cursors.getInfo("r1", "1").get().getCursorRequest() instanceof CreatePathsCursorRequest);
        Assert.assertEquals(first, b.cursors.getInfo("r1", "1").get().getPageResourceInfos().get(0).getResourceId());
        //their saved pages are listed and served, with the same rows
        Assert.assertEquals(1, javaslang.collection.Stream.ofAll(b.pages.getInfo("r1", "1").get().getResourceUrls()).size());
        Assert.assertEquals(new ObjectMapper().writeValueAsString(firstRows),
                new ObjectMapper().writeValueAsString(b.pages.getData("r1", "1", first).get()));
        Assert.assertTrue(b.pages.getData("r1", "2", last).isPresent());
        //the interrupted cursor says so instead of returning an empty page
        try {
            b.pages.create("r1", "1", 5);
            Assert.fail("the iterator of cursor 1 was lost with engine a");
        } catch (CursorInterruptedException e) {
            Assert.assertEquals(CursorResource.INTERRUPTED, e.getState());
        }
        //a new cursor of the restored query doesn't take a saved cursor's id
        Assert.assertEquals("3", b.store.getQueryResource("r1").get().getNextCursorId());
    }

    @Test
    public void testCursorHeldByALiveEngineIsReportedRunningThereUntilTheLeasePasses() {
        Engine a = new Engine(store);
        a.query("r2", StorageType._volatile, 100000L);
        a.pages.create("r2", "1", 1);
        refresh();
        //another task, within the default 30 s lease of a's last page
        Assert.assertEquals(CursorResource.RUNNING_ELSEWHERE, new Engine(restarted()).cursors.getInfo("r2", "1").get().getState());
        //the lease has passed
        Assert.assertEquals(CursorResource.INTERRUPTED, restartedEngine().cursors.getInfo("r2", "1").get().getState());
        //the engine that holds it still serves it
        Assert.assertEquals(CursorResource.OPEN, a.cursors.getInfo("r2", "1").get().getState());
        Assert.assertTrue(a.pages.create("r2", "1", 1).isPresent());
    }

    /** F35.3b: a saved cursor on a Point in Time, of a query of {@code store}, after one page of 5 */
    private CursorResource movingCursor(String queryId) {
        store.getQueryResources();
        store.addQueryResource(queryResource(queryId, queryId, StorageType._volatile));
        CursorResource cursor = new CursorResource("1-ab", null, null, new CreatePathsCursorRequest(new CreatePageRequest(5)))
                .withPosition(CursorPosition.start("pit", 7L));
        Assert.assertTrue(store.addCursorResource(queryId, cursor));
        cursor.withPosition(cursor.getPosition().after(5, new CsvQueryResult(new String[]{"a"})));
        Assert.assertTrue(store.saveCursor(metadata(queryId), cursor));
        return cursor;
    }

    private static PersistentResourceStore withLease(PersistentResourceStore store, long millis) {
        store.setCursorLeaseMillis(millis);
        return store;
    }

    @Test
    public void testPositionOfACursorOnAPointInTimeIsReadByAnotherEngineAtOnce() {
        CursorResource cursor = movingCursor("m1");
        //by its document id, so without waiting for a refresh
        CursorResource seen = restarted().getCursorResource("m1", "1-ab").get();
        Assert.assertTrue(seen.isRestored());
        Assert.assertEquals(CursorResource.RUNNING_ELSEWHERE, seen.getState());
        Assert.assertTrue("" + seen.getLease().getMillisLeft(), seen.getLease().getMillisLeft() > 0
                && seen.getLease().getMillisLeft() <= PersistentResourceStore.DEFAULT_CURSOR_LEASE_MILLIS);
        Assert.assertEquals("pit", seen.getPosition().getPointInTime());
        Assert.assertEquals(7L, seen.getPosition().getQueryCreated());
        Assert.assertEquals("5x1", seen.getPosition().getPages());
        Assert.assertEquals(cursor.getPosition().getDigest(), seen.getPosition().getDigest());
        Assert.assertFalse(restarted().getCursorResource("m1", "nope").isPresent());
    }

    @Test
    public void testOnlyOneOfTwoEnginesTakesAnExpiredCursorOverAndTheFormerHolderCanNotWrite() {
        CursorResource held = movingCursor("m2");
        PersistentResourceStore b = withLease(restarted(), 0);
        PersistentResourceStore c = withLease(restarted(), 0);
        CursorResource onB = b.getCursorResource("m2", "1-ab").get();
        CursorResource onC = c.getCursorResource("m2", "1-ab").get();
        Assert.assertEquals(CursorResource.INTERRUPTED, onB.getState());
        Assert.assertTrue(b.renewCursor(metadata("m2"), onB));
        Assert.assertFalse("b was first", c.renewCursor(metadata("m2"), onC));
        Assert.assertTrue(b.holdsCursor("m2", "1-ab"));
        Assert.assertFalse(store.holdsCursor("m2", "1-ab"));
        held.withPosition(held.getPosition().after(5, new CsvQueryResult(new String[]{"b"})));
        Assert.assertFalse("a page read by the former holder is not counted", store.saveCursor(metadata("m2"), held));
        Assert.assertEquals("5x1", b.getCursorResource("m2", "1-ab").get().getPosition().getPages());
    }

    @Test
    public void testHolderWritesOnAfterItsOwnWriteItDidNotHearAbout() {
        CursorResource held = movingCursor("m3");
        CursorLease before = held.getLease();
        Assert.assertTrue(store.saveCursor(metadata("m3"), held));
        held.withLease(before);
        Assert.assertTrue(store.saveCursor(metadata("m3"), held));
        Assert.assertTrue(held.getLease().getSeqNo() > before.getSeqNo());
    }

    @Test
    public void testPositionThatWasSavedWithoutAnAnswerIsNoFailure() {
        CursorResource held = movingCursor("m6");
        held.withPosition(held.getPosition().after(5, new CsvQueryResult(new String[]{"b"})));
        long before = held.getLease().getSeqNo();
        Client deaf = new FilterClient(client) {
            @Override
            protected <Request extends ActionRequest, Response extends ActionResponse> void doExecute(
                    ActionType<Response> action, Request request, ActionListener<Response> listener) {
                if (request instanceof UpdateRequest) {
                    client.execute(action, request).actionGet();
                    listener.onFailure(new OpenSearchException("no answer"));
                } else {
                    super.doExecute(action, request, listener);
                }
            }
        };
        PersistentResourceStore b = new PersistentResourceStore(() -> deaf, new ObjectMapper(), Collections.emptySet());
        Assert.assertTrue(b.saveCursor(metadata("m6"), held));
        Assert.assertTrue(held.getLease().getSeqNo() > before);
        Assert.assertEquals("5x2", client.prepareGet(PersistentResourceStore.SYSTEM, "m6/1-ab").get().getSource()
                .get(PersistentResourceStore.PAGES_RETURNED));
    }

    @Test
    public void testCursorPagedWithoutALeaseIsNotContinuedFromItsStalePosition() {
        movingCursor("m7");
        Assert.assertTrue(store.updateCursor("m7", "1-ab", CursorResource.DONE));
        Assert.assertNotNull("read to its end: any engine answers an empty page", restarted().getCursorResource("m7", "1-ab").get().getPosition());
        Assert.assertTrue(store.updateCursor("m7", "1-ab", CursorResource.OPEN));
        Assert.assertNull(restarted().getCursorResource("m7", "1-ab").get().getPosition());
    }

    @Test
    public void testHeartbeatIsWrittenWhileAPageIsReadAndNotOnEveryRenewal() throws Exception {
        CursorResource held = movingCursor("m4");
        long version = client.prepareGet(PersistentResourceStore.SYSTEM, "m4/1-ab").get().getVersion();
        Assert.assertTrue(store.renewCursor(metadata("m4"), held));
        Assert.assertEquals("a young heartbeat is not written again", version,
                client.prepareGet(PersistentResourceStore.SYSTEM, "m4/1-ab").get().getVersion());
        withLease(store, 300);
        Runnable stop = store.keepCursorAlive(metadata("m4"), held);
        Thread.sleep(1500);
        long beaten = client.prepareGet(PersistentResourceStore.SYSTEM, "m4/1-ab").get().getVersion();
        Assert.assertTrue("" + beaten, beaten > version + 1);
        stop.run();
        Thread.sleep(300);
        long stopped = client.prepareGet(PersistentResourceStore.SYSTEM, "m4/1-ab").get().getVersion();
        Thread.sleep(500);
        Assert.assertEquals(stopped, client.prepareGet(PersistentResourceStore.SYSTEM, "m4/1-ab").get().getVersion());
    }

    @Test
    public void testHeartbeatExtendsThePointInTimeUntilAnotherEngineHoldsTheCursor() throws Exception {
        CursorResource held = movingCursor("m8");
        java.util.concurrent.atomic.AtomicInteger extensions = new java.util.concurrent.atomic.AtomicInteger();
        String context = PointInTimes.cursorContext("m8", "1-ab");
        PointInTimes.register(context, new PointInTimes.Handle("pit", 0, answered -> {
            extensions.incrementAndGet();
            answered.run();
        }, () -> { }));
        withLease(store, 300);
        Runnable stop = store.keepCursorAlive(metadata("m8"), held);
        try {
            Thread.sleep(1500);
            Assert.assertTrue("no page is read", extensions.get() > 1);
            client.prepareUpdate(PersistentResourceStore.SYSTEM, "m8/1-ab").setDoc(SystemResourceKind.ENGINE, "another").get();
            long end = System.currentTimeMillis() + 10_000;
            while (store.renewCursor(metadata("m8"), held) && System.currentTimeMillis() < end) Thread.sleep(50);
            Thread.sleep(200); //a beat that was under way
            int lost = extensions.get();
            Thread.sleep(500);
            Assert.assertEquals(lost, extensions.get());
        } finally {
            stop.run();
            PointInTimes.forget(context);
        }
    }

    @Test
    public void testHolderReadsOnWithoutALeaseWhenItsSavedCursorIsGone() {
        CursorResource held = movingCursor("m5");
        Assert.assertTrue(store.deleteCursorResource("m5", "1-ab"));
        Assert.assertTrue(store.saveCursor(metadata("m5"), held));
        Assert.assertNull(held.getLease());
        Assert.assertTrue(store.renewCursor(metadata("m5"), held));
        Assert.assertTrue("its Point in Time is this engine's to close", store.holdsCursor("m5", "1-ab"));
        Assert.assertFalse("not made again", client.prepareGet(PersistentResourceStore.SYSTEM, "m5/1-ab").get().isExists());
    }

    private void post(QueryMetadata metadata) {
        Query query = Query.Builder.instance().withName(metadata.getName()).withOnt("Dragons").build();
        store.addQueryResource(new QueryResource(new CreateQueryRequest(metadata.getId(), metadata.getName(), query), query, null,
                metadata, PlanWithCost.EMPTY_PLAN));
    }

    /** a saved query, and a cursor on a Point in Time of it */
    private CursorResource cursorOfAnOldQuery(QueryMetadata query) {
        store.getQueryResources();
        post(query);
        CursorResource cursor = new CursorResource("1-ab", null, null, new CreatePathsCursorRequest(new CreatePageRequest(5)))
                .withPosition(CursorPosition.start("pit", query.getCreationTime()));
        Assert.assertTrue(store.addCursorResource(query.getId(), cursor, query));
        return cursor;
    }

    private static long expiresAt(String id) {
        return ((Number) client.prepareGet(PersistentResourceStore.SYSTEM, id).get().getSource().get(SystemResourceKind.EXPIRES_AT)).longValue();
    }

    /** F35.3b: the query expires a ttl after its last use, as in memory, not after it was posted */
    @Test
    public void testCursorThatIsReadKeepsItsQueryAndItselfFromExpiring() {
        long posted = System.currentTimeMillis() - 99_000;
        QueryMetadata query = new QueryMetadata(StorageType._volatile, "x1", "x1", false, posted, 100_000L);
        CursorResource cursor = cursorOfAnOldQuery(query);
        Assert.assertEquals(posted + 100_000, expiresAt("x1"));
        long before = System.currentTimeMillis();
        Assert.assertTrue(store.saveCursor(query, cursor));
        Assert.assertTrue(expiresAt("x1") >= before + 100_000);
        Assert.assertTrue(expiresAt("x1/1-ab") >= before + 100_000);
        refresh();
        //later than the query's creation and ttl, sooner than its last use and ttl
        Assert.assertEquals(0, store.deleteExpiredPages(posted + 150_000));

        long version = client.prepareGet(PersistentResourceStore.SYSTEM, "x1").get().getVersion();
        Assert.assertTrue(store.saveCursor(query, cursor));
        Assert.assertEquals("not written with every page", version, client.prepareGet(PersistentResourceStore.SYSTEM, "x1").get().getVersion());
    }

    @Test
    public void testQueryPastItsCreationAndTtlIsReadBackWhileItsCursorKeepsIt() {
        QueryMetadata query = new QueryMetadata(StorageType._volatile, "x2", "x2", false, System.currentTimeMillis() - 200_000, 100_000L);
        CursorResource cursor = cursorOfAnOldQuery(query);
        Assert.assertFalse(restarted().getQueryResource("x2").isPresent());
        Assert.assertTrue(restarted().getQueryResources().isEmpty());
        //a cursor that is read since before the query's ttl has passed
        Assert.assertTrue(store.saveCursor(query, cursor));
        refresh();
        Assert.assertTrue(restarted().getQueryResource("x2").isPresent());
        Assert.assertEquals(1, restarted().getQueryResources().size());
        Assert.assertTrue(restarted().getCursorResource("x2", "1-ab").isPresent());
    }

    @Test
    public void testCursorDoesNotMoveTheExpiryOfAQueryPostedAgainUnderItsIdOrDeleted() {
        long now = System.currentTimeMillis();
        QueryMetadata query = new QueryMetadata(StorageType._volatile, "x3", "x3", false, now - 50_000, 100_000L);
        CursorResource cursor = cursorOfAnOldQuery(query);
        QueryMetadata again = new QueryMetadata(StorageType._volatile, "x3", "x3", false, now, 900_000L);
        post(again);
        Assert.assertTrue(store.saveCursor(query, cursor));
        Assert.assertEquals(now + 900_000, expiresAt("x3"));

        client.prepareDelete(PersistentResourceStore.SYSTEM, "x3").get();
        cursor.withLease(new CursorLease(cursor.getLease().getSeqNo(), cursor.getLease().getPrimaryTerm(), 0, 0, 0));
        Assert.assertTrue(store.saveCursor(query, cursor));
        Assert.assertFalse("not made again", client.prepareGet(PersistentResourceStore.SYSTEM, "x3").get().isExists());
    }

    /** they write the one query document: a conflict there says nothing about who holds a cursor */
    @Test
    public void testCursorsOfOneQueryThatMoveItsExpiryAtOnceAreAllSaved() {
        long posted = System.currentTimeMillis() - 50_000;
        QueryMetadata query = new QueryMetadata(StorageType._volatile, "x5", "x5", false, posted, 100_000L);
        cursorOfAnOldQuery(query);
        List<CursorResource> cursors = new ArrayList<>();
        for (int i = 2; i < 18; i++) {
            CursorResource cursor = new CursorResource(i + "-ab", null, null, new CreatePathsCursorRequest(new CreatePageRequest(5)))
                    .withPosition(CursorPosition.start("pit", posted));
            Assert.assertTrue(store.addCursorResource("x5", cursor, query));
            cursors.add(cursor);
        }
        Assert.assertTrue(cursors.parallelStream().allMatch(cursor -> store.saveCursor(query, cursor)));
        Assert.assertTrue(expiresAt("x5") > posted + 100_000);
    }

    @Test
    public void testStoredQueryStillHasNoExpiryAfterItsCursorIsRead() {
        QueryMetadata query = new QueryMetadata(_stored, "x4", "x4", false, 1L, 100_000L);
        Assert.assertTrue(store.saveCursor(query, cursorOfAnOldQuery(query)));
        Assert.assertNull(client.prepareGet(PersistentResourceStore.SYSTEM, "x4").get().getSource().get(SystemResourceKind.EXPIRES_AT));
        Assert.assertTrue(restarted().getQueryResource("x4").isPresent());
    }

    @Test
    public void testFirstRowAndFailedEndOfAProjectionAreReadBack() {
        CursorResource held = movingCursor("m8");
        Assert.assertNull("no projection", restarted().getCursorResource("m8", "1-ab").get().getPosition().getFirstRow());
        held.withPosition(held.getPosition().withFirstRow(12));
        held.setState(CursorResource.FAILED);
        Assert.assertTrue(store.saveCursor(metadata("m8"), held));
        CursorResource seen = restarted().getCursorResource("m8", "1-ab").get();
        Assert.assertEquals(Long.valueOf(12), seen.getPosition().getFirstRow());
        Assert.assertEquals("also while the lease of the engine that ran it lasts", CursorResource.FAILED, seen.getState());
    }

    @Test
    public void testRowsAnotherCursorSavedUnderTheSameNumbersAreFound() {
        String index = "projection_handover_it";
        String keywords = "{\"properties\":{\"queryId\":{\"type\":\"keyword\"},\"cursorId\":{\"type\":\"keyword\"},\"rowId\":{\"type\":\"long\"}}}";
        Assert.assertFalse("nothing saved yet", ProjectionReader.othersSavedFrom(client, "p1", "1-ab", 0));
        client.admin().indices().prepareCreate(index).setMapping(keywords).get();
        try {
            for (Object[] row : new Object[][]{{"p1", "0-aa", 9}, {"p1", "1-ab", 10}, {"p1", "1-ab", 11}, {"p2", "2-cd", 12}}) {
                client.prepareIndex(index).setSource("queryId", row[0], "cursorId", row[1], "rowId", row[2]).get();
            }
            client.admin().indices().prepareRefresh(index).get();
            Assert.assertFalse("its own rows, and those saved before it", ProjectionReader.othersSavedFrom(client, "p1", "1-ab", 10));
            client.prepareIndex(index).setSource("queryId", "p1", "cursorId", "2-cd", "rowId", 12)
                    .setRefreshPolicy(org.opensearch.action.support.WriteRequest.RefreshPolicy.IMMEDIATE).get();
            Assert.assertTrue(ProjectionReader.othersSavedFrom(client, "p1", "1-ab", 10));
        } finally {
            client.admin().indices().delete(new DeleteIndexRequest(index)).actionGet();
        }
    }

    @Test
    public void testDeletedCursorIsNotListedAfterARestart() {
        Engine a = new Engine(store);
        a.query("r3", StorageType._volatile, 100000L);
        String pageId = a.pages.create("r3", "1", 1).get().getResourceId();
        Assert.assertEquals(Optional.of(true), a.cursors.delete("r3", "1"));
        refresh();
        Engine b = restartedEngine();
        Assert.assertFalse(b.cursors.getInfo("r3", "1").isPresent());
        Assert.assertFalse(b.cursors.getInfo("r3").get().getResourceUrls().iterator().hasNext());
        Assert.assertFalse(pageDocExists("r3", pageId));
        //and a restored cursor deleted on the restarted engine is gone from the index too
        a.query("r4", StorageType._volatile, 100000L);
        refresh();
        Assert.assertEquals(Optional.of(true), b.cursors.delete("r4", "1"));
        refresh();
        Assert.assertFalse(restartedEngine().cursors.getInfo("r4", "1").isPresent());
    }

    @Test
    public void testExpiredQueryAndItsCursorAreNotServedAfterARestart() throws Exception {
        Engine a = new Engine(store);
        a.query("e1", StorageType._volatile, 30L);
        String pageId = a.pages.create("e1", "1", 1).get().getResourceId();
        Thread.sleep(60);
        refresh();
        Engine b = restartedEngine();
        Assert.assertFalse(b.store.getQueryResource("e1").isPresent());
        Assert.assertFalse(b.store.getCursorResource("e1", "1").isPresent());
        Assert.assertFalse(b.cursors.getInfo("e1", "1").isPresent());
        Assert.assertFalse(b.pages.getData("e1", "1", pageId).isPresent());
        Assert.assertEquals(3, b.store.deleteExpiredPages(System.currentTimeMillis()));
    }

    @Test
    public void testCursorSavedBeforeF35_3IsReadBackAsInterrupted() {
        store.getQueryResources();
        store.addQueryResource(queryResource("old", "old", StorageType._volatile));
        Map<String, Object> legacy = new HashMap<>();
        legacy.put(SystemResourceKind.FIELD, SystemResourceKind.CURSOR);
        legacy.put(PersistentResourceStore.QUERY_ID, "old");
        legacy.put(PersistentResourceStore.CURSOR_ID, "1");
        legacy.put(PersistentResourceStore.STATE, "open");
        legacy.put(PersistentResourceStore.CREATION_TIME, 1L);
        legacy.put(PersistentResourceStore.REQUEST, "{\"cursorType\":\"paths\"}");
        client.prepareIndex(PersistentResourceStore.SYSTEM).setId("old/1").setSource(legacy).get();
        refresh();
        Assert.assertEquals(CursorResource.INTERRUPTED, restarted().getCursorResource("old", "1").get().getState());
        Assert.assertFalse(restarted().updateCursor("old", "9", CursorResource.OPEN));
    }

    private static boolean pageDocExists(String queryId, String pageId) {
        try {
            return client.prepareGet(PersistentResourceStore.SYSTEM, queryId + "/1/" + pageId).get().isExists();
        } catch (org.opensearch.index.IndexNotFoundException e) {
            return false;
        }
    }

    @Test
    public void testTwoEnginesShareFinishedPages() throws Exception {
        Engine a = new Engine(store);
        Engine b = new Engine(restarted());
        a.query("q1", StorageType._volatile, 100000L);
        String first = a.pages.create("q1", "1", 5).get().getResourceId();
        String second = a.pages.create("q1", "1", 5).get().getResourceId();
        Map<String, Object> source = client.prepareGet(PersistentResourceStore.SYSTEM, "q1/1/" + first).get().getSource();
        Assert.assertEquals(SystemResourceKind.PAGE, source.get(SystemResourceKind.FIELD));

        //cursors are listed by a search: once the index refreshes (every second)
        refresh();
        //engine b holds no iterator: it reads the cursor (F35.3a) and both pages back from the system index, with the same JSON
        Assert.assertTrue(b.store.getQueryResource("q1").get().getCursorResource("1").get().isRestored());
        //its pages of 5 had 1 row: it was read to its end
        Assert.assertEquals(CursorResource.DONE, b.cursors.getInfo("q1", "1").get().getState());
        ObjectMapper json = new ObjectMapper();
        for (String pageId : new String[]{first, second}) {
            Assert.assertEquals(json.writeValueAsString(a.pages.getData("q1", "1", pageId).get()),
                    json.writeValueAsString(b.pages.getData("q1", "1", pageId).get()));
            Assert.assertEquals(1, b.pages.getInfo("q1", "1", pageId).get().getActualPageSize());
            Assert.assertEquals(5, b.pages.getInfo("q1", "1", pageId).get().getRequestedPageSize());
            Assert.assertEquals(12, b.pages.getInfo("q1", "1", pageId).get().getExecutionTime());
        }
        Assert.assertTrue(b.pages.getData("q1", "1", second).get() instanceof AssignmentsQueryResult);
        Assert.assertFalse(b.pages.getData("q1", "1", "9").isPresent());
        //the saved page is not a query, a cursor or another query's page
        Assert.assertFalse(b.store.getQueryResource("q1/1/" + first).isPresent());
        Assert.assertFalse(b.store.getPageResource("other", "1", first).isPresent());

        //deleting a page on b deletes the saved copy; deleting the query deletes the rest
        Assert.assertTrue(b.pages.delete("q1", "1", first).get());
        Assert.assertFalse(pageDocExists("q1", first));
        Assert.assertTrue(a.store.deleteQueryResource("q1"));
        Assert.assertFalse(pageDocExists("q1", second));
    }

    @Test
    public void testSavedPageExpiresWithItsQueryTtl() throws Exception {
        Engine a = new Engine(store);
        PersistentResourceStore other = restarted();
        a.query("short", StorageType._volatile, 1L);
        a.query("kept", StorageType._stored, 1L);
        String expiring = a.pages.create("short", "1", 5).get().getResourceId();
        String stored = a.pages.create("kept", "1", 5).get().getResourceId();
        Thread.sleep(50);

        //an expired page is not served, though its document is still there until the clean-up
        Assert.assertFalse(other.getPageResource("short", "1", expiring).isPresent());
        Assert.assertTrue(pageDocExists("short", expiring));
        //a stored query's page has no expiry
        Assert.assertTrue(other.getPageResource("kept", "1", stored).isPresent());

        refresh();
        //the expired page, and from F35.3a its query and cursor documents
        Assert.assertEquals(3, a.store.deleteExpiredPages(System.currentTimeMillis()));
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "short").get().isExists());
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "short/1").get().isExists());
        Assert.assertTrue(client.prepareGet(PersistentResourceStore.SYSTEM, "kept/1").get().isExists());
        Assert.assertFalse(pageDocExists("short", expiring));
        Assert.assertTrue(pageDocExists("kept", stored));
        Assert.assertEquals(0, other.deleteExpiredPages(System.currentTimeMillis()));
    }

    @Test
    public void testNewCursorOnAQueryReadBackAfterARestartIsRefused() {
        Engine a = new Engine(store);
        a.query("n1", StorageType._volatile, 100000L);
        refresh();
        //Q46: a query saved without a plan (here: an empty one) is read back without one
        Engine b = restartedEngine();
        QueryResource restored = b.store.getQueryResource("n1").get();
        Assert.assertTrue(restored.isRestored());
        Assert.assertSame(PlanWithCost.EMPTY_PLAN, restored.getExecutionPlan());
        //so a new cursor is refused as a conflict, and none is saved
        CursorResourceInfo refused = b.cursors.create("n1", new CreatePathsCursorRequest(new CreatePageRequest(5))).get();
        Assert.assertTrue(refused.getError() instanceof FuseError.Conflict);
        Assert.assertTrue(refused.getError().getErrorDescription(), refused.getError().getErrorDescription().contains("post the query again"));
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "n1/2").get().isExists());
        //a query posted on this engine is not restored: its cursor is created
        b.query("n2", StorageType._volatile, 100000L);
        Assert.assertFalse(b.store.getQueryResource("n2").get().isRestored());
        Assert.assertNull(b.cursors.create("n2", new CreatePathsCursorRequest(new CreatePageRequest(5))).get().getError());
    }

    @Test
    public void testNewCursorOnAQueryReadBackWithItsPlanIsCreatedAfterARestart() {
        //F35.3b: the query is saved with its plan; the restarted engine reads both back and builds a cursor on them
        AsgQuery asg = PersistentResourceStorePlanTest.asg();
        QueryResource saved = PersistentResourceStorePlanTest.query("p1", asg, PersistentResourceStorePlanTest.plan(asg)).withMaxRows(1);
        Assert.assertTrue(store.addQueryResource(saved));
        refresh();
        Assert.assertTrue(client.prepareGet(PersistentResourceStore.SYSTEM, "p1").get().getSource()
                .get(PersistentResourceStore.PLAN).toString().startsWith("{\"version\":2,"));

        Engine b = restartedEngine();
        QueryResource restored = b.store.getQueryResource("p1").get();
        Assert.assertTrue(restored.isRestored());
        Assert.assertTrue(restored.hasExecutionPlan());
        Assert.assertEquals(saved.getExecutionPlan().getPlan().toString(), restored.getExecutionPlan().getPlan().toString());
        Assert.assertSame(com.yangdb.fuse.model.asgQuery.AsgQueryUtil.element$(restored.getAsgQuery(), 1),
                ((EntityOp) restored.getExecutionPlan().getPlan().getOps().get(0)).getAsgEbase());
        Assert.assertEquals(1, restored.getMaxRows());

        //a new cursor is created, not refused, and its iterator stays with this engine
        CursorResourceInfo created = b.cursors.create("p1", new CreatePathsCursorRequest(new CreatePageRequest(5))).get();
        Assert.assertNull(created.getError());
        String cursorId = created.getResourceId();
        Assert.assertTrue(cursorId, cursorId.startsWith("1-"));
        Assert.assertFalse(b.store.getQueryResource("p1").get().getCursorResource(cursorId).get().isRestored());
        Assert.assertTrue(b.pages.create("p1", cursorId, 5).isPresent());
        refresh();
        Assert.assertTrue(client.prepareGet(PersistentResourceStore.SYSTEM, "p1/" + cursorId).get().isExists());
        //the query document was not written again: still one query, with the same plan
        Assert.assertEquals(1, restartedEngine().store.getQueryResources().size());
    }

    @Test
    public void testQuerySavedWithAPlanBeforeF35_3bStillAnswers409AfterARestart() throws Exception {
        AsgQuery asg = PersistentResourceStorePlanTest.asg();
        QueryResource saved = PersistentResourceStorePlanTest.query("old1", asg, PersistentResourceStorePlanTest.plan(asg));
        Assert.assertTrue(store.addQueryResource(saved));
        //the plan as F35.1 wrote it: Jackson's form of the whole plan, no version
        client.prepareUpdate(PersistentResourceStore.SYSTEM, "old1").setDoc(Collections.singletonMap(PersistentResourceStore.PLAN,
                new ObjectMapper().writeValueAsString(saved.getExecutionPlan()))).get();
        refresh();
        Engine b = restartedEngine();
        Assert.assertFalse(b.store.getQueryResource("old1").get().hasExecutionPlan());
        CursorResourceInfo refused = b.cursors.create("old1", new CreatePathsCursorRequest(new CreatePageRequest(5))).get();
        Assert.assertTrue(refused.getError() instanceof FuseError.Conflict);
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "old1/1").get().isExists());
    }

    @Test
    public void testCursorOfAQueryWithAHyphenatedIdIsReadBackAfterARestart() {
        //the ids the clients use (rec-restore, smoke-persons): the restarted engine finds the saved cursor and refuses
        //its next page as interrupted, instead of not finding it (a 500 on the page and nextPageData routes). The
        //first write creates the index with its mapping (before: OpenSearch's dynamic one, where ids are text)
        assertHyphenatedCursorIsReadBackInterrupted();
        Map<?, ?> properties = (Map<?, ?>) client.admin().indices().prepareGetMappings(PersistentResourceStore.SYSTEM).get()
                .mappings().get(PersistentResourceStore.SYSTEM).sourceAsMap().get("properties");
        Assert.assertEquals("keyword", ((Map<?, ?>) properties.get(PersistentResourceStore.QUERY_ID)).get("type"));
    }

    @Test
    public void testCursorOfAQueryWithAHyphenatedIdIsReadBackFromADynamicallyMappedIndex() {
        //a fuse_system an older engine let OpenSearch create with a dynamic mapping: its ids are text, matched through
        //their .keyword sub-field
        Map<String, Object> other = new HashMap<>();
        other.put(SystemResourceKind.FIELD, "other");
        other.put(PersistentResourceStore.QUERY_ID, "an-older-document");
        client.prepareIndex(PersistentResourceStore.SYSTEM).setId("older").setSource(other).get();
        assertHyphenatedCursorIsReadBackInterrupted();
    }

    private void assertHyphenatedCursorIsReadBackInterrupted() {
        Engine a = new Engine(store);
        a.query("rec-restore", StorageType._volatile, 100000L);
        a.pages.create("rec-restore", "1", 1);
        refresh();
        Engine b = restartedEngine();
        Assert.assertTrue(b.store.getQueryResource("rec-restore").get().getCursorResource("1").isPresent());
        try {
            b.pages.create("rec-restore", "1", 1);
            Assert.fail("the iterator of cursor 1 was lost with engine a");
        } catch (CursorInterruptedException e) {
            Assert.assertEquals(CursorResource.INTERRUPTED, e.getState());
        }
    }

    @Test
    public void testCursorOnAnUnknownQueryIsNotFoundNotAnException() {
        CursorResourceInfo missing = new Engine(store).cursors
                .create("nope", new CreatePathsCursorRequest(new CreatePageRequest(5))).get();
        Assert.assertTrue(missing.getError() instanceof FuseError.NotFound);
    }

    private static void indexLegacyQuery(String id, String storageType, long created, long ttl) throws Exception {
        QueryResource resource = queryResource(id, id);
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> doc = new HashMap<>();
        doc.put(SystemResourceKind.FIELD, SystemResourceKind.QUERY);
        doc.put(PersistentResourceStore.NAME, id);
        doc.put(PersistentResourceStore.TTL, ttl);
        doc.put(PersistentResourceStore.CREATION_TIME, created);
        doc.put(PersistentResourceStore.REQUEST, mapper.writeValueAsString(resource.getRequest()));
        doc.put(PersistentResourceStore.QUERY, mapper.writeValueAsString(resource.getQuery()));
        doc.put(PersistentResourceStore.ASG, "null");
        if (storageType != null) doc.put(PersistentResourceStore.STORAGE_TYPE, storageType);
        client.prepareIndex(PersistentResourceStore.SYSTEM).setId(id).setSource(doc).get();
        Map<String, Object> cursor = new HashMap<>();
        cursor.put(SystemResourceKind.FIELD, SystemResourceKind.CURSOR);
        cursor.put(PersistentResourceStore.QUERY_ID, id);
        cursor.put(PersistentResourceStore.CURSOR_ID, "1");
        cursor.put(PersistentResourceStore.STATE, "open");
        cursor.put(PersistentResourceStore.CREATION_TIME, created);
        client.prepareIndex(PersistentResourceStore.SYSTEM).setId(id + "/1").setSource(cursor).get();
    }

    @Test
    public void testSweepDeletesLegacyQueriesPastCreationPlusTtlAndKeepsTheRest() throws Exception {
        store.getQueryResources();
        indexLegacyQuery("lold", "_volatile", 1L, 10L);
        indexLegacyQuery("lfresh", "_volatile", System.currentTimeMillis(), 100000L);
        indexLegacyQuery("lstored", "_stored", 1L, 10L);
        indexLegacyQuery("lnotype", null, 1L, 10L);
        refresh();
        //the expired query and its cursor; a stored one, one without a storage type and a fresh one stay
        Assert.assertEquals(2, store.deleteExpiredPages(System.currentTimeMillis()));
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "lold").get().isExists());
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "lold/1").get().isExists());
        for (String kept : new String[]{"lfresh", "lstored", "lnotype"}) {
            Assert.assertTrue(kept, client.prepareGet(PersistentResourceStore.SYSTEM, kept).get().isExists());
            Assert.assertTrue(kept, client.prepareGet(PersistentResourceStore.SYSTEM, kept + "/1").get().isExists());
        }
        Assert.assertEquals(0, store.deleteExpiredPages(System.currentTimeMillis()));
    }

    @Test
    public void testSweepNeverDeletesStoredQueries() throws Exception {
        Engine a = new Engine(store);
        a.query("keep", StorageType._stored, 1L);
        a.query("drop", StorageType._volatile, 1L);
        Thread.sleep(50);
        refresh();
        store.sweepQuietly();
        Assert.assertTrue(client.prepareGet(PersistentResourceStore.SYSTEM, "keep").get().isExists());
        Assert.assertTrue(client.prepareGet(PersistentResourceStore.SYSTEM, "keep/1").get().isExists());
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "drop").get().isExists());
        Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "drop/1").get().isExists());
    }

    @Test
    public void testSeveralEnginesSweepingAtOnceDeleteEachDocumentOnceWithoutError() throws Exception {
        Engine a = new Engine(store);
        for (int i = 0; i < 10; i++) a.query("c" + i, StorageType._volatile, 1L);
        Thread.sleep(50);
        refresh();
        java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger();
        java.util.List<Thread> threads = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            final PersistentResourceStore engine = restarted();
            Thread thread = new Thread(() -> {
                try {
                    engine.deleteExpiredPages(System.currentTimeMillis());
                } catch (RuntimeException e) {
                    failures.incrementAndGet();
                }
            });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) thread.join();
        Assert.assertEquals(0, failures.get());
        refresh();
        for (int i = 0; i < 10; i++) {
            Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "c" + i).get().isExists());
            Assert.assertFalse(client.prepareGet(PersistentResourceStore.SYSTEM, "c" + i + "/1").get().isExists());
        }
    }

    @Test
    public void testNotDurableSavesNoPage() {
        Engine a = new Engine(store);
        a.store.setDurable(false);
        a.query("s1", StorageType._volatile, 100000L);
        String pageId = a.pages.create("s1", "1", 5).get().getResourceId();
        Assert.assertTrue(a.pages.getData("s1", "1", pageId).isPresent());
        Assert.assertFalse(pageDocExists("s1", pageId));
    }

    @Test
    public void testExpiredPagesCleanUpWithoutSystemIndex() {
        dropSystemIndex();
        Assert.assertEquals(0, restarted().deleteExpiredPages(System.currentTimeMillis()));
        Assert.assertFalse(restarted().getPageResource("q", "1", "1").isPresent());
        Assert.assertFalse(restarted().deletePageResource("q", "1", "1"));
    }

    @Test
    public void testOwnerIsRecordedOnQueryAndCursorDocumentsWhenAuthenticated() {
        store.getQueryResources();
        org.slf4j.MDC.put(com.yangdb.fuse.dispatcher.resource.store.ResourceOwner.MDC_KEY, "alice");
        try {
            Assert.assertTrue(store.addQueryResource(queryResource("o1", "owned")));
            Assert.assertTrue(store.addCursorResource("o1", new CursorResource("1", null, null, new CreatePathsCursorRequest(new CreatePageRequest(7)))));
        } finally {
            org.slf4j.MDC.remove(com.yangdb.fuse.dispatcher.resource.store.ResourceOwner.MDC_KEY);
        }
        Assert.assertTrue(store.addQueryResource(queryResource("o2", "anonymous")));
        refresh();

        Assert.assertEquals("alice", client.prepareGet(PersistentResourceStore.SYSTEM, "o1").get().getSource().get(SystemResourceKind.OWNER));
        Assert.assertEquals("alice", client.prepareGet(PersistentResourceStore.SYSTEM, "o1/1").get().getSource().get(SystemResourceKind.OWNER));
        Assert.assertFalse("no owner when authentication is off",
                client.prepareGet(PersistentResourceStore.SYSTEM, "o2").get().getSource().containsKey(SystemResourceKind.OWNER));
    }

    /** Q120: what stops a new query from taking the id of a saved one, also after a restart or on another engine task */
    @Test
    public void testSavedQueryIsOwnedByAnotherOnlyForOtherCallersAndUntilItExpires() {
        dropSystemIndex();
        Assert.assertFalse("no index yet", store.isOwnedByAnother("o1", "bob"));
        store.getQueryResources();
        org.slf4j.MDC.put(com.yangdb.fuse.dispatcher.resource.store.ResourceOwner.MDC_KEY, "alice");
        try {
            store.addQueryResource(queryResource("o1", "owned"));
            Query query = Query.Builder.instance().withName("old").withOnt("Dragons").build();
            store.addQueryResource(new QueryResource(new CreateQueryRequest("old", "old", query), query, null,
                    new QueryMetadata(StorageType._volatile, "old", "old", false, 1000L, 1L), PlanWithCost.EMPTY_PLAN));
        } finally {
            org.slf4j.MDC.remove(com.yangdb.fuse.dispatcher.resource.store.ResourceOwner.MDC_KEY);
        }
        store.addQueryResource(queryResource("o2", "no owner"));
        new SystemIndexApiKeyStore(() -> client).create(new ApiKeyRecord("k9", "etl", "read", "abc123", 1000L, "admin", 5000L, null, null));

        Assert.assertTrue(store.isOwnedByAnother("o1", "bob"));
        Assert.assertFalse(store.isOwnedByAnother("o1", "alice"));
        Assert.assertEquals("read back with its owner", "alice", store.getQueryResource("o1").get().getOwner());
        Assert.assertFalse("expired", store.isOwnedByAnother("old", "bob"));
        Assert.assertFalse("no owner", store.isOwnedByAnother("o2", "bob"));
        Assert.assertFalse("unknown", store.isOwnedByAnother("nope", "bob"));
        Assert.assertTrue("a document of another kind", store.isOwnedByAnother("api_key:k9", "alice"));
    }

    @Test
    public void testApiKeyRoundTripRevokeAndTheQueryListingNeverShowsKeys() {
        SystemIndexApiKeyStore keys = new SystemIndexApiKeyStore(() -> client);
        Assert.assertTrue("no index yet: an empty list", keys.list().isEmpty());
        Assert.assertFalse(keys.get("k1").isPresent());

        ApiKeyRecord key = new ApiKeyRecord("k1", "etl", "read", "abc123", 1000L, "admin", 5000L, null, null);
        Assert.assertTrue("the first key creates fuse_system", keys.create(key));
        Assert.assertFalse("an id is used once", keys.create(key));
        Assert.assertTrue(store.addQueryResource(queryResource("q1", "first")));
        refresh();

        ApiKeyRecord read = keys.get("k1").get();
        Assert.assertEquals("etl", read.getName());
        Assert.assertEquals("read", read.getRole());
        Assert.assertEquals("abc123", read.getSecretHash());
        Assert.assertEquals(Long.valueOf(5000L), read.getExpires());
        Assert.assertNull(read.getRevoked());
        Assert.assertEquals(1, keys.list().size());
        Assert.assertEquals(SystemResourceKind.API_KEY,
                client.prepareGet(PersistentResourceStore.SYSTEM, "api_key:k1").get().getSource().get(SystemResourceKind.FIELD));

        Assert.assertEquals("GET /fuse/query lists no api_key document", 1, store.getQueryResources().size());
        Assert.assertFalse(store.getQueryResource("api_key:k1").isPresent());
        Assert.assertFalse("a query delete never removes a key", store.deleteQueryResource("api_key:k1"));

        keys.touch("k1", 2000L);
        Assert.assertTrue(keys.revoke("k1", 3000L));
        Assert.assertFalse(keys.revoke("nope", 3000L));
        ApiKeyRecord revoked = keys.get("k1").get();
        Assert.assertEquals(Long.valueOf(3000L), revoked.getRevoked());
        Assert.assertEquals(Long.valueOf(2000L), revoked.getLastUsed());
        Assert.assertFalse(revoked.isActive(2500L));
    }

    /** of a query just posted by {@link #queryResource} */
    private static QueryMetadata metadata(String id) {
        return new QueryMetadata(StorageType._volatile, id, id, false, System.currentTimeMillis(), 100000L);
    }

    private static QueryResource queryResource(String id, String name) {
        return queryResource(id, name, _stored);
    }

    private static QueryResource queryResource(String id, String name, StorageType type) {
        Query query = Query.Builder.instance().withName(name).withOnt("Dragons").build();
        CreateQueryRequest request = new CreateQueryRequest(id, name, query);
        QueryMetadata metadata = new QueryMetadata(type, id, name, false, System.currentTimeMillis(), 100000L);
        return new QueryResource(request, query, null, metadata, PlanWithCost.EMPTY_PLAN);
    }

    private static void refresh() {
        client.admin().indices().prepareRefresh(PersistentResourceStore.SYSTEM).get();
    }

    private static void dropSystemIndex() {
        if (client.admin().indices().exists(new IndicesExistsRequest(PersistentResourceStore.SYSTEM)).actionGet().isExists()) {
            client.admin().indices().delete(new DeleteIndexRequest(PersistentResourceStore.SYSTEM)).actionGet();
        }
    }
}
