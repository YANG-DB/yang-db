package com.yangdb.fuse.core.driver;

import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.resource.CursorResource;
import com.yangdb.fuse.dispatcher.resource.QueryResource;
import com.yangdb.fuse.executor.cursor.discrete.GraphTraversalCursor;
import com.yangdb.fuse.executor.cursor.discrete.GraphTraversalCursorTest;
import com.yangdb.fuse.executor.cursor.discrete.NewGraphHierarchyTraversalCursorTest;
import com.yangdb.fuse.executor.materialized.MaterializedEntities;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.model.schema.MaterializedStatus;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import com.yangdb.fuse.model.transport.cursor.LogicalGraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateForwardOnlyPathTraversalCursorRequest;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.budget.TraversalBudget.OnBreach.truncate;
import static org.junit.Assert.*;

/**
 * F26: the page driver runs each page of a cursor under the cursor's traversal budget: the engine's caps, lowered by
 * the cursor request. The stub cursor reads {@code nodesPerPage} nodes the way a controller does and returns one row
 * per node read.
 */
public class StandardPageDriverBudgetTest {
    private static class StubCursor implements Cursor<Object> {
        StubCursor(int nodesPerPage) {
            this.nodesPerPage = nodesPerPage;
        }

        @Override
        public QueryResultBase getNextResults(int numResults) {
            seen.set(BudgetScope.current());
            Iterator<Integer> nodes = IntStream.range(0, nodesPerPage).boxed().iterator();
            if (BudgetScope.current() != null) {
                nodes = BudgetScope.current().nodes("A", nodes);
            }
            List<Assignment> rows = new ArrayList<>();
            nodes.forEachRemaining(node -> rows.add(new Assignment()));
            return new AssignmentsQueryResult(rows);
        }

        @Override
        public Object getContext() {
            return null;
        }

        @Override
        public int getActiveScrolls() {
            return 0;
        }

        @Override
        public boolean clearScrolls() {
            return true;
        }

        final AtomicReference<BudgetScope> seen = new AtomicReference<>();
        private final int nodesPerPage;
    }

    private static final QueryResource HOP = query(AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Person", "A"))
            .next(rel(2, "own", Rel.Direction.R)).next(typed(3, "Dragon", "B")).build());
    private static final QueryResource SCAN = query(AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Person", "A"))
            .next(ePropGroup(2)).build());

    private static QueryResource query(AsgQuery asg) {
        return new QueryResource(null, null, asg, null, null, null);
    }

    private static StandardPageDriver driver(TraversalBudget caps) {
        return new StandardPageDriver(null, null, null, new TraversalBudgetSettings(caps), null);
    }

    private static CursorResource cursor(StubCursor stub, TraversalBudget requested) {
        CreateCursorRequest request = new CreateForwardOnlyPathTraversalCursorRequest();
        request.setBudget(requested);
        return new CursorResource("1", stub, null, request);
    }

    @Test
    public void testNoCapsAndNoRequestLimitsNothing() {
        StubCursor stub = new StubCursor(5);
        QueryResultBase page = driver(null).nextResults(HOP, cursor(stub, null), 10);
        assertFalse(stub.seen.get().getBudget().isLimited());
        assertEquals(5, page.getSize());
        assertNull(page.getTruncated());
    }

    @Test
    public void testTruncateWithoutALimitStillRunsUnderAScopeThatFlagsTheScanCap() {
        // Q69: the engine's scan cap reads the cursor's onBreach from its scope, so truncate alone gets one
        StubCursor stub = new StubCursor(2) {
            @Override
            public QueryResultBase getNextResults(int numResults) {
                QueryResultBase page = super.getNextResults(numResults);
                BudgetScope.current().breached(com.yangdb.fuse.model.budget.BudgetBreach.SCAN_LIMIT, 2, "A");
                return page;
            }
        };
        QueryResultBase page = driver(null).nextResults(HOP, cursor(stub, new TraversalBudget(null, null, null, null, truncate)), 10);
        assertNotNull(stub.seen.get());
        assertEquals(2, page.getSize());
        assertEquals(com.yangdb.fuse.model.budget.BudgetBreach.SCAN_LIMIT, page.getTruncated().getBudget());
    }

    @Test
    public void testConfiguredCapsApplyWithoutARequestBudget() {
        StubCursor stub = new StubCursor(2);
        driver(new TraversalBudget(10L, null, null, null, null)).nextResults(HOP, cursor(stub, null), 10);
        assertEquals(Long.valueOf(10), stub.seen.get().getBudget().getMaxNodes());
    }

    @Test
    public void testRequestBudgetLowersTheCapAndFails() {
        StubCursor stub = new StubCursor(5);
        try {
            driver(new TraversalBudget(100L, null, null, null, null))
                    .nextResults(HOP, cursor(stub, new TraversalBudget(2L, null, null, null, null)), 10);
            fail("expected the budget to be exceeded");
        } catch (BudgetExceededException e) {
            assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
            assertEquals(2, e.getBreach().getLimit());
        }
    }

    @Test
    public void testRequestCannotRaiseTheCap() {
        StubCursor stub = new StubCursor(1);
        driver(new TraversalBudget(3L, null, null, null, null))
                .nextResults(HOP, cursor(stub, new TraversalBudget(1000L, null, null, null, null)), 10);
        assertEquals(Long.valueOf(3), stub.seen.get().getBudget().getMaxNodes());
    }

    @Test
    public void testCountsAddUpOverTheCursorsPages() {
        StubCursor stub = new StubCursor(2);
        CursorResource resource = cursor(stub, new TraversalBudget(3L, null, null, null, null));
        StandardPageDriver driver = driver(null);
        assertEquals(2, driver.nextResults(HOP, resource, 10).getSize());
        try {
            driver.nextResults(HOP, resource, 10);
            fail("expected the budget to be exceeded on the second page");
        } catch (BudgetExceededException e) {
            assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
        }
    }

    @Test
    public void testTruncatedPageIsFlaggedAndLaterPagesAreEmpty() {
        StubCursor stub = new StubCursor(5);
        CursorResource resource = cursor(stub, new TraversalBudget(3L, null, null, null, truncate));
        StandardPageDriver driver = driver(null);
        QueryResultBase first = driver.nextResults(HOP, resource, 10);
        assertEquals(3, first.getSize());
        assertEquals(TraversalBudget.MAX_NODES, first.getTruncated().getBudget());
        QueryResultBase second = driver.nextResults(HOP, resource, 10);
        assertEquals(0, second.getSize());
        assertNotNull(second.getTruncated());
    }

    /** a cursor that answers with a table, whose flag is its own */
    private static StubCursor table(String flag) {
        return new StubCursor(5) {
            @Override
            public QueryResultBase getNextResults(int numResults) {
                int rows = super.getNextResults(numResults).getSize();
                com.yangdb.fuse.model.results.TableQueryResult table = new com.yangdb.fuse.model.results.TableQueryResult(
                        java.util.Collections.singletonList("n"),
                        java.util.Collections.singletonList(java.util.Collections.singletonList((Object) rows)));
                table.setTruncated(new com.yangdb.fuse.model.budget.BudgetBreach(flag, 1, null));
                return table;
            }
        };
    }

    private static QueryResource aggregate() {
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Person", "A")).build();
        query.setAggregation(new com.yangdb.fuse.model.asgQuery.AsgAggregation());
        return query(query);
    }

    @Test
    public void testAnAggregateIsCutShortUnlessItsRequestAsksToFail() {
        // F18: the engine's own onBreach is fail; for an aggregate the default is a partial answer that says so
        TraversalBudget engine = new TraversalBudget(3L, null, null, null, TraversalBudget.OnBreach.fail);
        StubCursor stub = table("own");
        QueryResultBase page = driver(engine).nextResults(aggregate(), cursor(stub, null), 10);
        assertEquals("[[3]]", ((com.yangdb.fuse.model.results.TableQueryResult) page).getRows().toString());
        assertEquals("the cursor's flag, which explains the cut, is kept", "own", page.getTruncated().getBudget());
        org.junit.Assert.assertTrue("its searches must be whole", stub.seen.get().isAggregate());

        try {
            driver(engine).nextResults(aggregate(), cursor(table("own"), new TraversalBudget(null, null, null, null,
                    TraversalBudget.OnBreach.fail)), 10);
            fail("expected the budget to be exceeded");
        } catch (BudgetExceededException e) {
            assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
        }
    }

    @Test
    public void testRowsOfACursorThatDoesNotAggregateAreRefused() {
        try {
            driver(new TraversalBudget()).nextResults(aggregate(), cursor(new StubCursor(1), null), 10);
            fail("rows are not the answer of an aggregate");
        } catch (com.yangdb.fuse.model.resourceInfo.FuseError.FuseErrorException e) {
            org.junit.Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("does not compute an aggregate"));
        }
    }

    @Test
    public void testOtherQueriesKeepTheEnginesOnBreach() {
        StubCursor stub = new StubCursor(1);
        driver(new TraversalBudget(3L, null, null, null, TraversalBudget.OnBreach.fail)).nextResults(HOP, cursor(stub, null), 10);
        assertEquals(TraversalBudget.OnBreach.fail, stub.seen.get().getBudget().getOnBreach());
        assertFalse(stub.seen.get().isAggregate());
    }

    @Test
    public void testSettingsReadEveryKey() {
        TraversalBudget caps = TraversalBudgetSettings.fromConfig(ConfigFactory.parseString(
                "fuse.traversal.budget.maxNodes=1000\nfuse.traversal.budget.maxFrontier=100\n"
                        + "fuse.traversal.budget.maxEdgesPerNode=50\nfuse.traversal.budget.timeoutMs=60000\n"
                        + "fuse.traversal.budget.maxPaths=500\n"
                        + "fuse.traversal.budget.onBreach=truncate")).getCaps();
        assertEquals(new TraversalBudget(1000L, 100L, 50L, 60000L, truncate).withMaxPaths(500L), caps);
    }

    @Test
    public void testSettingsDefaultMaxPathsIsOneHundredThousand() {
        assertEquals(new TraversalBudget().withMaxPaths(100_000L),
                TraversalBudgetSettings.fromConfig(ConfigFactory.empty()).getCaps());
    }

    @Test
    public void testRequestBudgetLowersTheMaxPathsCapNeverRaisesIt() {
        TraversalBudgetSettings defaults = TraversalBudgetSettings.fromConfig(ConfigFactory.empty());
        StubCursor lowered = new StubCursor(1);
        new StandardPageDriver(null, null, null, defaults, null)
                .nextResults(HOP, cursor(lowered, new TraversalBudget().withMaxPaths(2L)), 10);
        assertEquals(Long.valueOf(2), lowered.seen.get().getBudget().getMaxPaths());
        StubCursor raised = new StubCursor(1);
        new StandardPageDriver(null, null, null, defaults, null)
                .nextResults(HOP, cursor(raised, new TraversalBudget().withMaxPaths(1_000_000L)), 10);
        assertEquals(Long.valueOf(100_000), raised.seen.get().getBudget().getMaxPaths());
    }

    /** F51.3: a profiled page says how old the ontology's materialized entities are; another page doesn't ask */
    @Test
    public void testAProfiledPageReportsItsMaterializedEntities() {
        com.yangdb.fuse.dispatcher.resource.store.ResourceStore store = org.mockito.Mockito.mock(com.yangdb.fuse.dispatcher.resource.store.ResourceStore.class);
        org.mockito.Mockito.when(store.getQueryResource("q")).thenReturn(java.util.Optional.of(SCAN));
        org.mockito.Mockito.when(store.getPageResource("q", "1", "1")).thenReturn(java.util.Optional.empty());
        List<String> asked = new ArrayList<>();
        StandardPageDriver driver = new StandardPageDriver(store, null, null, new TraversalBudgetSettings(null), null);
        driver.setMaterializedEntities(new MaterializedEntities(null, null, null, true) {
            @Override
            public List<MaterializedStatus> read(String ontology) {
                asked.add(ontology);
                return java.util.Collections.singletonList(new MaterializedStatus("Shift", "shifts", "finished", "2025-01-01T00:00:00Z", null));
            }
        });
        driver.getData("q", "1", "1");
        assertTrue(asked.isEmpty());
        ProfileScope scope = ProfileScope.open(ProfileScope.PAGE);
        try {
            driver.getData("q", "1", "1");
        } finally {
            scope.close();
        }
        assertEquals(java.util.Collections.singletonList("Dragons"), asked);
        assertEquals("2025-01-01T00:00:00Z", scope.toProfile().getMaterialized().get(0).getLastRun());
    }

    @Test
    public void testSettingsUnsetOrZeroMeanNoCap() {
        assertFalse(TraversalBudgetSettings.fromConfig(ConfigFactory.parseString(
                "fuse.traversal.budget.maxPaths=0")).getCaps().isLimited());
        assertFalse(TraversalBudgetSettings.fromConfig(ConfigFactory.parseString(
                "fuse.traversal.budget.maxNodes=0\nfuse.traversal.budget.maxPaths=0")).getCaps().isLimited());
        assertFalse(TraversalBudgetSettings.none().getCaps().isLimited());
    }

    @Test
    public void testAPlainScanCountsItsNodesPerPage() {
        // Q68: 10 pages of 2 nodes under maxNodes 3; a hop's nodes add up (testCountsAddUpOverTheCursorsPages)
        CursorResource resource = cursor(new StubCursor(2), new TraversalBudget(3L, null, null, null, null));
        for (int i = 0; i < 10; i++) {
            assertEquals(2, driver(null).nextResults(SCAN, resource, 10).getSize());
        }
        try {
            driver(null).nextResults(SCAN, cursor(new StubCursor(4), new TraversalBudget(3L, null, null, null, null)), 10);
            fail("one page over the budget is still refused");
        } catch (BudgetExceededException e) {
            assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
        }
    }

    @Test
    public void testAGraphCursorOfAPlainScanStillAddsUpItsNodes() {
        // each of its pages is the whole graph read so far
        CreateCursorRequest request = new CreateGraphCursorRequest();
        request.setBudget(new TraversalBudget(3L, null, null, null, null));
        CursorResource resource = new CursorResource("1", new StubCursor(2), null, request);
        driver(null).nextResults(SCAN, resource, 10);
        try {
            driver(null).nextResults(SCAN, resource, 10);
            fail("expected the budget to be exceeded on the second page");
        } catch (BudgetExceededException e) {
            assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
        }
    }

    @Test
    public void testOnlyOneTypedNodeWithoutARelationshipIsAPlainScan() {
        assertTrue(StandardPageDriver.isPlainScan(SCAN.getAsgQuery()));
        assertFalse(StandardPageDriver.isPlainScan(HOP.getAsgQuery()));
        assertFalse("every type", StandardPageDriver.isPlainScan(
                AsgQuery.Builder.start("q", "Dragons").next(unTyped(1, "A")).build()));
        assertTrue("a type and its subtypes (F47)", StandardPageDriver.isPlainScan(
                AsgQuery.Builder.start("q", "Dragons").next(unTyped(1, "A", Arrays.asList("Dragon", "Horse"))).build()));
        assertFalse("two branches", StandardPageDriver.isPlainScan(AsgQuery.Builder.start("q", "Dragons")
                .next(quant1(1, QuantType.some)).in(typed(2, "Person", "A"), typed(3, "Dragon", "B")).build()));
    }

    @Test
    public void testALoweredLimitFlagsOnlyTheLastPageOfAFailingCursor() {
        // Q73: a flag, not a refusal, though onBreach is fail and no budget is set. The Python client stops at the first
        // page flagged truncated, so a full page, which more rows may follow, is not flagged
        StubCursor stub = new StubCursor(2) {
            @Override
            public QueryResultBase getNextResults(int numResults) {
                BudgetScope.current().flag(BudgetBreach.LIMIT_CAP, 2, "A");
                return super.getNextResults(numResults);
            }
        };
        CursorResource resource = cursor(stub, null);
        assertNull(driver(null).nextResults(SCAN, resource, 2).getTruncated());
        QueryResultBase page = driver(null).nextResults(SCAN, resource, 10);
        assertEquals(2, page.getSize());
        assertEquals(BudgetBreach.LIMIT_CAP, page.getTruncated().getBudget());
    }

    /** the budget each page is flagged with, when the engine lowered the query's limit before the first page */
    private static List<String> flagsOfALoweredLimit(Cursor<?> cursor, int... pageSizes) {
        CursorResource resource = new CursorResource("1", cursor, null, new CreateGraphCursorRequest());
        resource.setBudgetScope(new BudgetScope(new TraversalBudget(), false));
        resource.getBudgetScope().flag(BudgetBreach.LIMIT_CAP, 5, "A");
        List<String> flags = new ArrayList<>();
        for (int pageSize : pageSizes) {
            QueryResultBase page = driver(null).nextResults(HOP, resource, pageSize);
            assertEquals("a graph page is one row", 1, page.getSize());
            flags.add(page.getTruncated() == null ? null : page.getTruncated().getBudget());
        }
        return flags;
    }

    private static AssignmentsQueryResult rows(int count) {
        AssignmentsQueryResult.Builder page = AssignmentsQueryResult.Builder.instance();
        IntStream.range(0, count).forEach(row -> page.withAssignment(Assignment.Builder.instance().build()));
        return page.build();
    }

    @Test
    public void testALoweredLimitFlagsOnlyTheLastPageOfAGraphCursor() {
        // Q97: every page is one row, so shorter than asked for: the rows read for it tell the last one
        Cursor<?> graph = new GraphTraversalCursor(GraphTraversalCursorTest.inner(rows(2), rows(2), rows(1)));
        assertEquals(Arrays.asList(null, null, BudgetBreach.LIMIT_CAP), flagsOfALoweredLimit(graph, 2, 2, 2));
    }

    @Test
    public void testALoweredLimitFlagsTheRepeatedGraphAfterAFullLastPage() {
        // Q104: the rows ended with a full page, so the page that repeats the graph is the first to know the end
        Cursor<?> graph = new GraphTraversalCursor(GraphTraversalCursorTest.inner(rows(2), rows(2), rows(0)));
        assertEquals(Arrays.asList(null, null, BudgetBreach.LIMIT_CAP), flagsOfALoweredLimit(graph, 2, 2, 2));
    }

    @Test
    public void testALoweredLimitFlagsOnlyTheLastPageOfAGraphHierarchyCursor() {
        // Q97, Q96b: as above, for a client that repeats one page size
        Cursor<?> hierarchy = NewGraphHierarchyTraversalCursorTest.cursor(5);
        assertEquals(Arrays.asList(null, null, BudgetBreach.LIMIT_CAP), flagsOfALoweredLimit(hierarchy, 2, 2, 2));
    }

    @Test
    public void testALoweredLimitFlagsThePageWithoutRowsAfterAFullGraphHierarchyPage() {
        CursorResource resource = new CursorResource("1", NewGraphHierarchyTraversalCursorTest.cursor(2), null, new CreateGraphCursorRequest());
        resource.setBudgetScope(new BudgetScope(new TraversalBudget(), false));
        resource.getBudgetScope().flag(BudgetBreach.LIMIT_CAP, 2, "A");
        assertNull(driver(null).nextResults(HOP, resource, 2).getTruncated());
        QueryResultBase end = driver(null).nextResults(HOP, resource, 2);
        assertEquals(0, end.getSize());
        assertEquals(BudgetBreach.LIMIT_CAP, end.getTruncated().getBudget());
    }

    /** a graph hierarchy cursor over a plain scan of {@code horses} rows, which reads them under the budget */
    private static CursorResource hierarchy(int horses, CreateCursorRequest request, TraversalBudget budget) {
        request.setBudget(budget);
        return new CursorResource("1", NewGraphHierarchyTraversalCursorTest.cursor(horses), null, request);
    }

    private static CursorResource hierarchy(int horses, long maxNodes, TraversalBudget.OnBreach onBreach) {
        return hierarchy(horses, new CreateGraphHierarchyCursorRequest(), new TraversalBudget(maxNodes, null, null, null, onBreach));
    }

    /** the ids in each page, up to the page without rows a client stops at; no page may be flagged */
    @SuppressWarnings("unchecked")
    private static List<List<String>> pagesOf(CursorResource resource, int pageSize) {
        List<List<String>> pages = new ArrayList<>();
        while (true) {
            AssignmentsQueryResult<Entity, Relationship> page =
                    (AssignmentsQueryResult<Entity, Relationship>) driver(null).nextResults(SCAN, resource, pageSize);
            assertNull(page.getTruncated());
            if (page.getSize() == 0) {
                return pages;
            }
            pages.add(page.getAssignments().get(0).getEntities().stream().map(Entity::geteID).sorted().collect(Collectors.toList()));
        }
    }

    private static void assertRefused(QueryResource query, CursorResource resource, int pageSize) {
        try {
            driver(null).nextResults(query, resource, pageSize);
            fail("expected the budget to be exceeded");
        } catch (BudgetExceededException e) {
            assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
        }
    }

    @Test
    public void testAGraphHierarchyCursorOfAPlainScanCountsItsNodesPerPage() {
        // Q106: 7 rows under maxNodes 3; its page is the graph of its own matches, not the whole graph so far
        List<List<String>> pages = Arrays.asList(Arrays.asList("h0", "h1", "h2"), Arrays.asList("h3", "h4", "h5"),
                Collections.singletonList("h6"));
        for (CreateCursorRequest request : Arrays.asList(new CreateGraphHierarchyCursorRequest(), new LogicalGraphCursorRequest())) {
            assertEquals(request.getCursorType(), pages,
                    pagesOf(hierarchy(7, request, new TraversalBudget(3L, null, null, null, null)), 3));
        }
    }

    @Test
    public void testAGraphHierarchyCursorOfAPlainScanReadsTheSameRowsPagedOrNot() {
        List<String> all = Arrays.asList("h0", "h1", "h2", "h3", "h4", "h5", "h6");
        assertEquals("one page, maxNodes is exactly its rows", Collections.singletonList(all), pagesOf(hierarchy(7, 7, null), 10));
        assertEquals("maxNodes above all rows", all, pagesOf(hierarchy(7, 100, null), 2).stream().flatMap(List::stream).collect(Collectors.toList()));
        assertEquals("maxNodes below all rows", all, pagesOf(hierarchy(7, 2, null), 2).stream().flatMap(List::stream).collect(Collectors.toList()));
    }

    @Test
    public void testAGraphHierarchyPageOverMaxNodesIsRefusedAndStaysRefused() {
        CursorResource resource = hierarchy(7, 3, null);
        assertEquals("pages under the budget first", 1, driver(null).nextResults(SCAN, resource, 2).getSize());
        assertRefused(SCAN, resource, 10);
        assertRefused(SCAN, resource, 2); // the row that passed the budget was read: going on would skip it
    }

    @Test
    public void testATruncatedGraphHierarchyPageIsFlaggedAndEndsTheCursor() {
        CursorResource resource = hierarchy(7, 3, truncate);
        assertNull(driver(null).nextResults(SCAN, resource, 2).getTruncated());
        QueryResultBase cut = driver(null).nextResults(SCAN, resource, 10);
        assertEquals(3, ((AssignmentsQueryResult<?, ?>) cut).getAssignments().get(0).getEntities().size());
        assertEquals(TraversalBudget.MAX_NODES, cut.getTruncated().getBudget());
        QueryResultBase after = driver(null).nextResults(SCAN, resource, 10);
        assertEquals(0, after.getSize());
        assertEquals(TraversalBudget.MAX_NODES, after.getTruncated().getBudget());
    }

    @Test
    public void testAGraphHierarchyCursorOfAHopStillAddsUpItsNodes() {
        CursorResource resource = hierarchy(7, 3, null);
        driver(null).nextResults(HOP, resource, 2);
        assertRefused(HOP, resource, 2);
    }
}
