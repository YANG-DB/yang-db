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
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.unipop.controller.common.ProfiledSearch;
import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.dispatcher.provision.ScrollProvisioning;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.controller.OpensearchGraphConfiguration;
import com.yangdb.fuse.unipop.controller.common.VertexControllerBase;
import com.yangdb.fuse.unipop.controller.common.appender.*;
import com.yangdb.fuse.unipop.controller.common.context.CompositeControllerContext;
import com.yangdb.fuse.unipop.controller.common.converter.ElementConverter;
import com.yangdb.fuse.unipop.controller.discrete.context.DiscreteVertexFilterControllerContext;
import com.yangdb.fuse.unipop.controller.discrete.converter.DiscreteVertexFilterConverter;
import com.yangdb.fuse.unipop.controller.discrete.converter.VertexSchemaLabels;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.unipop.controller.promise.appender.SizeSearchAppender;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.controller.search.SearchOrderProviderFactory;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalHasStepFinder;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.controller.common.BudgetedSearch;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import com.yangdb.fuse.unipop.predicates.SelectP;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteEdge;
import org.apache.tinkerpop.gremlin.structure.Edge;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.transport.client.Client;
import org.opensearch.search.SearchHit;
import org.unipop.process.predicate.DistinctFilterP;
import org.unipop.query.search.SearchVertexQuery;
import org.unipop.structure.UniGraph;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.yangdb.fuse.unipop.controller.utils.SearchAppenderUtil.wrap;

/**
 * Created by roman.margolis on 26/09/2017.
 * This Search controller is responsible for the edge->vertex (including filter) type documents search (arriving from edge to vertex) pushed down (including predicates) to the engine...
 */
public class DiscreteVertexFilterController extends VertexControllerBase {
    //region Constructors
    public DiscreteVertexFilterController(Client client, OpensearchGraphConfiguration configuration, UniGraph graph, GraphElementSchemaProvider schemaProvider, SearchOrderProviderFactory orderProviderFactory, MetricRegistry metricRegistry) {
        super(labels -> Stream.ofAll(labels).size() == 1 &&
                Stream.ofAll(labels).get(0).equals(GlobalConstants.Labels.PROMISE_FILTER));

        this.client = client;
        this.configuration = configuration;
        this.graph = graph;
        this.schemaProvider = schemaProvider;
        this.orderProviderFactory = orderProviderFactory;
        this.metricRegistry = metricRegistry;
    }
    //endregion

    //region VertexControllerBase Implementation
    @Override
    protected Iterator<Edge> search(SearchVertexQuery searchVertexQuery, Iterable<String> edgeLabels) {
        // F3: a profiled call counts this search under its plan step (the entity the filter is on)
        ProfileScope scope = ProfileScope.current();
        if (scope != null) {
            return ProfiledSearch.search(scope, searchVertexQuery.getStepDescriptor(), () -> filter(searchVertexQuery));
        }
        return filter(searchVertexQuery);
    }

    private Iterator<Edge> filter(SearchVertexQuery searchVertexQuery) {
        if (searchVertexQuery.getVertices().size() == 0){
            throw new UnsupportedOperationException("SearchVertexQuery must receive a non-empty list of vertices getTo start with");
        }

        List<HasContainer> constraintHasContainers = Stream.ofAll(searchVertexQuery.getPredicates().getPredicates())
                .filter(hasContainer -> hasContainer.getKey().toLowerCase().equals(GlobalConstants.HasKeys.CONSTRAINT))
                .toJavaList();
        if (constraintHasContainers.size() > 1){
            throw new UnsupportedOperationException("Single \"" + GlobalConstants.HasKeys.CONSTRAINT + "\" allowed");
        }

        Optional<TraversalConstraint> constraint = Optional.empty();
        if(constraintHasContainers.size() > 0) {
            constraint = Optional.of((TraversalConstraint) constraintHasContainers.get(0).getValue());
        }

        List<HasContainer> selectPHasContainers = Stream.ofAll(searchVertexQuery.getPredicates().getPredicates())
                .filter(hasContainer -> hasContainer.getPredicate().getBiPredicate() != null)
                .filter(hasContainer -> hasContainer.getPredicate().getBiPredicate() instanceof SelectP)
                .toJavaList();

        // only vertices of the filtered type: the search reads its index off the bulk's first vertex, and a vertex of
        // another type must not be matched against a same-id document of the filtered type (Horse 7 vs Dragon 7)
        List<Vertex> vertices = searchVertexQuery.getVertices();
        if (constraint.isPresent()) {
            Set<String> labels = new TraversalValuesByKeyProvider().getValueByKey(constraint.get().getTraversal(), T.label.getAccessor());
            if (!labels.isEmpty()) {
                // a Filter entity (F51.1) is reached as its base: relationships store the base's type. Its base's
                // vertices are checked against the Filter entity's query and come back under its label
                Set<String> accepted = new java.util.HashSet<>(labels);
                labels.forEach(label -> Stream.ofAll(schemaProvider.getVertexSchemas(label))
                        .forEach(schema -> schema.getFilterOf().ifPresent(accepted::add)));
                vertices = Stream.ofAll(vertices).filter(vertex -> accepted.contains(vertex.label())).toJavaList();
            }
        }
        if (vertices.isEmpty()) {
            return Collections.emptyIterator();
        }

        // a vertex whose type has no documents of its own (an entity derived from a field, ROADMAP F21) can't be
        // searched: its id and properties are already on it, so the filter is evaluated in memory
        List<Vertex> derived = Stream.ofAll(vertices)
                .filter(vertex -> Stream.ofAll(schemaProvider.getVertexSchemas(vertex.label())).isEmpty())
                .toJavaList();
        if (derived.isEmpty()) {
            return filterVertices(searchVertexQuery, vertices, constraint, selectPHasContainers);
        }
        Optional<TraversalConstraint> derivedConstraint = constraint;
        List<Edge> passed = Stream.ofAll(derived)
                .filter(vertex -> !derivedConstraint.isPresent() || InMemoryConstraint.test(derivedConstraint.get().getTraversal(), vertex))
                .map(vertex -> (Edge) new DiscreteEdge(vertex.id(), GlobalConstants.Labels.PROMISE_FILTER,
                        vertex, vertex, vertex, this.graph, Collections.emptyMap()))
                .toJavaList();
        List<Vertex> searchable = Stream.ofAll(vertices).filter(vertex -> !derived.contains(vertex)).toJavaList();
        if (searchable.isEmpty()) {
            return passed.iterator();
        }
        Iterator<Edge> searched = filterVertices(searchVertexQuery, searchable, derivedConstraint, selectPHasContainers);
        return Stream.ofAll(passed).appendAll(() -> searched).iterator();
    }
    //endregion

    //region Private Methods
    private Iterator<Edge> filterVertices(
            SearchVertexQuery searchVertexQuery,
            List<Vertex> vertices,
            Optional<TraversalConstraint> constraint,
            List<HasContainer> selectPHasContainers) {
        SearchBuilder searchBuilder = new SearchBuilder();

        CompositeControllerContext context = new CompositeControllerContext.Impl(
                null,
                new DiscreteVertexFilterControllerContext(
                        this.graph,
                        searchVertexQuery.getStepDescriptor(),
                        vertices,
                        constraint,
                        selectPHasContainers,
                        schemaProvider,
                        searchVertexQuery.getLimit()));

        CompositeSearchAppender<CompositeControllerContext> appender =
                new CompositeSearchAppender<>(CompositeSearchAppender.Mode.all,
                        wrap(new SizeSearchAppender(configuration)),
                        wrap(new ConstraintSearchAppender()),
                        wrap(new ElementRoutingSearchAppender()),
                        wrap(new FilterBulkSearchAppender()),
                        wrap(new FilterSourceSearchAppender()),
                        wrap(new FilterSourceRoutingSearchAppender()),
                        wrap(new FilterRoutingSearchAppender()),
                        wrap(new FilterIndexSearchAppender()),
                        wrap(new MustFetchSourceSearchAppender(GlobalConstants.TYPE)),
                        wrap(new SchemaFieldsSourceSearchAppender()),
                        wrap(new NormalizeRoutingSearchAppender(50)),
                        wrap(new NormalizeIndexSearchAppender(100)));

        appender.append(searchBuilder, context);

        SearchRequestBuilder searchRequest = searchBuilder.build(client, GlobalConstants.INCLUDE_AGGREGATION);

        SearchHitScrollIterable searchHits = new SearchHitScrollIterable(
                client,
                new ScrollProvisioning.MetricRegistryScrollProvisioning(metricRegistry,searchVertexQuery.getContext()),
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
        ElementConverter<SearchHit, Edge> converter = new DiscreteVertexFilterConverter(context, profiler, VertexSchemaLabels.indicesOf(client));

        // Q61: a javaslang Iterator, not a Stream: Stream.flatMap keeps its source's head, so every element read
        // stayed in memory until the whole result was read (2,000,000 rows filled a 2 GB heap)
        javaslang.collection.Iterator<Edge> results = javaslang.collection.Iterator.ofAll(searchHits.iterator())
                .flatMap(converter::convert)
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
    //endregion


    //region Fields

    private UniGraph graph;
    private GraphElementSchemaProvider schemaProvider;
    private SearchOrderProviderFactory orderProviderFactory;
    private MetricRegistry metricRegistry;
    private Client client;
    private OpensearchGraphConfiguration configuration;
    //endregion
}
