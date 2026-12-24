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

import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.unipop.controller.common.BudgetedSearch;
import com.yangdb.fuse.unipop.controller.common.ProfiledSearch;
import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.provision.ScrollProvisioning;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.common.appender.*;
import com.yangdb.fuse.unipop.controller.common.context.CompositeControllerContext;
import com.yangdb.fuse.unipop.controller.common.converter.ElementConverter;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteElementControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.converter.DiscreteVertexConverter;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.controller.promise.appender.SizeSearchAppender;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProviderFactory;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalHasStepFinder;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import com.yangdb.fuse.unipop.predicates.SelectP;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.structure.ElementType;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.Compare;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.transport.client.Client;
import org.opensearch.search.SearchHit;
import org.opensearch.search.SearchHits;
import org.opensearch.search.sort.SortBuilders;
import org.opensearch.search.sort.SortOrder;
import org.unipop.process.Profiler;
import org.unipop.process.predicate.DistinctFilterP;
import org.unipop.query.search.SearchQuery;
import org.unipop.structure.UniGraph;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.apache.tinkerpop.gremlin.structure.T;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;

import static com.yangdb.fuse.unipop.controller.utils.SearchAppenderUtil.wrap;

/**
 * Created by roman.margolis on 12/09/2017.
 * This Search controller is responsible for the vertex type documents search pushed down to the engine...
 */
public class DiscreteElementVertexController implements SearchQuery.SearchController {
    //region Constructors
    public DiscreteElementVertexController(
            Client client,
            OpensearchGraphConfiguration configuration,
            UniGraph graph,
            GraphElementSchemaProvider schemaProvider,
            SearchOrderProviderFactory orderProviderFactory,
            MetricRegistry metricRegistry) {

        this.client = client;
        this.configuration = configuration;
        this.graph = graph;
        this.orderProviderFactory = orderProviderFactory;
        this.schemaProvider = schemaProvider;
        this.metricRegistry = metricRegistry;

    }
    //endregion

    //region SearchController Implementation
    @Override
    public <E extends Element> Iterator<E> search(SearchQuery<E> searchQuery) {
        // F3: a profiled call counts this search under its plan step
        ProfileScope scope = ProfileScope.current();
        // F26: a cursor with a traversal budget counts the nodes this step reads
        BudgetScope budget = BudgetScope.current();
        Supplier<Iterator<E>> search = budget == null ? () -> searchElements(searchQuery)
                : () -> BudgetedSearch.nodes(budget, searchQuery.getStepDescriptor(), () -> searchElements(searchQuery));
        if (scope != null) {
            return ProfiledSearch.search(scope, searchQuery.getStepDescriptor(), search);
        }
        return search.get();
    }

    private <E extends Element> Iterator<E> searchElements(SearchQuery<E> searchQuery) {
        List<HasContainer> constraintHasContainers = Stream.ofAll(searchQuery.getPredicates().getPredicates())
                .filter(hasContainer -> hasContainer.getKey().toLowerCase().equals(GlobalConstants.HasKeys.CONSTRAINT))
                .toJavaList();
        if (constraintHasContainers.size() > 1 ||
                (!constraintHasContainers.isEmpty() && !constraintHasContainers.get(0).getBiPredicate().equals(Compare.eq))) {
            throw new UnsupportedOperationException("Single \"" + GlobalConstants.HasKeys.CONSTRAINT + "\" allowed");
        }

        List<HasContainer> selectPHasContainers = Stream.ofAll(searchQuery.getPredicates().getPredicates())
                .filter(hasContainer -> hasContainer.getPredicate().getBiPredicate() != null)
                .filter(hasContainer -> hasContainer.getPredicate().getBiPredicate() instanceof SelectP)
                .toJavaList();

        Optional<TraversalConstraint> constraint = constraintHasContainers.isEmpty() ?
                Optional.empty() :
                Optional.of((TraversalConstraint) constraintHasContainers.get(0).getValue());

        // an entity derived from a field (ROADMAP F21.4) has no documents to search: its vertices are the distinct
        // values of the relationships that point at it
        if (constraint.isPresent()) {
            Set<String> labels = new TraversalValuesByKeyProvider().getValueByKey(constraint.get().getTraversal(), T.label.getAccessor());
            if (!labels.isEmpty() && Stream.ofAll(labels).forAll(label -> DerivedVertexSearch.isDerived(this.schemaProvider, label))) {
                return (Iterator<E>) new DerivedVertexSearch(this.client, this.graph, this.schemaProvider)
                        .search(labels, Optional.of(constraint.get().getTraversal()), searchQuery.getLimit());
            }
        }

        CompositeControllerContext context = new CompositeControllerContext.Impl(
                    new DiscreteElementControllerContext(this.graph,
                            searchQuery.getStepDescriptor(),
                            ElementType.vertex,
                            this.schemaProvider,
                            constraint,
                            selectPHasContainers,
                            searchQuery.getLimit()),
                    null);

        CompositeSearchAppender<CompositeControllerContext> searchAppender =
                new CompositeSearchAppender<>(CompositeSearchAppender.Mode.all,
                        wrap(new ElementIndexSearchAppender()),
                        wrap(new SizeSearchAppender(this.configuration)),
                        wrap(new ConstraintSearchAppender()),
                        wrap(new FilterSourceSearchAppender()),
                        wrap(new FilterSourceRoutingSearchAppender()),
                        wrap(new ElementRoutingSearchAppender()),
                        wrap(new MustFetchSourceSearchAppender(GlobalConstants.TYPE)),
                        wrap(new SchemaFieldsSourceSearchAppender()),
                        wrap(new NormalizeRoutingSearchAppender(50)),
                        wrap(new NormalizeIndexSearchAppender(100)));

        // F34.4: the top matches by relevance score
        Optional<Long> scoreOrder = Stream.ofAll(searchQuery.getPredicates().getPredicates())
                .filter(hasContainer -> hasContainer.getKey().equals(GlobalConstants.HasKeys.SCORE_ORDER))
                .map(hasContainer -> ((Number) hasContainer.getValue()).longValue())
                .headOption().toJavaOptional();

        SearchBuilder searchBuilder = new SearchBuilder();
        searchBuilder.setScoring(scoreOrder.isPresent());
        searchAppender.append(searchBuilder, context);

        SearchRequestBuilder searchRequest = searchBuilder.build(client, GlobalConstants.INCLUDE_AGGREGATION);
        if (scoreOrder.isPresent()) {
            return (Iterator<E>) scoredSearch(searchRequest, scoreOrder.get(), context);
        }
        SearchHitScrollIterable searchHits = new SearchHitScrollIterable(
                client,
                new ScrollProvisioning.MetricRegistryScrollProvisioning(metricRegistry,searchQuery.getContext()),
                searchRequest,
                orderProviderFactory.build(context),
                searchBuilder.getLimit(),
                searchBuilder.getScrollSize(),
                searchBuilder.getScrollTime()
        );
        BudgetedSearch.capAtScanLimit(searchHits, searchBuilder, context.getStepDescriptor());
        //log step controller query
        context.getStepDescriptor().getDescription().ifPresent(v->
                profiler.get().setAnnotation(v,searchRequest.toString()));
        //convert hits to elements
        ElementConverter<SearchHit, E> elementConverter = new DiscreteVertexConverter<>(context,profiler);

        // Q61: a javaslang Iterator, not a Stream: Stream.flatMap keeps its source's head, so every element read
        // stayed in memory until the whole result was read (2,000,000 rows filled a 2 GB heap)
        javaslang.collection.Iterator<E> results = javaslang.collection.Iterator.ofAll(searchHits.iterator())
                .flatMap(elementConverter::convert)
                .filter(Objects::nonNull).iterator();

        //dedupe for distinct operator
        if (context.getConstraint().isPresent()) {
            if (!Stream.ofAll(new TraversalHasStepFinder(DistinctFilterP::hasDistinct)
                    .getValue(context.getConstraint().get().getTraversal()))
                    .toJavaSet().isEmpty()) {
                results = results.distinct();
            }
        }

        return results;
    }

    /**
     * F34.4: one scoring search, never a scroll: a scroll or a point in time re-run wraps the query in a filter, which
     * drops the scores. The hits sort by {@code _score} descending, then {@code _index} and {@code _id} so equal scores
     * come back in a stable order; the size is the LIMIT, at most the index's result window.
     */
    private <E extends Element> Iterator<E> scoredSearch(SearchRequestBuilder searchRequest, long limit,
                                                         CompositeControllerContext context) {
        applyScoreOrder(searchRequest, limit, configuration.getElasticGraphMaxSearchSize());
        context.getStepDescriptor().getDescription().ifPresent(v ->
                profiler.get().setAnnotation(v, searchRequest.toString()));
        ElementConverter<SearchHit, E> elementConverter = new DiscreteVertexConverter<>(context, profiler);
        SearchHits found = searchRequest.execute().actionGet().getHits();
        SearchHit[] hits = found.getHits();
        // Q73: the engine's cap is lower than what the query asked for, and it left rows out
        int size = searchRequest.request().source().size();
        if (size < scoredResults(limit) && found.getTotalHits() != null && found.getTotalHits().value() > size) {
            BudgetedSearch.flagLowered(BudgetScope.current(), size, context.getStepDescriptor());
        }
        return Stream.ofAll(java.util.Arrays.asList(hits))
                .flatMap(elementConverter::convert)
                .filter(Objects::nonNull).iterator();
    }

    /** the hits a scoring query asks for: its LIMIT, without one (-1) the most one search returns */
    private static long scoredResults(long limit) {
        return limit < 0 ? MAX_SCORED_RESULTS : limit;
    }

    /** the size and the sort of the scoring search: top {@code limit} (-1: the most one search returns) by relevance */
    public static void applyScoreOrder(SearchRequestBuilder searchRequest, long limit, long maxSearchSize) {
        long size = Math.min(scoredResults(limit), Math.min(MAX_SCORED_RESULTS, maxSearchSize));
        searchRequest.setSize((int) size)
                .setTrackScores(true)
                .addSort(SortBuilders.scoreSort().order(SortOrder.DESC))
                .addSort("_index", SortOrder.ASC)
                .addSort("_id", SortOrder.ASC);
    }

    @Override
    public Profiler getProfiler() {
        return this.profiler;
    }

    @Override
    public void setProfiler(Profiler profiler) {
        this.profiler = profiler;
    }
    //endregion

    //region Fields
    /** OpenSearch's default {@code index.max_result_window}: the most hits a single search returns */
    public static final long MAX_SCORED_RESULTS = 10000;
    private Client client;
    private OpensearchGraphConfiguration configuration;
    private UniGraph graph;
    private SearchOrderProviderFactory orderProviderFactory;
    private GraphElementSchemaProvider schemaProvider;
    private MetricRegistry metricRegistry;
    private Profiler profiler = Profiler.Noop.instance ;
    //endregion
}
