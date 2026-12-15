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

import org.apache.lucene.search.Query;
import org.opensearch.core.common.io.stream.StreamOutput;
import org.opensearch.core.xcontent.XContentBuilder;
import org.opensearch.index.query.AbstractQueryBuilder;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilder;
import org.opensearch.index.query.QueryShardContext;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * ROADMAP F16: the OpenSearch k-NN plugin's {@code knn} query, written by the client only:
 * <pre>{"knn": {"embedding": {"vector": [...], "k": 10, "filter": {...}}}}</pre>
 * The engine talks to OpenSearch over REST, so the request only needs to serialize to JSON; the plugin's own Java
 * classes are not a dependency. With a {@code filter}, OpenSearch returns the k nearest among the documents that match
 * it (efficient filtering, lucene and faiss engines) rather than filtering the k nearest afterwards.
 */
public class KnnQueryBuilder extends AbstractQueryBuilder<KnnQueryBuilder> {
    public static final String NAME = "knn";

    private final String fieldName;
    private final float[] vector;
    private final int k;
    private final QueryBuilder filter;

    public KnnQueryBuilder(String fieldName, float[] vector, int k) {
        this(fieldName, vector, k, null);
    }

    public KnnQueryBuilder(String fieldName, float[] vector, int k, QueryBuilder filter) {
        this.fieldName = Objects.requireNonNull(fieldName);
        this.vector = Objects.requireNonNull(vector);
        this.k = k;
        this.filter = filter;
    }

    public String fieldName() {
        return fieldName;
    }

    public int k() {
        return k;
    }

    public QueryBuilder filter() {
        return filter;
    }

    /**
     * this query, restricted to the documents that match every one of {@code conditions} (as well as its own filter):
     * the conditions AND-ed with the k nearest neighbours become the k nearest among the matching documents
     */
    public KnnQueryBuilder withFilter(List<QueryBuilder> filters, List<QueryBuilder> mustNots) {
        if (filters.isEmpty() && mustNots.isEmpty()) {
            return this;
        }
        BoolQueryBuilder bool = new BoolQueryBuilder();
        if (this.filter != null) {
            bool.filter(this.filter);
        }
        filters.forEach(bool::filter);
        mustNots.forEach(bool::mustNot);
        KnnQueryBuilder folded = new KnnQueryBuilder(fieldName, vector, k, bool);
        folded.boost(boost()).queryName(queryName());
        return folded;
    }

    /**
     * Folds an AND around a knn query into the knn query's filter: a bool query with no {@code should} and exactly one
     * {@code must} clause that is a knn query (after folding its own clauses) becomes that knn query filtered by the
     * bool's {@code filter} and {@code must_not} clauses and by its other {@code must} clauses. The other musts are
     * the scoring full-text conditions (match, match_phrase, query_string, fuzzy): AND-ed with knn they must restrict
     * the documents the k nearest are chosen from, not the k nearest afterwards (KNOWN_ISSUES Q52), so they run in the
     * filter and the score is the knn similarity. Anything else (a should, two knn queries, no knn) is returned
     * unchanged.
     */
    public static QueryBuilder fold(QueryBuilder query) {
        if (!(query instanceof BoolQueryBuilder)) {
            return query;
        }
        BoolQueryBuilder bool = (BoolQueryBuilder) query;
        if (bool.must().isEmpty() || !bool.should().isEmpty()) {
            return query;
        }
        KnnQueryBuilder knn = null;
        List<QueryBuilder> filters = new ArrayList<>();
        for (QueryBuilder clause : bool.must()) {
            QueryBuilder must = fold(clause);
            if (must instanceof KnnQueryBuilder) {
                if (knn != null) {
                    return query;
                }
                knn = (KnnQueryBuilder) must;
            } else {
                filters.add(clause);
            }
        }
        if (knn == null) {
            return query;
        }
        filters.addAll(bool.filter());
        return knn.withFilter(filters, new ArrayList<>(bool.mustNot()));
    }

    @Override
    protected void doWriteTo(StreamOutput out) throws IOException {
        throw new UnsupportedOperationException("the knn query is sent over REST only");
    }

    @Override
    protected void doXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject(NAME);
        builder.startObject(fieldName);
        builder.startArray("vector");
        for (float v : vector) {
            builder.value(v);
        }
        builder.endArray();
        builder.field("k", k);
        if (filter != null) {
            builder.field("filter", filter);
        }
        printBoostAndQueryName(builder);
        builder.endObject();
        builder.endObject();
    }

    @Override
    protected Query doToQuery(QueryShardContext context) {
        throw new UnsupportedOperationException("the knn query runs in OpenSearch's k-NN plugin");
    }

    @Override
    protected boolean doEquals(KnnQueryBuilder other) {
        return fieldName.equals(other.fieldName) && Arrays.equals(vector, other.vector) && k == other.k
                && Objects.equals(filter, other.filter);
    }

    @Override
    protected int doHashCode() {
        return Objects.hash(fieldName, Arrays.hashCode(vector), k, filter);
    }

    @Override
    public String getWriteableName() {
        return NAME;
    }
}
