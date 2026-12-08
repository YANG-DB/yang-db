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
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.start;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.junit.Assert.*;

/**
 * Q18: {@code /fuse/query/v1/validate} ({@link QueryDriverBase#validateAndRewriteQuery}) must check the query the way
 * {@code /run} ({@link QueryDriverBase#create(CreateQueryRequest)}) does: transform, rewrite, then validate. The stub
 * rewriter marks the query; the stub validator refuses an unmarked one, so a query is valid only after rewriting (as a
 * V1 {@code RelUntyped} is, once the rewrite infers its type).
 */
public class QueryDriverBaseValidateTest {
    private static final String REWRITTEN = "rewritten";

    private InMemoryResourceStore store;
    private QueryDriverBase driver;
    private RuntimeException transformFailure;
    private RuntimeException validatorFailure;
    private boolean refuseRewritten;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        transformFailure = null;
        validatorFailure = null;
        refuseRewritten = false;
        driver = new QueryDriverBase(null, null, query -> {
            if (transformFailure != null) throw transformFailure;
            return start("q", "Dragons").next(typed(1, "Person", "a")).build();
        }, null, asg -> {
            if (validatorFailure != null) throw validatorFailure;
            if (!REWRITTEN.equals(asg.getName())) return new ValidationResult(false, "stub", "not rewritten yet");
            if (refuseRewritten) return new ValidationResult(false, "stub", "refused after rewrite");
            return ValidationResult.OK;
        }, store, new DefaultAppUrlSupplier("/fuse")) {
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
                asgQuery.setName(REWRITTEN);
                return asgQuery;
            }
        };
    }

    private static Query query() {
        return Query.Builder.instance().withName("q").withOnt("Dragons").build();
    }

    private Optional<QueryResourceInfo> run() {
        return driver.create(new CreateQueryRequest("q1", "q", query()));
    }

    @Test
    public void testValidateAcceptsAQueryValidOnlyAfterRewriting() {
        ValidationResult result = driver.validateAndRewriteQuery(query());
        assertTrue(result.toString(), result.valid());
        // /run agrees
        assertNull(run().get().getError());
    }

    @Test
    public void testValidateRefusesWhatRunRefusesAfterRewriting() {
        refuseRewritten = true;
        ValidationResult result = driver.validateAndRewriteQuery(query());
        assertFalse(result.valid());
        assertEquals("stub", result.getValidator());
        assertTrue(result.toString(), result.toString().contains("refused after rewrite"));
        // /run agrees
        assertTrue(run().get().getError().getErrorDescription().contains("refused after rewrite"));
    }

    @Test
    public void testValidateReportsATransformFailureInsteadOfThrowing() {
        transformFailure = new IllegalArgumentException("No ontology named Nope");
        ValidationResult result = driver.validateAndRewriteQuery(query());
        assertFalse(result.valid());
        assertTrue(result.toString(), result.toString().contains("No ontology named Nope"));
        // /run reports the same message
        assertEquals("No ontology named Nope", run().get().getError().getErrorDescription());
    }

    @Test
    public void testValidateReportsAValidatorFailureInsteadOfThrowing() {
        validatorFailure = new RuntimeException(new NullPointerException());
        ValidationResult result = driver.validateAndRewriteQuery(query());
        assertFalse(result.valid());
        assertEquals(RuntimeException.class.getSimpleName(), result.getValidator());
        assertTrue(result.errors().iterator().hasNext());
        assertNotNull(run().get().getError());
    }
}
