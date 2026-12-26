package com.yangdb.fuse.dispatcher.driver;

import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.dispatcher.resource.store.InMemoryResourceStore;
import com.yangdb.fuse.dispatcher.urlSupplier.DefaultAppUrlSupplier;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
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
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.transport.CreateJsonQueryRequest;
import com.yangdb.fuse.model.transport.CreateQueryRequest;
import com.yangdb.fuse.model.transport.cursor.CountCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.validation.ValidationResult;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.junit.Assert.*;

/**
 * F2.1: the shortestPath ladder of {@link QueryDriverBase} with a stubbed run. A rung of k hops "has a row" when
 * k >= {@link #pathLength}; the driver must stop at the first such rung, cap the answer at one row, run nothing for
 * other queries, and give the last rung (0 rows) when no shorter rung matches.
 */
public class QueryDriverBaseShortestPathTest {
    private InMemoryResourceStore store;
    private QueryDriverBase driver;
    private int pathLength;
    private int maxHops;
    private boolean marked;
    private int failingRung;
    private int brokenRung;
    /** the hops of each rung the stubbed page driver ran, in order */
    private List<Integer> probed;

    @Before
    public void setUp() {
        store = new InMemoryResourceStore();
        probed = new ArrayList<>();
        marked = true;
        maxHops = 4;
        failingRung = -1;
        brokenRung = -1;
        CursorDriver cursors = (CursorDriver) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{CursorDriver.class},
                (proxy, method, args) -> method.getName().equals("create")
                        ? Optional.of(new CursorResourceInfo("/c", "1", (CreateCursorRequest) args[1], "/p"))
                        : null);
        PageDriver pages = (PageDriver) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{PageDriver.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getData")) return Optional.of("rows");
                    if (!method.getName().equals("create")) return null;
                    QueryResource resource = store.getQueryResource((String) args[0]).get();
                    int hops = hops(resource.getAsgQuery());
                    probed.add(hops);
                    if (hops == brokenRung) throw new IllegalStateException("page failed");
                    assertEquals(1, args[2]);
                    return Optional.of(new PageResourceInfo("/p", "1", 1, hops >= pathLength ? 1 : 0, 0, true));
                });
        driver = new QueryDriverBase(cursors, pages, null, type -> query -> marked(), asg -> {
            if (hops(asg) == failingRung) return new ValidationResult(false, "stub", "rung refused");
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
                return asgQuery;
            }
        };
    }

    /** {@code (a:Person)-[:Know]-(b:Person)} with filters on a and b, marked as shortestPath of n = maxHops */
    private AsgQuery marked() {
        AsgQuery query = start("q", "Dragons")
                .next(typed(1, "Person", "a"))
                .next(quant1(100, QuantType.all))
                .in(eProp(101, "name", Constraint.of(ConstraintOp.eq, "x")), rel(2, "Know", Rel.Direction.RL, "Rel_#2")
                        .next(typed(3, "Person", "b")
                                .next(quant1(300, QuantType.all).next(eProp(301, "name", Constraint.of(ConstraintOp.eq, "y"))))))
                .build();
        if (marked) query.setShortestPath(new AsgShortestPath(2, maxHops));
        return query;
    }

    private static int hops(AsgQuery query) {
        return AsgQueryUtil.elements(query, Rel.class).size();
    }

    private Optional<QueryResourceInfo> run(CreateCursorRequest cursor) {
        return driver.create(new CreateJsonQueryRequest("sp", "sp", "cypher", "MATCH ...", "Dragons", cursor));
    }

    @Test
    public void testLadderStopsAtTheFirstRungWithARow() {
        pathLength = 2;
        QueryResourceInfo info = run(null).get();
        assertNull(info.getError());
        assertEquals(java.util.Arrays.asList(1, 2), probed);
        QueryResource answer = store.getQueryResource("sp").get();
        assertEquals(2, hops(answer.getAsgQuery()));
        assertEquals(1, answer.getMaxRows());
        // the probes are gone: only the answer is stored
        assertEquals(1, store.getQueryResources().size());
    }

    @Test
    public void testNoRungWithARowGivesTheLastRungWithoutRunningIt() {
        pathLength = 99;
        assertNull(run(null).get().getError());
        assertEquals(java.util.Arrays.asList(1, 2, 3), probed);
        assertEquals(4, hops(store.getQueryResource("sp").get().getAsgQuery()));
        assertEquals(1, store.getQueryResource("sp").get().getMaxRows());
    }

    @Test
    public void testLengthOneNeedsNoProbe() {
        maxHops = 1;
        pathLength = 1;
        assertNull(run(null).get().getError());
        assertTrue(probed.isEmpty());
        assertEquals(1, hops(store.getQueryResource("sp").get().getAsgQuery()));
    }

    @Test
    public void testOtherQueriesTakeNoLadderAndNoCap() {
        marked = false;
        assertNull(run(null).get().getError());
        assertTrue(probed.isEmpty());
        assertEquals(1, hops(store.getQueryResource("sp").get().getAsgQuery()));
        assertEquals(-1, store.getQueryResource("sp").get().getMaxRows());
    }

    @Test
    public void testARungTheValidatorRefusesIsARefusalPrefixedWithItsLength() {
        pathLength = 3;
        failingRung = 2;
        QueryResourceInfo info = run(null).get();
        assertNotNull(info.getError());
        assertEquals("shortestPath() length 2: stub:[rung refused]", info.getError().getErrorDescription());
        // Q85: the caller's error, as for any query the validator refuses (Q80): the routes answer 400
        assertTrue(info.getError() instanceof FuseError.Refusal);
        assertEquals(java.util.Arrays.asList(1), probed);
        assertEquals(0, store.getQueryResources().size());
    }

    /** Q85: only a refusal is the caller's error; a rung that fails while it runs stays a plain error (500) */
    @Test
    public void testARungThatFailsWhileItRunsIsNotARefusal() {
        pathLength = 3;
        brokenRung = 2;
        FuseError error = run(null).get().getError();
        assertEquals("shortestPath() length 2: page failed", error.getErrorDescription());
        assertFalse(error instanceof FuseError.Refusal);
        assertEquals(0, store.getQueryResources().size());
    }

    /** Q80: a Cypher query the validator refuses is the caller's error (400) */
    @Test
    public void testAnInvalidQueryIsARefusal() {
        marked = false;
        failingRung = 1;
        FuseError error = run(null).get().getError();
        assertEquals("stub:[rung refused]", error.getErrorDescription());
        assertTrue(error instanceof FuseError.Refusal);
        assertEquals(0, store.getQueryResources().size());
    }

    @Test
    public void testCountCursorIsRefused() {
        pathLength = 1;
        QueryResourceInfo info = run(new CountCursorRequest()).get();
        assertNotNull(info.getError());
        String description = info.getError().getErrorDescription();
        assertEquals(QueryDriverBase.COUNT_WITH_SHORTEST_PATH, description);
        // Q39: a refusal reaches the routes as a Refusal, which they answer with 400
        assertTrue(info.getError() instanceof FuseError.Refusal);
        // the user's condition: why (it counts every path of that length), what instead (paths / csv), and later
        assertTrue(description, description.contains("every path of the shortest length"));
        assertTrue(description, description.contains("Use the paths or csv cursor instead"));
        assertTrue(description, description.contains("may come in a later release"));
        assertTrue(probed.isEmpty());
    }

    @Test
    public void testProjectionCursorIsRefused() {
        pathLength = 1;
        QueryResourceInfo info = run(new com.yangdb.fuse.model.transport.cursor.ProjectionCursorRequest()).get();
        assertNotNull(info.getError());
        assertTrue(info.getError().getErrorDescription(),
                info.getError().getErrorDescription().endsWith("cursor is not supported with shortestPath()"));
        assertTrue(info.getError() instanceof FuseError.Refusal);
        assertTrue(probed.isEmpty());
    }

    /** F3: a profiled run times its phases and tells the profile which query, cursor and page it ran */
    @Test
    public void testAProfiledRunNamesItsQueryCursorAndPage() {
        marked = false;
        pathLength = 1;
        com.yangdb.fuse.model.profile.ProfileScope scope = com.yangdb.fuse.model.profile.ProfileScope.open(
                com.yangdb.fuse.model.profile.ProfileScope.RUN);
        try {
            QueryResourceInfo info = run(new com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest("Dragons",
                    new com.yangdb.fuse.model.transport.CreatePageRequest(1))).get();
            assertNull(info.getError());
            com.yangdb.fuse.model.profile.QueryProfile profile = scope.toProfile();
            assertEquals("sp", profile.getQueryId());
            assertEquals("1", profile.getCursorId());
            assertEquals("1", profile.getPageId());
            assertNotNull(profile.getTranslateMs());
            assertNotNull(profile.getExecuteMs());

            // nextPageData: the page call names its page too
            com.yangdb.fuse.model.profile.ProfileScope page = com.yangdb.fuse.model.profile.ProfileScope.open(
                    com.yangdb.fuse.model.profile.ProfileScope.PAGE);
            assertEquals(Optional.of("rows"), driver.getNextPageData("sp", Optional.of("1"), 1, false));
            assertEquals("sp", page.toProfile().getQueryId());
            page.close();
        } finally {
            scope.close();
        }
    }
}
