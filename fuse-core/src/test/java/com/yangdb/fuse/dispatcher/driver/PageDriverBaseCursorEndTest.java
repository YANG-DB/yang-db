package com.yangdb.fuse.dispatcher.driver;

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.client.export.GraphWriterStrategy;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.Drain;
import com.yangdb.fuse.dispatcher.cursor.LoggingCursor;
import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest.GraphFormat;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import org.junit.After;
import org.junit.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Q96: the cursor says when it has ended, not the size of its page: only then is it done and its Point in Time deleted.
 * The cursors are wrapped in a {@link LoggingCursor}, as the engine's are.
 */
public class PageDriverBaseCursorEndTest {
    private static final String CONTEXT = PointInTimes.cursorContext("q", "1");

    /** the states written to the saved cursor, in order */
    private final List<String> saved = new ArrayList<>();
    private int pointsInTimeDeleted;
    private int pointInTimeExtended;
    private CursorResource resource;

    private final InMemoryResourceStore store = new InMemoryResourceStore() {
        @Override
        public boolean updateCursor(String queryId, String cursorId, String state) {
            saved.add(state);
            return true;
        }
    };
    private final PageDriverBase driver = new PageDriverBase(store, new DefaultAppUrlSupplier("/fuse"), new GraphWriterStrategy()) {
        @Override
        protected PageResource<QueryResultBase> createResource(QueryResource query, CursorResource cursor, String pageId, int size) {
            QueryResultBase rows = cursor.getCursor().getNextResults(size);
            return new PageResource<>(pageId, rows, size, 1).withActualSize(rows.getSize()).available();
        }
    };

    /** each page has the next of {@code sizes} rows */
    private static class Pages implements Cursor<Object> {
        private final int[] sizes;
        private int next;

        Pages(int... sizes) {
            this.sizes = sizes;
        }

        @Override
        public QueryResultBase getNextResults(int size) {
            return PageDriverBaseKeptPagesTest.rows(0, sizes[next++]);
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

    /** as a graph cursor: a page of one row, and rows left until {@code pages} were read */
    private static final class OneRowPages extends Pages {
        private int left;

        OneRowPages(int pages) {
            super(1, 1, 1, 1);
            this.left = pages;
        }

        @Override
        public QueryResultBase getNextResults(int size) {
            left--;
            return super.getNextResults(size);
        }

        @Override
        public boolean isExhausted(int asked, int returned) {
            return left <= 0;
        }
    }

    /** as an async projection: an empty answer, and a reading that ends when the test says so */
    private static final class ReadsOn extends Pages {
        private Drain drain;
        private int drainsGiven;
        private final boolean endsBeforeItAnswers;

        ReadsOn(boolean endsBeforeItAnswers) {
            super(0, 0);
            this.endsBeforeItAnswers = endsBeforeItAnswers;
        }

        @Override
        public boolean takeDrain(Drain drain) {
            drainsGiven++;
            this.drain = drain;
            return true;
        }

        @Override
        public QueryResultBase getNextResults(int size) {
            if (drainsGiven == 1) drain.begin();
            if (endsBeforeItAnswers) drain.end(null);
            return super.getNextResults(size);
        }
    }

    private void cursor(Cursor cursor, boolean pointInTime) {
        store.addQueryResource(new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, "q", "q", false, System.currentTimeMillis(), 60_000), null));
        resource = new CursorResource("1", new LoggingCursor(cursor, LoggerFactory.getLogger(getClass()), new MetricRegistry()), null, null);
        store.addCursorResource("q", resource);
        if (pointInTime) PointInTimes.register(CONTEXT, new PointInTimes.Handle("pit", 0, answered -> { pointInTimeExtended++; answered.run(); }, () -> pointsInTimeDeleted++));
    }

    private void page() {
        driver.create("q", "1", 10);
    }

    private void assertOpenOnItsPointInTime() {
        assertEquals(CursorResource.OPEN, resource.getState());
        assertTrue(PointInTimes.get(CONTEXT).isPresent());
        assertEquals(0, pointsInTimeDeleted);
    }

    private void assertDone(int deleted) {
        assertEquals(CursorResource.DONE, resource.getState());
        assertFalse(PointInTimes.get(CONTEXT).isPresent());
        assertEquals(deleted, pointsInTimeDeleted);
    }

    @After
    public void tearDown() {
        PointInTimes.forget(CONTEXT);
    }

    @Test
    public void testPointInTimeIsExtendedWithEachPageAlsoOfACursorWithoutALease() {
        cursor(new OneRowPages(3), true);
        page();
        page();
        assertEquals(2, pointInTimeExtended);
    }

    @Test
    public void testShortPageOfACursorWithRowsLeftKeepsItsPointInTime() {
        cursor(new OneRowPages(3), true);
        page();
        page();
        assertOpenOnItsPointInTime();
        page();
        assertDone(1);
        assertEquals(Arrays.asList(CursorResource.OPEN, CursorResource.OPEN, CursorResource.DONE), saved);
        page();
        assertDone(1);
    }

    @Test
    public void testLastShortPageOfAPagingCursorReleasesItsPointInTime() {
        cursor(new Pages(10, 3), true);
        page();
        assertOpenOnItsPointInTime();
        page();
        assertDone(1);
        assertFalse("a client reading to the end asks once more", resource.isDrained());
    }

    @Test
    public void testPagingCursorOnAScrollIsDoneAfterItsShortPageAsBefore() {
        cursor(new Pages(10, 3), false);
        page();
        assertEquals(CursorResource.OPEN, resource.getState());
        page();
        assertDone(0);
        assertEquals(Arrays.asList(CursorResource.OPEN, CursorResource.DONE), saved);
    }

    @Test
    public void testCursorThatReadsOnAfterItsAnswerIsDoneWhenThatReadingEnds() {
        ReadsOn cursor = new ReadsOn(false);
        cursor(cursor, true);
        page();
        assertOpenOnItsPointInTime();
        assertFalse(resource.isDrained());

        cursor.drain.end(null);
        assertDone(1);
        assertTrue("nothing is left to read, so its query may expire sooner", resource.isDrained());
        assertEquals(Arrays.asList(CursorResource.OPEN, CursorResource.DONE), saved);
    }

    @Test
    public void testReadingThatEndsWhileItsPageIsSavedLeavesTheCursorDone() {
        cursor(new ReadsOn(true), true);
        page();
        assertDone(1);
        assertEquals("done is written last", Arrays.asList(CursorResource.OPEN, CursorResource.DONE), saved);
    }

    @Test
    public void testPageOfAnEndedProjectionIsEmptyAndDoesNotStartItAgain() {
        ReadsOn cursor = new ReadsOn(false);
        cursor(cursor, true);
        page();
        cursor.drain.end(null);
        page();
        assertEquals("it reads nothing without a drain", 1, cursor.drainsGiven);
        assertDone(1);
    }

    @Test
    public void testReadingThatFailsEndsTheCursorAsFailedNotDone() {
        ReadsOn cursor = new ReadsOn(false);
        cursor(cursor, true);
        page();
        cursor.drain.end(new IllegalStateException("all shards failed"));
        assertEquals(CursorResource.FAILED, resource.getState());
        assertEquals(1, pointsInTimeDeleted);
        assertEquals(Arrays.asList(CursorResource.OPEN, CursorResource.FAILED), saved);
        try {
            page();
            fail("reading on would end it as done, with rows missing");
        } catch (CursorInterruptedException e) {
            assertEquals(CursorResource.FAILED, e.getState());
            assertNull(e.getRetryAfterSeconds());
            assertTrue(e.getMessage(), e.getMessage().contains("its projection failed"));
        }
    }

    @Test
    public void testDeletedCursorWhoseReadingEndsLaterHasNothingLeftToRelease() {
        ReadsOn cursor = new ReadsOn(false);
        cursor(cursor, true);
        page();
        store.deleteQueryResource("q");
        assertEquals(1, pointsInTimeDeleted);
        cursor.drain.end(null);
        assertFalse(PointInTimes.get(CONTEXT).isPresent());
        assertEquals(1, pointsInTimeDeleted);
        assertEquals(Collections.singletonList(CursorResource.OPEN), saved);
    }

    @Test
    public void testReadingThatEndsAfterItsQueryWasPostedAgainLeavesTheNewCursorAlone() {
        ReadsOn old = new ReadsOn(false);
        cursor(old, true);
        page();
        cursor(new Pages(10, 3), true); //the same query and cursor id; its Point in Time replaces the old one
        assertEquals(1, pointsInTimeDeleted);
        old.drain.end(null);
        assertEquals(CursorResource.OPEN, resource.getState());
        assertTrue(PointInTimes.get(CONTEXT).isPresent());
        assertEquals("the new cursor's Point in Time is kept", 1, pointsInTimeDeleted);
        assertEquals(Collections.singletonList(CursorResource.OPEN), saved);
    }

    @Test
    public void testAGraphPageWithoutRowsIsWrittenAsAnEmptyGraph() {
        cursor(new Pages(0), false);
        resource = new CursorResource("1", resource.getCursor(), null, new CreateGraphHierarchyCursorRequest());
        store.addCursorResource("q", resource);
        String pageId = driver.create("q", "1", 10).get().getResourceId();
        String graph = (String) driver.format("q", "1", pageId, GraphFormat.XML).get();
        assertTrue(graph, graph.contains("<graphml") && !graph.contains("<node"));
    }
}
