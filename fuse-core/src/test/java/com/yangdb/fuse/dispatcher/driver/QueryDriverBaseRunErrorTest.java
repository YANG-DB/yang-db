package com.yangdb.fuse.dispatcher.driver;

import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import org.junit.Before;
import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertTrue;

/**
 * KNOWN_ISSUES Q48: when {@code /run} fails before the query runs (building its cursor request), the answer is the
 * {@link FuseError} itself, which the service sends as an HTTP error. It was wrapped in a {@link QueryResourceInfo},
 * which the service sent as a success (2xx) with no rows, so a client counted an empty answer.
 */
public class QueryDriverBaseRunErrorTest {
    private QueryDriverBase driver;

    @Before
    public void setUp() {
        driver = new QueryDriverBase(null, null, null, null, null, new InMemoryResourceStore(), new DefaultAppUrlSupplier("/fuse")) {
            @Override
            public Optional<QueryResourceInfo> create(CreateJsonQueryRequest request) {
                throw new IllegalStateException("zip file closed");
            }

            @Override
            public Optional<QueryResourceInfo> create(CreateQueryRequest request) {
                throw new IllegalStateException("zip file closed");
            }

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
    }

    @Test
    public void testRunOfATextQueryAnswersTheErrorItselfWhenTheRunFailsBeforeTheQuery() {
        assertIsTheError(driver.run("MATCH (a:Person) RETURN *", "cypher", "Dragons", 100, "forwardPaths"));
    }

    @Test
    public void testRunOfAV1QueryAnswersTheErrorItselfWhenTheRunFailsBeforeTheQuery() {
        Query query = Query.Builder.instance().withName("q").withOnt("Dragons").build();
        assertIsTheError(driver.run(query, 100, "forwardPaths"));
    }

    private static void assertIsTheError(Optional<Object> answer) {
        assertTrue(answer.isPresent());
        assertTrue("an error the service sends as HTTP 500, not a 2xx resource info: " + answer.get(),
                answer.get() instanceof FuseError);
        String description = ((FuseError) answer.get()).getErrorDescription();
        assertTrue(description, description.contains("failed building the cursor request forwardPaths"));
        assertTrue(description, description.contains("zip file closed"));
    }
}
