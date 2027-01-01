package com.yangdb.fuse.dispatcher.driver;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.Drain;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.CursorLease;
import com.yangdb.fuse.dispatcher.resource.CursorPosition;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStoreFactory;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * F35.3b: a cursor on a Point in Time goes on on another engine task. Two engines here have their own memory and share
 * one saved store with a clock the tests move. The conditional writes on the real system index are
 * {@code PersistentResourceStoreIT}'s, two running engines {@code docker/e2e/cursor_handover.py}'s.
 */
public class PageDriverBaseHandoverTest {
    private static final long LEASE = 30_000;

    private final Map<String, SavedCursor> cursorDocs = new HashMap<>();
    private final Map<String, PageResource> pageDocs = new LinkedHashMap<>();
    private final Map<String, QueryMetadata> queryDocs = new HashMap<>();
    private PlanWithCost<com.yangdb.fuse.model.execution.plan.composite.Plan,
            com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost> savedPlan = CursorDriverBaseTest.plan();
    private int maxRows = -1;
    private int total = 25;
    private int firstRow = 0;
    private long now = 1_000_000;
    /** run once, by the next read of rows */
    private Runnable duringRead = () -> { };
    private RuntimeException saveFailure;
    /** the failing save reached the saved cursor all the same */
    private boolean savedAllTheSame;
    private int pointsInTimeDeleted;
    private int pointInTimeExtended;
    private int heartbeats;
    /** the rows projections saved: each document's id and its rowId */
    private final Map<String, Long> projected = new java.util.TreeMap<>();
    /** the rowId a projection would start with now */
    private long firstFree = 100;

    private final Engine a = new Engine("a");
    private final Engine b = new Engine("b");

    private static final class SavedCursor {
        String engine;
        long seqNo;
        long heartbeat;
        String state;
        CursorPosition position;
        CreateCursorRequest request;
    }

    /** the system index as {@code engine} sees it */
    private final class SharedStore extends InMemoryResourceStore {
        private final String engine;

        SharedStore(String engine) {
            this.engine = engine;
        }

        @Override
        public boolean addQueryResource(QueryResource query) {
            queryDocs.put(query.getQueryMetadata().getId(), query.getQueryMetadata());
            return true;
        }

        @Override
        public Optional<QueryResource> getQueryResource(String queryId) {
            return Optional.ofNullable(queryDocs.get(queryId)).map(metadata -> query(metadata, savedPlan).markRestored());
        }

        @Override
        public boolean addCursorResource(String queryId, CursorResource cursor, QueryMetadata query) {
            SavedCursor doc = new SavedCursor();
            doc.request = cursor.getCursorRequest();
            doc.position = cursor.getPosition();
            cursorDocs.put(queryId + "/" + cursor.getCursorId(), doc);
            write(doc, cursor);
            if (cursor.getPosition() == null) cursor.withLease(null);
            return true;
        }

        private void write(SavedCursor doc, CursorResource cursor) {
            doc.engine = engine;
            doc.heartbeat = now;
            doc.state = cursor.getState();
            cursor.withLease(new CursorLease(++doc.seqNo, 1, now, 0, 0));
        }

        @Override
        public Optional<CursorResource> getCursorResource(String queryId, String cursorId) {
            return Optional.ofNullable(cursorDocs.get(queryId + "/" + cursorId)).map(doc -> {
                long left = doc.heartbeat + LEASE - now;
                String state = CursorResource.DONE.equals(doc.state) || CursorResource.FAILED.equals(doc.state) ? doc.state :
                        !engine.equals(doc.engine) && left > 0 ? CursorResource.RUNNING_ELSEWHERE : CursorResource.INTERRUPTED;
                return CursorResource.restored(cursorId, doc.request, 1L, state).withPosition(doc.position)
                        .withLease(new CursorLease(doc.seqNo, 1, doc.heartbeat, left, 0));
            });
        }

        private boolean writeAsHolder(QueryMetadata query, CursorResource cursor) {
            SavedCursor doc = cursorDocs.get(query.getId() + "/" + cursor.getCursorId());
            if (doc == null) { //deleted
                cursor.withLease(null);
                return true;
            }
            if (doc.seqNo != cursor.getLease().getSeqNo() && !doc.engine.equals(engine)) return false;
            write(doc, cursor);
            return true;
        }

        @Override
        public boolean renewCursor(QueryMetadata query, CursorResource cursor) {
            return cursor.getLease() == null || writeAsHolder(query, cursor);
        }

        @Override
        public boolean saveCursor(QueryMetadata query, CursorResource cursor) {
            if (saveFailure != null && !savedAllTheSame) throw saveFailure;
            if (!writeAsHolder(query, cursor)) return false;
            if (cursor.getLease() != null) cursorDocs.get(query.getId() + "/" + cursor.getCursorId()).position = cursor.getPosition();
            if (saveFailure != null) throw saveFailure;
            return true;
        }

        @Override
        public boolean updateCursor(String queryId, String cursorId, String state) {
            SavedCursor doc = cursorDocs.get(queryId + "/" + cursorId);
            doc.engine = engine;
            doc.heartbeat = now;
            doc.state = state;
            return true;
        }

        @Override
        public Runnable keepCursorAlive(QueryMetadata query, CursorResource cursor) {
            heartbeats++;
            return () -> heartbeats--;
        }

        @Override
        public boolean deleteCursorResource(String queryId, String cursorId) {
            return cursorDocs.remove(queryId + "/" + cursorId) != null;
        }

        @Override
        public boolean addPageResource(String queryId, String cursorId, PageResource page, QueryMetadata query) {
            pageDocs.put(queryId + "/" + cursorId + "/" + page.getPageId(), page);
            return true;
        }

        @Override
        public Optional<PageResource> getPageResource(String queryId, String cursorId, String pageId) {
            return Optional.ofNullable(pageDocs.get(queryId + "/" + cursorId + "/" + pageId));
        }

        @Override
        public List<PageResource> getPageResources(String queryId, String cursorId) {
            return new ArrayList<>(pageDocs.values());
        }
    }

    /** {@code total} rows, numbered from {@code firstRow}, each once */
    private final class Rows implements Cursor<Object> {
        private int next = firstRow;

        @Override
        public QueryResultBase getNextResults(int size) {
            int count = Math.max(0, Math.min(size, firstRow + total - next));
            AssignmentsQueryResult<Entity, ?> page = PageDriverBaseKeptPagesTest.rows(next, count);
            next += count;
            Runnable once = duringRead;
            duringRead = () -> { };
            once.run();
            return page;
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
            return true;
        }
    }

    /** as an async projection: its page call only starts it, and the test reads its pages ({@link #step}) */
    private final class Projection implements Cursor<Object> {
        private final Rows rows = new Rows();
        private Drain drain;
        private boolean started;
        private boolean ended;
        private int size;
        private long nextRow = -1;

        @Override
        public boolean takeDrain(Drain drain) {
            if (!started) this.drain = drain;
            return true;
        }

        @Override
        public QueryResultBase getNextResults(int size) {
            if (drain != null && !started) {
                started = true;
                this.size = size;
                drain.begin();
            }
            return PageDriverBaseKeptPagesTest.rows(0, 0);
        }

        /** reads the next page and saves its rows; false when there was none */
        boolean step() {
            AssignmentsQueryResult<Entity, ?> page = (AssignmentsQueryResult<Entity, ?>) rows.getNextResults(size);
            if (page.getSize() > 0 && nextRow < 0) nextRow = drain.firstRow(() -> firstFree);
            drain.read(size, page);
            page.getAssignments().forEach(row -> projected.put(row.getEntities().get(0).geteID(), nextRow++));
            return page.getSize() > 0;
        }

        /** to its end, as the engine's does */
        void run() {
            try {
                while (step());
            } catch (RuntimeException e) {
                end(e);
                throw e;
            }
            end(null);
        }

        private void end(RuntimeException failure) {
            ended = true;
            drain.end(failure);
        }

        @Override
        public boolean isBusy() {
            return started && !ended;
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
            return true;
        }
    }

    private final class Engine {
        Projection projection;
        final ResourceStoreFactory store;
        final PageDriverBase pages;
        final CursorDriverBase cursors;
        int resumed;

        Engine(String name) {
            store = new ResourceStoreFactory(new SharedStore(name));
            pages = new PageDriverBase(store, new DefaultAppUrlSupplier("/fuse"), null) {
                @Override
                protected PageResource<QueryResultBase> createResource(QueryResource query, CursorResource cursor, String pageId, int size) {
                    QueryResultBase rows = cursor.getCursor().getNextResults(size);
                    return new PageResource<>(pageId, rows, size, 1).withActualSize(rows.getSize()).available();
                }
            };
            cursors = new CursorDriverBase(new MetricRegistry(), store, new DefaultAppUrlSupplier("/fuse")) {
                @Override
                protected CursorResource createResource(QueryResource query, String cursorId, CreateCursorRequest request) {
                    if (isConsistent(request)) {
                        PointInTimes.register(PointInTimes.cursorContext(query.getQueryMetadata().getId(), cursorId),
                                new PointInTimes.Handle("pit", 0, answered -> { pointInTimeExtended++; answered.run(); }, () -> pointsInTimeDeleted++));
                    }
                    return new CursorResource(cursorId, rows(request), CursorDriverBaseTest.PROFILE, request);
                }

                private Cursor<Object> rows(CreateCursorRequest request) {
                    return request instanceof ProjectionCursorRequest ? projection = new Projection() : new Rows();
                }

                @Override
                public CursorResource resume(QueryResource query, CursorResource saved) {
                    resumed++;
                    assertEquals("pit", saved.getPosition().getPointInTime());
                    Cursor<Object> rows = rows(saved.getCursorRequest());
                    //as the cursor driver of the engine does: a cursor that returned its last row reads nothing
                    if (CursorResource.DONE.equals(saved.getState()) && rows instanceof Rows) ((Rows) rows).next = firstRow + total;
                    return new CursorResource(saved.getCursorId(), rows, CursorDriverBaseTest.PROFILE, saved.getCursorRequest());
                }

                @Override
                public Optional<GraphTraversal> traversal(PlanWithCost plan, String ontology) {
                    return Optional.empty();
                }
            };
            cursors.pageDriver = pages;
            pages.setCursorDriver(() -> cursors);
        }

        /** the ids of the rows of the cursor's next page */
        List<String> page(String cursorId, int size) {
            return rows(cursorId, pages.create("q", cursorId, size).get().getResourceId());
        }

        @SuppressWarnings("unchecked")
        List<String> rows(String cursorId, String pageId) {
            return Stream.ofAll(((AssignmentsQueryResult<Entity, ?>) pages.getData("q", cursorId, pageId).get()).getAssignments())
                    .map(row -> row.getEntities().get(0).geteID()).toJavaList();
        }

        CursorInterruptedException refusal(String cursorId) {
            try {
                pages.create("q", cursorId, 10);
            } catch (CursorInterruptedException e) {
                return e;
            }
            fail("a page of " + cursorId + " was returned");
            return null;
        }
    }

    private QueryResource query(QueryMetadata metadata, PlanWithCost<com.yangdb.fuse.model.execution.plan.composite.Plan,
            com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost> plan) {
        return new QueryResource(null, null, null, metadata, plan).withMaxRows(maxRows);
    }

    private static CreateCursorRequest consistent(CreateCursorRequest request) {
        request.setConsistent(true);
        return request;
    }

    /** a query posted on engine a, and a cursor that may move */
    private String cursor() {
        return cursor(consistent(new CreatePathsCursorRequest(new CreatePageRequest(10))));
    }

    private String cursor(CreateCursorRequest request) {
        a.store.addQueryResource(query(new QueryMetadata(CreateQueryRequestMetadata.StorageType._volatile, "q", "q", false,
                System.currentTimeMillis(), 60_000), CursorDriverBaseTest.plan()));
        return a.cursors.create("q", request).get().getResourceId();
    }

    private static List<String> horses(int from, int to) {
        return java.util.stream.IntStream.range(from, to).mapToObj(i -> "Horse_" + i).collect(java.util.stream.Collectors.toList());
    }

    @Test
    public void testCursorContinuesOnAnotherEngineAfterTheLeaseWithEveryRowOnce() {
        String cursor = cursor();
        assertEquals(horses(0, 10), a.page(cursor, 10));
        assertEquals(horses(10, 13), a.page(cursor, 3));
        now += LEASE;
        assertEquals(horses(13, 20), b.page(cursor, 7));
        assertEquals("the iterator is kept", horses(20, 25), b.page(cursor, 7));
        assertEquals(1, b.resumed);
        assertEquals("its Point in Time is not needed after the last row", 1, pointsInTimeDeleted);
    }

    @Test
    public void testResumedCursorGoesOnWithThePageIdsAndListsAllItsPages() {
        String cursor = cursor();
        a.page(cursor, 10);
        now += LEASE;
        assertEquals("2", b.pages.create("q", cursor, 10).get().getResourceId());
        assertEquals(2, Stream.ofAll(b.pages.getInfo("q", cursor).get().getResourceUrls()).size());
        assertEquals("a page the other engine returned", horses(0, 10), b.rows(cursor, "1"));
    }

    @Test
    public void testLiveLeaseIsRefusedWithTheSecondsLeft() {
        String cursor = cursor();
        a.page(cursor, 10);
        now += 10_001;
        CursorInterruptedException refusal = b.refusal(cursor);
        assertEquals(CursorResource.RUNNING_ELSEWHERE, refusal.getState());
        assertEquals("rounded up, so asking again then is not too early", Long.valueOf(20), refusal.getRetryAfterSeconds());
        assertEquals("its holder reads on", horses(10, 20), a.page(cursor, 10));
        now += LEASE - 1;
        assertEquals("that page renewed the lease", Long.valueOf(1), b.refusal(cursor).getRetryAfterSeconds());
        assertEquals(0, b.resumed);
    }

    @Test
    public void testEngineThatLostTheCursorIsRefusedAndMayTakeItBack() {
        String cursor = cursor();
        a.page(cursor, 10);
        now += LEASE;
        assertEquals(horses(10, 15), b.page(cursor, 5));
        assertEquals(CursorResource.RUNNING_ELSEWHERE, a.refusal(cursor).getState());
        assertEquals(CursorResource.RUNNING_ELSEWHERE, a.refusal(cursor).getState());
        now += LEASE;
        assertEquals(horses(15, 25), a.page(cursor, 10));
    }

    @Test
    public void testPageReadWhileAnotherEngineTookTheCursorOverIsNotReturned() {
        String cursor = cursor();
        a.page(cursor, 10);
        List<String> other = new ArrayList<>();
        duringRead = () -> {
            now += LEASE;
            other.addAll(b.page(cursor, 10));
        };
        assertEquals(CursorResource.RUNNING_ELSEWHERE, a.refusal(cursor).getState());
        assertEquals("returned once, by the engine that took over", horses(10, 20), other);
        assertEquals("and saved once", 2, pageDocs.size());
        assertEquals(horses(20, 25), b.page(cursor, 10));
    }

    @Test
    public void testPageWhosePositionIsNotSavedFailsAndItsRowsComeWithTheRetry() {
        String cursor = cursor();
        a.page(cursor, 10);
        saveFailure = new IllegalStateException("system index down");
        try {
            a.page(cursor, 10);
            fail("another engine would return these rows again");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("position could not be saved"));
            assertEquals(saveFailure, e.getCause());
        }
        saveFailure = null;
        assertEquals(horses(10, 20), a.page(cursor, 10));
    }

    @Test
    public void testPageWhosePositionWasSavedAfterAllIsReadByItsId() {
        String cursor = cursor();
        a.page(cursor, 10);
        saveFailure = new IllegalStateException("no answer");
        savedAllTheSame = true;
        try {
            a.page(cursor, 10);
            fail("this engine can't know");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("a later one if the position was saved after all"));
        }
        saveFailure = null;
        assertEquals("page 3 follows, so page 2 was counted", "3", a.pages.create("q", cursor, 10).get().getResourceId());
        assertEquals(horses(10, 20), a.rows(cursor, "2"));
        assertEquals(horses(20, 25), a.rows(cursor, "3"));
    }

    @Test
    public void testPageThatRunsOutOfTimeOrMemoryIsReadAgainInFull() {
        String cursor = cursor();
        for (Throwable failure : Arrays.asList(new BudgetExceededException(new BudgetBreach(TraversalBudget.TIMEOUT_MS, 3, "A")),
                new OutOfMemoryError("test"))) {
            duringRead = () -> {
                if (failure instanceof Error) throw (Error) failure;
                throw (RuntimeException) failure;
            };
            try {
                a.page(cursor, 10);
                fail("the read failed");
            } catch (BudgetExceededException | OutOfMemoryError e) {
                assertEquals(failure, e);
            }
        }
        assertEquals("a time limit starts anew with each page", horses(0, 10), a.page(cursor, 10));
    }

    @Test
    public void testRequestsOfOneCursorAtOnceReturnEachRowOnce() throws Exception {
        String cursor = cursor();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(5);
        try {
            List<java.util.concurrent.Future<List<String>>> pages = new ArrayList<>();
            for (int i = 0; i < 5; i++) pages.add(pool.submit(() -> a.page(cursor, 5)));
            HashSet<String> rows = new HashSet<>();
            for (java.util.concurrent.Future<List<String>> page : pages) rows.addAll(page.get());
            assertEquals(new HashSet<>(horses(0, 25)), rows);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void testPageThatFailsHalfWayIsReadAgainInFull() {
        String cursor = cursor();
        a.page(cursor, 10);
        duringRead = () -> {
            throw new IllegalStateException("search failed");
        };
        try {
            a.page(cursor, 10);
            fail("the read failed");
        } catch (IllegalStateException e) {
            assertEquals("search failed", e.getMessage());
        }
        assertEquals("not the rows after the ones the failed read had", horses(10, 20), a.page(cursor, 10));
    }

    @Test
    public void testRefusedBudgetDoesNotStartTheCursorOver() {
        String cursor = cursor();
        duringRead = () -> {
            throw new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A"));
        };
        try {
            a.page(cursor, 10);
            fail("the budget is spent");
        } catch (BudgetExceededException e) {
            assertFalse(a.store.getCursorResource("q", cursor).get().isRestored());
        }
        assertEquals(0, a.resumed);
    }

    @Test
    public void testSecondReadingWithOtherRowsIsRefusedNotContinued() {
        String cursor = cursor();
        a.page(cursor, 10);
        now += LEASE;
        firstRow = 1;
        CursorInterruptedException refusal = b.refusal(cursor);
        assertEquals(CursorResource.INTERRUPTED, refusal.getState());
        assertTrue(refusal.getMessage(), refusal.getMessage().contains("gave other rows"));
        assertNull("asking again does not help", refusal.getRetryAfterSeconds());
        assertEquals("still refused", CursorResource.INTERRUPTED, b.refusal(cursor).getState());
    }

    @Test
    public void testCursorReadToItsEndHasOnlyEmptyPagesOnAnotherEngine() {
        String cursor = cursor();
        a.page(cursor, 100);
        //no lease to wait for: nobody reads on
        assertEquals(Collections.emptyList(), b.page(cursor, 100));
        assertEquals("nor does the engine that read it", Collections.emptyList(), a.page(cursor, 100));
    }

    @Test
    public void testRowCapHoldsOverBothEngines() {
        maxRows = 12;
        String cursor = cursor();
        assertEquals(10, a.page(cursor, 10).size());
        now += LEASE;
        assertEquals(horses(10, 12), b.page(cursor, 10));
    }

    @Test
    public void testOnlyAPagingCursorOnAPointInTimeMoves() {
        String scroll = cursor(new CreatePathsCursorRequest(new CreatePageRequest(10)));
        String graph = a.cursors.create("q", consistent(new CreateGraphCursorRequest(new CreatePageRequest(10)))).get().getResourceId();
        assertEquals("ids as before", Arrays.asList("1", "2"), Arrays.asList(scroll, graph));
        a.page(scroll, 10);
        a.page(graph, 10);
        now += LEASE;
        for (String cursor : Arrays.asList(scroll, graph)) {
            CursorInterruptedException refusal = b.refusal(cursor);
            assertEquals(CursorResource.INTERRUPTED, refusal.getState());
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("\"consistent\": true"));
        }
        assertEquals(0, b.resumed);
    }

    private String projection() {
        String cursor = cursor(consistent(new ProjectionCursorRequest().async(true)));
        assertEquals(0, a.page(cursor, 10).size());
        return cursor;
    }

    private String savedState(String cursor) {
        return cursorDocs.get("q/" + cursor).state;
    }

    private Map<String, Long> everyRowNumberedFrom(long first) {
        Map<String, Long> rows = new java.util.TreeMap<>();
        for (int i = 0; i < total; i++) rows.put("Horse_" + i, first + i);
        return rows;
    }

    @Test
    public void testProjectionIsRunAgainOnAnotherEngineAfterTheLeaseWithTheSameRowNumbers() {
        String cursor = projection();
        assertTrue("its id is its own on every engine", cursor.contains("-"));
        a.projection.step();
        a.projection.step();
        assertEquals(20, projected.size());
        firstFree = 120; //as the rows saved so far say
        now += LEASE;
        assertEquals("the answer has no rows", Collections.emptyList(), b.page(cursor, 10));
        assertEquals(CursorResource.OPEN, savedState(cursor));
        b.projection.run();
        assertEquals(everyRowNumberedFrom(100), projected);
        assertEquals(CursorResource.DONE, savedState(cursor));
        assertEquals("released once, at the end", 1, pointsInTimeDeleted);
    }

    @Test
    public void testDrainHoldsTheCursorWhileItReads() {
        String cursor = projection();
        assertEquals("beyond the page request", 1, heartbeats);
        now += LEASE - 1;
        a.projection.step();
        now += 10_001;
        CursorInterruptedException refusal = b.refusal(cursor);
        assertEquals(CursorResource.RUNNING_ELSEWHERE, refusal.getState());
        assertEquals("a page read renews the lease", Long.valueOf(20), refusal.getRetryAfterSeconds());
        assertEquals("asked again, it reads on", 0, a.page(cursor, 10).size());
        assertEquals("with the drain it has", 1, heartbeats);
        a.projection.run();
        assertEquals(0, heartbeats);
        assertEquals(0, b.resumed);
        assertEquals(everyRowNumberedFrom(100), projected);
    }

    @Test
    public void testPointInTimeIsExtendedWithEachPageADrainReads() {
        projection();
        int before = pointInTimeExtended;
        a.projection.step();
        a.projection.step();
        assertEquals("its rows may all come from one search", before + 2, pointInTimeExtended);
        a.projection.run();
    }

    @Test
    public void testDrainThatLostItsCursorStopsAndLeavesItToTheOtherEngine() {
        String cursor = projection();
        a.projection.step();
        now += LEASE;
        b.page(cursor, 10);
        try {
            a.projection.run();
            fail("b holds it");
        } catch (CursorInterruptedException e) {
            assertEquals(CursorResource.RUNNING_ELSEWHERE, e.getState());
        }
        assertEquals("its last page is not saved", 10, projected.size());
        assertEquals("b's end to tell", CursorResource.OPEN, savedState(cursor));
        assertEquals("b reads it", 0, pointsInTimeDeleted);
        assertEquals("b's", 1, heartbeats);
        b.projection.run();
        assertEquals(everyRowNumberedFrom(100), projected);
        assertEquals(CursorResource.DONE, savedState(cursor));
    }

    @Test
    public void testEngineThatReadTheLastRowAfterItLostTheCursorDoesNotSayDone() {
        String cursor = projection();
        while (a.projection.step());
        now += LEASE;
        b.page(cursor, 10);
        try {
            a.projection.drain.end(null);
            fail("b holds it");
        } catch (CursorInterruptedException e) {
            assertEquals(CursorResource.RUNNING_ELSEWHERE, e.getState());
        }
        assertEquals(CursorResource.OPEN, savedState(cursor));
        b.projection.run();
        assertEquals(everyRowNumberedFrom(100), projected);
        assertEquals(CursorResource.DONE, savedState(cursor));
    }

    @Test
    public void testSecondRunThatReadsOtherRowsFailsTheProjectionOnEveryEngine() {
        secondRunFails(() -> firstRow = 1);
    }

    @Test
    public void testSecondRunThatEndsBeforeTheFirstOneGotFailsTheProjectionOnEveryEngine() {
        secondRunFails(() -> total = 10); //all of them as before
    }

    private void secondRunFails(Runnable change) {
        String cursor = projection();
        a.projection.step();
        a.projection.step();
        now += LEASE;
        change.run();
        b.page(cursor, 10);
        try {
            b.projection.run();
            fail("rows of the first run are left over");
        } catch (CursorInterruptedException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("gave other rows"));
        }
        assertEquals(CursorResource.FAILED, savedState(cursor));
        assertEquals("a finds out that it lost the cursor", CursorResource.RUNNING_ELSEWHERE, a.refusal(cursor).getState());
        for (Engine engine : Arrays.asList(a, b, new Engine("c"))) {
            CursorInterruptedException refusal = engine.refusal(cursor);
            assertEquals(CursorResource.FAILED, refusal.getState());
            assertNull("asking again does not help", refusal.getRetryAfterSeconds());
        }
    }

    @Test
    public void testSecondRunReadsPagesOfTheFirstRunsSizeWhateverIsAsked() {
        String cursor = projection();
        a.projection.step();
        now += LEASE;
        b.page(cursor, 7);
        assertEquals(10, b.projection.size);
        b.projection.run();
        assertEquals(CursorResource.DONE, savedState(cursor));
    }

    @Test
    public void testThirdRunIsCheckedAgainstTheFurthestPageAnyRunSaved() {
        String cursor = projection();
        a.projection.step();
        a.projection.step();
        now += LEASE;
        b.page(cursor, 10);
        b.projection.step();
        assertEquals("b is not as far", "10x2", cursorDocs.get("q/" + cursor).position.getPages());
        now += LEASE;
        Engine c = new Engine("c");
        c.page(cursor, 10);
        c.projection.run();
        assertEquals(everyRowNumberedFrom(100), projected);
        assertEquals("10x3", cursorDocs.get("q/" + cursor).position.getPages());
    }

    @Test
    public void testProjectionWhoseEngineDiedBeforeItsFirstPageStartsFresh() {
        String cursor = projection();
        firstFree = 500; //another cursor saved rows meanwhile
        now += LEASE;
        b.page(cursor, 7);
        assertEquals("no page to compare with", 7, b.projection.size);
        b.projection.run();
        assertEquals(everyRowNumberedFrom(500), projected);
    }

    @Test
    public void testEndedProjectionAnswersAnEmptyPageOnAnotherEngineAndIsNotRunAgain() {
        String cursor = projection();
        a.projection.run();
        projected.clear();
        assertEquals("nobody holds it", Collections.emptyList(), b.page(cursor, 10));
        assertFalse(b.projection.started);
        assertEquals(CursorResource.DONE, savedState(cursor));
    }

    @Test
    public void testProjectionWhosePositionIsNotSavedDoesNotWriteThatPage() {
        String cursor = projection();
        a.projection.step();
        saveFailure = new IllegalStateException("system index down");
        try {
            a.projection.run();
            fail("another run could not be checked against those rows");
        } catch (IllegalStateException e) {
            assertEquals(saveFailure, e);
        }
        assertEquals(10, projected.size());
        saveFailure = null;
        now += LEASE;
        assertEquals("its end was not saved either", CursorResource.OPEN, savedState(cursor));
        b.page(cursor, 10);
        b.projection.run();
        assertEquals("so another engine runs it again", everyRowNumberedFrom(100), projected);
    }

    @Test
    public void testProjectionWhoseEndIsNotSavedIsRunAgainOnAnotherEngineAndDoesNotShortenItsQuery() {
        String cursor = projection();
        a.pages.create("q", cursor, 10);
        while (a.projection.step());
        saveFailure = new IllegalStateException("no answer");
        a.projection.end(null);
        saveFailure = null;
        assertFalse("a drained query expires sooner, and its Point in Time with it",
                a.store.getCursorResource("q", cursor).get().isDrained());
        assertEquals(0, pointsInTimeDeleted);
        now += LEASE;
        b.pages.create("q", cursor, 10);
        b.projection.run();
        assertEquals(CursorResource.DONE, savedState(cursor));
        assertEquals(everyRowNumberedFrom(100), projected);
    }

    @Test
    public void testOldDrainDoesNotTakeThePointInTimeOfTheRunThatFollowedOnItsEngine() {
        String cursor = projection();
        a.pages.create("q", cursor, 10);
        a.projection.step();
        Projection old = a.projection;
        now += LEASE;
        b.pages.create("q", cursor, 10);
        assertEquals(CursorResource.RUNNING_ELSEWHERE, a.refusal(cursor).getState());
        now += LEASE;
        a.pages.create("q", cursor, 10);
        String context = PointInTimes.cursorContext("q", cursor);
        PointInTimes.register(context, new PointInTimes.Handle("pit", 0, answered -> { pointInTimeExtended++; answered.run(); }, () -> pointsInTimeDeleted++));
        try {
            old.run();
            fail("the old drain read on");
        } catch (CursorInterruptedException expected) {
            assertTrue("the new run reads it", PointInTimes.get(context).isPresent());
        }
        assertEquals(0, pointsInTimeDeleted);
        a.projection.run();
        assertEquals(CursorResource.DONE, savedState(cursor));
        assertEquals(1, pointsInTimeDeleted);
    }

    @Test
    public void testProjectionIsNotRunAgainWhileAnotherOfItsQueryRunsThere() {
        String cursor = projection();
        a.pages.create("q", cursor, 10);
        a.projection.step();
        now += LEASE;
        String other = b.cursors.create("q", consistent(new ProjectionCursorRequest())).get().getResourceId();
        b.pages.create("q", other, 10);
        CursorInterruptedException refusal = b.refusal(cursor);
        assertTrue(refusal.getMessage(), refusal.getMessage().contains("another projection of its query is running"));
        assertNull("asking again does not help", refusal.getRetryAfterSeconds());
        assertEquals("not taken", "a", cursorDocs.get("q/" + cursor).engine);
    }

    @Test
    public void testDrainOfACursorDeletedOnAnotherEngineStops() {
        String cursor = projection();
        a.projection.step();
        cursorDocs.clear();
        try {
            a.projection.run();
            fail("nobody can ask for it any more");
        } catch (CursorInterruptedException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("it was deleted"));
        }
        assertEquals(10, projected.size());
        assertEquals("no other engine reads it", 1, pointsInTimeDeleted);
        assertEquals(0, heartbeats);
    }

    @Test
    public void testProjectionOnAScrollStaysOnItsEngine() {
        String cursor = cursor(new ProjectionCursorRequest().async(true));
        a.page(cursor, 10);
        assertEquals("1", cursor);
        assertEquals(0, heartbeats);
        a.projection.step();
        now += LEASE;
        CursorInterruptedException refusal = b.refusal(cursor);
        assertNull(refusal.getRetryAfterSeconds());
        assertTrue(refusal.getMessage(), refusal.getMessage().contains("projection cursor that reads one Point in Time"));
        a.projection.run();
        assertEquals(everyRowNumberedFrom(100), projected);
        assertEquals(CursorResource.DONE, savedState(cursor));
    }

    /** a later version may save the position of a cursor that this one can't go on with */
    @Test
    public void testSavedPositionOfACursorThisVersionCannotContinueIsRefused() {
        String cursor = cursor();
        a.page(cursor, 10);
        cursorDocs.get("q/" + cursor).request = consistent(new CreateGraphCursorRequest(new CreatePageRequest(10)));
        now += LEASE;
        assertNull(b.refusal(cursor).getRetryAfterSeconds());
        assertEquals(0, b.resumed);
    }

    @Test
    public void testCursorOfAQueryPostedAgainUnderItsIdIsRefused() {
        String cursor = cursor();
        a.page(cursor, 10);
        now += LEASE;
        QueryMetadata first = queryDocs.get("q");
        queryDocs.put("q", new QueryMetadata(first.getStorageType(), "q", "q", false, first.getCreationTime() + 1, first.getTtl()));
        assertTrue(b.refusal(cursor).getMessage().contains("posted again"));
    }

    @Test
    public void testCursorOfAQuerySavedWithoutItsPlanIsRefused() {
        String cursor = cursor();
        a.page(cursor, 10);
        now += LEASE;
        savedPlan = null;
        assertTrue(b.refusal(cursor).getMessage().contains("the plan of its query is not saved"));
    }

    @Test
    public void testCursorsMadeByTwoEnginesOnOneSavedQueryHaveTheirOwnIds() {
        cursor();
        Engine c = new Engine("c");
        List<String> ids = new ArrayList<>();
        for (Engine engine : Arrays.asList(b, c)) {
            for (int i = 0; i < 3; i++) {
                ids.add(engine.cursors.create("q", new CreatePathsCursorRequest(new CreatePageRequest(10))).get().getResourceId());
            }
        }
        assertEquals(ids.toString(), 6, new HashSet<>(ids).size());
        assertEquals("no document was written over", 7, cursorDocs.size());
    }

    @Test
    public void testCursorOfAnInnerQueryHasTheIdOfTheOuterOne() {
        cursor();
        QueryResource inner = query(new QueryMetadata(CreateQueryRequestMetadata.StorageType._volatile, "in", "in", false,
                System.currentTimeMillis(), 60_000), CursorDriverBaseTest.plan());
        a.store.addQueryResource(inner);
        inner.getNextCursorId();
        a.store.getQueryResource("q").get().addInnerQueryResource(inner);
        String outer = a.cursors.create("q", consistent(new CreatePathsCursorRequest(new CreatePageRequest(10)))).get().getResourceId();
        assertEquals("not one that moves: its inner query's cursor would stay behind", "2", outer);
        assertTrue(inner.getCursorResource(outer).isPresent());
    }
}
