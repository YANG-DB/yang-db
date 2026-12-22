package com.yangdb.fuse.dispatcher.driver;

import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pages a cursor has served, read again by id: what a client sees today (characterization), whatever the engine
 * keeps in memory.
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
        store.addCursorResource(id, new CursorResource("1", null, null, null));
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
}
