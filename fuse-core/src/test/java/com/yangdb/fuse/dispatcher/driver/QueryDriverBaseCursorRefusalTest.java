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
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreatePageRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CreateNeighbourhoodCursorRequest;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/**
 * F29: when the cursor request of a query-and-run call is refused (a neighbourhood cursor without a tag, an unknown
 * property), the answer is the refusal itself, which the service sends as 400, and no page is read.
 */
public class QueryDriverBaseCursorRefusalTest {
    @Test
    public void testRefusedCursorRequestAnswersTheRefusalWithoutReadingAPage() {
        FuseError.Refusal refusal = new FuseError.Refusal("neighbourhood", "neighbourhood cursor: tag is required");
        // the cursor driver refuses the request; the page driver counts the calls it gets
        CursorDriver cursors = (CursorDriver) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{CursorDriver.class}, (proxy, method, args) -> "create".equals(method.getName())
                        ? Optional.of(new CursorResourceInfo().error(refusal)) : null);
        AtomicInteger pageCalls = new AtomicInteger();
        PageDriver pages = (PageDriver) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{PageDriver.class}, (proxy, method, args) -> {
                    pageCalls.incrementAndGet();
                    return Optional.empty();
                });
        QueryDriverBase driver = new QueryDriverBase(cursors, pages, null, null, null, new InMemoryResourceStore(),
                new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected QueryResource createResource(CreateQueryRequest request, Query query, AsgQuery asgQuery, QueryMetadata metadata) {
                return null;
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
        CreateQueryRequest request = new CreateQueryRequest("q", "q", Query.Builder.instance().withName("q").withOnt("Dragons").build());
        request.setCreateCursorRequest(new CreateNeighbourhoodCursorRequest(new CreatePageRequest(10)));

        Optional<QueryResourceInfo> answer = driver.getQueryResourceInfo(request,
                Optional.of(new QueryResourceInfo(null, "/fuse/query/q", "q", "/fuse/query/q/cursor")));

        assertSame(refusal, answer.get().getError());
        assertEquals("no page is read", 0, pageCalls.get());
    }
}
