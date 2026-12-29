package com.yangdb.fuse.unipop.controller.search;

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

import org.junit.Test;
import org.mockito.Mockito;
import org.opensearch.action.search.SearchAction;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.bucket.composite.CompositeAggregationBuilder;
import org.opensearch.search.aggregations.bucket.composite.TermsValuesSourceBuilder;
import org.opensearch.search.aggregations.bucket.terms.TermsAggregationBuilder;
import org.opensearch.transport.client.Client;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class SearchBuilderTest {
    private static SearchRequestBuilder build(long size, CompositeAggregationBuilder composite, TermsAggregationBuilder terms) {
        AggregationBuilder aggregations = Mockito.mock(AggregationBuilder.class);
        Mockito.when(aggregations.getAggregations()).thenReturn(Arrays.asList(composite, terms));
        QueryBuilder query = Mockito.mock(QueryBuilder.class);
        Mockito.when(query.getQuery()).thenReturn(QueryBuilders.matchAllQuery());
        Client client = Mockito.mock(Client.class);
        Mockito.when(client.prepareSearch()).thenReturn(new SearchRequestBuilder(client, SearchAction.INSTANCE));
        SearchBuilder builder = new SearchBuilder();
        builder.setQueryBuilder(query);
        builder.setAggregationBuilder(aggregations);
        builder.setSize(size);
        return builder.build(client, true);
    }

    private static CompositeAggregationBuilder composite() {
        return AggregationBuilders.composite("groups", Collections.singletonList(new TermsValuesSourceBuilder("color").field("color")));
    }

    @Test
    public void testTheSizeIsThatOfACompositeAndOfATermsAggregation() {
        CompositeAggregationBuilder composite = composite();
        TermsAggregationBuilder terms = AggregationBuilders.terms("colors").field("color");
        assertEquals(2, build(7, composite, terms).request().source().aggregations().count());
        assertEquals(7, composite.size());
        assertEquals(7, terms.size());
    }

    @Test
    public void testWithoutASizeAnAggregationKeepsItsOwn() {
        CompositeAggregationBuilder composite = composite().size(3);
        build(0, composite, AggregationBuilders.terms("colors").field("color"));
        assertEquals(3, composite.size());
    }
}
