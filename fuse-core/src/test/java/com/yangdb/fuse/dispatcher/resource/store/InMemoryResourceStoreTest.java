package com.yangdb.fuse.dispatcher.resource.store;

import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import org.junit.Assert;
import org.junit.Test;

/** Phase 7.7: queries expire after their ttl without use (before, the ttl was never enforced: Q14). */
public class InMemoryResourceStoreTest {
    private long now = 1_000_000;
    private final InMemoryResourceStore store = new InMemoryResourceStore(() -> now);

    private static QueryResource query(String id, long ttl) {
        QueryMetadata metadata = new QueryMetadata(CreateQueryRequest.StorageType._volatile, id, id, false, 0, ttl);
        return new QueryResource(null, null, null, metadata, null);
    }

    @Test
    public void unusedQueryExpiresAfterItsTtl() {
        store.addQueryResource(query("q", 300_000));
        now += 300_000;
        Assert.assertEquals(0, store.removeExpired());
        now += 1;
        Assert.assertEquals(1, store.removeExpired());
        Assert.assertFalse(store.getQueryResource("q").isPresent());
    }

    @Test
    public void usingAQueryKeepsItAlive() {
        store.addQueryResource(query("q", 300_000));
        for (int i = 0; i < 5; i++) {
            now += 200_000; // a client paging slowly, but within the ttl each time
            Assert.assertTrue(store.getQueryResource("q").isPresent());
            Assert.assertEquals(0, store.removeExpired());
        }
        now += 300_001;
        Assert.assertEquals(1, store.removeExpired());
    }

    @Test
    public void ttlOfZeroNeverExpires() {
        store.addQueryResource(query("q", 0));
        now += 1_000_000_000L;
        Assert.assertEquals(0, store.removeExpired());
        Assert.assertTrue(store.getQueryResource("q").isPresent());
    }

    @Test
    public void usingACompositeQueryKeepsItsInnerQueriesAlive() {
        QueryResource inner = query("inner", 300_000);
        QueryResource outer = query("outer", 300_000);
        outer.addInnerQueryResource(inner);
        store.addQueryResource(inner);
        store.addQueryResource(outer);
        now += 250_000;
        store.getQueryResource("outer");
        now += 250_000;
        Assert.assertEquals(0, store.removeExpired());
        Assert.assertTrue(store.getQueryResource("inner").isPresent());
    }

    @Test
    public void deletedQueryIsGone() {
        store.addQueryResource(query("q", 300_000));
        Assert.assertTrue(store.deleteQueryResource("q"));
        now += 300_001;
        Assert.assertEquals(0, store.removeExpired());
    }

    @Test
    public void testCursorCountAndGauge() {
        QueryResource q = query("q", 300_000);
        store.addQueryResource(q);
        Assert.assertEquals(0, store.cursorCount());
        store.addCursorResource("q", new com.yangdb.fuse.dispatcher.resource.CursorResource("c1", null, null, null));
        store.addCursorResource("q", new com.yangdb.fuse.dispatcher.resource.CursorResource("c2", null, null, null));
        Assert.assertEquals(2, store.cursorCount());
        Assert.assertEquals(2.0, com.yangdb.fuse.dispatcher.metrics.FuseMetrics.registry()
                .get(com.yangdb.fuse.dispatcher.metrics.FuseMetrics.OPEN_CURSORS).gauge().value(), 0);
        store.deleteCursorResource("q", "c1");
        Assert.assertEquals(1, store.cursorCount());
    }

    private static CursorResource cursor(String id, boolean drained) {
        CursorResource cursor = new CursorResource(id, null, null, null);
        if (drained) {
            cursor.setState(CursorResource.DONE);
            cursor.setDrained();
        }
        return cursor;
    }

    /** a cursor whose busy flag the test sets, like a projection draining on a pool thread */
    private static class DrainingCursor implements com.yangdb.fuse.dispatcher.cursor.Cursor<Object> {
        private boolean busy = true;

        @Override
        public com.yangdb.fuse.model.results.QueryResultBase getNextResults(int numResults) {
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
            return false;
        }

        @Override
        public boolean isBusy() {
            return busy;
        }
    }

    @Test
    public void testQueryWithABusyCursorOutlivesItsTtlAndGetsAFullTtlOnceTheCursorIsDone() {
        store.addQueryResource(query("q", 300_000));
        DrainingCursor drain = new DrainingCursor();
        store.addCursorResource("q", new CursorResource("1", drain, null, null));
        for (int i = 0; i < 20; i++) {
            now += 30_000; // the background check's interval: ten minutes with no client call at all
            Assert.assertEquals(0, store.removeExpired());
        }
        drain.busy = false;
        now += 300_000; // the ttl counts from the last check that saw the cursor busy
        Assert.assertEquals(0, store.removeExpired());
        now += 1;
        Assert.assertEquals(1, store.removeExpired());
    }

    @Test
    public void testBusyCursorKeepsItsQueryThroughTheLoggingWrapperTheEngineStores() {
        // the engine's cursor factory wraps every cursor in a LoggingCursor: the store sees the wrapper only
        store.addQueryResource(query("q", 300_000));
        DrainingCursor drain = new DrainingCursor();
        com.yangdb.fuse.dispatcher.cursor.Cursor wrapped = new com.yangdb.fuse.dispatcher.cursor.LoggingCursor(drain,
                org.slf4j.LoggerFactory.getLogger(InMemoryResourceStoreTest.class), new com.codahale.metrics.MetricRegistry());
        store.addCursorResource("q", new CursorResource("1", wrapped, null, null));
        now += 600_000;
        Assert.assertEquals(0, store.removeExpired());
        drain.busy = false;
        Assert.assertFalse(wrapped.isBusy());
        now += 300_001;
        Assert.assertEquals(1, store.removeExpired());
    }

    @Test
    public void testQueryWhoseCursorIsNotBusyExpiresAfterItsTtl() {
        store.addQueryResource(query("q", 300_000));
        DrainingCursor idle = new DrainingCursor();
        idle.busy = false;
        store.addCursorResource("q", new CursorResource("1", idle, null, null));
        now += 300_001;
        Assert.assertEquals(1, store.removeExpired());
    }

    @Test
    public void testQueryReadToTheEndExpiresAfterTheShorterDoneTtl() {
        store.addQueryResource(query("q", 300_000));
        store.addCursorResource("q", cursor("1", true));
        Assert.assertEquals(InMemoryResourceStore.DEFAULT_DONE_TTL_MILLIS, store.ttl(store.getQueryResource("q").get()));
        now += InMemoryResourceStore.DEFAULT_DONE_TTL_MILLIS;
        Assert.assertEquals(0, store.removeExpired());
        now += 1;
        Assert.assertEquals(1, store.removeExpired());
    }

    @Test
    public void testQueryWithACursorNotReadToTheEndKeepsItsTtl() {
        store.addQueryResource(query("q", 300_000));
        store.addCursorResource("q", cursor("1", true));
        CursorResource done = cursor("2", false);
        //done (a short page) but the client has not asked for the empty page after it
        done.setState(CursorResource.DONE);
        store.addCursorResource("q", done);
        now += 300_000;
        Assert.assertEquals(0, store.removeExpired());
        now += 1;
        Assert.assertEquals(1, store.removeExpired());
    }

    @Test
    public void testQueryWithNoCursorKeepsItsTtl() {
        store.addQueryResource(query("q", 300_000));
        Assert.assertEquals(300_000, store.ttl(store.getQueryResource("q").get()));
    }

    @Test
    public void testDoneTtlNeverLengthensOrSwitchesOnAQueryTtl() {
        store.addQueryResource(query("short", 10_000));
        store.addCursorResource("short", cursor("1", true));
        Assert.assertEquals(10_000, store.ttl(store.getQueryResource("short").get()));
        store.addQueryResource(query("forever", 0));
        store.addCursorResource("forever", cursor("1", true));
        now += 1_000_000_000L;
        Assert.assertEquals(1, store.removeExpired());
        Assert.assertTrue(store.getQueryResource("forever").isPresent());
    }

    @Test
    public void testDoneTtlOfZeroLeavesTheQueryTtl() {
        store.setDoneTtlMillis(0);
        store.addQueryResource(query("q", 300_000));
        store.addCursorResource("q", cursor("1", true));
        Assert.assertEquals(300_000, store.ttl(store.getQueryResource("q").get()));
    }

    @Test
    public void testFactoryPassesTheDoneTtlSettingToItsMemoryStore() {
        ResourceStoreFactory factory = new ResourceStoreFactory(new InMemoryResourceStore(() -> now));
        factory.setDurable(false);
        factory.setDoneTtlMillis(5_000L);
        factory.addQueryResource(query("q", 300_000));
        factory.addCursorResource("q", cursor("1", true));
        InMemoryResourceStore memory = (InMemoryResourceStore) factory.memoryStore();
        Assert.assertEquals(5_000, memory.ttl(factory.getQueryResource("q").get()));
    }

    @Test
    public void testReleasedPageIsLeftToTheSavedCopy() {
        store.addQueryResource(query("q", 300_000));
        store.addCursorResource("q", cursor("1", false));
        PageResource<String> page = new PageResource<>("1", "rows", 5, 0).withActualSize(1).available();
        store.addPageResource("q", "1", page);
        Assert.assertTrue(store.getPageResource("q", "1", "1").isPresent());
        page.release();
        Assert.assertFalse(store.getPageResource("q", "1", "1").isPresent());
        Assert.assertTrue("still listed by its cursor", store.getCursorResource("q", "1").get().getPageResource("1").isPresent());
    }
}
