package com.yangdb.fuse.unipop.controller.discrete;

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

import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.unipop.controller.common.context.CompositeControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteElementControllerContext;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.structure.ElementType;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.aggregations.AggregationBuilder;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.Aggregations;
import org.opensearch.search.aggregations.bucket.MultiBucketsAggregation;
import org.opensearch.search.aggregations.bucket.composite.CompositeAggregation;
import org.opensearch.search.aggregations.bucket.composite.CompositeValuesSourceBuilder;
import org.opensearch.search.aggregations.bucket.composite.TermsValuesSourceBuilder;
import org.opensearch.search.aggregations.bucket.filter.Filter;
import org.opensearch.search.aggregations.metrics.Stats;
import org.opensearch.search.aggregations.metrics.ValueCount;
import org.opensearch.transport.client.Client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * F18: the nodes of one search counted and measured per group by OpenSearch, in a {@code composite} aggregation, which returns every
 * group with its exact count ({@code terms} can miss groups on several shards). It is one search of one page, so all
 * the groups are of one state of the index. The query is the one the planner counts with, so a Filter entity's own
 * query is in it. The answer says when a group's count may not be its number of nodes ({@link Answer#unproven()}).
 */
public final class VertexGroups {
    private static final String GROUPS = "groups";
    private static final String UNPROVEN = "unproven";
    private static final String STATS = "stats";
    private static final String IDS = "id";

    /**
     * @param key    a value per key, null for the nodes without one; a date is in milliseconds
     * @param nodes  the nodes of the group
     * @param having per counted field, the nodes of the group that have a value there
     * @param measures per measured field, its values
     */
    public record Group(List<Object> key, long nodes, long[] having, List<Measure> measures) {
    }

    /**
     * @param nodes the nodes of the group that have a value in the field
     * @param stats the count, sum, min and max of the values; a date is in milliseconds
     */
    public record Measure(long nodes, Stats stats) {
    }

    /** @param unproven why the groups may not be right; null when each node is in one group and counted once, with one value or none of each measured field */
    public record Answer(List<Group> groups, String unproven) {
    }

    private VertexGroups() {
    }

    /**
     * @param ids     the fields that hold the ids of a hop's ends: a node without one of them isn't counted, and one with
     *                several values is several matches, so {@link Answer#unproven()}. Empty for the nodes alone
     * @param keys    the fields to group by, name.keyword for a sub-field; without keys, all the nodes are one group
     * @param counted the fields {@link Group#having()} counts
     * @param measured the fields of {@link Group#measures()}: numbers and dates
     * @param size    the most groups to return: with as many, more may exist
     */
    public static Answer count(Client client, GraphElementSchemaProvider schemaProvider, TraversalConstraint node,
                               Optional<PointInTimes.Handle> pointInTime, List<String> ids, List<String> keys,
                               List<String> counted, List<String> measured, int size) {
        SearchBuilder searchBuilder = new SearchBuilder();
        DiscreteElementReduceController.appendVertexSearch(searchBuilder, new CompositeControllerContext.Impl(
                new DiscreteElementControllerContext(null, null, ElementType.vertex, schemaProvider, Optional.of(node),
                        Collections.emptyList(), 0), null));
        BoolQueryBuilder unproven = QueryBuilders.boolQuery()
                .should(QueryBuilders.existsQuery("_ignored")).should(QueryBuilders.existsQuery("_routing"));
        Stream.concat(keys.stream(), counted.stream()).filter(field -> field.contains(".")).forEach(field ->
                // a sub-field added to the mapping later is missing in the older documents
                unproven.should(QueryBuilders.boolQuery().mustNot(QueryBuilders.existsQuery(field))
                        .filter(QueryBuilders.existsQuery(field.substring(0, field.lastIndexOf('.'))))));
        SearchRequestBuilder search = searchBuilder.build(client, false).setTrackTotalHits(true)
                .addAggregation(groups(keys, counted, measured, size))
                .addAggregation(AggregationBuilders.filter(UNPROVEN, unproven));
        if (!ids.isEmpty()) {
            BoolQueryBuilder withIds = QueryBuilders.boolQuery().filter(search.request().source().query());
            ids.forEach(id -> withIds.filter(QueryBuilders.existsQuery(id)));
            search.setQuery(withIds);
            for (int i = 0; i < ids.size(); i++) {
                search.addAggregation(AggregationBuilders.count(IDS + i).field(ids.get(i)));
            }
        }
        pointInTime.ifPresent(pit -> SearchHitScrollIterable.readPointInTime(search, pit));
        return read(search.get(), ids.size(), keys.size(), counted.size(), measured.size());
    }

    private static AggregationBuilder groups(List<String> keys, List<String> counted, List<String> measured, int size) {
        AggregationBuilder groups;
        if (keys.isEmpty()) {
            groups = AggregationBuilders.filter(GROUPS, QueryBuilders.matchAllQuery());
        } else {
            List<CompositeValuesSourceBuilder<?>> sources = new ArrayList<>();
            for (int i = 0; i < keys.size(); i++) {
                sources.add(new TermsValuesSourceBuilder("k" + i).field(keys.get(i)).missingBucket(true));
            }
            groups = AggregationBuilders.composite(GROUPS, sources).size(size);
        }
        for (int i = 0; i < counted.size(); i++) {
            // not value_count: it counts each value of an array
            groups.subAggregation(AggregationBuilders.filter("c" + i, QueryBuilders.existsQuery(counted.get(i))));
        }
        for (int i = 0; i < measured.size(); i++) {
            // the filter counts the nodes with a value, the stats their values: more of them are an array
            groups.subAggregation(AggregationBuilders.filter("m" + i, QueryBuilders.existsQuery(measured.get(i)))
                    .subAggregation(AggregationBuilders.stats(STATS).field(measured.get(i))));
        }
        return groups;
    }

    private static Answer read(SearchResponse response, int ids, int keys, int counted, int measured) {
        Aggregations aggregations = response.getAggregations();
        if (((Filter) aggregations.get(UNPROVEN)).getDocCount() > 0) {
            return new Answer(Collections.emptyList(), "a document has a malformed value, a routing value of its own, or no value in a sub-field added later");
        }
        for (int i = 0; i < ids; i++) {
            if (((ValueCount) aggregations.get(IDS + i)).getValue() != response.getHits().getTotalHits().value()) {
                return new Answer(Collections.emptyList(), "a document holds several ids of an end of the hop");
            }
        }
        List<Group> groups = new ArrayList<>();
        if (keys == 0) {
            Filter all = aggregations.get(GROUPS);
            groups.add(group(Collections.emptyList(), all.getDocCount(), all.getAggregations(), counted, measured));
        } else {
            for (MultiBucketsAggregation.Bucket bucket : ((CompositeAggregation) aggregations.get(GROUPS)).getBuckets()) {
                List<Object> key = new ArrayList<>();
                for (int i = 0; i < keys; i++) {
                    key.add(((CompositeAggregation.Bucket) bucket).getKey().get("k" + i));
                }
                groups.add(group(key, bucket.getDocCount(), bucket.getAggregations(), counted, measured));
            }
        }
        // a document with two values of a key is in two groups, one with a _doc_count counts as several: both only add
        boolean once = groups.stream().mapToLong(Group::nodes).sum() == response.getHits().getTotalHits().value();
        boolean single = groups.stream().flatMap(group -> group.measures().stream())
                .allMatch(measure -> measure.nodes() == measure.stats().getCount());
        return new Answer(groups, !once ? "a document holds several values of a key, or a _doc_count"
                : !single ? "a document holds several values of a measured property" : null);
    }

    private static Group group(List<Object> key, long nodes, Aggregations aggregations, int counted, int measured) {
        long[] having = new long[counted];
        for (int i = 0; i < counted; i++) {
            having[i] = ((Filter) aggregations.get("c" + i)).getDocCount();
        }
        List<Measure> measures = new ArrayList<>();
        for (int i = 0; i < measured; i++) {
            Filter withValue = aggregations.get("m" + i);
            measures.add(new Measure(withValue.getDocCount(), withValue.getAggregations().get(STATS)));
        }
        return new Group(key, nodes, having, measures);
    }
}
