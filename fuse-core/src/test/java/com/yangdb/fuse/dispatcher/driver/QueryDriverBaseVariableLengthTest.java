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
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CountCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.junit.Assert.*;

/**
 * F2.2: a query marked with a variable-length relationship is stored and planned like any other since PR 4 (the range
 * op runs it); a cursor not built on the paths cursor is refused, before anything is stored (PR 2 refused every marked
 * query).
 */
public class QueryDriverBaseVariableLengthTest {
    private InMemoryResourceStore store;
    private QueryDriverBase driver;
    private boolean marked;
    private int rewrites;
    private CreateCursorRequest cursorCreated;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        marked = true;
        rewrites = 0;
        cursorCreated = null;
        //the cursor driver only records the request it is asked to create
        CursorDriver cursors = (CursorDriver) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{CursorDriver.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("create")) throw new UnsupportedOperationException(method.getName());
                    cursorCreated = (CreateCursorRequest) args[1];
                    return Optional.of(new CursorResourceInfo());
                });
        driver = new QueryDriverBase(cursors, null, null, type -> query -> query(), asg -> ValidationResult.OK, store,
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

    @Test
    public void testUnmarkedQueryIsStoredAsBefore() {
        marked = false;
        QueryResourceInfo info = run(null);
        assertNull(info.getError());
        assertTrue(store.getQueryResource("vl").isPresent());
        assertEquals(1, rewrites);
    }

    @Test
    public void testMarkedQueryIsStoredAndKeepsItsMark() {
        QueryResourceInfo info = run(null);
        assertNull(info.getError());
        assertEquals(1, rewrites);
        assertNotNull("the planner reads the mark after the rewrite",
                store.getQueryResource("vl").get().getAsgQuery().getVariableLength());
    }

    @Test
    public void testMarkedQueryIsStoredWithTheCountCursor() {
        assertNull(run(new CountCursorRequest()).getError());
        assertTrue("the count cursor is created", cursorCreated instanceof CountCursorRequest);
    }

    @Test
    public void testProjectionCursorIsRefusedBeforeAnythingIsStored() {
        QueryResourceInfo info = run(new ProjectionCursorRequest());
        assertNotNull(info.getError());
        assertTrue("Q39: a refusal is HTTP 400", info.getError() instanceof FuseError.Refusal);
        assertEquals("Unsupported Cypher pattern", info.getError().getErrorCode());
        assertTrue(info.getError().getErrorDescription(),
                info.getError().getErrorDescription().startsWith("the projection cursor is not supported with variable-length"));
        assertEquals("refused before the rewrite and the planner", 0, rewrites);
        assertFalse("nothing is stored", store.getQueryResource("vl").isPresent());
        assertNull("no cursor is created", cursorCreated);
    }

    @Test
    public void testCursorsNotBuiltOnThePathsCursorAreRefused() {
        QueryResourceInfo info = run(new CreateGraphHierarchyCursorRequest());
        assertTrue(info.getError() instanceof FuseError.Refusal);
        assertTrue(info.getError().getErrorDescription(),
                info.getError().getErrorDescription().startsWith("the graphHierarchy cursor is not supported"));
        assertNull(cursorCreated);
    }

    @Test
    public void testUnmarkedQueryKeepsTheProjectionCursor() {
        marked = false;
        assertNull(run(new ProjectionCursorRequest()).getError());
        assertTrue("the projection cursor is created", cursorCreated instanceof ProjectionCursorRequest);
    }
}
