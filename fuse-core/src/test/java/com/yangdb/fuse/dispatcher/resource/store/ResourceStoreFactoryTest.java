package com.yangdb.fuse.dispatcher.resource.store;

import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata.StorageType;
import org.junit.Assert;
import org.junit.Test;

/**
 * The factory keeps every query in memory and (F35.1) saves it, and its cursors, to the persistent store too.
 */
public class ResourceStoreFactoryTest {

    private final InMemoryResourceStore persistent = new InMemoryResourceStore(System::currentTimeMillis);
    private final ResourceStoreFactory factory = new ResourceStoreFactory(persistent);

    @Test
    public void testVolatileQueryIsSavedToThePersistentStore() {
        Assert.assertTrue(factory.addQueryResource(queryResource("q1", StorageType._volatile)));
        Assert.assertTrue(persistent.getQueryResource("q1").isPresent());
    }

    @Test
    public void testStoredQueryIsSavedToThePersistentStore() {
        factory.addQueryResource(queryResource("q1", StorageType._stored));
        Assert.assertTrue(persistent.getQueryResource("q1").isPresent());
    }

    @Test
    public void testQueryOfAnotherEngineTaskIsOwnedByItsCreator() {
        //Q120: another task's query is only in the persistent store
        persistent.addQueryResource(queryResource("q1", StorageType._volatile).withOwner("alice"));
        Assert.assertTrue(factory.isOwnedByAnother("q1", "bob"));
        Assert.assertFalse(factory.isOwnedByAnother("q1", "alice"));
        Assert.assertFalse(factory.isOwnedByAnother("q2", "bob"));
    }

    @Test
    public void testFailureToReadTheOwnerIsThrown() {
        //Q120: an id that could not be checked is not taken as free
        ResourceStoreFactory unreadable = new ResourceStoreFactory(new InMemoryResourceStore() {
            @Override
            public boolean isOwnedByAnother(String queryId, String caller) {
                throw new IllegalStateException("fuse_system can't be read");
            }
        });
        Assert.assertThrows(IllegalStateException.class, () -> unreadable.isOwnedByAnother("q1", "bob"));
    }

    @Test
    public void testQueryIsListedOnceWhenKeptInBothStores() {
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        Assert.assertEquals(1, factory.getQueryResources().size());
        Assert.assertEquals(1, factory.getQueryResources(name -> true).size());
    }

    @Test
    public void testQueryIsReadBackFromThePersistentStoreWhenMemoryIsEmpty() {
        //a restarted engine: only the persistent store has the query
        persistent.addQueryResource(queryResource("q1", StorageType._volatile));
        Assert.assertTrue(factory.getQueryResource("q1").isPresent());
    }

    @Test
    public void testQueryReadBackAndKeptIsServedFromMemoryWithItsCursor() {
        //F35.3b: a restarted engine reads the query back, builds a cursor on it and keeps both in memory
        persistent.addQueryResource(queryResource("q1", StorageType._volatile));
        QueryResource readBack = factory.getQueryResource("q1").get();
        Assert.assertTrue(factory.keepQueryResource(readBack));
        Assert.assertFalse("kept once", factory.keepQueryResource(readBack));
        Assert.assertTrue(factory.addCursorResource("q1", new CursorResource("c1", null, null, null)));
        Assert.assertSame(readBack, factory.getQueryResource("q1").get());
        Assert.assertTrue(factory.getQueryResource("q1").get().getCursorResource("c1").isPresent());
        Assert.assertEquals(1, factory.getQueryResources().size());
    }

    @Test
    public void testCursorIsSavedWithItsQuery() {
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        Assert.assertTrue(factory.addCursorResource("q1", new CursorResource("c1", null, null, null)));
        Assert.assertTrue(factory.getCursorResource("q1", "c1").isPresent());
        Assert.assertTrue(persistent.getCursorResource("q1", "c1").isPresent());
    }

    @Test
    public void testDeleteRemovesQueryAndCursorFromEveryStore() {
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        factory.addCursorResource("q1", new CursorResource("c1", null, null, null));
        Assert.assertTrue(factory.deleteCursorResource("q1", "c1"));
        Assert.assertFalse(persistent.getCursorResource("q1", "c1").isPresent());
        Assert.assertTrue(factory.deleteQueryResource("q1"));
        Assert.assertFalse(persistent.getQueryResource("q1").isPresent());
        Assert.assertFalse(factory.getQueryResource("q1").isPresent());
    }

    @Test
    public void testNotDurableSavesOnlyStoredQueries() {
        factory.setDurable(false);
        factory.addQueryResource(queryResource("v1", StorageType._volatile));
        factory.addQueryResource(queryResource("s1", StorageType._stored));
        Assert.assertFalse(persistent.getQueryResource("v1").isPresent());
        Assert.assertTrue(factory.getQueryResource("v1").isPresent());
    }

    @Test
    public void testPageIsKeptWithItsCursorAndReadBack() {
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        factory.addCursorResource("q1", new CursorResource("c1", null, null, null));
        Assert.assertTrue(factory.addPageResource("q1", "c1", new PageResource<>("1", 5).withActualSize(3).available()));
        Assert.assertEquals(3, factory.getPageResource("q1", "c1", "1").get().getActualSize());
        Assert.assertFalse(factory.getPageResource("q1", "c1", "2").isPresent());
    }

    @Test
    public void testPageDeleteRemovesIt() {
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        factory.addCursorResource("q1", new CursorResource("c1", null, null, null));
        factory.addPageResource("q1", "c1", new PageResource<>("1", 5).available());
        Assert.assertTrue(factory.deletePageResource("q1", "c1", "1"));
        Assert.assertFalse(factory.getPageResource("q1", "c1", "1").isPresent());
        //the in-memory store answers true for any page of a query it holds, deleted or not
        Assert.assertTrue(factory.deletePageResource("q1", "c1", "1"));
        Assert.assertFalse(factory.deletePageResource("nope", "c1", "1"));
    }

    /** a persistent store that records the pages saved to it, with the query they were saved under */
    private static final class SavedPages extends InMemoryResourceStore {
        final java.util.List<String> saved = new java.util.ArrayList<>();
        long expiredDeletedAsOf = -1;

        SavedPages() {
            super(System::currentTimeMillis);
        }

        @Override
        public boolean addPageResource(String queryId, String cursorId, PageResource pageResource, QueryMetadata query) {
            saved.add(queryId + "/" + cursorId + "/" + pageResource.getPageId() + " ttl " + query.getTtl());
            return true;
        }

        @Override
        public long deleteExpiredPages(long now) {
            expiredDeletedAsOf = now;
            return 2;
        }
    }

    @Test
    public void testFinishedPageIsSavedWithItsQuery() {
        SavedPages saved = new SavedPages();
        ResourceStoreFactory factory = new ResourceStoreFactory(saved);
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        factory.addCursorResource("q1", new CursorResource("c1", null, null, null));
        factory.addPageResource("q1", "c1", new PageResource<>("1", 5));
        factory.addPageResource("q1", "c1", new PageResource<>("2", 5).available());
        //only the finished page; a page still being prepared is not saved
        Assert.assertEquals(java.util.Collections.singletonList("q1/c1/2 ttl 100000"), saved.saved);
        Assert.assertEquals(2, factory.deleteExpiredPages(42L));
        Assert.assertEquals(42L, saved.expiredDeletedAsOf);
    }

    @Test
    public void testNotDurableSavesNoPage() {
        SavedPages saved = new SavedPages();
        ResourceStoreFactory factory = new ResourceStoreFactory(saved);
        factory.setDurable(false);
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        factory.addCursorResource("q1", new CursorResource("c1", null, null, null));
        Assert.assertTrue(factory.addPageResource("q1", "c1", new PageResource<>("1", 5).available()));
        Assert.assertTrue(saved.saved.isEmpty());
        Assert.assertTrue(factory.getPageResource("q1", "c1", "1").isPresent());
    }

    @Test
    public void testPageSaveFailureIsNotAnError() {
        ResourceStoreFactory factory = new ResourceStoreFactory(new InMemoryResourceStore(System::currentTimeMillis) {
            @Override
            public boolean addPageResource(String queryId, String cursorId, PageResource pageResource, QueryMetadata query) {
                throw new IllegalStateException("system index full");
            }
        });
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        factory.addCursorResource("q1", new CursorResource("c1", null, null, null));
        Assert.assertTrue(factory.addPageResource("q1", "c1", new PageResource<>("1", 5).available()));
        Assert.assertTrue(factory.getPageResource("q1", "c1", "1").isPresent());
    }

    /** a persistent store that records cursor saves and heartbeats, and has one saved page per cursor (F35.3a) */
    private static final class SavedCursors extends InMemoryResourceStore {
        final java.util.List<String> calls = new java.util.ArrayList<>();

        SavedCursors() {
            super(System::currentTimeMillis);
        }

        @Override
        public boolean addCursorResource(String queryId, CursorResource cursorResource, QueryMetadata query) {
            calls.add("add " + queryId + "/" + cursorResource.getCursorId() + " ttl " + query.getTtl());
            return true;
        }

        @Override
        public boolean updateCursor(String queryId, String cursorId, String state) {
            calls.add("update " + queryId + "/" + cursorId + " " + state);
            return true;
        }

        @Override
        public java.util.List<PageResource> getPageResources(String queryId, String cursorId) {
            return java.util.Collections.singletonList(new PageResource<>("1", 5).available());
        }
    }

    @Test
    public void testCursorIsSavedWithItsQueryMetadataAndHeartbeat() {
        SavedCursors saved = new SavedCursors();
        ResourceStoreFactory factory = new ResourceStoreFactory(saved);
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        factory.addCursorResource("q1", new CursorResource("c1", null, null, null));
        Assert.assertTrue(factory.updateCursor("q1", "c1", CursorResource.DONE));
        Assert.assertEquals(java.util.Arrays.asList("add q1/c1 ttl 100000", "update q1/c1 done"), saved.calls);
        Assert.assertEquals(1, factory.getPageResources("q1", "c1").size());
        Assert.assertTrue(factory.getPageResources(null, "c1").isEmpty());
        Assert.assertFalse(factory.updateCursor("q1", null, CursorResource.DONE));
    }

    @Test
    public void testNotDurableRecordsNoHeartbeat() {
        SavedCursors saved = new SavedCursors();
        ResourceStoreFactory factory = new ResourceStoreFactory(saved);
        factory.setDurable(false);
        factory.addQueryResource(queryResource("q1", StorageType._volatile));
        Assert.assertFalse(factory.updateCursor("q1", "c1", CursorResource.OPEN));
        Assert.assertTrue(saved.calls.isEmpty());
    }

    @Test
    public void testHeartbeatFailureIsNotAnError() {
        ResourceStoreFactory factory = new ResourceStoreFactory(new InMemoryResourceStore(System::currentTimeMillis) {
            @Override
            public boolean updateCursor(String queryId, String cursorId, String state) {
                throw new IllegalStateException("system index full");
            }
        });
        Assert.assertFalse(factory.updateCursor("q1", "c1", CursorResource.OPEN));
    }

    @Test
    public void testNullIdsAreIgnored() {
        Assert.assertFalse(factory.getQueryResource(null).isPresent());
        Assert.assertFalse(factory.getCursorResource("q1", null).isPresent());
        Assert.assertFalse(factory.deleteQueryResource(null));
        Assert.assertFalse(factory.addCursorResource(null, null));
    }

    private static QueryResource queryResource(String id, StorageType type) {
        Query query = Query.Builder.instance().withName(id).withOnt("Dragons").build();
        CreateQueryRequest request = new CreateQueryRequest(id, id, query);
        QueryMetadata metadata = new QueryMetadata(type, id, id, false, System.currentTimeMillis(), 100000L);
        return new QueryResource(request, query, null, metadata, PlanWithCost.EMPTY_PLAN);
    }

    @Test
    public void testCursorWithNoIteratorHereIsReadAgainFromTheSystemIndex() {
        //F35.3b: this engine read the query back with its cursor; another engine reads the cursor on
        QueryResource readBack = queryResource("q1", StorageType._volatile);
        readBack.addCursorResource("c1", CursorResource.restored("c1", null, 1L, CursorResource.INTERRUPTED));
        factory.keepQueryResource(readBack);
        persistent.addQueryResource(queryResource("q1", StorageType._volatile));
        persistent.addCursorResource("q1", CursorResource.restored("c1", null, 1L, CursorResource.RUNNING_ELSEWHERE));
        Assert.assertEquals(CursorResource.RUNNING_ELSEWHERE, factory.getCursorResource("q1", "c1").get().getState());
        CursorResource live = new CursorResource("c2", null, null, null);
        factory.addCursorResource("q1", live);
        Assert.assertSame("one with its iterator is this engine's", live, factory.getCursorResource("q1", "c2").get());
        live.surrender();
        persistent.deleteCursorResource("q1", "c2");
        Assert.assertFalse(factory.getCursorResource("q1", "c2").isPresent());
    }

    @Test
    public void testFailureToWriteTheHoldOnACursorIsThrown() {
        ResourceStoreFactory factory = new ResourceStoreFactory(new InMemoryResourceStore(System::currentTimeMillis) {
            @Override
            public boolean renewCursor(QueryMetadata query, CursorResource cursor) {
                throw new IllegalStateException("renew");
            }

            @Override
            public boolean saveCursor(QueryMetadata query, CursorResource cursor) {
                throw new IllegalStateException("save");
            }

            @Override
            public boolean holdsCursor(String queryId, String cursorId) {
                return false;
            }
        });
        CursorResource cursor = new CursorResource("c1", null, null, null);
        try {
            factory.renewCursor(null, cursor);
            Assert.fail("not known whether this engine holds it");
        } catch (IllegalStateException e) {
            Assert.assertEquals("renew", e.getMessage());
        }
        try {
            factory.saveCursor(null, cursor);
            Assert.fail("the position is not saved");
        } catch (IllegalStateException e) {
            Assert.assertEquals("save", e.getMessage());
        }
        Assert.assertFalse(factory.holdsCursor("q1", "c1"));
        factory.setDurable(false);
        Assert.assertTrue("not durable: no other engine can read it on", factory.holdsCursor("q1", "c1"));
    }
}
