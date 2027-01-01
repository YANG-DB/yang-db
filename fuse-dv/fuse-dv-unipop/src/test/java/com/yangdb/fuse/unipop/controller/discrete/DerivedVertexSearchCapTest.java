package com.yangdb.fuse.unipop.controller.discrete;

/*-
 * #%L
 * fuse-dv-unipop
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

import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.junit.Before;
import org.junit.Test;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.search.aggregations.Aggregations;
import org.opensearch.search.aggregations.bucket.terms.Terms;
import org.opensearch.transport.client.Client;

import java.util.Collections;
import java.util.Optional;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** F18: an entity derived from a field with more values than one search reads (Airport, from a flight's Dest) */
public class DerivedVertexSearchCapTest {
    private Client client;
    private Terms ids;
    private GraphElementSchemaProvider schema;

    @Before
    public void setUp() {
        client = mock(Client.class);
        SearchRequestBuilder search = mock(SearchRequestBuilder.class, RETURNS_SELF);
        when(client.prepareSearch(any())).thenReturn(search);
        SearchResponse response = mock(SearchResponse.class);
        when(search.get()).thenReturn(response);
        ids = mock(Terms.class);
        when(ids.getName()).thenReturn("ids");
        when(response.getAggregations()).thenReturn(new Aggregations(Collections.singletonList(ids)));

        GraphEdgeSchema.End airport = mock(GraphEdgeSchema.End.class);
        when(airport.getLabel()).thenReturn(Optional.of("Airport"));
        when(airport.getIdFields()).thenReturn(Collections.singletonList("Dest"));
        when(airport.getRedundantProperties()).thenReturn(Collections.emptyList());
        GraphEdgeSchema to = mock(GraphEdgeSchema.class);
        when(to.getEndA()).thenReturn(Optional.empty());
        when(to.getEndB()).thenReturn(Optional.of(airport));
        when(to.getIndexPartitions()).thenReturn(Optional.of(new StaticIndexPartitions(Collections.singletonList("flights"))));
        when(to.getConstraint()).thenReturn(new GraphElementConstraint.Impl(__.start()));
        schema = mock(GraphElementSchemaProvider.class);
        when(schema.getEdgeSchemas()).thenReturn(Collections.singletonList(to));
        when(schema.getVertexSchemas(any())).thenReturn(Collections.emptyList());
    }

    private BudgetBreach flagged(BudgetScope scope, long left) {
        when(ids.getSumOfOtherDocCounts()).thenReturn(left);
        scope.run(() -> new DerivedVertexSearch(client, null, schema, Optional.empty()).search(Collections.singleton("Airport"), Optional.empty(), 0));
        return scope.getFlagged();
    }

    @Test
    public void testUnderAnAggregateValuesLeftOutAreFlagged() {
        BudgetBreach flag = flagged(new BudgetScope(new TraversalBudget()).forAggregate(), 3);
        assertEquals(BudgetBreach.DERIVED_VALUES, flag.getBudget());
        assertEquals(DerivedVertexSearch.MAX_VALUES, flag.getLimit());
        assertEquals("Airport", flag.getHop());
        assertNull("every value was read", flagged(new BudgetScope(new TraversalBudget()).forAggregate(), 0));
    }

    @Test
    public void testRowsStayAsTheyWere() {
        assertNull(flagged(new BudgetScope(new TraversalBudget()), 3));
    }
}
