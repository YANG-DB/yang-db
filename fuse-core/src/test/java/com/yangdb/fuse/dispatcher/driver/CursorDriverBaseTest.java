package com.yangdb.fuse.dispatcher.driver;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import org.junit.Before;
import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The cursor driver over the resource store: creating, listing, describing and deleting a query's cursors.
 */
public class CursorDriverBaseTest {
    private ResourceStore store;
    private CursorDriverBase driver;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        driver = driver(store);
    }

    static CursorDriverBase driver(ResourceStore store) {
        CursorDriverBase driver = new CursorDriverBase(new MetricRegistry(), store, new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected CursorResource createResource(QueryResource queryResource, String cursorId, CreateCursorRequest cursorRequest) {
                return new CursorResource(cursorId, new StubCursor(), PROFILE, cursorRequest);
            }

            @Override
            public CursorResource resume(QueryResource query, CursorResource saved) {
                return new CursorResource(saved.getCursorId(), new StubCursor(), PROFILE, saved.getCursorRequest());
            }

            @Override
            public Optional<org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal> traversal(
                    com.yangdb.fuse.model.execution.plan.PlanWithCost plan, String ontology) {
                return Optional.empty();
            }
        };
        driver.pageDriver = PageDriverBaseSavedPagesTest.driver(store);
        return driver;
    }

    /** a profile with no steps */
    static final com.yangdb.fuse.dispatcher.profile.QueryProfileInfo PROFILE = new com.yangdb.fuse.dispatcher.profile.QueryProfileInfo() {
        @Override
        public org.apache.tinkerpop.gremlin.process.traversal.util.Metrics measurements() {
            return null;
        }

        @Override
        public java.util.List<com.yangdb.fuse.model.profile.QueryProfileStepInfoData> infoData() {
            return java.util.Collections.emptyList();
        }

        @Override
        public java.util.List<com.yangdb.fuse.model.profile.QueryProfileStepInfoData> infoData(CreateCursorRequest cursorRequest) {
            return java.util.Collections.emptyList();
        }

        @Override
        public java.util.List<javaslang.Tuple2<String, Double>> fanOut(CreateCursorRequest cursorRequest) {
            return java.util.Collections.emptyList();
        }
    };

    /** a cursor with no rows and no scrolls */
    static final class StubCursor implements Cursor<Object> {
        int cleared;

        @Override
        public QueryResultBase getNextResults(int numResults) {
            return null;
        }

        @Override
        public Object getContext() {
            return null;
        }

        @Override
        public int getActiveScrolls() {
            return 0;
        }

        @Override
        public boolean clearScrolls() {
            cleared++;
            return true;
        }
    }

    static void query(ResourceStore store, String id) {
        store.addQueryResource(new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, id, id, false, System.currentTimeMillis(), 60000), null));
    }

    private static CreateCursorRequest request() {
        return new CreatePathsCursorRequest(new CreatePageRequest(5));
    }

    @Test
    public void testCreatedCursorIsListedAndDescribed() {
        query(store, "q");
        CursorResourceInfo created = driver.create("q", request()).get();
        assertEquals("1", created.getResourceId());
        StoreResourceInfo list = driver.getInfo("q").get();
        assertEquals(1, javaslang.collection.Stream.ofAll(list.getResourceUrls()).size());
        CursorResourceInfo info = driver.getInfo("q", "1").get();
        assertEquals("1", info.getResourceId());
        assertTrue(info.getCursorRequest() instanceof CreatePathsCursorRequest);
        assertTrue("no page yet", info.getPageResourceInfos().isEmpty());
    }

    @Test
    public void testCreatingACursorOnAnUnknownQueryIsANotFoundErrorNotAnException() {
        CursorResourceInfo created = driver.create("nope", request()).get();
        assertTrue(created.getError() instanceof com.yangdb.fuse.model.resourceInfo.FuseError.NotFound);
        assertTrue(created.getError().getErrorDescription(), created.getError().getErrorDescription().contains("query nope not found"));
        assertTrue(created.getPageResourceInfos().isEmpty());
    }

    @Test
    public void testCreatingACursorOnAQueryWithoutItsPlanIsAConflictAndSavesNothing() {
        store.addQueryResource(new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, "r", "r", false, System.currentTimeMillis(), 60000), null).markRestored());
        CursorResourceInfo created = driver.create("r", request()).get();
        assertTrue(created.getError() instanceof com.yangdb.fuse.model.resourceInfo.FuseError.Conflict);
        assertFalse(store.getCursorResource("r", "1").isPresent());
        //a query that has its plan is served
        query(store, "q");
        assertTrue(driver.create("q", request()).get().getError() == null);
    }

    /** a plan of one op, as a query read back with its saved plan has (F35.3b) */
    static com.yangdb.fuse.model.execution.plan.PlanWithCost<com.yangdb.fuse.model.execution.plan.composite.Plan,
            com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost> plan() {
        com.yangdb.fuse.model.query.entity.ETyped person = new com.yangdb.fuse.model.query.entity.ETyped(1, "A", "Person", 0, 0);
        return new com.yangdb.fuse.model.execution.plan.PlanWithCost<>(new com.yangdb.fuse.model.execution.plan.composite.Plan(
                new com.yangdb.fuse.model.execution.plan.entity.EntityOp(new com.yangdb.fuse.model.asgQuery.AsgEBase<>(person))),
                new com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost());
    }

    /** a store that records the queries it is asked to keep */
    static final class KeepingStore extends InMemoryResourceStore {
        final java.util.List<String> kept = new java.util.ArrayList<>();

        @Override
        public boolean keepQueryResource(QueryResource queryResource) {
            kept.add(queryResource.getQueryMetadata().getId());
            return true;
        }
    }

    @Test
    public void testCursorOnAQueryReadBackWithItsPlanIsCreatedAndTheQueryKept() {
        KeepingStore keeping = new KeepingStore();
        keeping.addQueryResource(new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, "r", "r", false, System.currentTimeMillis(), 60000), plan()).markRestored());
        CursorResourceInfo created = driver(keeping).create("r", request()).get();
        assertEquals(null, created.getError());
        assertTrue(created.getResourceId(), created.getResourceId().matches("1-[0-9a-f]{8}"));
        assertTrue(keeping.getCursorResource("r", created.getResourceId()).isPresent());
        assertEquals(java.util.Collections.singletonList("r"), keeping.kept);
    }

    @Test
    public void testCursorOnAQueryReadBackWithAnEmptyPlanIsAConflict() {
        KeepingStore keeping = new KeepingStore();
        keeping.addQueryResource(new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, "r", "r", false, System.currentTimeMillis(), 60000),
                com.yangdb.fuse.model.execution.plan.PlanWithCost.EMPTY_PLAN).markRestored());
        CursorResourceInfo created = driver(keeping).create("r", request()).get();
        assertTrue(created.getError() instanceof com.yangdb.fuse.model.resourceInfo.FuseError.Conflict);
        assertTrue(keeping.kept.isEmpty());
    }

    @Test
    public void testCursorOnAQueryNotReadBackIsNotKeptAgain() {
        KeepingStore keeping = new KeepingStore();
        query(keeping, "q");
        driver(keeping).create("q", request());
        assertTrue(keeping.kept.isEmpty());
    }

    @Test
    public void testCursorOfAnUnknownQueryIsNotFound() {
        assertFalse(driver.getInfo("nope").isPresent());
        assertFalse(driver.getInfo("nope", "1").isPresent());
        assertFalse(driver.delete("nope", "1").isPresent());
    }

    @Test
    public void testUnknownCursorOfAKnownQueryIsNotFound() {
        query(store, "q");
        assertFalse(driver.getInfo("q", "7").isPresent());
    }

    @Test
    public void testDescribedCursorShowsItsCurrentPage() {
        query(store, "q");
        driver.create("q", request());
        String pageId = driver.pageDriver.create("q", "1", 5).get().getResourceId();
        CursorResourceInfo info = driver.getInfo("q", "1").get();
        assertEquals(1, info.getPageResourceInfos().size());
        assertEquals(pageId, info.getPageResourceInfos().get(0).getResourceId());
    }

    @Test
    public void testDeletedCursorIsGone() {
        query(store, "q");
        driver.create("q", request());
        assertEquals(Optional.of(true), driver.delete("q", "1"));
        assertFalse(driver.getInfo("q", "1").isPresent());
        assertFalse(driver.getInfo("q").get().getResourceUrls().iterator().hasNext());
    }

    /** a restarted engine's store: the query and its cursor were read back from the system index, with two saved pages */
    static final class RestoredStore extends InMemoryResourceStore {
        final java.util.List<String> deleted = new java.util.ArrayList<>();
        final java.util.List<String> updated = new java.util.ArrayList<>();
        final java.util.Map<String, com.yangdb.fuse.dispatcher.resource.PageResource> saved = new java.util.LinkedHashMap<>();

        RestoredStore(String queryId, String state) {
            query(this, queryId);
            getQueryResource(queryId).get().addCursorResource("1",
                    CursorResource.restored("1", request(), 1000L, state));
            getQueryResource(queryId).get().continueCursorIdsAfter("1");
            saved.put("1", new com.yangdb.fuse.dispatcher.resource.PageResource<>("1",
                    new com.yangdb.fuse.model.results.CsvQueryResult(new String[]{"a,b"}), 5, 3).withActualSize(5).available());
            saved.put("2", new com.yangdb.fuse.dispatcher.resource.PageResource<>("2",
                    new com.yangdb.fuse.model.results.CsvQueryResult(new String[]{"c,d"}), 5, 3).withActualSize(5).available());
        }

        @Override
        public java.util.List<com.yangdb.fuse.dispatcher.resource.PageResource> getPageResources(String queryId, String cursorId) {
            return new java.util.ArrayList<>(saved.values());
        }

        @Override
        public Optional<com.yangdb.fuse.dispatcher.resource.PageResource> getPageResource(String queryId, String cursorId, String pageId) {
            Optional<com.yangdb.fuse.dispatcher.resource.PageResource> held = super.getPageResource(queryId, cursorId, pageId);
            return held.isPresent() ? held : Optional.ofNullable(saved.get(pageId));
        }

        @Override
        public boolean deleteCursorResource(String queryId, String cursorId) {
            deleted.add(queryId + "/" + cursorId);
            return super.deleteCursorResource(queryId, cursorId);
        }

        @Override
        public boolean updateCursor(String queryId, String cursorId, String state) {
            updated.add(queryId + "/" + cursorId + " " + state);
            return true;
        }
    }

    @Test
    public void testRestoredCursorIsListedAndDescribedWithItsStateAndLastSavedPage() {
        CursorDriverBase restarted = driver(new RestoredStore("q", CursorResource.INTERRUPTED));
        assertEquals(1, javaslang.collection.Stream.ofAll(restarted.getInfo("q").get().getResourceUrls()).size());
        CursorResourceInfo info = restarted.getInfo("q", "1").get();
        assertEquals(CursorResource.INTERRUPTED, info.getState());
        assertTrue(info.getCursorRequest() instanceof CreatePathsCursorRequest);
        assertEquals(null, info.getProfileInfo());
        assertEquals(1, info.getPageResourceInfos().size());
        assertEquals("2", info.getPageResourceInfos().get(0).getResourceId());
    }

    @Test
    public void testLiveCursorIsDescribedAsOpenThenDone() {
        query(store, "q");
        driver.create("q", request());
        assertEquals(CursorResource.OPEN, driver.getInfo("q", "1").get().getState());
        //the stub page driver returns 2 rows: a page of 5 is the last one
        driver.pageDriver.create("q", "1", 5);
        assertEquals(CursorResource.DONE, driver.getInfo("q", "1").get().getState());
    }

    @Test
    public void testNewCursorOfARestoredQueryGetsTheNextId() {
        RestoredStore restored = new RestoredStore("q", CursorResource.INTERRUPTED);
        assertEquals("2", driver(restored).create("q", request()).get().getResourceId());
    }

    @Test
    public void testDeletingARestoredCursorDeletesItsSavedCopy() {
        RestoredStore restored = new RestoredStore("q", CursorResource.INTERRUPTED);
        CursorDriverBase restarted = driver(restored);
        assertEquals(Optional.of(true), restarted.delete("q", "1"));
        assertEquals(java.util.Collections.singletonList("q/1"), restored.deleted);
        assertFalse(restarted.getInfo("q", "1").isPresent());
    }

    @Test
    public void testDeletingALiveCursorClearsItsScrollsAndDeletesItsSavedCopy() {
        RestoredStore restored = new RestoredStore("q", CursorResource.INTERRUPTED);
        CursorDriverBase restarted = driver(restored);
        restarted.create("q", request());
        StubCursor cursor = (StubCursor) restored.getQueryResource("q").get().getCursorResource("2").get().getCursor();
        assertEquals(Optional.of(true), restarted.delete("q", "2"));
        assertEquals(1, cursor.cleared);
        assertEquals(java.util.Collections.singletonList("q/2"), restored.deleted);
    }

    @Test
    public void testDeletingAnUnknownCursorOfAKnownQueryIsNotFound() {
        //was a NoSuchElementException (Optional.get on no cursor) before F35.3a
        query(store, "q");
        assertFalse(driver.delete("q", "7").isPresent());
    }

    private static CursorDriverBase failing(ResourceStore store, RuntimeException failure) {
        CursorDriverBase driver = new CursorDriverBase(new MetricRegistry(), store, new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected CursorResource createResource(QueryResource queryResource, String cursorId, CreateCursorRequest cursorRequest) {
                throw failure;
            }

            @Override
            public CursorResource resume(QueryResource query, CursorResource saved) {
                return new CursorResource(saved.getCursorId(), new StubCursor(), PROFILE, saved.getCursorRequest());
            }

            @Override
            public Optional<org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal> traversal(
                    com.yangdb.fuse.model.execution.plan.PlanWithCost plan, String ontology) {
                return Optional.empty();
            }
        };
        driver.pageDriver = PageDriverBaseSavedPagesTest.driver(store);
        return driver;
    }

    @Test
    public void testRefusedCursorRequestAnswersTheRefusalAndAddsNoCursor() {
        //F29: a cursor factory refuses a bad request (a neighbourhood cursor without its tag): the caller gets why
        query(store, "q");
        FuseError.Refusal refusal = new FuseError.Refusal("neighbourhood", "neighbourhood cursor: tag is required");
        CursorResourceInfo created = failing(store, new FuseError.FuseErrorException("refused", refusal)).create("q", request()).get();
        assertSame(refusal, created.getError());
        assertFalse(store.getCursorResource("q", "1").isPresent());
    }

    @Test(expected = FuseError.FuseErrorException.class)
    public void testOtherCursorCreationErrorIsStillThrown() {
        //only refusals become an answer; any other failure is thrown as before
        query(store, "q");
        failing(store, new FuseError.FuseErrorException("boom", new FuseError("Cursor", "boom"))).create("q", request());
    }

    /** F2.2: a stored query with a variable-length relationship takes the paths-based cursors only */
    @Test
    public void testCursorOnAStoredVariableLengthQueryIsRefusedUnlessPathsBased() {
        com.yangdb.fuse.model.asgQuery.AsgQuery asg = com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.start("vl", "Dragons").build();
        asg.setVariableLength(new com.yangdb.fuse.model.asgQuery.AsgVariableLength(2, 1, 3));
        store.addQueryResource(new QueryResource(null, null, asg, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, "vl", "vl", false, System.currentTimeMillis(), 60000), null));
        CursorResourceInfo refused = driver.create("vl", new com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest()).get();
        assertTrue(refused.getError() instanceof FuseError.Refusal);
        assertTrue(refused.getError().getErrorDescription(),
                refused.getError().getErrorDescription().startsWith("the projection cursor is not supported with variable-length"));
        assertFalse("nothing is stored", store.getCursorResource("vl", "1").isPresent());
        assertTrue(driver.create("vl", new com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest()).get()
                .getError() instanceof FuseError.Refusal);
        assertEquals(null, driver.create("vl", request()).get().getError());
        assertEquals(null, driver.create("vl", new com.yangdb.fuse.model.transport.cursor.CountCursorRequest()).get().getError());
    }

    private void aggregateQuery(String id) {
        com.yangdb.fuse.model.asgQuery.AsgQuery asg = com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.start(id, "Dragons").build();
        asg.setAggregation(new com.yangdb.fuse.model.asgQuery.AsgAggregation());
        store.addQueryResource(new QueryResource(null, null, asg, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, id, id, false, System.currentTimeMillis(), 60000), null));
    }

    /** F18: another cursor would answer the matches, or their number per type, instead of the groups */
    @Test
    public void testOnlyThePathsCursorsAnswerAnAggregate() {
        aggregateQuery("agg");
        for (CreateCursorRequest other : new CreateCursorRequest[]{
                new com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest(),
                new com.yangdb.fuse.model.transport.cursor.CountCursorRequest(),
                new com.yangdb.fuse.model.transport.cursor.CreateCsvCursorRequest(),
                new com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest()}) {
            FuseError refused = driver.create("agg", other).get().getError();
            assertTrue("HTTP 400", refused instanceof FuseError.Refusal);
            assertEquals("Unsupported Cypher RETURN", refused.getErrorCode());
            assertEquals("the " + other.getCursorType() + " cursor is not supported with an aggregate in RETURN: use the "
                    + "paths or forwardPaths cursor", refused.getErrorDescription());
        }
        assertEquals(null, driver.create("agg", new com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest()).get().getError());
        assertEquals(null, driver.create("agg", new com.yangdb.fuse.model.transport.cursor
                .CreateForwardOnlyPathTraversalCursorRequest()).get().getError());
    }
}
