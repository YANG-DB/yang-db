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

    @Before
    public void setUp() {
        PageDriver pages = (PageDriver) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{PageDriver.class}, (proxy, method, args) -> {
                    throw pageFailure;
                });
        // the query is translated and stored as on the real path; the page is a stand-in
        driver = new QueryDriverBase(null, pages, null, null, query -> ValidationResult.OK, new InMemoryResourceStore(),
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
}
