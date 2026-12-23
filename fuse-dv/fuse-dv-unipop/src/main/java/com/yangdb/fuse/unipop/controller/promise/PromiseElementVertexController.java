package com.yangdb.fuse.unipop.controller.promise;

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

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.provision.ScrollProvisioning;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.common.appender.CompositeSearchAppender;
import com.yangdb.fuse.unipop.controller.common.appender.FilterSourceSearchAppender;
import com.yangdb.fuse.unipop.controller.common.appender.IndexSearchAppender;
import com.yangdb.fuse.unipop.controller.common.appender.MustFetchSourceSearchAppender;
import com.yangdb.fuse.unipop.controller.common.context.CompositeControllerContext;
import com.yangdb.fuse.unipop.controller.common.converter.ElementConverter;
import com.yangdb.fuse.unipop.controller.promise.appender.PromiseConstraintSearchAppender;
import com.yangdb.fuse.unipop.controller.promise.appender.SizeSearchAppender;
import com.yangdb.fuse.unipop.controller.promise.context.PromiseElementControllerContext;
import com.yangdb.fuse.unipop.controller.promise.converter.SearchHitPromiseVertexConverter;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProviderFactory;
import com.yangdb.fuse.unipop.controller.utils.CollectionUtil;
import com.yangdb.fuse.unipop.controller.common.BudgetedSearch;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import com.yangdb.fuse.unipop.predicates.SelectP;
import com.yangdb.fuse.unipop.promise.Constraint;
import com.yangdb.fuse.unipop.promise.Promise;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.structure.ElementType;
import com.yangdb.fuse.unipop.structure.promise.PromiseVertex;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.Compare;
import org.apache.tinkerpop.gremlin.process.traversal.Contains;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.transport.client.Client;
import org.opensearch.search.SearchHit;
import org.unipop.query.search.SearchQuery;
import org.unipop.structure.UniGraph;

import java.util.*;
import java.util.function.BiPredicate;

import static com.yangdb.fuse.unipop.controller.utils.SearchAppenderUtil.wrap;

/**
 * Created by lior.perry on 4/2/2017.
 */
public class PromiseElementVertexController implements SearchQuery.SearchController {

    //region Constructors
    public PromiseElementVertexController(Client client, OpensearchGraphConfiguration configuration, UniGraph graph, GraphElementSchemaProvider schemaProvider, SearchOrderProviderFactory orderProviderFactory, MetricRegistry metricRegistry) {
        this.client = client;
        this.configuration = configuration;
        this.graph = graph;
        this.schemaProvider = schemaProvider;
        this.orderProviderFactory = orderProviderFactory;
        this.metricRegistry = metricRegistry;
    }
    //endregion

    //region SearchQuery.SearchController Implementation
    @Override
    public <E extends Element> Iterator<E> search(SearchQuery<E> searchQuery) {
        List<HasContainer> promiseHasContainers = Stream.ofAll(searchQuery.getPredicates().getPredicates())
                .filter(hasContainer -> hasContainer.getKey().toLowerCase().equals(GlobalConstants.HasKeys.PROMISE))
                .toJavaList();
        if (promiseHasContainers.size() > 1) {
            throw new UnsupportedOperationException("Single \"" + GlobalConstants.HasKeys.PROMISE + "\" allowed");
        }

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

        return (Iterator<E>) (promiseHasContainers.isEmpty() ?
                queryPromiseVertices(searchQuery, constraintHasContainers, selectPHasContainers) :
                createPromiseVertices(searchQuery,promiseHasContainers, constraintHasContainers));
    }
    //endregion

    //region Private Methods

    /**
     * This method will create promise vertices getFrom promise and constraint predicates.
     * The method need not actually query the data store for the vertices as it is a promise vertex with a promise predicate.
     *
     *
     * @param searchQuery
     * @param promiseHasContainers     - the promise predicate
     * @param constraintHasConstainers - the constraint predicate
     * @return the promise vertex iterator
     */
    private Iterator<Vertex> createPromiseVertices(SearchQuery searchQuery, List<HasContainer> promiseHasContainers, List<HasContainer> constraintHasConstainers) {
        List<Promise> promises = Collections.emptyList();
        BiPredicate promisePredicate = promiseHasContainers.get(0).getBiPredicate();

        if (promisePredicate.equals(Compare.eq)) {
            promises = Stream.of(promiseHasContainers.get(0).getValue()).map(p -> (Promise) p).toJavaList();
        } else if (promisePredicate.equals(Contains.within)) {
            promises = CollectionUtil.listFromObjectValue(promiseHasContainers.get(0).getValue());
        }

        Optional<Constraint> constraint = constraintHasConstainers.isEmpty() ?
                Optional.empty() :
                Optional.of((TraversalConstraint) constraintHasConstainers.get(0).getValue());

        return Stream.ofAll(promises).map(promise -> (Vertex) new PromiseVertex(promise, constraint, this.graph)).iterator();
    }

    /**
     * This method will query the data store and create promise vertices with the proper constraint predicate
     *
     *         //1. Build the SearchBuilder
     *         //1.1 Create the QueryAppender neccessary for the SearchBuilder
     *
     *         //1.2 Apply the QueryAppender with the appropriate arguments and get the SearchBuilder
     *         //
     *         //2. Execute the SearchBuilder - run the query (elastic)
     *         //
     *         //3. Get the PromiseVertex Results
     *         //3.1   Get the elastic results
     *         //3.2   Build the ElementConverter
     *         //3.3   Apply the ElementConverter on the elastic results
     *         //3.4   return/build the PromiseVertex results iterator
     *
     *
     * @param searchQuery
     * @param constraintHasContainers - the constraint predicate
     * @return the promise vertex iterator
     */
    private Iterator<Element> queryPromiseVertices(
            SearchQuery searchQuery,
            List<HasContainer> constraintHasContainers,
            List<HasContainer> selectPHasContainers) {
        Optional<TraversalConstraint> constraint = constraintHasContainers.stream()
                .findFirst().filter(hasContainer -> hasContainer.getKey().toLowerCase().equals(GlobalConstants.HasKeys.CONSTRAINT))
                .map(h -> (TraversalConstraint) h.getValue());

        SearchBuilder searchBuilder = new SearchBuilder();
        CompositeControllerContext context = new CompositeControllerContext.Impl(
                new PromiseElementControllerContext(
                        this.graph,
                        searchQuery.getStepDescriptor(),
                        Collections.emptyList(),
                        constraint,
                        selectPHasContainers,
                        this.schemaProvider,
                        ElementType.vertex,
                        searchQuery.getLimit()),
                null);

        //search appender
        CompositeSearchAppender<CompositeControllerContext> searchAppender = new CompositeSearchAppender<>(CompositeSearchAppender.Mode.all,
                wrap(new IndexSearchAppender()),
                wrap(new SizeSearchAppender(this.configuration)),
                wrap(new PromiseConstraintSearchAppender()),
                wrap(new MustFetchSourceSearchAppender(GlobalConstants.TYPE)),
                wrap(new FilterSourceSearchAppender()));

        searchAppender.append(searchBuilder, context);

        //build
        SearchRequestBuilder searchRequest = searchBuilder.build(client, GlobalConstants.INCLUDE_AGGREGATION);
        SearchHitScrollIterable searchHits = new SearchHitScrollIterable(
                client,
                new ScrollProvisioning.MetricRegistryScrollProvisioning(metricRegistry,searchQuery.getContext()),
                searchRequest,
                orderProviderFactory.build(context),
                searchBuilder.getLimit(),
                searchBuilder.getScrollSize(),
                searchBuilder.getScrollTime()
        );
        if (searchBuilder.isCapped()) {
            searchHits.onLimitPassed(BudgetedSearch.scanCap(searchBuilder.getLimit(), searchQuery.getStepDescriptor()));
        }

        return convert(searchHits, new SearchHitPromiseVertexConverter(graph));
    }


    private Iterator<Element> convert(Iterable<SearchHit> searchHitIterable, ElementConverter<SearchHit, Element> searchHitPromiseVertexConverter) {
        // Q61: a javaslang Iterator, not a Stream: Stream.flatMap keeps its source's head, so every element read
        // stayed in memory until the whole result was read (2,000,000 rows filled a 2 GB heap)
        return javaslang.collection.Iterator.ofAll(searchHitIterable.iterator())
                .flatMap(searchHitPromiseVertexConverter::convert)
                .filter(Objects::nonNull);
    }

    //endregion

    //region Fields
    private Client client;
    private OpensearchGraphConfiguration configuration;
    private UniGraph graph;
    private GraphElementSchemaProvider schemaProvider;
    private SearchOrderProviderFactory orderProviderFactory;
    private MetricRegistry metricRegistry;
    //endregion
}
