package com.yangdb.fuse.unipop.controller.discrete;

import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.FuseGraphTraversalSource;
import com.yangdb.fuse.unipop.promise.Constraint;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.T;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;

import static com.yangdb.fuse.model.GlobalConstants.HasKeys.CONSTRAINT;
import static com.yangdb.fuse.model.budget.TraversalBudget.OnBreach.truncate;
import static org.junit.Assert.*;

/**
 * F26: traversal budgets counted where a hop reads from OpenSearch (DiscreteElementVertexController for the starting
 * nodes, DiscreteVertexController for a hop's relationships), on DiscreteTraversalTest's data: 10 dragons with 3
 * coins each.
 */
public class DiscreteTraversalBudgetTest {
    private FuseGraphTraversalSource g;

    @BeforeClass
    public static void setup() throws Exception {
        DiscreteTraversalTest.setup();
    }

    @Before
    public void before() {
        g = (FuseGraphTraversalSource) DiscreteTraversalTest.graph.traversal();
    }

    private List<Edge> dragonsCoins() {
        return g.V().has(CONSTRAINT, Constraint.by(__.has(T.label, "Dragon"))).outE("hasCoin").toList();
    }

    private BudgetBreach failure(BudgetScope scope) {
        try {
            scope.run(this::dragonsCoins);
        } catch (BudgetExceededException e) {
            return e.getBreach();
        }
        fail("expected the budget to be exceeded");
        return null;
    }

    @Test
    public void testHopWithoutBudgetReadsEveryRelationship() {
        assertNull(BudgetScope.current());
        assertEquals(30, dragonsCoins().size());
    }

    @Test
    public void testHopWithinBudgetReadsEveryRelationship() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(40L, 10L, 3L, 60000L, null));
        assertEquals(30, scope.run(this::dragonsCoins).size());
        assertNull(scope.getBreach());
    }

    @Test
    public void testEdgesPerNodeOverLimitFails() {
        BudgetBreach breach = failure(new BudgetScope(new TraversalBudget(null, null, 2L, null, null)));
        assertEquals(TraversalBudget.MAX_EDGES_PER_NODE, breach.getBudget());
        assertEquals(2, breach.getLimit());
    }

    @Test
    public void testFrontierOverLimitFails() {
        BudgetBreach breach = failure(new BudgetScope(new TraversalBudget(null, 9L, null, null, null)));
        assertEquals(TraversalBudget.MAX_FRONTIER, breach.getBudget());
    }

    @Test
    public void testStartNodesOverLimitFails() {
        BudgetBreach breach = failure(new BudgetScope(new TraversalBudget(9L, null, null, null, null)));
        assertEquals(TraversalBudget.MAX_NODES, breach.getBudget());
    }

    @Test
    public void testNodesOverLimitTruncatesAndFlags() {
        // 10 dragons, then 5 coins: the 6th relationship would pass the limit
        BudgetScope scope = new BudgetScope(new TraversalBudget(15L, null, null, null, truncate));
        assertEquals(5, scope.run(this::dragonsCoins).size());
        assertEquals(TraversalBudget.MAX_NODES, scope.getBreach().getBudget());
        assertEquals(15, scope.getBreach().getLimit());
    }

    @Test
    public void testEdgesPerNodeOverLimitTruncates() {
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, null, 2L, null, truncate));
        List<Edge> edges = scope.run(this::dragonsCoins);
        assertTrue(String.valueOf(edges.size()), edges.size() >= 2 && edges.size() < 30);
        assertEquals(TraversalBudget.MAX_EDGES_PER_NODE, scope.getBreach().getBudget());
    }
}
