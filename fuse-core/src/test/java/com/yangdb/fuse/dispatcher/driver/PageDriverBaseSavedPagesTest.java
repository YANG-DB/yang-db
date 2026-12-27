package com.yangdb.fuse.dispatcher.driver;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.CsvQueryResult;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Reading and deleting a page through the page driver: a page made by this engine is read through its cursor; a
 * page of a cursor this engine doesn't hold (after a restart, or made by another engine task) is read from the
 * store's saved pages (F35.2).
 */
public class PageDriverBaseSavedPagesTest {
    private ResourceStore store;
    private PageDriverBase driver;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        driver = driver(store);
    }

    static PageDriverBase driver(ResourceStore store) {
        return new PageDriverBase(store, new DefaultAppUrlSupplier("/fuse"), null) {
            @Override
            protected PageResource<QueryResultBase> createResource(QueryResource queryResource, CursorResource cursorResource, String pageId, int pageSize) {
                CsvQueryResult rows = new CsvQueryResult(new String[]{"a,b", "c,d"});
                return new PageResource<QueryResultBase>(pageId, rows, pageSize, 7).withActualSize(2).available();
            }
        };
    }

    static void query(ResourceStore store, String id) {
        QueryResource resource = new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, id, id, false, System.currentTimeMillis(), 60000), null);
        store.addQueryResource(resource);
        store.addCursorResource(id, new CursorResource("1", new CursorDriverBaseTest.StubCursor(), null, null));
    }

    @Test
    public void testPageIsReadThroughItsCursor() {
        query(store, "q");
        String pageId = driver.create("q", "1", 5).get().getResourceId();
        assertEquals(2, driver.getInfo("q", "1", pageId).get().getActualPageSize());
        assertTrue(driver.getData("q", "1", pageId).get() instanceof CsvQueryResult);
        assertFalse(driver.getData("q", "1", "9").isPresent());
    }

    @Test
    public void testPageOfAnUnknownQueryIsNotFound() {
        assertFalse(driver.getInfo("nope", "1", "1").isPresent());
        assertFalse(driver.getData("nope", "1", "1").isPresent());
        assertFalse(driver.delete("nope", "1", "1").isPresent());
    }

    @Test
    public void testDeletedPageIsGone() {
        query(store, "q");
        String pageId = driver.create("q", "1", 5).get().getResourceId();
        assertTrue(driver.delete("q", "1", pageId).get());
        assertFalse(driver.getData("q", "1", pageId).isPresent());
    }

    /** another engine: holds no cursor, but its store has the page saved by the first engine */
    private static ResourceStore savedPages(String queryId, String cursorId, PageResource page) {
        final java.util.Map<String, PageResource> saved = new java.util.HashMap<>();
        saved.put(queryId + "/" + cursorId + "/" + page.getPageId(), page);
        return new InMemoryResourceStore() {
            @Override
            public java.util.Optional<PageResource> getPageResource(String q, String c, String p) {
                return java.util.Optional.ofNullable(saved.get(q + "/" + c + "/" + p));
            }

            @Override
            public boolean deletePageResource(String q, String c, String p) {
                return saved.remove(q + "/" + c + "/" + p) != null;
            }
        };
    }

    @Test
    public void testPageOfACursorThisEngineDoesNotHoldIsReadFromTheStore() {
        query(store, "q");
        String pageId = driver.create("q", "1", 5).get().getResourceId();
        PageResource page = store.getPageResource("q", "1", pageId).get();

        PageDriverBase other = driver(savedPages("q", "1", page));
        assertEquals(2, other.getInfo("q", "1", pageId).get().getActualPageSize());
        assertEquals(7, other.getInfo("q", "1", pageId).get().getExecutionTime());
        assertTrue(other.getData("q", "1", pageId).get() == page.getData());
        assertFalse(other.getData("q", "1", "9").isPresent());
    }

    @Test
    public void testSavedPageIsDeletedWhenItsQueryIsKnown() {
        query(store, "q");
        String pageId = driver.create("q", "1", 5).get().getResourceId();
        ResourceStore otherStore = savedPages("q", "1", store.getPageResource("q", "1", pageId).get());
        //the other engine knows the query (read from the system index), not its cursor
        otherStore.addQueryResource(store.getQueryResource("q").get());
        otherStore.getQueryResource("q").get().deleteCursorResource("1");
        PageDriverBase other = driver(otherStore);
        assertTrue(other.delete("q", "1", pageId).get());
        assertFalse(other.getData("q", "1", pageId).isPresent());
        assertFalse(other.delete("q", "1", pageId).isPresent());
    }

    @Test
    public void testPageOfAnInterruptedCursorIsRefusedWithTheReason() {
        PageDriverBase restarted = driver(new CursorDriverBaseTest.RestoredStore("q", CursorResource.INTERRUPTED));
        try {
            restarted.create("q", "1", 5);
            org.junit.Assert.fail("an interrupted cursor has no rows to return");
        } catch (com.yangdb.fuse.dispatcher.resource.CursorInterruptedException e) {
            assertEquals(CursorResource.INTERRUPTED, e.getState());
            assertTrue(e.getMessage(), e.getMessage().contains("restarted or stopped"));
        }
    }

    @Test
    public void testPageOfACursorRunningElsewhereIsRefusedWithTheReason() {
        PageDriverBase other = driver(new CursorDriverBaseTest.RestoredStore("q", CursorResource.RUNNING_ELSEWHERE));
        try {
            other.create("q", "1", 5);
            org.junit.Assert.fail("another engine task holds the iterator");
        } catch (com.yangdb.fuse.dispatcher.resource.CursorInterruptedException e) {
            assertEquals(CursorResource.RUNNING_ELSEWHERE, e.getState());
            assertTrue(e.getMessage(), e.getMessage().contains("another engine task"));
        }
    }

    @Test
    public void testRestoredCursorListsAndServesItsSavedPages() {
        PageDriverBase restarted = driver(new CursorDriverBaseTest.RestoredStore("q", CursorResource.INTERRUPTED));
        java.util.List<String> urls = javaslang.collection.Stream.ofAll(restarted.getInfo("q", "1").get().getResourceUrls()).toJavaList();
        assertEquals(2, urls.size());
        assertTrue(urls.get(0), urls.get(0).endsWith("/page/1"));
        assertTrue(urls.get(1), urls.get(1).endsWith("/page/2"));
        assertTrue(restarted.getData("q", "1", "2").get() instanceof CsvQueryResult);
    }

    @Test
    public void testEachPageRenewsTheCursorHeartbeatAndTheLastOneMarksItDone() {
        CursorDriverBaseTest.RestoredStore store = new CursorDriverBaseTest.RestoredStore("q", CursorResource.INTERRUPTED);
        store.addCursorResource("q", new CursorResource("2", new CursorDriverBaseTest.StubCursor(), null, null));
        PageDriverBase engine = driver(store);
        //the stub returns 2 rows: a page of 2 may have more, a page of 5 is the last
        engine.create("q", "2", 2);
        engine.create("q", "2", 5);
        assertEquals(java.util.Arrays.asList("q/2 open", "q/2 done"), store.updated);
        assertEquals(CursorResource.DONE, store.getQueryResource("q").get().getCursorResource("2").get().getState());
    }
}
