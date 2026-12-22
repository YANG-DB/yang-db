package com.yangdb.fuse.dispatcher.driver;

import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.query.Query;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CountCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.junit.Assert.*;

/**
 * F2.2 PR 2: a query marked with a variable-length relationship is refused by the driver, before it is planned or
 * stored, until the range op runs it (PR 4). It must never run as the one hop it is translated to.
 */
public class QueryDriverBaseVariableLengthTest {
    private InMemoryResourceStore store;
    private QueryDriverBase driver;
    private boolean marked;
    private int rewrites;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        marked = true;
        rewrites = 0;
        driver = new QueryDriverBase(null, null, null, type -> query -> query(), asg -> ValidationResult.OK, store,
                new DefaultAppUrlSupplier("/fuse")) {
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
                rewrites++;
                return asgQuery;
            }
        };
    }

    /** {@code (a:Person)-[:Know]->(b:Person)} with a filter on a, marked as {@code [:Know*1..3]} when {@link #marked} */
    private AsgQuery query() {
        AsgQuery query = start("q", "Dragons")
                .next(typed(1, "Person", "a"))
                .next(quant1(100, QuantType.all))
                .in(eProp(101, "name", Constraint.of(ConstraintOp.eq, "x")), rel(2, "Know", Rel.Direction.R, "Rel_#2")
                        .next(typed(3, "Person", "b")))
                .build();
        if (marked) query.setVariableLength(new AsgVariableLength(2, 1, 3));
        return query;
    }

    private QueryResourceInfo run(CreateCursorRequest cursor) {
        return driver.create(new CreateJsonQueryRequest("vl", "vl", "cypher", "MATCH ...", "Dragons", cursor)).get();
    }

    private void assertRefusedBeforeAnythingRuns(QueryResourceInfo info) {
        assertNotNull(info.getError());
        assertTrue("Q39: a refusal is HTTP 400", info.getError() instanceof FuseError.Refusal);
        assertEquals("Unsupported Cypher pattern", info.getError().getErrorCode());
        assertTrue(info.getError().getErrorDescription(),
                info.getError().getErrorDescription().startsWith("Variable-length paths are not supported yet"));
        assertEquals("refused before the rewrite and the planner", 0, rewrites);
        assertFalse("nothing is stored", store.getQueryResource("vl").isPresent());
    }

    @Test
    public void testUnmarkedQueryIsStoredAsBefore() {
        marked = false;
        QueryResourceInfo info = run(null);
        assertNull(info.getError());
        assertTrue(store.getQueryResource("vl").isPresent());
        assertEquals(1, rewrites);
    }

    @Test
    public void testMarkedQueryIsRefusedNotRunAsOneHop() {
        assertRefusedBeforeAnythingRuns(run(null));
    }

    @Test
    public void testMarkedQueryIsRefusedWithEveryCursor() {
        assertRefusedBeforeAnythingRuns(run(new CountCursorRequest()));
        assertRefusedBeforeAnythingRuns(run(new ProjectionCursorRequest()));
    }

    @Test
    public void testTheRefusalSaysWhatToDoInstead() {
        String description = run(null).getError().getErrorDescription();
        assertTrue(description, description.contains("Write the hops out"));
        assertTrue(description, description.contains("shortestPath()"));
    }
}
