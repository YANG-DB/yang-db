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
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * KNOWN_ISSUES Q53: a traversal budget that runs out on the first page (F26, {@code onBreach: fail}) is a refusal the
 * caller caused. The driver answers it as a {@link FuseError.Unprocessable} naming the budget, its limit and the hop,
 * so every route that fetches a first page (the create routes and the {@code /run} routes) answers 422; before, the
 * exception became a plain {@link FuseError} and those routes answered 500.
 */
public class QueryDriverBaseBudgetRefusalTest {
    private static final String NAMED = "traversal budget exceeded: maxNodes=3 at hop 'A'";

    private QueryDriverBase driver;

    @Before
    public void setUp() {
        // the cursor is created; its first page runs out of budget
        CursorDriver cursors = (CursorDriver) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{CursorDriver.class}, (proxy, method, args) -> "create".equals(method.getName())
                        ? Optional.of(new CursorResourceInfo("/fuse/query/q/cursor/1", "1", (CreateCursorRequest) args[1],
                        "/fuse/query/q/cursor/1/page")) : null);
        PageDriver pages = (PageDriver) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{PageDriver.class}, (proxy, method, args) -> {
                    // wrapped, as a cursor or the traversal may wrap it
                    throw new IllegalStateException("cursor failed",
                            new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A")));
                });
        // the query is translated and stored as on the real path; only the plan and the page are stand-ins
        driver = new QueryDriverBase(cursors, pages, null, null, query -> ValidationResult.OK, new InMemoryResourceStore(),
                new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected Optional<QueryResourceInfo> create(CreateJsonQueryRequest request, QueryMetadata metadata) {
                return Optional.of(created(metadata.getId()));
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
    }

    private static QueryResourceInfo created(String id) {
        return new QueryResourceInfo(null, "/fuse/query/" + id, id, "/fuse/query/" + id + "/cursor");
    }

    private static CreatePathsCursorRequest cursor() {
        return new CreatePathsCursorRequest(new CreatePageRequest(10));
    }

    @Test
    public void testFirstPageOverBudgetIsUnprocessableNamingBudgetLimitAndHop() {
        CreateQueryRequest request = new CreateQueryRequest("q", "q", Query.Builder.instance().withName("q").withOnt("Dragons").build(), cursor());
        Optional<QueryResourceInfo> answer = driver.getQueryResourceInfo(request, Optional.of(created("q")));
        assertIsTheBudgetRefusal(answer.get().getError());
    }

    @Test
    public void testCreatedV1QueryOverBudgetIsUnprocessable() {
        CreateQueryRequest request = new CreateQueryRequest("q", "q", Query.Builder.instance().withName("q").withOnt("Dragons").build(), cursor());
        assertIsTheBudgetRefusal(driver.create(request).get().getError());
    }

    @Test
    public void testRunOfAV1QueryOverBudgetAnswersTheUnprocessableError() {
        Optional<Object> answer = driver.run(Query.Builder.instance().withName("q").withOnt("Dragons").build(), 100, "paths");
        assertTrue(answer.get().toString(), answer.get() instanceof FuseError);
        assertIsTheBudgetRefusal((FuseError) answer.get());
    }

    @Test
    public void testCreatedJsonQueryOverBudgetIsUnprocessable() {
        CreateJsonQueryRequest request = new CreateJsonQueryRequest("q", "q", "cypher", "MATCH (a:Person)-[r]->(b) RETURN *", "Dragons", cursor());
        assertIsTheBudgetRefusal(driver.create(request).get().getError());
    }

    @Test
    public void testRunOfATextQueryOverBudgetAnswersTheUnprocessableError() {
        Optional<Object> answer = driver.run("MATCH (a:Person)-[r]->(b) RETURN *", "cypher", "Dragons", 100, "paths");
        assertTrue(answer.get().toString(), answer.get() instanceof FuseError);
        assertIsTheBudgetRefusal((FuseError) answer.get());
    }

    private static void assertIsTheBudgetRefusal(FuseError error) {
        assertTrue("422, not 400 or 500: " + error, error instanceof FuseError.Unprocessable);
        assertTrue(error.getErrorDescription(), error.getErrorDescription().startsWith(NAMED));
        assertEquals("traversal budget", error.getErrorCode());
    }
}
