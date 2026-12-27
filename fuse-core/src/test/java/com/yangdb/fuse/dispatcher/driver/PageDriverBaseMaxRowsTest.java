package com.yangdb.fuse.dispatcher.driver;

import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * F2.1: the optional row cap of a query resource (a shortestPath query returns one row over all the pages of a
 * cursor). Unset, pages are sized exactly as asked.
 */
public class PageDriverBaseMaxRowsTest {
    private InMemoryResourceStore store;
    private List<Integer> asked;
    private PageDriverBase driver;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        asked = new ArrayList<>();
        // a cursor of 5 rows: each page returns what is asked, up to what is left
        final int[] left = {5};
        driver = new PageDriverBase(store, new DefaultAppUrlSupplier("/fuse"), null) {
            @Override
            protected PageResource<QueryResultBase> createResource(QueryResource queryResource, CursorResource cursorResource, String pageId, int pageSize) {
                asked.add(pageSize);
                int rows = Math.min(pageSize, left[0]);
                left[0] -= rows;
                return new PageResource<QueryResultBase>(pageId, pageSize).withActualSize(rows).available();
            }
        };
    }

    private QueryResource query(String id, int maxRows) {
        QueryResource resource = new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, id, id, false, 0, 60000), null);
        if (maxRows >= 0) resource.withMaxRows(maxRows);
        resource.addCursorResource("1", new CursorResource("1", new CursorDriverBaseTest.StubCursor(), null, null));
        store.addQueryResource(resource);
        return resource;
    }

    @Test
    public void testUnsetCapLeavesPagesAsAsked() {
        QueryResource resource = query("q", -1);
        assertEquals(-1, resource.getMaxRows());
        assertEquals(2, driver.create("q", "1", 2).get().getActualPageSize());
        assertEquals(2, driver.create("q", "1", 2).get().getActualPageSize());
        assertEquals(1, driver.create("q", "1", 2).get().getActualPageSize());
        assertEquals(java.util.Arrays.asList(2, 2, 2), asked);
        assertEquals(0, resource.getRowsPaged("1"));
    }

    @Test
    public void testCapIsClampedAcrossPages() {
        QueryResource resource = query("q", 1);
        PageResourceInfo first = driver.create("q", "1", 10).get();
        assertEquals(1, first.getActualPageSize());
        assertEquals(10, first.getRequestedPageSize());
        assertEquals(0, driver.create("q", "1", 10).get().getActualPageSize());
        assertEquals(java.util.Arrays.asList(1, 0), asked);
        assertEquals(1, resource.getRowsPaged("1"));
    }

    @Test
    public void testRowsAlreadyPagedAreSubtracted() {
        query("q", 3);
        assertEquals(2, driver.create("q", "1", 2).get().getActualPageSize());
        assertEquals(1, driver.create("q", "1", 2).get().getActualPageSize());
        assertEquals(0, driver.create("q", "1", 2).get().getActualPageSize());
        assertEquals(java.util.Arrays.asList(2, 1, 0), asked);
    }
}
