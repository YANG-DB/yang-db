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

import com.fasterxml.jackson.databind.JsonNode;
import com.yangdb.fuse.model.query.properties.constraint.KnnValue;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalQueryTranslator;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.junit.Assert;
import org.junit.Test;
import org.opensearch.index.query.QueryBuilders;
import org.unipop.process.predicate.Text;

import java.util.Arrays;

import static com.yangdb.fuse.unipop.controller.search.QueryDslAssert.assertDsl;

/**
 * ROADMAP F16: a knn condition is an OpenSearch k-NN query; in the scoring start search the conditions AND-ed with it
 * become its filter, so OpenSearch returns the k nearest among the matching documents; full-text conditions included
 * (KNOWN_ISSUES Q52).
 */
public class KnnQueryTest {
    private static final Object KNN = KnnValue.of(Arrays.asList(0.5f, -1f, 2f), 3);

    private String query(Traversal constraint, boolean scoring) {
        QueryBuilder queryBuilder = new QueryBuilder().query();
        new TraversalQueryTranslator(queryBuilder, new AggregationBuilder().seekRoot(), false, scoring).visit(constraint);
        return queryBuilder.getQuery().toString();
    }

    @Test
    public void testKnnAloneIsTheKnnQueryFilteredByTheType() {
        String actual = query(__.start().and(__.start().has("type", "Doc"), __.start().has("embedding", Text.knn(KNN))), true);
        assertDsl("{knn: {embedding: {vector: [0.5, -1.0, 2.0], k: 3, filter: {bool: {filter: ["
                + "{bool: {must: [{term: {type: {value: 'Doc'}}}]}}]}}}}}", actual);
    }

    @Test
    public void testOtherConditionsOfTheNodeJoinTheKnnFilter() {
        String actual = query(__.start().and(__.start().has("type", "Doc"),
                __.start().and(__.start().has("embedding", Text.knn(KNN)), __.start().has("lang", "en"),
                        __.start().not(__.start().has("status", "draft")))), true);
        Assert.assertTrue(actual, QueryDslAssert.parse(actual).has("knn"));
        Assert.assertTrue(actual, actual.contains("\"lang\"") && actual.contains("\"draft\"") && actual.contains("\"Doc\""));
        // the whole query is the knn query: every condition is inside its filter, none is applied after it
        Assert.assertEquals(actual, 1, QueryDslAssert.parse(actual).size());
        Assert.assertTrue(actual, QueryDslAssert.parse(actual).get("knn").get("embedding").get("filter").toString().contains("draft"));
    }

    @Test
    public void testWithoutScoringKnnIsAFilterClause() {
        String actual = query(__.start().and(__.start().has("type", "Doc"), __.start().has("embedding", Text.knn(KNN))), false);
        // filter context: the k nearest of each shard, then the other conditions (the engine only does this off the
        // start search, e.g. for the planner's counts)
        assertDsl("{bool: {filter: [{bool: {must: [{term: {type: {value: 'Doc'}}}, "
                + "{knn: {embedding: {vector: [0.5, -1.0, 2.0], k: 3}}}]}}]}}", actual);
    }

    /** KNOWN_ISSUES Q52: the knn query's filter of a node with a knn and a text condition on {@code title} */
    private JsonNode knnFilterWithText(P<?> text) {
        String actual = query(__.start().and(__.start().has("type", "Doc"),
                __.start().and(__.start().has("embedding", Text.knn(KNN)), __.start().has("title", text))), true);
        JsonNode dsl = QueryDslAssert.parse(actual);
        // the whole query is the knn query: the text condition chooses the documents the k nearest come from, it is
        // not applied to the k nearest afterwards (which returned fewer than k)
        Assert.assertEquals(actual, 1, dsl.size());
        Assert.assertTrue(actual, dsl.has("knn"));
        return dsl.get("knn").get("embedding").get("filter");
    }

    @Test
    public void testKnnWithAMatchIsTheKNearestAmongTheMatches() {
        String actual = query(__.start().and(__.start().has("type", "Doc"),
                __.start().and(__.start().has("embedding", Text.knn(KNN)), __.start().has("title", Text.match("graph")))), true);
        assertDsl("{knn: {embedding: {vector: [0.5, -1.0, 2.0], k: 3, filter: {bool: {filter: ["
                + "{bool: {filter: [{match: {title: {query: 'graph'}}}]}}, "
                + "{bool: {must: [{term: {type: {value: 'Doc'}}}]}}]}}}}}", actual);
    }

    @Test
    public void testKnnWithSeveralMatchValuesFoldsTheirShouldIntoTheFilter() {
        String filter = knnFilterWithText(Text.match(Arrays.asList("graph", "vector"))).toString();
        Assert.assertTrue(filter, filter.contains("\"should\"") && filter.contains("\"graph\"") && filter.contains("\"vector\""));
    }

    @Test
    public void testKnnWithAMatchPhraseIsTheKNearestAmongThePhraseMatches() {
        String filter = knnFilterWithText(Text.matchPhrase("graph database")).toString();
        Assert.assertTrue(filter, filter.contains("\"match_phrase\"") && filter.contains("graph database"));
    }

    @Test
    public void testKnnWithAQueryStringOrFuzzyIsTheKNearestAmongTheirMatches() {
        Assert.assertTrue(knnFilterWithText(Text.queryString("graph*")).toString().contains("\"query_string\""));
        Assert.assertTrue(knnFilterWithText(Text.fuzzy("graf")).toString().contains("\"fuzzy\""));
    }

    @Test
    public void testKnnWithNonScoringTextConditionsStillFoldsThem() {
        // STARTS WITH (prefix), LIKE (wildcard) and a negated match were already in the filter context: unchanged
        Assert.assertTrue(knnFilterWithText(Text.prefix("gr")).toString().contains("\"prefix\""));
        Assert.assertTrue(knnFilterWithText(Text.like("gr*")).toString().contains("\"wildcard\""));
        Assert.assertTrue(knnFilterWithText(Text.unmatch("draft")).toString().contains("\"must_not\""));
    }

    @Test
    public void testKnnWithAMatchAndANonTextConditionFoldsBoth() {
        String actual = query(__.start().and(__.start().has("type", "Doc"),
                __.start().and(__.start().has("embedding", Text.knn(KNN)), __.start().has("year", 2020),
                        __.start().has("title", Text.match("graph")))), true);
        JsonNode dsl = QueryDslAssert.parse(actual);
        Assert.assertEquals(actual, 1, dsl.size());
        String filter = dsl.get("knn").get("embedding").get("filter").toString();
        Assert.assertTrue(actual, filter.contains("\"match\"") && filter.contains("\"year\"") && filter.contains("\"Doc\""));
    }

    @Test
    public void testFoldLeavesAShouldTwoKnnsOrNoKnnAlone() {
        KnnQueryBuilder knn = new KnnQueryBuilder("embedding", new float[]{1f}, 2);
        org.opensearch.index.query.BoolQueryBuilder withShould = QueryBuilders.boolQuery().must(knn).should(QueryBuilders.termQuery("a", "b"));
        Assert.assertSame(withShould, KnnQueryBuilder.fold(withShould));
        org.opensearch.index.query.BoolQueryBuilder twoKnns = QueryBuilders.boolQuery().must(knn)
                .must(new KnnQueryBuilder("other", new float[]{2f}, 2));
        Assert.assertSame(twoKnns, KnnQueryBuilder.fold(twoKnns));
        org.opensearch.index.query.BoolQueryBuilder noKnn = QueryBuilders.boolQuery().must(QueryBuilders.matchQuery("a", "b"));
        Assert.assertSame(noKnn, KnnQueryBuilder.fold(noKnn));
        Assert.assertSame(knn, KnnQueryBuilder.fold(knn));
        Assert.assertSame(knn, KnnQueryBuilder.fold(QueryBuilders.boolQuery().must(knn)));
    }

    @Test
    public void testFoldMovesTheOtherMustsIntoTheKnnFilter() {
        KnnQueryBuilder knn = new KnnQueryBuilder("embedding", new float[]{1f}, 2);
        org.opensearch.index.query.QueryBuilder actual = KnnQueryBuilder.fold(QueryBuilders.boolQuery()
                .must(QueryBuilders.matchQuery("title", "graph")).must(knn).mustNot(QueryBuilders.termQuery("a", "b")));
        Assert.assertTrue(actual.toString(), actual instanceof KnnQueryBuilder);
        assertDsl("{knn: {embedding: {vector: [1.0], k: 2, filter: {bool: {filter: [{match: {title: {query: 'graph'}}}], "
                + "must_not: [{term: {a: {value: 'b'}}}]}}}}}", actual.toString());
    }

    @Test
    public void testKnnValueChecksItsVectorAndK() {
        Assert.assertEquals(3, KnnValue.k(KNN));
        Assert.assertArrayEquals(new float[]{0.5f, -1f, 2f}, KnnValue.vector(KNN), 0f);
        for (Runnable bad : new Runnable[]{() -> KnnValue.of(Arrays.asList(), 3), () -> KnnValue.of(Arrays.asList(1f), 0),
                () -> KnnValue.of(Arrays.asList(1f), KnnValue.MAX_K + 1), () -> KnnValue.vector("x"),
                () -> KnnValue.vector(java.util.Collections.singletonMap("vector", Arrays.asList("a"))),
                () -> KnnValue.k(java.util.Collections.singletonMap("k", "ten"))}) {
            try {
                bad.run();
                Assert.fail("expected a refusal");
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test
    public void testKnnIsNotEvaluatedInMemoryNorNegated() {
        try {
            Text.TextPredicate.KNN.test("a", KNN);
            Assert.fail();
        } catch (UnsupportedOperationException expected) {
            // ok
        }
        try {
            Text.TextPredicate.KNN.negate();
            Assert.fail();
        } catch (UnsupportedOperationException expected) {
            // ok
        }
    }
}
