package com.yangdb.fuse.model.budget;

/*-
 * #%L
 * fuse-model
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

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static com.yangdb.fuse.model.budget.TraversalBudget.OnBreach.truncate;
import static org.junit.Assert.*;

public class BudgetScopeTest {
    private static List<String> drain(Iterator<String> iterator) {
        List<String> all = new ArrayList<>();
        iterator.forEachRemaining(all::add);
        return all;
    }

    /** edges named "<from>-><to>": the node they leave is the part before the arrow */
    private static Iterator<String> edges(BudgetScope scope, String hop, String... edges) {
        return scope.edges(hop, Arrays.asList(edges).iterator(), edge -> edge.substring(0, edge.indexOf("->")));
    }

    private static BudgetExceededException failure(Runnable run) {
        try {
            run.run();
        } catch (BudgetExceededException e) {
            return e;
        }
        fail("expected the budget to be exceeded");
        return null;
    }

    @Test
    public void testCurrentIsBoundOnlyWhileAPageCallRuns() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(1L, null, null, null, null));
        assertNull(BudgetScope.current());
        assertSame(scope, scope.run(BudgetScope::current));
        assertNull(BudgetScope.current());
    }

    @Test
    public void testWithinBudgetEverythingPasses() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(10L, 10L, 2L, 1000L, null));
        assertTrue(scope.enter("B", 2));
        assertEquals(Arrays.asList("a->x", "a->y", "b->z"), drain(edges(scope, "B", "a->x", "a->y", "b->z")));
        assertNull(scope.getBreach());
    }

    @Test
    public void testEdgesPerNodeFailsNamingBudgetAndHop() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, 2L, null, null));
        BudgetExceededException e = failure(() -> drain(edges(scope, "B", "a->x", "b->x", "a->y", "a->z")));
        assertEquals(TraversalBudget.MAX_EDGES_PER_NODE, e.getBreach().getBudget());
        assertEquals(2, e.getBreach().getLimit());
        assertEquals("B", e.getBreach().getHop());
        assertTrue(e.getMessage(), e.getMessage().contains("maxEdgesPerNode=2 at hop 'B'"));
    }

    @Test
    public void testEdgesPerNodeCountsEachHopSeparately() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, 1L, null, null));
        assertEquals(1, drain(edges(scope, "B", "a->x")).size());
        assertEquals(1, drain(edges(scope, "D", "a->y")).size());
    }

    @Test
    public void testFrontierAddsUpOverAHopsCalls() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, 5L, null, null, null));
        assertTrue(scope.enter("B", 3));
        assertTrue(scope.enter("D", 5));
        BudgetExceededException e = failure(() -> scope.enter("B", 3));
        assertEquals(TraversalBudget.MAX_FRONTIER, e.getBreach().getBudget());
        assertEquals("B", e.getBreach().getHop());
    }

    @Test
    public void testPathsCountPerLevelAndFailNamingMaxPaths() {
        BudgetScope scope = new BudgetScope(new TraversalBudget().withMaxPaths(2L));
        assertTrue(scope.path("B", 1));
        assertTrue(scope.path("B", 1));
        // another level, and another hop, count on their own
        assertTrue(scope.path("B", 2));
        assertTrue(scope.path("D", 1));
        BudgetExceededException e = failure(() -> scope.path("B", 1));
        assertEquals(TraversalBudget.MAX_PATHS, e.getBreach().getBudget());
        assertEquals("B", e.getBreach().getHop());
        assertTrue(e.getMessage(), e.getMessage().contains("maxPaths=2 at hop 'B'"));
        assertTrue(e.getMessage(), e.getMessage().contains("fuse.traversal.budget.maxPaths"));
    }

    @Test
    public void testPathsTruncateStopsEveryHop() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, null, truncate).withMaxPaths(1L));
        assertTrue(scope.path("B", 1));
        assertFalse(scope.path("B", 1));
        assertEquals(TraversalBudget.MAX_PATHS, scope.getBreach().getBudget());
        assertFalse(scope.path("B", 2));
        assertFalse(scope.enter("D", 1));
    }

    @Test
    public void testNodesCountStartNodesAndEdgeEnds() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, null, null));
        assertEquals(2, drain(scope.nodes("A", Arrays.asList("a", "b").iterator())).size());
        BudgetExceededException e = failure(() -> drain(edges(scope, "B", "a->x", "b->y")));
        assertEquals(TraversalBudget.MAX_NODES, e.getBreach().getBudget());
    }

    @Test
    public void testTruncateStopsTheTraversalAndKeepsWhatItFound() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, null, truncate));
        assertEquals(Arrays.asList("a->x", "a->y", "b->z"), drain(edges(scope, "B", "a->x", "a->y", "b->z", "b->w")));
        BudgetBreach breach = scope.getBreach();
        assertEquals(TraversalBudget.MAX_NODES, breach.getBudget());
        assertEquals("B", breach.getHop());
        // every later hop, and the next page, finds nothing more
        assertFalse(scope.enter("D", 1));
        assertTrue(drain(edges(scope, "D", "x->q")).isEmpty());
        assertTrue(drain(scope.nodes("A", Arrays.asList("c").iterator())).isEmpty());
        assertSame(breach, scope.getBreach());
    }

    @Test
    public void testTimeoutFailsOnTheHopRunningWhenItPasses() {
        AtomicLong now = new AtomicLong(0);
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, 100L, null), now::get);
        BudgetExceededException e = failure(() -> scope.run(() -> {
            assertTrue(scope.enter("B", 1));
            now.set(101_000_000L);
            return drain(edges(scope, "D", "a->x"));
        }));
        assertEquals(TraversalBudget.TIMEOUT_MS, e.getBreach().getBudget());
        assertEquals("D", e.getBreach().getHop());
    }

    @Test
    public void testTimeoutAppliesToEachPageCall() {
        AtomicLong now = new AtomicLong(0);
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, 100L, null), now::get);
        assertTrue(scope.run(() -> scope.enter("B", 1)));
        now.set(500_000_000L);
        // a new page call starts its own clock
        assertTrue(scope.run(() -> scope.enter("B", 1)));
    }

    @Test
    public void testTimeoutTruncates() {
        AtomicLong now = new AtomicLong(0);
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, null, 100L, truncate), now::get);
        List<String> found = scope.run(() -> {
            Iterator<String> hop = edges(scope, "B", "a->x", "a->y");
            List<String> got = new ArrayList<>();
            got.add(hop.next());
            now.set(200_000_000L);
            hop.forEachRemaining(got::add);
            return got;
        });
        assertEquals(Arrays.asList("a->x"), found);
        assertEquals(TraversalBudget.TIMEOUT_MS, scope.getBreach().getBudget());
    }

    private static int page(BudgetScope scope, int nodes) {
        return scope.run(() -> drain(scope.nodes("A", java.util.Collections.nCopies(nodes, "a").iterator())).size());
    }

    @Test
    public void testNodesPerPageStartFromZeroOnEveryPage() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, null, null), true);
        for (int i = 0; i < 5; i++) {
            assertEquals(3, page(scope, 3));
        }
        assertEquals("pages read in one call", 6, (int) scope.run(() -> {
            int read = drain(scope.nodes("A", Arrays.asList("a", "b", "c").iterator())).size();
            scope.newPage();
            return read + drain(scope.nodes("A", Arrays.asList("d", "e", "f").iterator())).size();
        }));
        assertEquals(TraversalBudget.MAX_NODES, failure(() -> page(scope, 4)).getBreach().getBudget());
    }

    @Test
    public void testARefusedPageStaysRefusedWhenNodesCountPerPage() {
        // the node that passed the limit was read: a next page would go on after it, a row missing in silence
        BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, null, null), true);
        failure(() -> page(scope, 4));
        assertEquals(TraversalBudget.MAX_NODES, failure(() -> page(scope, 1)).getBreach().getBudget());
    }

    @Test
    public void testNodesOfATraversalAddUpOverItsPages() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, null, null));
        assertEquals(2, page(scope, 2));
        assertEquals(TraversalBudget.MAX_NODES, failure(() -> page(scope, 2)).getBreach().getBudget());
    }

    @Test
    public void testAFlagNeitherStopsNorFailsTheTraversal() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(3L, null, null, null, truncate));
        scope.flag(BudgetBreach.LIMIT_CAP, 2, "A");
        assertEquals(BudgetBreach.LIMIT_CAP, scope.getBreach().getBudget());
        assertTrue(scope.enter("B", 1));
        assertEquals(3, page(scope, 5));
        assertEquals("a budget that stopped it says more", TraversalBudget.MAX_NODES, scope.getBreach().getBudget());
    }
}
