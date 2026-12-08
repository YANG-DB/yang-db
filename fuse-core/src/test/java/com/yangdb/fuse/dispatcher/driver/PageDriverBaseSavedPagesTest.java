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
 * Reading and deleting a page through the page driver: a page made by this engine is read through its cursor.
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
        store.addCursorResource(id, new CursorResource("1", null, null, null));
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
}
