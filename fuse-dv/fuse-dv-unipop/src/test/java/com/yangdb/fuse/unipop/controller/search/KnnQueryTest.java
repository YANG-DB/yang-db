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

import com.yangdb.fuse.model.query.properties.constraint.KnnValue;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalQueryTranslator;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.junit.Assert;
import org.junit.Test;
import org.opensearch.index.query.QueryBuilders;
import org.unipop.process.predicate.Text;

import java.util.Arrays;

import static com.yangdb.fuse.unipop.controller.search.QueryDslAssert.assertDsl;

/**
 * ROADMAP F16: a knn condition is an OpenSearch k-NN query; in the scoring start search the conditions AND-ed with it
 * become its filter, so OpenSearch returns the k nearest among the matching documents.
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

    @Test
    public void testKnnWithATextSearchIsNotFolded() {
        String actual = query(__.start().and(__.start().has("type", "Doc"),
                __.start().and(__.start().has("embedding", Text.knn(KNN)), __.start().has("title", Text.match("graph")))), true);
        Assert.assertTrue(actual, actual.contains("\"must\""));
        Assert.assertTrue(actual, actual.contains("\"knn\"") && actual.contains("\"match\""));
    }

    @Test
    public void testFoldLeavesAShouldOrSeveralMustsAlone() {
        KnnQueryBuilder knn = new KnnQueryBuilder("embedding", new float[]{1f}, 2);
        org.opensearch.index.query.BoolQueryBuilder withShould = QueryBuilders.boolQuery().must(knn).should(QueryBuilders.termQuery("a", "b"));
        Assert.assertSame(withShould, KnnQueryBuilder.fold(withShould));
        org.opensearch.index.query.BoolQueryBuilder twoMusts = QueryBuilders.boolQuery().must(knn).must(QueryBuilders.termQuery("a", "b"));
        Assert.assertSame(twoMusts, KnnQueryBuilder.fold(twoMusts));
        Assert.assertSame(knn, KnnQueryBuilder.fold(knn));
        Assert.assertSame(knn, KnnQueryBuilder.fold(QueryBuilders.boolQuery().must(knn)));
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
