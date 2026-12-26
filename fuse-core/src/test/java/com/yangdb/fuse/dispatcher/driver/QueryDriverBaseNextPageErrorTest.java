package com.yangdb.fuse.dispatcher.driver;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * KNOWN_ISSUES Q55: the errors of {@code GET .../nextPageData} (a page after the first). Before, every failure became a
 * plain {@link FuseError} (and the route answered 200): a traversal budget that runs out on a later page now is the
 * same {@link FuseError.Unprocessable} as on the first page (Q53, 422), an unknown query a {@link FuseError.NotFound}
 * (404) and a cursor read back without its iterator a {@link FuseError.Conflict} (409); any other failure stays a plain
 * {@link FuseError} (500).
 */
public class QueryDriverBaseNextPageErrorTest {
    private RuntimeException pageFailure;
    private QueryDriverBase driver;
    private InMemoryResourceStore store;

    @Before
    public void setUp() {
        PageDriver pages = (PageDriver) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{PageDriver.class}, (proxy, method, args) -> {
                    if (pageFailure == null) return Optional.empty();
                    throw pageFailure;
                });
        // the query is translated and stored as on the real path; the page is a stand-in
        store = new InMemoryResourceStore();
        driver = new QueryDriverBase(null, pages, null, null, query -> ValidationResult.OK, store,
                new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected Optional<QueryResourceInfo> create(CreateJsonQueryRequest request, QueryMetadata metadata) {
                return Optional.empty();
            }

            @Override
            protected AsgQuery transform(Query query) {
                return AsgQuery.Builder.start(query.getName(), query.getOnt()).build();
            }

            @Override
            protected QueryResource createResource(CreateQueryRequest request, Query query, AsgQuery asgQuery, QueryMetadata metadata) {
                return new QueryResource(request, query, asgQuery, metadata, null);
            }

            @Override
            protected PlanWithCost<Plan, PlanDetailedCost> planWithCost(QueryMetadata metadata, AsgQuery query) {
                return null;
            }

            @Override
            protected AsgQuery rewrite(AsgQuery asgQuery) {
                return asgQuery;
            }
        };
        Query query = Query.Builder.instance().withName("q").withOnt("Dragons").build();
        assertEquals(null, driver.create(new CreateQueryRequest("q", "q", query)).get().getError());
    }

    private FuseError nextPageError() {
        Object page = driver.getNextPageData("q", Optional.of("1"), 10, false).get();
        assertTrue(page.toString(), page instanceof QueryResourceInfo);
        return ((QueryResourceInfo) page).getError();
    }

    @Test
    public void testLaterPageOverBudgetIsUnprocessableNamingBudgetLimitAndHop() {
        // wrapped, as a cursor or the traversal may wrap it
        pageFailure = new IllegalStateException("cursor failed",
                new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A")));
        FuseError error = nextPageError();
        assertTrue("422, not 200 or 500: " + error, error instanceof FuseError.Unprocessable);
        assertEquals(QueryDriverBase.BUDGET_EXCEEDED, error.getErrorCode());
        assertTrue(error.getErrorDescription(), error.getErrorDescription().startsWith("traversal budget exceeded: maxNodes=3 at hop 'A'"));
    }

    @Test
    public void testNextPageOfAnUnknownQueryIsNotFound() {
        Object page = driver.getNextPageData("nope", Optional.of("1"), 10, false).get();
        FuseError error = ((QueryResourceInfo) page).getError();
        assertTrue("404: " + error, error instanceof FuseError.NotFound);
        assertTrue(error.getErrorDescription(), error.getErrorDescription().contains("nope"));
    }

    @Test
    public void testNextPageOfAnInterruptedCursorIsConflict() {
        pageFailure = new CursorInterruptedException("q", "1", "running");
        FuseError error = nextPageError();
        assertTrue("409: " + error, error instanceof FuseError.Conflict);
    }

    @Test
    public void testOtherNextPageFailureStaysAPlainError() {
        pageFailure = new IllegalStateException("boom");
        FuseError error = nextPageError();
        assertFalse("500, not a refusal: " + error, error instanceof FuseError.Refusal);
        assertFalse(error instanceof FuseError.NotFound || error instanceof FuseError.Conflict);
        assertEquals("boom", error.getErrorDescription());
    }

    /** F12 P4: a cursor id the query doesn't have answered 500 ("failed fetching next page"); now 404 */
    @Test
    public void testNextPageOfAnUnknownCursorIsNotFound() {
        Object page = driver.getNextPageData("q", Optional.of("99"), 10, false).get();
        FuseError error = ((QueryResourceInfo) page).getError();
        assertTrue("404: " + error, error instanceof FuseError.NotFound);
        assertTrue(error.getErrorDescription(), error.getErrorDescription().contains("99"));
    }

    /** F12 P4: a query with no cursor, and no cursor named: 404, not 500 */
    @Test
    public void testNextPageOfAQueryWithoutACursorIsNotFound() {
        Query query = Query.Builder.instance().withName("bare").withOnt("Dragons").build();
        assertEquals(null, driver.create(new CreateQueryRequest("bare", "bare", query)).get().getError());
        Object page = driver.getNextPageData("bare", Optional.empty(), 10, false).get();
        assertTrue(page.toString(), ((QueryResourceInfo) page).getError() instanceof FuseError.NotFound);
    }

    /** no page for a cursor the query has: still a plain error (500) */
    @Test
    public void testNoPageForAKnownCursorStaysAPlainError() {
        store.getQueryResource("q").get().addCursorResource("1", new com.yangdb.fuse.dispatcher.resource.CursorResource("1", null, null, null));
        FuseError error = nextPageError();
        assertFalse("500: " + error, error instanceof FuseError.NotFound || error instanceof FuseError.Refusal);
        assertTrue(error.getErrorDescription(), error.getErrorDescription().startsWith("failed fetching next page"));
    }

    /** F12 P4: deleting an unknown query answered 202 with false; now nothing (404), as an unknown cursor or page */
    @Test
    public void testDeleteOfAnUnknownQueryIsNotFound() {
        assertFalse(driver.delete("nope").isPresent());
        assertEquals(Optional.of(true), driver.delete("q"));
        assertFalse(store.getQueryResource("q").isPresent());
        assertFalse("deleted already", driver.delete("q").isPresent());
    }

    @Test
    public void testNextPageOfACursorAnotherEngineHoldsSaysWhenToAskAgain() {
        pageFailure = CursorInterruptedException.heldElsewhere("q", "1", 12_001);
        FuseError error = nextPageError();
        assertTrue("409: " + error, error instanceof FuseError.Conflict);
        assertEquals(Long.valueOf(13), error.getRetryAfterSeconds());
        pageFailure = new CursorInterruptedException("q", "1", "interrupted");
        assertEquals("asking again does not help", null, nextPageError().getRetryAfterSeconds());
    }
}
