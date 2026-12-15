package com.yangdb.fuse.services.controllers;

import com.yangdb.fuse.dispatcher.driver.PageDriver;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.Status;
import org.junit.Assert;
import org.junit.Test;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * F26: a page whose traversal ran out of a budget (onBreach: fail) is refused with 422 and an error naming the budget
 * and the hop, not a 500.
 */
public class StandardPageControllerBudgetTest {

    @Test
    public void testPageOverBudgetIsUnprocessableNamingBudgetAndHop() {
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("1"), anyInt())).thenThrow(
                new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_EDGES_PER_NODE, 100, "B")));
        StandardPageController controller = new StandardPageController(driver);
        ContentResponse<PageResourceInfo> response = controller.create("q", "1", new CreatePageRequest(5));
        Assert.assertEquals(Status.UNPROCESSABLE_ENTITY, response.status());
        Assert.assertNull(response.getData());
        String message = response.getError().getMessage();
        Assert.assertTrue(message, message.contains("maxEdgesPerNode=100 at hop 'B'"));
        Assert.assertEquals(Status.UNPROCESSABLE_ENTITY,
                controller.createAndFetch("q", "1", new CreatePageRequest(5)).status());
    }

    @Test
    public void testPageOverBudgetWrappedByTheCursorIsStillUnprocessable() {
        //Q53: on a live engine the refusal came up wrapped and the page route answered 500
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("1"), anyInt())).thenThrow(new IllegalStateException("cursor failed",
                new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A"))));
        ContentResponse<PageResourceInfo> response = new StandardPageController(driver).create("q", "1", new CreatePageRequest(5));
        Assert.assertEquals(Status.UNPROCESSABLE_ENTITY, response.status());
        Assert.assertTrue(response.getError().getMessage(), response.getError().getMessage().contains("maxNodes=3 at hop 'A'"));
    }

    @Test(expected = IllegalStateException.class)
    public void testOtherPageFailureIsNotARefusal() {
        PageDriver driver = mock(PageDriver.class);
        when(driver.create(eq("q"), eq("1"), anyInt())).thenThrow(new IllegalStateException("boom"));
        new StandardPageController(driver).create("q", "1", new CreatePageRequest(5));
    }
}
