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

import javaslang.collection.Stream;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.support.IndicesOptions;
import org.opensearch.transport.client.Client;
import org.opensearch.search.aggregations.bucket.composite.CompositeAggregationBuilder;
import org.opensearch.search.aggregations.bucket.terms.TermsAggregationBuilder;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Created by lior.perry on 26/03/2017.
 */
public class SearchBuilder {
    //region Constructor
    public SearchBuilder() {
        this.includeSourceFields = new HashSet<>();
        this.excludeSourceFields = new HashSet<>();
        this.indices = new HashSet<>();
        this.types = new HashSet<>();
        this.routing = new HashSet<>();

        this.queryBuilder = new QueryBuilder();
        this.aggregationBuilder = new AggregationBuilder();
    }
    //endregion

    //region Properties
    public QueryBuilder getQueryBuilder() {
        return this.queryBuilder;
    }

    public void setQueryBuilder(QueryBuilder value) {
        this.queryBuilder = value;
    }

    public AggregationBuilder getAggregationBuilder() {
        return this.aggregationBuilder;
    }

    public void setAggregationBuilder(AggregationBuilder aggregationBuilder) {
        this.aggregationBuilder = aggregationBuilder;
    }

    /** F34.4: the search ranks by relevance: full-text predicates are scoring clauses and the hits sort by _score */
    public boolean isScoring() {
        return this.scoring;
    }

    public void setScoring(boolean scoring) {
        this.scoring = scoring;
    }

    public long getSize() {
        return this.size;
    }

    public void setSize(long value) {
        this.size = value;
    }

    public long getLimit() {
        return this.limit;
    }

    public void setLimit(long value) {
        this.limit = value;
    }

    /**
     * Q69: the limit is the engine's cap ({@code opensearch.default_search_size}), set because the step asked for none:
     * passing it must not end the search in silence
     */
    public boolean isCapped() {
        return this.capped;
    }

    public void setCapped(boolean capped) {
        this.capped = capped;
    }

    /** Q73: the limit is the engine's cap ({@code opensearch.max_search_size}), lower than the one the query asked for */
    public boolean isLowered() {
        return this.lowered;
    }

    public void setLowered(boolean lowered) {
        this.lowered = lowered;
    }

    public int getScrollSize() {
        return this.scrollSize;
    }

    public void setScrollSize(int value) {
        this.scrollSize = value;
    }

    public int getScrollTime() {
        return this.scrollTime;
    }

    public void setScrollTime(int value) {
        this.scrollTime = value;
    }

    public Collection<String> getIncludeSourceFields() {
        return this.includeSourceFields;
    }

    public Collection<String> getExcludeSourceFields() {
        return this.excludeSourceFields;
    }

    public Collection<String> getIndices() {
        return this.indices;
    }

    public Collection<String> getTypes() {
        return this.types;
    }

    public Collection<String> getRouting() {
        return this.routing;
    }

    /** the search answers no hits, instead of failing, when an index it names does not exist */
    public void setIndicesOptional(boolean indicesOptional) {
        this.indicesOptional = indicesOptional;
    }
    //endregion

    //region API
    public SearchRequestBuilder build(
            Client client,
            boolean includeAggregations) {
        String[] indices = getIndices().stream().toArray(String[]::new);
        SearchRequestBuilder searchRequestBuilder = client.prepareSearch();
        searchRequestBuilder.setQuery(queryBuilder.getQuery());
        searchRequestBuilder.setSize((int) getLimit());
        searchRequestBuilder.setIndices(indices);
        if (this.indicesOptional) {
            searchRequestBuilder.setIndicesOptions(IndicesOptions.lenientExpandOpen());
        }

        if (!routing.isEmpty()) {
            searchRequestBuilder.setRouting(Stream.ofAll(this.routing).toJavaArray(String.class));
        }


        if (getIncludeSourceFields().size() == 0) {
            searchRequestBuilder.setFetchSource(false);
        } else {
            searchRequestBuilder.setFetchSource(
                    com.yangdb.fuse.unipop.controller.utils.map.MapHelper.sourcePaths(getIncludeSourceFields()),
                    Stream.ofAll(getExcludeSourceFields()).toJavaArray(String.class));
        }

        if (includeAggregations) {
            aggregationBuilder.getAggregations()
                    .forEach(agg -> {
                        enforceSize(agg, (int) getSize());
                        searchRequestBuilder.addAggregation(agg);
                    });
        }

        return searchRequestBuilder;
    }

    /**
     * enforce size for different potential aggs types
     *
     * @param agg
     * @param size
     */
    private void enforceSize(org.opensearch.search.aggregations.AggregationBuilder agg, int size) {
        if (size > 0) {
            if (TermsAggregationBuilder.class.isAssignableFrom(agg.getClass())) {
                ((TermsAggregationBuilder) agg).size(size);
                return;
            }
            if (CompositeAggregationBuilder.class.isAssignableFrom(agg.getClass())) {
                ((CompositeAggregationBuilder) agg).size(size);
                return;
            }
        }
        //todo add any size supported aggregation here
    }
    //endregion

    //region Fields
    private Collection<String> types;
    private Collection<String> includeSourceFields;
    private Collection<String> excludeSourceFields;
    private Collection<String> indices;
    private Collection<String> routing;
    private Set<String> labels;
    private boolean indicesOptional;

    private QueryBuilder queryBuilder;
    private AggregationBuilder aggregationBuilder;

    private boolean scoring;
    private long size;
    private long limit;
    private boolean capped;
    private boolean lowered;
    private int scrollSize;
    private int scrollTime;
    //endregion
}
