package com.yangdb.fuse.services.controllers;

import com.yangdb.fuse.dispatcher.driver.CursorDriver;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.Status;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateSubgraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.SubgraphRank;
import org.junit.Assert;
import org.junit.Test;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Creating a cursor answers 404 for an unknown query (Q47), 409 for a query read back without its saved plan (Q46:
 * since F35.3b only a query saved before 0.18.0, or with a plan that isn't saved), 201 otherwise (a query read back
 * with its plan included), and 500 for any other failure.
 */
public class StandardCursorControllerStatusTest {
    private static final CreateCursorRequest REQUEST = new CreatePathsCursorRequest(new CreatePageRequest(5));

    private static ContentResponse<CursorResourceInfo> create(Optional<CursorResourceInfo> driverAnswer) {
        CursorDriver driver = mock(CursorDriver.class);
        when(driver.create(eq("q"), any())).thenReturn(driverAnswer);
        return new StandardCursorController(driver).create("q", REQUEST);
    }

    @Test
    public void testUnknownQueryIsNotFound() {
        Assert.assertEquals(Status.NOT_FOUND,
                create(Optional.of(new CursorResourceInfo().error(new FuseError.NotFound("Query", "query q not found")))).status());
    }

    @Test
    public void testQueryReadBackWithoutItsSavedPlanIsAConflict() {
        Assert.assertEquals(Status.CONFLICT,
                create(Optional.of(new CursorResourceInfo().error(new FuseError.Conflict("Query", "plan not available")))).status());
    }

    @Test
    public void testRefusedCursorRequestIsABadRequest() {
        //F29: a neighbourhood request the engine refuses (no tag, an unknown property, ...) is the caller's error
        Assert.assertEquals(Status.BAD_REQUEST,
                create(Optional.of(new CursorResourceInfo().error(new FuseError.Refusal("neighbourhood", "tag is required")))).status());
    }

    @Test
    public void testRefusedBudgetIsUnprocessable() {
        //Q53: a refused traversal budget is a refusal, answered 422 like the page route
        Assert.assertEquals(Status.UNPROCESSABLE_ENTITY,
                create(Optional.of(new CursorResourceInfo().error(new FuseError.Unprocessable("traversal budget", "over budget")))).status());
    }

    @Test
    public void testOtherErrorStaysAServerError() {
        Assert.assertEquals(Status.INTERNAL_SERVER_ERROR,
                create(Optional.of(new CursorResourceInfo().error(new FuseError("Query", "boom")))).status());
        Assert.assertEquals(Status.INTERNAL_SERVER_ERROR, create(Optional.empty()).status());
    }

    @Test
    public void testCursorOnAQueryReadBackWithItsPlanIsCreated() {
        //F35.3b: the driver answers a cursor, not a conflict, for a query read back with its saved plan
        Assert.assertEquals(Status.CREATED,
                create(Optional.of(new CursorResourceInfo("/fuse/query/q/cursor/2", "2", REQUEST, "/fuse/query/q/cursor/2/page"))).status());
    }

    @Test
    public void testCreatedCursorIsCreated() {
        Assert.assertEquals(Status.CREATED,
                create(Optional.of(new CursorResourceInfo("/fuse/query/q/cursor/1", "1", REQUEST, "/fuse/query/q/cursor/1/page"))).status());
    }

    @Test
    public void testBadRankIsBadRequestAndNoCursorIsCreated() {
        CursorDriver driver = mock(CursorDriver.class);
        ContentResponse<CursorResourceInfo> response = new StandardCursorController(driver).create("q",
                new CreateSubgraphCursorRequest(new CreatePageRequest(5)).withRank(new SubgraphRank(null, "", null)));
        Assert.assertEquals(Status.BAD_REQUEST, response.status());
        Assert.assertTrue(response.getData().getError().getErrorDescription().startsWith("rank.weightProperty"));
        org.mockito.Mockito.verify(driver, org.mockito.Mockito.never()).create(any(), any());
    }

    @Test
    public void testGoodRankIsNotRefused() {
        Assert.assertNull(StandardCursorController.refusal(
                new CreateSubgraphCursorRequest(new CreatePageRequest(5)).withRank(new SubgraphRank(0.5, "w", 3))));
        Assert.assertNull(StandardCursorController.refusal(REQUEST));
    }
}
