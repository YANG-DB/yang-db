package com.yangdb.fuse.executor.projection;

/*-
 * #%L
 * fuse-dv-core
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

import com.google.inject.Inject;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.transport.SavedResults;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.index.reindex.BulkByScrollResponse;
import org.opensearch.index.reindex.DeleteByQueryAction;
import org.opensearch.index.reindex.DeleteByQueryRequest;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.BucketOrder;
import org.opensearch.search.aggregations.bucket.terms.Terms;
import org.opensearch.search.aggregations.metrics.Cardinality;
import org.opensearch.search.aggregations.metrics.Max;
import org.opensearch.transport.client.Client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.EXECUTION_TIME;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.QUERY_ID;

/**
 * Lists and deletes saved results (ROADMAP F22.3), across every saved-results index ({@code projection_<ontology>},
 * and the shared {@code projection} index of 0.12 and before). A query's saved rows outlive the query itself, so
 * everything here works from the rows: their {@code queryId} and {@code timestamp} (the query's creation time).
 */
public class SavedResultsStore {
    public static final int DEFAULT_SIZE = 100;
    public static final int MAX_SIZE = 10000;
    private static final int PRECISION = 40000;
    private static final Pattern DURATION = Pattern.compile("(\\d+)\\s*(ms|s|m|h|d|w)");

    @Inject
    public SavedResultsStore(Client client, OntologyProvider ontologies) {
        this.client = client;
        this.ontologies = ontologies;
    }

    /**
     * The queries with saved results, newest first.
     *
     * @param size     how many to list (1..{@value #MAX_SIZE})
     * @param ontology only this ontology's; null for all
     */
    public SavedResults list(int size, String ontology) {
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE + ", was " + size);
        }
        String indices = ontology == null ? ProjectionIndex.ALL : ProjectionIndex.name(ontology);
        SearchResponse response;
        try {
            response = client.prepareSearch(indices)
                    .setIndicesOptions(ProjectionIndex.READ_OPTIONS)
                    .setSize(0)
                    .setTrackTotalHits(true)
                    .addAggregation(AggregationBuilders.cardinality("queries").field(QUERY_ID).precisionThreshold(PRECISION))
                    .addAggregation(AggregationBuilders.terms("byQuery").field(QUERY_ID).size(size)
                            .order(BucketOrder.aggregation("created", false))
                            .subAggregation(AggregationBuilders.max("created").field(EXECUTION_TIME))
                            .subAggregation(AggregationBuilders.terms("index").field("_index").size(2)))
                    .get();
        } catch (IndexNotFoundException e) {
            return new SavedResults(0, 0, new ArrayList<>());
        }
        Map<String, String> ontologyOfIndex = new HashMap<>();
        for (Ontology o : ontologies.getAll()) {
            if (o.getOnt() != null) {   // the catalog can hold an ontology without a name
                ontologyOfIndex.putIfAbsent(ProjectionIndex.name(o.getOnt()), o.getOnt());
            }
        }
        List<SavedResults.Query> queries = new ArrayList<>();
        Terms byQuery = response.getAggregations().get("byQuery");
        for (Terms.Bucket bucket : byQuery.getBuckets()) {
            Max created = bucket.getAggregations().get("created");
            Terms index = bucket.getAggregations().get("index");
            // a query saved both before and after an upgrade: name the per-ontology index
            String in = index.getBuckets().stream().map(Terms.Bucket::getKeyAsString)
                    .filter(i -> !ProjectionIndex.LEGACY.equals(i)).findFirst()
                    .orElse(index.getBuckets().isEmpty() ? null : index.getBuckets().get(0).getKeyAsString());
            Long time = Double.isFinite(created.getValue()) ? (long) created.getValue() : null;
            queries.add(new SavedResults.Query(bucket.getKeyAsString(), in == null ? null : ontologyOfIndex.get(in), in,
                    bucket.getDocCount(), time));
        }
        Cardinality distinct = response.getAggregations().get("queries");
        return new SavedResults(Math.max(distinct.getValue(), queries.size()),
                response.getHits().getTotalHits().value(), queries);
    }

    /** Deletes a query's saved rows, wherever they are; returns how many. */
    public SavedResults.Deleted delete(String queryId) {
        return new SavedResults.Deleted(deleteWhere(ProjectionIndex.ALL, QueryBuilders.termQuery(QUERY_ID, queryId)), queryId, null);
    }

    /**
     * Deletes the saved rows of every query created more than {@code olderThan} ago ({@code 7d}, {@code 12h},
     * {@code 30m}), of one ontology or of all.
     */
    public SavedResults.Deleted deleteOlderThan(String olderThan, String ontology) {
        long cutoff = System.currentTimeMillis() - duration(olderThan).toMillis();
        BoolQueryBuilder old = QueryBuilders.boolQuery().filter(QueryBuilders.rangeQuery(EXECUTION_TIME).lt(cutoff));
        String indices = ontology == null ? ProjectionIndex.ALL : ProjectionIndex.name(ontology);
        return new SavedResults.Deleted(deleteWhere(indices, old), null, olderThan);
    }

    /** {@code 7d}, {@code 12h}, {@code 30m}, {@code 45s}, {@code 500ms}, {@code 2w} */
    public static Duration duration(String value) {
        if (value == null) {
            throw new IllegalArgumentException("olderThan is required, as a duration: 7d, 12h, 30m");
        }
        Matcher m = DURATION.matcher(value.trim().toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            throw new IllegalArgumentException("olderThan must be a duration such as 7d, 12h or 30m, was '" + value + "'");
        }
        long n = Long.parseLong(m.group(1));
        switch (m.group(2)) {
            case "ms": return Duration.ofMillis(n);
            case "s": return Duration.ofSeconds(n);
            case "m": return Duration.ofMinutes(n);
            case "h": return Duration.ofHours(n);
            case "d": return Duration.ofDays(n);
            default: return Duration.ofDays(7 * n);
        }
    }

    private long deleteWhere(String indices, QueryBuilder query) {
        DeleteByQueryRequest request = new DeleteByQueryRequest(indices)
                .setQuery(query)
                .setRefresh(true)
                .setAbortOnVersionConflict(false);
        request.setIndicesOptions(ProjectionIndex.READ_OPTIONS);
        try {
            BulkByScrollResponse response = client.execute(DeleteByQueryAction.INSTANCE, request).actionGet();
            return response.getDeleted();
        } catch (IndexNotFoundException e) {
            return 0;
        }
    }

    private final Client client;
    private final OntologyProvider ontologies;
}
