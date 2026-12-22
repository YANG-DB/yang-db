package com.yangdb.fuse.unipop.controller.common.logging;

/*-
 * #%L
 * fuse-dv-unipop
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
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

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.unipop.controller.common.BudgetedSearch;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.unipop.query.search.SearchQuery;
import org.unipop.query.search.SearchVertexQuery;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;

import static org.mockito.Mockito.when;

/**
 * Q67: the engine wraps every search controller in a logging wrapper that answered any failure with an empty hop. The
 * frontier ({@code maxFrontier}) is checked before the search is sent, inside that wrapper, so a breach with
 * {@code onBreach: fail} gave HTTP 201 with rows missing and no flag. A budget refusal now goes on to the caller.
 */
public class LoggingSearchBudgetRefusalTest {

    private static final BudgetExceededException REFUSAL =
            new BudgetExceededException(new BudgetBreach("maxFrontier", 1, "a-->b"));

    private static SearchVertexQuery query(int frontier) {
        SearchVertexQuery query = Mockito.mock(SearchVertexQuery.class);
        Vertex[] vertices = new Vertex[frontier];
        for (int i = 0; i < frontier; i++) {
            vertices[i] = Mockito.mock(Vertex.class);
        }
        when(query.getVertices()).thenReturn(Arrays.asList(vertices));
        return query;
    }

    @Test
    public void testVertexSearchPassesABudgetRefusalOn() {
        SearchVertexQuery.SearchVertexController inner = Mockito.mock(SearchVertexQuery.SearchVertexController.class);
        when(inner.search(Mockito.any())).thenThrow(REFUSAL);

        try {
            new LoggingSearchVertexController(inner, new MetricRegistry()).search(query(1));
            Assert.fail("a budget refusal was answered with an empty hop");
        } catch (BudgetExceededException e) {
            Assert.assertSame(REFUSAL, e);
        }
    }

    @Test
    public void testVertexSearchPassesAFrontierBreachCheckedBeforeTheSearchOn() {
        // the real check: BudgetedSearch.edges counts the frontier before it sends the search, inside the wrapper
        BudgetScope scope = new BudgetScope(new TraversalBudget(null, 1L, null, null, TraversalBudget.OnBreach.fail));
        SearchVertexQuery query = query(2);
        SearchVertexQuery.SearchVertexController inner = Mockito.mock(SearchVertexQuery.SearchVertexController.class);
        when(inner.search(Mockito.any())).thenAnswer(call ->
                BudgetedSearch.edges(scope, query, Collections::<Edge>emptyIterator));

        try {
            scope.run(() -> new LoggingSearchVertexController(inner, new MetricRegistry()).search(query));
            Assert.fail("a maxFrontier breach was answered with an empty hop");
        } catch (BudgetExceededException e) {
            Assert.assertEquals("maxFrontier", e.getBreach().getBudget());
        }
    }

    @Test
    public void testVertexSearchKeepsAnsweringAnyOtherFailureWithAnEmptyHop() {
        SearchVertexQuery.SearchVertexController inner = Mockito.mock(SearchVertexQuery.SearchVertexController.class);
        when(inner.search(Mockito.any())).thenThrow(new IllegalStateException("index missing"));

        Iterator<Edge> edges = new LoggingSearchVertexController(inner, new MetricRegistry()).search(query(1));

        Assert.assertFalse(edges.hasNext());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testSearchPassesABudgetRefusalOnAndKeepsAnsweringAnyOtherFailureWithNothing() {
        SearchQuery.SearchController inner = Mockito.mock(SearchQuery.SearchController.class);
        when(inner.search(Mockito.any())).thenThrow(REFUSAL).thenThrow(new IllegalStateException("index missing"));
        LoggingSearchController controller = new LoggingSearchController(inner, new MetricRegistry());

        try {
            controller.search(Mockito.mock(SearchQuery.class));
            Assert.fail("a budget refusal was answered with no elements");
        } catch (BudgetExceededException e) {
            Assert.assertSame(REFUSAL, e);
        }
        Assert.assertFalse(controller.search(Mockito.mock(SearchQuery.class)).hasNext());
    }
}
