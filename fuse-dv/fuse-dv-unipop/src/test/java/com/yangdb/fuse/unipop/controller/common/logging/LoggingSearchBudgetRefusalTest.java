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
import org.opensearch.index.IndexNotFoundException;
import org.unipop.query.search.SearchQuery;
import org.unipop.query.search.SearchVertexQuery;

import java.util.Arrays;
import java.util.Collections;

import static org.mockito.Mockito.when;

/**
 * Q67: the engine wraps every search controller in a logging wrapper that answered any failure with an empty hop. The
 * frontier ({@code maxFrontier}) is checked before the search is sent, inside that wrapper, so a breach with
 * {@code onBreach: fail} gave HTTP 201 with rows missing and no flag. A budget refusal now goes on to the caller, and
 * since Q87 so does every other failure.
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

    /** Q87: any other failure was answered with an empty hop, so a missing index looked like a query without matches */
    @Test
    public void testVertexSearchPassesAnyOtherFailureOn() {
        IndexNotFoundException missing = new IndexNotFoundException("flight");
        SearchVertexQuery.SearchVertexController inner = Mockito.mock(SearchVertexQuery.SearchVertexController.class);
        when(inner.search(Mockito.any())).thenThrow(missing);

        try {
            new LoggingSearchVertexController(inner, new MetricRegistry()).search(query(1));
            Assert.fail("a failed search was answered with an empty hop");
        } catch (IndexNotFoundException e) {
            Assert.assertSame(missing, e);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testSearchPassesABudgetRefusalAndAnyOtherFailureOn() {
        for (RuntimeException failure : new RuntimeException[]{REFUSAL, new IndexNotFoundException("flight"),
                new IllegalStateException("429 too many requests")}) {
            SearchQuery.SearchController inner = Mockito.mock(SearchQuery.SearchController.class);
            when(inner.search(Mockito.any())).thenThrow(failure);
            try {
                new LoggingSearchController(inner, new MetricRegistry()).search(Mockito.mock(SearchQuery.class));
                Assert.fail("a failed search was answered with no elements: " + failure);
            } catch (RuntimeException e) {
                Assert.assertSame(failure, e);
            }
        }
    }

    /** a search that matches nothing is still an answer without elements */
    @Test
    @SuppressWarnings("unchecked")
    public void testASearchWithoutMatchesAnswersNothing() {
        SearchQuery.SearchController inner = Mockito.mock(SearchQuery.SearchController.class);
        when(inner.search(Mockito.any())).thenReturn(Collections.emptyIterator());
        Assert.assertFalse(new LoggingSearchController(inner, new MetricRegistry()).search(Mockito.mock(SearchQuery.class)).hasNext());
    }
}
