package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.dispatcher.cursor.Drain;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import com.yangdb.fuse.unipop.controller.common.BudgetedSearch;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.opensearch.transport.client.Client;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Matchers.any;
import static org.mockito.Matchers.anyInt;
import static org.mockito.Mockito.doAnswer;

/**
 * Q70: a projection cursor is busy while its drain is queued or running, so the in-memory store keeps its query (whose
 * expiry clears the scroll the drain reads) however long the drain takes; it is idle again once the drain ends.
 */
public class IndexProjectionCursorBusyTest {

    /** a projection cursor whose pages come from {@code page} instead of OpenSearch (no bulk write) */
    private static IndexProjectionCursor cursor(boolean async, ProjectionProgressRegistry progress, PageSource page) throws Exception {
        IndexProjectionCursor cursor = ProjectionCursors.cursor(async, progress, 4, Mockito.mock(Client.class));
        doAnswer(i -> page.next()).when(cursor).toQuery(anyInt());
        return cursor;
    }

    private interface PageSource {
        AssignmentsQueryResult next() throws Exception;
    }

    private static AssignmentsQueryResult rows() {
        return AssignmentsQueryResult.Builder.instance().withAssignment(Assignment.Builder.instance().build()).build();
    }

    private static AssignmentsQueryResult empty() {
        return AssignmentsQueryResult.Builder.instance().build();
    }

    @Test
    public void testAsyncDrainIsBusyUntilItsLastPageAndIdleAfter() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        CountDownLatch slowConsumer = new CountDownLatch(1);
        AtomicInteger pages = new AtomicInteger();
        IndexProjectionCursor cursor = cursor(true, progress, () -> {
            if (pages.incrementAndGet() == 2) {
                // the second page waits as a slow bulk write would: the cursor must stay busy meanwhile
                Assert.assertTrue(slowConsumer.await(10, TimeUnit.SECONDS));
            }
            return pages.get() < 3 ? rows() : empty();
        });
        Assert.assertFalse(cursor.isBusy());

        cursor.getNextResults(10);
        Assert.assertTrue(cursor.isBusy());
        slowConsumer.countDown();

        Assert.assertEquals(ProjectionProgress.State.done, ProjectionCursors.awaitFinished(progress).getState());
        Assert.assertEquals(3, pages.get());
        Assert.assertFalse(cursor.isBusy());
    }

    @Test
    public void testFailedAsyncDrainKeepsTheCausesAndIsIdleAfter() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        IndexProjectionCursor cursor = cursor(true, progress, () -> {
            throw new RuntimeException("all shards failed", new IllegalStateException("No search context found for id [7]"));
        });

        cursor.getNextResults(10);

        Assert.assertEquals(ProjectionProgress.State.failed, ProjectionCursors.awaitFinished(progress).getState());
        Assert.assertEquals("all shards failed; caused by: No search context found for id [7]", progress.get("q1").get().getError());
        Assert.assertFalse(cursor.isBusy());
    }

    /** Q96: the page driver keeps the cursor's Point in Time until then */
    @Test
    public void testAsyncDrainThatEndsOrFailsReportsItsEndOnceBeforeItsRecordAndNotEarlier() throws Exception {
        for (boolean fails : new boolean[]{false, true}) {
            ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
            CountDownLatch slowPage = new CountDownLatch(1);
            AtomicInteger pages = new AtomicInteger();
            RuntimeException failure = new IllegalStateException("all shards failed");
            IndexProjectionCursor cursor = cursor(true, progress, () -> {
                if (pages.incrementAndGet() == 1) return rows();
                Assert.assertTrue(slowPage.await(10, TimeUnit.SECONDS));
                if (fails) throw failure;
                return empty();
            });
            Drain drain = Mockito.mock(Drain.class);
            AtomicInteger ended = new AtomicInteger();
            doAnswer(i -> {
                Assert.assertTrue("its query must not expire yet", cursor.isBusy());
                Assert.assertEquals(ProjectionProgress.State.running, progress.get("q1").get().getState());
                Assert.assertSame(fails ? failure : null, i.getArguments()[0]);
                return ended.incrementAndGet();
            }).when(drain).end(any());
            Assert.assertTrue(cursor.takeDrain(drain));
            Assert.assertEquals(0, cursor.getNextResults(10).getSize());
            Mockito.verify(drain).begin();
            Assert.assertEquals("fails: " + fails, 0, ended.get());

            slowPage.countDown();
            Assert.assertEquals(fails ? ProjectionProgress.State.failed : ProjectionProgress.State.done,
                    ProjectionCursors.awaitFinished(progress).getState());
            Assert.assertEquals("fails: " + fails, 1, ended.get());
        }
    }

    /** its rows are read once: a second drain would find none, and its record would say that nothing was saved */
    @Test
    public void testEndedCursorAskedAgainKeepsItsRecord() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        AtomicInteger pages = new AtomicInteger();
        IndexProjectionCursor cursor = cursor(true, progress, () -> pages.incrementAndGet() < 3 ? rows() : empty());
        cursor.getNextResults(10);
        long started = ProjectionCursors.awaitFinished(progress).getStartedAt();
        Drain late = Mockito.mock(Drain.class);
        cursor.takeDrain(late);
        cursor.getNextResults(10);
        Assert.assertEquals(3, pages.get());
        Mockito.verifyZeroInteractions(late);
        Assert.assertEquals(started, progress.get("q1").get().getStartedAt());
    }

    /** F35.3b: how the page driver asks a projection that ended, here or on another engine task, for a page */
    @Test
    public void testCursorWithoutADrainReadsNothing() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        IndexProjectionCursor cursor = cursor(true, progress, IndexProjectionCursorBusyTest::rows);
        cursor.takeDrain(null);
        Assert.assertEquals(0, cursor.getNextResults(10).getSize());
        Assert.assertFalse(cursor.isBusy());
        Assert.assertFalse(progress.get("q1").isPresent());
    }

    /** Q96: it only reports the other cursor's drain; its own rows are still to be read */
    @Test
    public void testCursorAskedWhileAnotherDrainsTheQueryReadsWhenAskedAfterIt() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        progress.start("q1");
        AtomicInteger pages = new AtomicInteger();
        IndexProjectionCursor cursor = cursor(true, progress, () -> pages.incrementAndGet() < 3 ? rows() : empty());
        cursor.getNextResults(10);
        Assert.assertFalse(cursor.isBusy());
        Assert.assertEquals(0, pages.get());

        progress.done("q1", null, null);
        cursor.getNextResults(10);
        ProjectionCursors.awaitFinished(progress);
        Assert.assertEquals(3, pages.get());
    }

    /** F35.3b: every row was read, but another engine task holds the cursor: that one tells the end */
    @Test
    public void testDrainWhoseEndIsRefusedIsNotRecordedAsDone() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        IndexProjectionCursor cursor = cursor(true, progress, IndexProjectionCursorBusyTest::empty);
        Drain drain = Mockito.mock(Drain.class);
        Mockito.doThrow(new IllegalStateException("another engine task holds it")).when(drain).end(null);
        cursor.takeDrain(drain);
        cursor.getNextResults(10);
        ProjectionProgress ended = ProjectionCursors.awaitFinished(progress);
        Assert.assertEquals(ProjectionProgress.State.failed, ended.getState());
        Assert.assertEquals("another engine task holds it", ended.getError());
        Assert.assertFalse(cursor.isBusy());
    }

    /** a client that sees the record end finds the cursor idle: the drain stops being busy before it writes the end */
    @Test
    public void testDrainIsIdleBeforeItsRecordEnds() throws Exception {
        for (boolean fails : new boolean[]{false, true}) {
            IndexProjectionCursor[] self = new IndexProjectionCursor[1];
            java.util.List<Boolean> busyAtTheEnd = new java.util.ArrayList<>();
            ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1) {
                @Override
                public void done(String queryId, Throwable refused, BudgetBreach truncated) {
                    busyAtTheEnd.add(self[0].isBusy());
                    super.done(queryId, refused, truncated);
                }

                @Override
                public void failed(String queryId, Throwable cause) {
                    busyAtTheEnd.add(self[0].isBusy());
                    super.failed(queryId, cause);
                }
            };
            self[0] = cursor(true, progress, () -> {
                if (fails) throw new IllegalStateException("all shards failed");
                return empty();
            });
            self[0].getNextResults(10);
            ProjectionCursors.awaitFinished(progress);
            Assert.assertEquals("fails: " + fails, java.util.Collections.singletonList(false), busyAtTheEnd);
        }
    }

    @Test
    public void testBlockingDrainIsBusyWhileItRunsAndRethrowsItsFailure() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        IndexProjectionCursor[] self = new IndexProjectionCursor[1];
        AtomicInteger busyPages = new AtomicInteger();
        self[0] = cursor(false, progress, () -> {
            if (self[0].isBusy()) busyPages.incrementAndGet();
            if (busyPages.get() == 2) throw new IllegalStateException("bulk refused");
            return rows();
        });

        try {
            self[0].getNextResults(10);
            Assert.fail("a blocking drain's failure goes back to the caller");
        } catch (IllegalStateException e) {
            Assert.assertEquals("bulk refused", e.getMessage());
        }
        Assert.assertEquals(2, busyPages.get());
        Assert.assertFalse(self[0].isBusy());
        Assert.assertEquals(ProjectionProgress.State.failed, progress.get("q1").get().getState());
    }

    @Test
    public void testRefusedAsyncDrainIsNotLeftBusy() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        progress.executor().shutdownNow();
        IndexProjectionCursor cursor = cursor(true, progress, IndexProjectionCursorBusyTest::empty);

        cursor.getNextResults(10);

        Assert.assertFalse(cursor.isBusy());
        Assert.assertEquals(ProjectionProgress.State.failed, progress.get("q1").get().getState());
    }

    /** Q68: a projection reads every page of its query in one page call; the nodes of a plain scan count per page */
    @Test
    public void testBlockingDrainOfAPlainScanCountsItsNodesPerPage() throws Exception {
        for (boolean plainScan : new boolean[]{true, false}) {
            ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
            AtomicInteger pages = new AtomicInteger();
            IndexProjectionCursor cursor = cursor(false, progress, () -> {
                BudgetScope.current().nodes("h", Arrays.asList(1, 2).iterator()).forEachRemaining(node -> { });
                return pages.incrementAndGet() < 5 ? rows() : empty();
            });
            BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, null, TraversalBudget.OnBreach.truncate), plainScan);
            scope.run(() -> cursor.getNextResults(2));
            Assert.assertEquals(5, pages.get());
            Assert.assertEquals(plainScan, scope.getBreach() == null);
            Assert.assertSame("its record says so too", scope.getBreach(), progress.get("q1").get().getTruncated());
        }
    }

    /** Q72: before the fix the pool thread had no budget, so the scan cap failed the projection whatever onBreach said */
    @Test
    public void testAsyncDrainPastTheScanCapFollowsTheCursorsOnBreach() throws Exception {
        for (TraversalBudget.OnBreach onBreach : TraversalBudget.OnBreach.values()) {
            ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
            AtomicInteger pages = new AtomicInteger();
            IndexProjectionCursor cursor = cursor(true, progress, () -> {
                if (pages.incrementAndGet() == 2) {
                    readPastTheScanCap(5);
                }
                return pages.get() < 3 ? rows() : empty();
            });
            BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, null, onBreach));
            scope.run(() -> cursor.getNextResults(10));

            ProjectionProgress ended = ProjectionCursors.awaitFinished(progress);
            if (onBreach == TraversalBudget.OnBreach.truncate) {
                Assert.assertEquals(ended.getError(), ProjectionProgress.State.done, ended.getState());
                Assert.assertEquals(BudgetBreach.SCAN_LIMIT, ended.getTruncated().getBudget());
                Assert.assertEquals(5, ended.getTruncated().getLimit());
            } else {
                Assert.assertEquals(ProjectionProgress.State.failed, ended.getState());
                Assert.assertTrue(ended.getError(), ended.getError().startsWith("scan limit reached"));
                Assert.assertNull(ended.getTruncated());
            }
        }
    }

    /** what a controller does for a search with no limit of its own, once a hit past the engine's cap is seen */
    private static void readPastTheScanCap(long cap) {
        SearchBuilder search = new SearchBuilder();
        search.setLimit(cap);
        search.setCapped(true);
        SearchHitScrollIterable hits = Mockito.mock(SearchHitScrollIterable.class);
        ArgumentCaptor<Runnable> limitPassed = ArgumentCaptor.forClass(Runnable.class);
        BudgetedSearch.capAtScanLimit(hits, search, null);
        Mockito.verify(hits).onLimitPassed(limitPassed.capture());
        limitPassed.getValue().run();
    }

    /** Q72: an async drain counts as the blocking one, except that each page has its own time */
    @Test
    public void testAsyncDrainCountsNodesAsTheBlockingOneAndTimesEachPageAlone() throws Exception {
        for (boolean plainScan : new boolean[]{true, false}) {
            ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
            AtomicInteger pages = new AtomicInteger();
            IndexProjectionCursor cursor = cursor(true, progress, () -> {
                BudgetScope.current().nodes("h", Arrays.asList(1, 2).iterator()).forEachRemaining(node -> { });
                Thread.sleep(150);
                return pages.incrementAndGet() < 5 ? rows() : empty();
            });
            // the five pages take more than timeoutMs together, each one less
            BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, 600L, TraversalBudget.OnBreach.truncate), plainScan);
            scope.run(() -> cursor.getNextResults(2));

            ProjectionProgress ended = ProjectionCursors.awaitFinished(progress);
            Assert.assertEquals(ended.getError(), ProjectionProgress.State.done, ended.getState());
            Assert.assertEquals(plainScan ? null : TraversalBudget.MAX_NODES,
                    ended.getTruncated() == null ? null : ended.getTruncated().getBudget());
        }
    }

    @Test
    public void testALimitTheEngineLoweredIsNamedInTheRecordOfAnAsyncDrain() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        IndexProjectionCursor cursor = cursor(true, progress, () -> {
            BudgetScope.current().flag(BudgetBreach.LIMIT_CAP, 2, "h");
            return empty();
        });
        new BudgetScope(new TraversalBudget()).run(() -> cursor.getNextResults(10));
        ProjectionProgress ended = ProjectionCursors.awaitFinished(progress);
        Assert.assertEquals(ProjectionProgress.State.done, ended.getState());
        Assert.assertEquals(BudgetBreach.LIMIT_CAP, ended.getTruncated().getBudget());
    }

    @Test
    public void testTheBudgetIsNotLeftOnThePoolThread() throws Exception {
        ProjectionProgressRegistry progress = new ProjectionProgressRegistry(1);
        IndexProjectionCursor cursor = cursor(true, progress, IndexProjectionCursorBusyTest::empty);
        new BudgetScope(new TraversalBudget()).run(() -> cursor.getNextResults(10));
        ProjectionCursors.awaitFinished(progress);
        Assert.assertNull(progress.executor().submit(BudgetScope::current).get(10, TimeUnit.SECONDS));
    }
}
