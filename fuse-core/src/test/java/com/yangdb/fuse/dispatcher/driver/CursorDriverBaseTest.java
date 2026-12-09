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
}
