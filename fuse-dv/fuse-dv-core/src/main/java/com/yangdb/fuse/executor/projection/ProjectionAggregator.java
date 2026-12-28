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
import com.yangdb.fuse.model.transport.ProjectionAggregation;
import org.opensearch.action.admin.indices.mapping.get.GetMappingsResponse;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.cluster.metadata.MappingMetadata;
import org.opensearch.index.IndexNotFoundException;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.Aggregations;
import org.opensearch.search.aggregations.bucket.filter.Filter;
import org.opensearch.search.aggregations.bucket.filter.FilterAggregationBuilder;
import org.opensearch.search.aggregations.bucket.nested.Nested;
import org.opensearch.search.aggregations.bucket.nested.ReverseNested;
import org.opensearch.search.aggregations.bucket.terms.Terms;
import org.opensearch.search.aggregations.bucket.terms.TermsAggregationBuilder;
import org.opensearch.search.aggregations.metrics.Cardinality;
import org.opensearch.search.aggregations.metrics.Stats;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;

import static com.yangdb.fuse.model.GlobalConstants.EdgeSchema.DEST_ID;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.QUERY_ID;
import static com.yangdb.fuse.model.GlobalConstants.ProjectionConfigs.TAG;

/**
 * Aggregations over a query's saved (projected) results (ROADMAP F22.2): per tag of the query, the rows it appears in
 * and the distinct elements it matched, and optionally a field's most frequent values and numeric statistics. Runs
 * as one OpenSearch search over the index the rows were saved in (the ontology's, F22.3), with nested aggregations,
 * so nothing is read into the engine.
 * <p>
 * In a saved row, entities sit in root-level nested arrays named after their type ({@code Person}) and each
 * relationship in a nested array under its source entity ({@code Person.Know}). Where a tag lives is read from the
 * saved rows themselves, so this works after the query has expired.
 */
public class ProjectionAggregator {
    public static final int DEFAULT_SIZE = 10;
    public static final int MAX_SIZE = 1000;
    /** saved rows sampled to find where each tag lives */
    private static final int SAMPLE_ROWS = 100;
    private static final int CARDINALITY_PRECISION = 40000;
    private static final List<String> NUMERIC = Arrays.asList("long", "integer", "short", "byte", "double", "float",
            "half_float", "scaled_float", "unsigned_long");

    @Inject
    public ProjectionAggregator(Client client) {
        this.client = client;
    }

    /**
     * @param queryId the query whose saved results to aggregate
     * @param tag     only this tag of the query; null for every tag found
     * @param field   a property of the tagged elements to aggregate; null for counts only
     * @param size    how many of the field's most frequent values to return (1..{@value #MAX_SIZE})
     * @throws IllegalArgumentException for a size out of range, an unknown tag or a field the tag's type doesn't have
     */
    public ProjectionAggregation aggregate(String queryId, String tag, String field, int size) {
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE + ", was " + size);
        }
        // the index the query's rows were saved in: its mapping is the ontology's (ROADMAP F22.3)
        Optional<String> saved = ProjectionIndex.of(client, queryId);
        if (!saved.isPresent()) {
            return new ProjectionAggregation(queryId, 0, field);
        }
        String index = saved.get();
        List<Location> locations;
        long total;
        try {
            SearchResponse sample = client.prepareSearch(index)
                    .setQuery(QueryBuilders.termQuery(QUERY_ID, queryId))
                    .setSize(SAMPLE_ROWS)
                    .setTrackTotalHits(true)
                    .get();
            total = sample.getHits().getTotalHits().value();
            locations = locate(sample.getHits().getHits());
        } catch (IndexNotFoundException e) {
            return new ProjectionAggregation(queryId, 0, field);
        }
        ProjectionAggregation result = new ProjectionAggregation(queryId, total, field);
        if (total == 0) {
            return result;
        }
        if (tag != null) {
            locations.removeIf(l -> !l.tag.equals(tag));
            if (locations.isEmpty()) {
                throw new IllegalArgumentException("No element tagged '" + tag + "' in the saved results of query " + queryId);
            }
        }

        Map<String, Object> mapping = field == null ? null : projectionMapping(index);
        SearchRequestBuilder search = client.prepareSearch(index)
                .setQuery(QueryBuilders.termQuery(QUERY_ID, queryId))
                .setSize(0);
        for (int i = 0; i < locations.size(); i++) {
            Location l = locations.get(i);
            FilterAggregationBuilder tagged = AggregationBuilders.filter("tagged", QueryBuilders.termQuery(l.path + "." + TAG, l.tag))
                    .subAggregation(AggregationBuilders.cardinality("distinct").field(l.path + ".id").precisionThreshold(CARDINALITY_PRECISION))
                    .subAggregation(AggregationBuilders.reverseNested("rows"));
            if (field != null) {
                String type = fieldType(mapping, l.path, field);
                if (type == null) {
                    if (tag != null) {
                        throw new IllegalArgumentException(l.type + " (tag '" + l.tag + "') has no field '" + field + "'");
                    }
                    l.skipField = true;
                } else {
                    String terms = "text".equals(type) ? l.path + "." + field + ".keyword" : l.path + "." + field;
                    TermsAggregationBuilder values = AggregationBuilders.terms("values").field(terms).size(size)
                            .subAggregation(AggregationBuilders.reverseNested("rows"))
                            .subAggregation(AggregationBuilders.cardinality("distinct").field(l.path + ".id").precisionThreshold(CARDINALITY_PRECISION));
                    tagged.subAggregation(values);
                    if (NUMERIC.contains(type)) {
                        tagged.subAggregation(AggregationBuilders.stats("stats").field(l.path + "." + field));
                    }
                }
            }
            search.addAggregation(AggregationBuilders.nested("g" + i, l.path).subAggregation(tagged));
        }
        Aggregations aggregations = search.get().getAggregations();

        for (int i = 0; i < locations.size(); i++) {
            Location l = locations.get(i);
            Filter tagged = ((Nested) aggregations.get("g" + i)).getAggregations().get("tagged");
            ProjectionAggregation.Group group = new ProjectionAggregation.Group(l.tag, l.type, l.relationship,
                    ((ReverseNested) tagged.getAggregations().get("rows")).getDocCount(),
                    ((Cardinality) tagged.getAggregations().get("distinct")).getValue());
            Terms values = tagged.getAggregations().get("values");
            if (values != null) {
                List<ProjectionAggregation.Value> list = new ArrayList<>();
                for (Terms.Bucket b : values.getBuckets()) {
                    list.add(new ProjectionAggregation.Value(b.getKey(),
                            ((ReverseNested) b.getAggregations().get("rows")).getDocCount(),
                            ((Cardinality) b.getAggregations().get("distinct")).getValue()));
                }
                group.withValues(list);
            }
            Stats stats = tagged.getAggregations().get("stats");
            if (stats != null && stats.getCount() > 0) {
                group.withStats(new ProjectionAggregation.Stats(stats.getCount(), stats.getMin(), stats.getMax(), stats.getAvg(), stats.getSum()));
            }
            result.getGroups().add(group);
        }
        return result;
    }

    // ------------------------------------------------------------------ where the tags live

    static final class Location {
        final String tag;
        final String type;
        final String path;
        final boolean relationship;
        boolean skipField;

        Location(String tag, String type, String path, boolean relationship) {
            this.tag = tag;
            this.type = type;
            this.path = path;
            this.relationship = relationship;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Location && tag.equals(((Location) o).tag) && path.equals(((Location) o).path);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tag, path);
        }
    }

    /** every (tag, nested path) found in the sampled rows, in first-seen order */
    @SuppressWarnings("unchecked")
    static List<Location> locate(SearchHit[] hits) {
        Map<Location, Location> found = new LinkedHashMap<>();
        for (SearchHit hit : hits) {
            locate(hit.getSourceAsMap(), found);
        }
        return new ArrayList<>(found.keySet());
    }

    @SuppressWarnings("unchecked")
    static void locate(Map<String, Object> source, Map<Location, Location> found) {
        for (Map.Entry<String, Object> root : source.entrySet()) {
            if (!(root.getValue() instanceof List)) continue;
            for (Object o : (List<Object>) root.getValue()) {
                if (!(o instanceof Map) || !((Map<String, Object>) o).containsKey("id")) continue;
                Map<String, Object> entity = (Map<String, Object>) o;
                add(found, entity, root.getKey(), false);
                for (Map.Entry<String, Object> inner : entity.entrySet()) {
                    if (!(inner.getValue() instanceof List)) continue;
                    for (Object r : (List<Object>) inner.getValue()) {
                        if (r instanceof Map && ((Map<String, Object>) r).containsKey(DEST_ID)) {
                            add(found, (Map<String, Object>) r, root.getKey() + "." + inner.getKey(), true);
                        }
                    }
                }
            }
        }
    }

    private static void add(Map<Location, Location> found, Map<String, Object> element, String path, boolean relationship) {
        Object tag = element.get(TAG);
        Object type = element.get("type");
        if (tag != null) {
            Location l = new Location(tag.toString(), type == null ? path : type.toString(), path, relationship);
            found.putIfAbsent(l, l);
        }
    }

    // ------------------------------------------------------------------ field types

    private Map<String, Object> projectionMapping(String index) {
        GetMappingsResponse response = client.admin().indices().prepareGetMappings(index).get();
        for (Map.Entry<String, MappingMetadata> e : response.mappings().entrySet()) {
            if (e.getValue() != null) {
                return e.getValue().sourceAsMap();
            }
        }
        return null;
    }

    /** the mapped type of {@code path.field} ("text", "keyword", "long", ...), or null if it isn't mapped */
    static String fieldType(Map<String, Object> mapping, String path, String field) {
        Map<String, Object> mapped = field(mapping, path + "." + field);
        Object type = mapped == null ? null : mapped.get("type");
        return type == null ? null : type.toString();
    }

    /** the mapping of the field at a dotted path, or null if it isn't mapped */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> field(Map<String, Object> mapping, String path) {
        Object node = mapping;
        for (String segment : path.split("\\.")) {
            if (!(node instanceof Map)) return null;
            Object properties = ((Map<String, Object>) node).get("properties");
            if (!(properties instanceof Map)) return null;
            node = ((Map<String, Object>) properties).get(segment);
        }
        return node instanceof Map ? (Map<String, Object>) node : null;
    }

    private final Client client;
}
