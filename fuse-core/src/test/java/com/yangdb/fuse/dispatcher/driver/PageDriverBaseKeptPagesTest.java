package com.yangdb.fuse.dispatcher.driver;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.PageReleasedException;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStoreFactory;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.CreateQueryRequestMetadata;
import javaslang.collection.Stream;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pages a cursor has served, read again by id. The first tests are what a client saw before 0.19 (characterization);
 * they hold while a cursor's earlier pages fit {@code fuse.cursor.keptPageBytes}. The others: what the engine keeps
 * once they don't, and where a page whose rows it released is read from.
 */
public class PageDriverBaseKeptPagesTest {
    private ResourceStore store;
    private PageDriverBase driver;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        driver = driver(store, 25);
    }

    /** a cursor of {@code total} Horse rows, numbered from 0, served in the order asked */
    static PageDriverBase driver(ResourceStore store, int total) {
        return driver(store, total, PageDriverBase.DEFAULT_KEPT_PAGE_BYTES);
    }

    static PageDriverBase driver(ResourceStore store, int total, long keptPageBytes) {
        PageDriverBase driver = rowsDriver(store, total);
        driver.setKeptPageBytes(keptPageBytes);
        return driver;
    }

    private static PageDriverBase rowsDriver(ResourceStore store, int total) {
        final int[] next = {0};
        return new PageDriverBase(store, new DefaultAppUrlSupplier("/fuse"), null) {
            @Override
            protected PageResource<QueryResultBase> createResource(QueryResource queryResource, CursorResource cursorResource, String pageId, int pageSize) {
                int rows = Math.max(0, Math.min(pageSize, total - next[0]));
                AssignmentsQueryResult<Entity, ?> page = rows(next[0], rows);
                next[0] += rows;
                return new PageResource<QueryResultBase>(pageId, page, pageSize, 1).withActualSize(rows).available();
            }
        };
    }

    /** {@code count} rows from {@code first}: one Horse each, with a few properties, as a paths cursor returns them */
    @SuppressWarnings("unchecked")
    static AssignmentsQueryResult<Entity, ?> rows(int first, int count) {
        AssignmentsQueryResult.Builder builder = AssignmentsQueryResult.Builder.instance();
        for (int i = first; i < first + count; i++) {
            Entity horse = Entity.Builder.instance().withEType("Horse").withEID("Horse_" + i)
                    .withETag(Collections.singleton("h"))
                    .withProperties(Arrays.asList(new Property("name", "horse number " + i),
                            new Property("distance", i % 1000), new Property("color", i % 2 == 0 ? "black" : "white")))
                    .build();
            builder.withAssignment(Assignment.Builder.instance().withEntity(horse).build());
        }
        return builder.build();
    }

    static QueryResource query(ResourceStore store, String id, long ttl) {
        QueryResource resource = new QueryResource(null, null, null, new QueryMetadata(
                CreateQueryRequestMetadata.StorageType._volatile, id, id, false, System.currentTimeMillis(), ttl), null);
        store.addQueryResource(resource);
        store.addCursorResource(id, new CursorResource("1", new CursorDriverBaseTest.StubCursor(), null, null));
        return resource;
    }

    @SuppressWarnings("unchecked")
    static String firstId(Object page) {
        return ((AssignmentsQueryResult<Entity, ?>) page).getAssignments().get(0).getEntities().get(0).geteID();
    }

    @Test
    public void testEarlierPageIsReadAgainByIdAfterLaterPages() {
        query(store, "q", 60000);
        String first = driver.create("q", "1", 10).get().getResourceId();
        driver.create("q", "1", 10);
        driver.create("q", "1", 10);
        assertEquals("Horse_0", firstId(driver.getData("q", "1", first).get()));
        assertEquals(10, driver.getInfo("q", "1", first).get().getActualPageSize());
        assertEquals("Horse_0", firstId(driver.getInfo("q", "1", first).get().getData()));
    }

    @Test
    public void testCursorListsEveryPageItServedInOrder() {
        query(store, "q", 60000);
        for (int i = 0; i < 4; i++) {
            driver.create("q", "1", 10);
        }
        List<String> urls = Stream.ofAll(driver.getInfo("q", "1").get().getResourceUrls()).toJavaList();
        assertEquals(4, urls.size());
        assertTrue(urls.get(0), urls.get(0).endsWith("/page/1"));
        assertTrue(urls.get(3), urls.get(3).endsWith("/page/4"));
    }

    @Test
    public void testShortPageMarksTheCursorDoneAndItsPagesStayReadable() {
        QueryResource resource = query(store, "q", 60000);
        driver.create("q", "1", 10);
        driver.create("q", "1", 10);
        assertEquals(CursorResource.OPEN, resource.getCursorResource("1").get().getState());
        String last = driver.create("q", "1", 10).get().getResourceId();
        assertEquals(CursorResource.DONE, resource.getCursorResource("1").get().getState());
        assertEquals(5, driver.getInfo("q", "1", last).get().getActualPageSize());
        assertEquals("Horse_0", firstId(driver.getData("q", "1", "1").get()));
        assertEquals("Horse_20", firstId(driver.getData("q", "1", last).get()));
    }

    @Test
    public void testDeletedPageIsGoneAndTheOthersStay() {
        query(store, "q", 60000);
        driver.create("q", "1", 10);
        driver.create("q", "1", 10);
        assertTrue(driver.delete("q", "1", "1").get());
        assertFalse(driver.getData("q", "1", "1").isPresent());
        assertEquals("Horse_10", firstId(driver.getData("q", "1", "2").get()));
    }

    /** the bytes of JSON of one page of {@code count} rows, measured independently of the engine's bookkeeping */
    static long json(Object page) throws Exception {
        return new ObjectMapper().writeValueAsBytes(page).length;
    }

    /** the JSON size of a page of 10 rows numbered with two digits (the largest of the first 100 rows) */
    private static long pageBytes() throws Exception {
        return json(rows(40, 10));
    }

    @Test
    public void testOldestPagesAreReleasedOnceTheEarlierPagesGoOverTheCap() throws Exception {
        //room for two earlier pages of two-digit rows, not three
        driver = driver(store, 1000, 2 * pageBytes() + 10);
        QueryResource resource = query(store, "q", 60000);
        for (int i = 0; i < 5; i++) {
            driver.create("q", "1", 10);
        }
        CursorResource cursor = resource.getCursorResource("1").get();
        List<Boolean> released = Stream.ofAll(cursor.getPageResources()).map(PageResource::isReleased).toJavaList();
        assertEquals(Arrays.asList(true, true, false, false, false), released);
        //the pages still held read as before
        assertEquals("Horse_20", firstId(driver.getData("q", "1", "3").get()));
        assertEquals("Horse_40", firstId(driver.getData("q", "1", "5").get()));
    }

    @Test
    public void testNewestPageIsKeptEvenWhenItAloneIsOverTheCap() {
        driver = driver(store, 1000, 0);
        QueryResource resource = query(store, "q", 60000);
        driver.create("q", "1", 10);
        String newest = driver.create("q", "1", 10).get().getResourceId();
        assertEquals("Horse_10", firstId(driver.getData("q", "1", newest).get()));
        assertTrue(resource.getCursorResource("1").get().getPageResource("1").get().isReleased());
    }

    @Test
    public void testNegativeCapKeepsEveryPageAsBefore() {
        driver = driver(store, 1000, -1);
        QueryResource resource = query(store, "q", 60000);
        for (int i = 0; i < 20; i++) {
            driver.create("q", "1", 10);
        }
        assertFalse(Stream.ofAll(resource.getCursorResource("1").get().getPageResources()).exists(PageResource::isReleased));
        assertEquals("Horse_0", firstId(driver.getData("q", "1", "1").get()));
        assertEquals(-1, resource.getCursorResource("1").get().getPageResource("1").get().getDataBytes());
    }

    @Test
    public void testReleasedPageIsStillListedAndDescribedButItsRowsAreRefusedWithTheReason() {
        driver = driver(store, 1000, 0);
        query(store, "q", 60000);
        driver.create("q", "1", 10);
        driver.create("q", "1", 10);
        List<String> urls = Stream.ofAll(driver.getInfo("q", "1").get().getResourceUrls()).toJavaList();
        assertEquals(2, urls.size());
        try {
            driver.getData("q", "1", "1");
            fail("the engine released the rows and no copy was saved");
        } catch (PageReleasedException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(PageDriverBase.keptPageBytesName));
        }
        try {
            driver.getInfo("q", "1", "1");
            fail("the page's info carries its rows");
        } catch (PageReleasedException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Page[1]"));
        }
        //a page that was never there is still just not found
        assertFalse(driver.getData("q", "1", "9").isPresent());
        //and a released page can be deleted
        assertTrue(driver.delete("q", "1", "1").get());
        assertFalse(driver.getData("q", "1", "1").isPresent());
    }

    /** a durable engine: the factory saves each finished page (a copy, as the system index would) to this store */
    private static final class SavedCopies extends InMemoryResourceStore {
        final Map<String, PageResource> saved = new HashMap<>();

        @Override
        public boolean addPageResource(String queryId, String cursorId, PageResource page, QueryMetadata query) {
            saved.put(queryId + "/" + cursorId + "/" + page.getPageId(),
                    new PageResource<>(page.getPageId(), page.getData(), page.getRequestedSize(), page.getExecutionTime())
                            .withActualSize(page.getActualSize()).available());
            return true;
        }

        @Override
        public Optional<PageResource> getPageResource(String queryId, String cursorId, String pageId) {
            return Optional.ofNullable(saved.get(queryId + "/" + cursorId + "/" + pageId));
        }
    }

    @Test
    public void testReleasedPageIsServedFromItsSavedCopy() {
        SavedCopies copies = new SavedCopies();
        ResourceStore durable = new ResourceStoreFactory(copies);
        driver = driver(durable, 1000, 0);
        query(durable, "q", 60000);
        for (int i = 0; i < 3; i++) {
            driver.create("q", "1", 10);
        }
        assertTrue(durable.getQueryResource("q").get().getCursorResource("1").get().getPageResource("1").get().isReleased());
        assertEquals("Horse_0", firstId(driver.getData("q", "1", "1").get()));
        assertEquals(10, driver.getInfo("q", "1", "1").get().getActualPageSize());
        assertEquals("Horse_20", firstId(driver.getData("q", "1", "3").get()));
    }

    @Test
    public void testShortPageMarksTheCursorDoneAndOnlyAnEmptyPageMarksItDrained() {
        QueryResource resource = query(store, "q", 60000);
        driver.create("q", "1", 10);
        driver.create("q", "1", 10);
        driver.create("q", "1", 10);
        CursorResource cursor = resource.getCursorResource("1").get();
        assertEquals(CursorResource.DONE, cursor.getState());
        assertFalse("a client reading to the end asks once more", cursor.isDrained());
        assertEquals(0, driver.create("q", "1", 10).get().getActualPageSize());
        assertTrue(cursor.isDrained());
    }

    /**
     * Paging through a large synthetic result (100,000 rows in 200 pages of 500): after every page, the rows the
     * cursor still holds for its earlier pages stay within the cap. Measured independently of the engine's own count:
     * each held page is serialized again with a plain ObjectMapper and the bytes summed. The JVM heap used after a
     * GC is printed for both runs (capped and kept as before), not asserted: it depends on the collector.
     */
    @Test
    public void testPagingALargeResultKeepsTheHeldRowsUnderTheCap() throws Exception {
        final long cap = 1024 * 1024;
        final int pages = 200;
        final int pageSize = 500;
        long heapBefore = usedHeap();
        ResourceStore capped = new InMemoryResourceStore();
        PageDriverBase paging = driver(capped, pages * pageSize, cap);
        CursorResource cursor = query(capped, "big", 60000).getCursorResource("1").get();
        long maxHeld = 0;
        for (int i = 0; i < pages; i++) {
            assertEquals(pageSize, paging.create("big", "1", pageSize).get().getActualPageSize());
            List<PageResource> held = Stream.ofAll(cursor.getPageResources()).filter(p -> !p.isReleased()).toJavaList();
            long earlier = 0;
            for (PageResource page : held.subList(0, held.size() - 1)) {
                earlier += json(page.getData());
            }
            assertTrue("page " + (i + 1) + ": " + earlier + " bytes held for earlier pages", earlier <= cap);
            maxHeld = Math.max(maxHeld, earlier + json(held.get(held.size() - 1).getData()));
        }
        long cappedHeap = usedHeap() - heapBefore;
        long onePage = json(rows(0, pageSize));
        assertTrue(maxHeld <= cap + onePage + 1024);
        //every page is listed; the last pages read again
        assertEquals(pages, Stream.ofAll(paging.getInfo("big", "1").get().getResourceUrls()).size());
        assertEquals("Horse_" + ((pages - 1) * pageSize), firstId(paging.getData("big", "1", String.valueOf(pages)).get()));

        ResourceStore unbounded = new InMemoryResourceStore();
        PageDriverBase before = driver(unbounded, pages * pageSize, -1);
        query(unbounded, "big", 60000);
        for (int i = 0; i < pages; i++) {
            before.create("big", "1", pageSize);
        }
        long uncappedHeap = usedHeap() - heapBefore;
        System.out.println("kept-pages: " + pages + " pages x " + pageSize + " rows, " + onePage + " bytes of JSON a page;"
                + " capped at " + cap + ": at most " + maxHeld + " bytes of JSON held, heap grew " + cappedHeap / 1024
                + " KiB; kept as before: heap grew " + uncappedHeap / 1024 + " KiB (both stores alive)");
        assertTrue(capped.getQueryResource("big").isPresent() && unbounded.getQueryResource("big").isPresent());
    }

    private static long usedHeap() {
        for (int i = 0; i < 3; i++) {
            System.gc();
        }
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
