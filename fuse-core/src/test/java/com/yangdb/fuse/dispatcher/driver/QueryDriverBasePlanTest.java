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
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.start;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.junit.Assert.*;

/**
 * Q40: {@code /fuse/query/v1/plan} ({@link QueryDriverBase#plan(Query)}) checks the query the way {@code /run} and
 * {@code /validate} do: transform, rewrite, then validate. Same stubs as {@link QueryDriverBaseValidateTest}: the
 * rewriter marks the query and the validator refuses an unmarked one.
 */
public class QueryDriverBasePlanTest {
    private static final String REWRITTEN = "rewritten";

    private QueryDriverBase driver;
    private boolean refuseRewritten;
    private RuntimeException plannerFailure;
    private AsgQuery planned;
    private PlanWithCost<Plan, PlanDetailedCost> plan;

    @Before
    public void setUp() {
        refuseRewritten = false;
        plannerFailure = null;
        planned = null;
        plan = new PlanWithCost<>(new Plan(Collections.emptyList()), null);
        driver = new QueryDriverBase(null, null,
                query -> start("q", "Dragons").next(typed(1, "Person", "a")).build(), null, asg -> {
            if (!REWRITTEN.equals(asg.getName())) return new ValidationResult(false, "stub", "not rewritten yet");
            if (refuseRewritten) return new ValidationResult(false, "stub", "refused after rewrite");
            return ValidationResult.OK;
        }, new InMemoryResourceStore(), new DefaultAppUrlSupplier("/fuse")) {
            @Override
            protected QueryResource createResource(CreateQueryRequest request, Query query, AsgQuery asgQuery, QueryMetadata metadata) {
                return new QueryResource(request, query, asgQuery, metadata, null);
            }

            @Override
            protected PlanWithCost<Plan, PlanDetailedCost> planWithCost(QueryMetadata metadata, AsgQuery query) {
                if (plannerFailure != null) throw plannerFailure;
                planned = query;
                return plan;
            }

            @Override
            protected AsgQuery rewrite(AsgQuery asgQuery) {
                asgQuery.setName(REWRITTEN);
                return asgQuery;
            }
        };
    }

    private static Query query() {
        return Query.Builder.instance().withName("q").withOnt("Dragons").build();
    }

    @Test
    public void testPlanAcceptsAQueryValidOnlyAfterRewritingAsRunDoes() {
        PlanWithCost<Plan, PlanDetailedCost> result = driver.plan(query()).get();
        assertSame(result.toString(), plan, result);
        assertEquals(REWRITTEN, planned.getName());
        // /run and /validate agree
        assertNull(driver.create(new CreateQueryRequest("q1", "q", query())).get().getError());
        assertTrue(driver.validateAndRewriteQuery(query()).valid());
    }

    @Test
    public void testPlanRefusesWhatTheValidatorRefusesAfterRewriting() {
        refuseRewritten = true;
        PlanWithCost<Plan, PlanDetailedCost> result = driver.plan(query()).get();
        assertTrue(result instanceof PlanWithCost.ErrorPlanWithCost);
        assertTrue(result.toString(), result.toString().contains("PlanValidationError"));
        assertTrue(result.toString(), result.toString().contains("refused after rewrite"));
        assertNull(planned);
    }

    @Test
    public void testPlanReportsAPlannerFailureAsNoValidPlanFound() {
        plannerFailure = new IllegalStateException("no plan");
        PlanWithCost<Plan, PlanDetailedCost> result = driver.plan(query()).get();
        assertTrue(result instanceof PlanWithCost.ErrorPlanWithCost);
        assertTrue(result.toString(), result.toString().contains("NoValidPlanFound"));
    }
}
