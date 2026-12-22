package com.yangdb.fuse.services.controllers;

import com.yangdb.fuse.dispatcher.driver.PageDriver;
import com.yangdb.fuse.dispatcher.driver.PageDriverBase;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.PageReleasedException;
import com.yangdb.fuse.dispatcher.resource.PageResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.StoreResourceInfo;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.Status;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A page asked of a cursor read back after a restart (F35.3a) is refused with 409 and the reason, not an empty page
 * or a 500; a page of a query or cursor that is not there (unknown, deleted or expired) is 404 (Q56).
 */
public class StandardPageControllerInterruptedTest {

    private static StandardPageController controller(PageDriver driver) {
        return new StandardPageController(driver);
    }

    @Test
    public void testPageOfAnInterruptedCursorIsAConflictWithTheReason() {
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("1"), anyInt()))
                .thenThrow(new CursorInterruptedException("q", "1", CursorResource.INTERRUPTED));
        ContentResponse<PageResourceInfo> response = controller(driver).create("q", "1", new CreatePageRequest(5));
        Assert.assertEquals(Status.CONFLICT, response.status());
        Assert.assertNull(response.getData());
        Assert.assertTrue(response.getError().getMessage(), response.getError().getMessage().contains("interrupted"));
        ContentResponse<PageResourceInfo> fetched = controller(driver).createAndFetch("q", "1", new CreatePageRequest(5));
        Assert.assertEquals(Status.CONFLICT, fetched.status());
    }

    @Test
    public void testPageOfALiveCursorIsCreated() {
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("1"), anyInt()))
                .thenReturn(Optional.of(new PageResourceInfo("/fuse/query/q/cursor/1/page/1", "1", 5, 2, 0, true)));
        Assert.assertEquals(Status.CREATED, controller(driver).create("q", "1", new CreatePageRequest(5)).status());
    }

    @Test
    public void testPageOfAnUnknownCursorIsNotFound() {
        //Q56: was 500; now 404 with a NotFound error, as nextPageData answers (Q55, F12 P4)
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("9"), anyInt())).thenReturn(Optional.empty());
        when(driver.getInfo("q", "9")).thenReturn(Optional.empty());
        ContentResponse<PageResourceInfo> response = controller(driver).create("q", "9", new CreatePageRequest(5));
        Assert.assertEquals(Status.NOT_FOUND, response.status());
        Assert.assertNull(response.getData());
        assertNotFoundError(response, "9");
        ContentResponse<PageResourceInfo> fetched = controller(driver).createAndFetch("q", "9", new CreatePageRequest(5));
        Assert.assertEquals(Status.NOT_FOUND, fetched.status());
        assertNotFoundError(fetched, "9");
    }

    @Test
    public void testPageOfAnExpiredQueryIsNotFound() {
        //Q56: the store does not serve an expired _volatile query (PersistentResourceStore): the page driver finds
        //neither it nor its cursor, so the page route answers 404, not 500
        PageDriver driver = pageDriver(new InMemoryResourceStore() {
            @Override
            public Optional<QueryResource> getQueryResource(String queryId) {
                return Optional.empty();
            }
        });
        ContentResponse<PageResourceInfo> response = controller(driver).create("expired", "1", new CreatePageRequest(5));
        Assert.assertEquals(Status.NOT_FOUND, response.status());
        assertNotFoundError(response, "expired");
    }

    @Test
    public void testPageThatFailsOnAKnownCursorIsStillAServerError() {
        //a genuine failure: the cursor is there but no page came back; 500, not 404
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("1"), anyInt())).thenReturn(Optional.empty());
        when(driver.getInfo("q", "1")).thenReturn(Optional.of(new StoreResourceInfo("/fuse/query/q/cursor/1/page", null, Collections.emptyList())));
        ContentResponse<PageResourceInfo> response = controller(driver).create("q", "1", new CreatePageRequest(5));
        Assert.assertEquals(Status.INTERNAL_SERVER_ERROR, response.status());
        Assert.assertNull(response.getError());
        Assert.assertEquals(Status.INTERNAL_SERVER_ERROR, controller(driver).createAndFetch("q", "1", new CreatePageRequest(5)).status());
    }

    @Test(expected = IllegalStateException.class)
    public void testPageThatThrowsIsNotTurnedIntoNotFound() {
        //a driver failure that is neither an interrupted cursor nor a budget refusal is rethrown: the route answers 500
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("1"), anyInt())).thenThrow(new IllegalStateException("boom"));
        controller(driver).create("q", "1", new CreatePageRequest(5));
    }

    @Test
    public void testPageWhoseRowsWereReleasedIsNotFoundWithTheReason() {
        //the engine kept newer pages within fuse.cursor.keptPageBytes and had no saved copy: 404 (documented), saying why
        PageDriver driver = mock(PageDriver.class);
        PageReleasedException released = new PageReleasedException("q", "1", "2");
        when(driver.getData("q", "1", "2")).thenThrow(released);
        when(driver.getInfo("q", "1", "2")).thenThrow(released);
        when(driver.format(eq("q"), eq("1"), eq("2"), org.mockito.ArgumentMatchers.any())).thenThrow(released);
        ContentResponse<Object> data = controller(driver).getData("q", "1", "2");
        Assert.assertEquals(Status.NOT_FOUND, data.status());
        Assert.assertNull(data.getData());
        FuseError error = ((FuseError.FuseErrorException) data.getError()).getError();
        Assert.assertTrue(error instanceof FuseError.NotFound);
        Assert.assertTrue(error.getErrorDescription(), error.getErrorDescription().contains("fuse.cursor.keptPageBytes"));
        ContentResponse<PageResourceInfo> info = controller(driver).getInfo("q", "1", "2");
        Assert.assertEquals(Status.NOT_FOUND, info.status());
        assertNotFoundError(info, "Page[2]");
        Assert.assertEquals(Status.NOT_FOUND, controller(driver).format("q", "1", "2", null).status());
    }

    @Test
    public void testPageThatWasNeverThereIsStillNotFound() {
        PageDriver driver = mock(PageDriver.class);
        when(driver.getData("q", "1", "9")).thenReturn(Optional.empty());
        Assert.assertEquals(Status.NOT_FOUND, controller(driver).getData("q", "1", "9").status());
    }

    private static void assertNotFoundError(ContentResponse<PageResourceInfo> response, String expectedInText) {
        Assert.assertTrue(String.valueOf(response.getError()), response.getError() instanceof FuseError.FuseErrorException);
        FuseError error = ((FuseError.FuseErrorException) response.getError()).getError();
        Assert.assertTrue(error.getClass().getName(), error instanceof FuseError.NotFound);
        Assert.assertTrue(error.getErrorDescription(), error.getErrorDescription().contains(expectedInText));
    }

    private static PageDriver pageDriver(ResourceStore store) {
        return new PageDriverBase(store, new DefaultAppUrlSupplier("/fuse"), null) {
            @Override
            protected PageResource<QueryResultBase> createResource(QueryResource queryResource, CursorResource cursorResource, String pageId, int pageSize) {
                throw new AssertionError("no page is made for a query the store does not serve");
            }
        };
    }
}
