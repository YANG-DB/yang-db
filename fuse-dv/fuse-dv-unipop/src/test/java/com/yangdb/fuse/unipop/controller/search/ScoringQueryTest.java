package com.yangdb.fuse.unipop.controller.search;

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

import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalQueryTranslator;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;
import org.unipop.process.predicate.Text;

/**
 * F34.4: in scoring mode the full-text predicates of an AND are the scoring {@code must} clauses of the bool query,
 * every other condition stays in {@code filter}; without it everything is a filter, as before.
 */
public class ScoringQueryTest {
    private JSONObject query(Traversal constraint, boolean scoring) {
        QueryBuilder queryBuilder = new QueryBuilder().query();
        new TraversalQueryTranslator(queryBuilder, new AggregationBuilder().seekRoot(), false, scoring).visit(constraint);
        return new JSONObject(queryBuilder.getQuery().toString());
    }

    private Traversal constraint() {
        return __.start().and(
                __.start().has("type", "Guild"),
                __.start().and(
                        __.start().has("description", Text.match("tenetur")),
                        __.start().has("name", Text.prefix("B"))));
    }

    @Test
    public void searchPredicatesAreMustOthersAreFilter() {
        JSONObject outer = query(constraint(), true).getJSONObject("bool");
        // the type constraint is a filter
        Assert.assertTrue(outer.toString(), outer.getJSONArray("filter").toString().contains("\"type\""));
        Assert.assertFalse(outer.getJSONArray("filter").toString().contains("tenetur"));
        // the search predicate is a scoring clause, its sibling conditions a filter, next to it
        JSONArray must = outer.getJSONArray("must");
        Assert.assertEquals(outer.toString(), 1, must.length());
        JSONObject inner = must.getJSONObject(0).getJSONObject("bool");
        Assert.assertTrue(inner.toString(), inner.getJSONArray("must").toString().contains("\"match\""));
        Assert.assertTrue(inner.toString(), inner.getJSONArray("must").toString().contains("tenetur"));
        Assert.assertTrue(inner.toString(), inner.getJSONArray("filter").toString().contains("\"prefix\""));
        Assert.assertFalse(inner.getJSONArray("filter").toString().contains("tenetur"));
    }

    @Test
    public void withoutScoringEverythingIsFilter() {
        JSONObject outer = query(constraint(), false).getJSONObject("bool");
        Assert.assertFalse(outer.toString(), outer.has("must"));
        Assert.assertTrue(outer.toString(), outer.getJSONArray("filter").toString().contains("tenetur"));
    }

    @Test
    public void everyFullTextPredicateScores() {
        for (org.apache.tinkerpop.gremlin.process.traversal.P p : new org.apache.tinkerpop.gremlin.process.traversal.P[]{
                Text.match("a b"), Text.matchPhrase("a b"), Text.queryString("a AND b"), Text.fuzzy("a")}) {
            JSONObject outer = query(__.start().and(__.start().has("type", "Guild"), __.start().has("description", p)), true)
                    .getJSONObject("bool");
            Assert.assertTrue(outer.toString(), outer.has("must"));
            Assert.assertFalse(outer.getJSONArray("filter").toString().contains("description"));
        }
    }

    @Test
    public void underNotOrOrTheyStayFilters() {
        JSONObject outer = query(__.start().and(__.start().has("type", "Guild"),
                __.start().or(__.start().has("description", Text.match("a")), __.start().has("name", Text.prefix("B")))), true)
                .getJSONObject("bool");
        Assert.assertFalse(outer.toString(), outer.has("must"));
        JSONObject negated = query(__.start().and(__.start().has("type", "Guild"),
                __.start().not(__.start().has("description", Text.match("a")))), true).getJSONObject("bool");
        Assert.assertFalse(negated.toString(), negated.has("must"));
    }

    @Test
    public void theScoringSearchSortsByScoreThenIdAndIsSizedByTheLimit() {
        org.opensearch.action.search.SearchRequestBuilder request = new org.opensearch.action.search.SearchRequestBuilder(
                org.mockito.Mockito.mock(org.opensearch.transport.client.Client.class),
                org.opensearch.action.search.SearchAction.INSTANCE);
        com.yangdb.fuse.unipop.controller.discrete.DiscreteElementVertexController.applyScoreOrder(request, 5, 1000000000L);
        JSONObject body = new JSONObject(request.toString());
        Assert.assertEquals(5, body.getInt("size"));
        Assert.assertTrue(body.getBoolean("track_scores"));
        Assert.assertEquals("[{\"_score\":{\"order\":\"desc\"}},{\"_index\":{\"order\":\"asc\"}},{\"_id\":{\"order\":\"asc\"}}]",
                body.getJSONArray("sort").toString());
        // no limit: the most one search returns; a larger limit is capped to it
        Assert.assertEquals(10000, sizeOf(-1, 1000000000L));
        Assert.assertEquals(10000, sizeOf(50000, 1000000000L));
        Assert.assertEquals(200, sizeOf(5000, 200));
    }

    private int sizeOf(long limit, long max) {
        org.opensearch.action.search.SearchRequestBuilder request = new org.opensearch.action.search.SearchRequestBuilder(
                org.mockito.Mockito.mock(org.opensearch.transport.client.Client.class),
                org.opensearch.action.search.SearchAction.INSTANCE);
        com.yangdb.fuse.unipop.controller.discrete.DiscreteElementVertexController.applyScoreOrder(request, limit, max);
        return new JSONObject(request.toString()).getInt("size");
    }
}
