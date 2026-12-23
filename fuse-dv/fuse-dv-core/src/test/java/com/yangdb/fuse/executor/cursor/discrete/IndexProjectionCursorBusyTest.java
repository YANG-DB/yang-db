package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.projection.ProjectionProgressRegistry;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.transport.ProjectionProgress;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Matchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Q70: a projection cursor is busy while its drain is queued or running, so the in-memory store keeps its query (whose
 * expiry clears the scroll the drain reads) however long the drain takes; it is idle again once the drain ends.
 */
public class IndexProjectionCursorBusyTest {

    /** a projection cursor whose pages come from {@code page} instead of OpenSearch (no bulk write) */
    private static IndexProjectionCursor cursor(boolean async, ProjectionProgressRegistry progress, PageSource page) throws Exception {
        IndexProjectionCursor cursor = Mockito.mock(IndexProjectionCursor.class, Mockito.CALLS_REAL_METHODS);
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        when(context.getQueryResource().getQueryMetadata()).thenReturn(new QueryMetadata(null, "q1", "q1", false, 0L, 300_000L));
        when(context.getCursorRequest()).thenReturn(new ProjectionCursorRequest().async(async));
        java.lang.reflect.Field field = com.yangdb.fuse.executor.cursor.BaseCursor.class.getDeclaredField("context");
        field.setAccessible(true);
        field.set(cursor, context);
        field = IndexProjectionCursor.class.getDeclaredField("progress");
        field.setAccessible(true);
        field.set(cursor, progress);
        field = IndexProjectionCursor.class.getDeclaredField("drains"); // a mock runs no field initializer
        field.setAccessible(true);
        field.set(cursor, new AtomicInteger());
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

    private static ProjectionProgress.State awaitFinished(ProjectionProgressRegistry progress) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (progress.get("q1").get().getState() == ProjectionProgress.State.running && System.currentTimeMillis() < deadline) {
            Thread.sleep(5);
        }
        return progress.get("q1").get().getState();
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

        Assert.assertEquals(ProjectionProgress.State.done, awaitFinished(progress));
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

        Assert.assertEquals(ProjectionProgress.State.failed, awaitFinished(progress));
        Assert.assertEquals("all shards failed; caused by: No search context found for id [7]", progress.get("q1").get().getError());
        Assert.assertFalse(cursor.isBusy());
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
}
