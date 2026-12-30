package org.unipop.process.vertex;

/*-
 * #%L
 * unipop-core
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

/*-
 *
 * UniGraphVertexStep.java - unipop-core - yangdb - 2,016
 * org.codehaus.mojo-license-maven-plugin-1.16
 * $Id$
 * $HeadURL$
 * %%
 * Copyright (C) 2016 - 2019 yangdb   ------ www.yangdb.org ------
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
 *
 */

import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.step.Profiling;
import org.apache.tinkerpop.gremlin.process.traversal.util.MutableMetrics;
import org.apache.tinkerpop.gremlin.structure.util.Attachable;
import org.javatuples.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.unipop.process.bulk.DistinctBulkIterator;
import org.unipop.process.UniPredicatesStep;
import org.unipop.process.order.Orderable;
import org.unipop.query.StepDescriptor;
import org.unipop.process.predicate.ReceivesPredicatesHolder;
import org.apache.tinkerpop.gremlin.process.traversal.*;
import org.apache.tinkerpop.gremlin.process.traversal.step.map.VertexStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.*;
import org.apache.tinkerpop.gremlin.process.traversal.traverser.TraverserRequirement;
import org.apache.tinkerpop.gremlin.structure.*;
import org.apache.tinkerpop.gremlin.structure.util.StringFactory;
import org.apache.tinkerpop.gremlin.util.iterator.EmptyIterator;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.predicates.PredicatesHolder;
import org.unipop.query.predicates.PredicatesHolderFactory;
import org.unipop.query.search.DeferredVertexQuery;
import org.unipop.query.search.SearchVertexQuery;
import org.unipop.schema.reference.DeferredVertex;
import org.unipop.structure.UniEdge;
import org.unipop.structure.UniGraph;
import org.unipop.structure.UniVertex;

import java.util.function.Supplier;
import java.util.*;

public class UniGraphVertexStep<E extends Element> extends UniPredicatesStep<Vertex, E> implements ReceivesPredicatesHolder<Vertex, E>, Orderable, Profiling {
    private static final Logger logger = LoggerFactory.getLogger(UniGraphVertexStep.class);

    private final boolean returnsVertex;
    private final Direction direction;
    private Class<E> returnClass;
    private String[] edgeLabels = new String[0];
    private int limit;
    private PredicatesHolder predicates = PredicatesHolderFactory.empty();
    private StepDescriptor stepDescriptor;
    private List<SearchVertexQuery.SearchVertexController> controllers;
    private List<DeferredVertexQuery.DeferredVertexController> deferredVertexControllers;
    private List<Pair<String, Order>> orders;

    public UniGraphVertexStep(VertexStep<E> vertexStep, UniGraph graph, ControllerManager controllerManager) {
        super(vertexStep.getTraversal(), graph);
        vertexStep.getLabels().forEach(this::addLabel);
        this.direction = vertexStep.getDirection();
        this.returnClass = vertexStep.getReturnClass();
        this.returnsVertex = vertexStep.returnsVertex();
        if (vertexStep.getEdgeLabels().length > 0) {
            this.edgeLabels = vertexStep.getEdgeLabels();
            HasContainer labelsPredicate = new HasContainer(T.label.getAccessor(), P.within(vertexStep.getEdgeLabels()));
            this.predicates = PredicatesHolderFactory.predicate(labelsPredicate);
        } else this.predicates = PredicatesHolderFactory.empty();
        this.controllers = controllerManager.getControllers(SearchVertexQuery.SearchVertexController.class);
        this.deferredVertexControllers = controllerManager.getControllers(DeferredVertexQuery.DeferredVertexController.class);
        this.stepDescriptor = new StepDescriptor(this);
        limit = -1;

        this.controllers.forEach(controller -> controller.setProfiler(this.profiler));
    }

    @Override
    protected Iterator<Traverser.Admin<E>> process() {
        Supplier<Supplier<Integer>> sizes = bulkSizes();
        // Q61: a javaslang Iterator, not a Stream: Stream.flatMap keeps its source's head, so every element read
        // stayed in memory until the whole result was read (2,000,000 rows filled a 2 GB heap)
        return javaslang.collection.Iterator.ofAll(new DistinctBulkIterator<>(starts, (e) -> e.get().id(), sizes))
                .flatMap(bulk -> (Iterable<Traverser.Admin<E>>) () -> process(bulk));
    }

    @Override
    protected Iterator<Traverser.Admin<E>> process(List<Traverser.Admin<Vertex>> traversers) {
        // vertices of different types may share an id (Person 7, Horse 7, Dragon 7): identity is type + id
        Map<Object, List<Traverser<Vertex>>> idToTraverser = new LinkedHashMap<>(traversers.size());
        Map<Object, Vertex> vertices = new LinkedHashMap<>(this.bulkSizeSupplierFactory.get().get());
        traversers.forEach(traverser -> {
            Vertex vertex = traverser.get();
            List<Traverser<Vertex>> traverserList = idToTraverser.computeIfAbsent(vertexKey(vertex), k -> new ArrayList<>(1));
            traverserList.add(traverser);
            vertices.put(vertexKey(vertex), vertex);
        });

        String context = this.traversal.asAdmin().getSideEffects().getOrCreate("context", () -> "Generic");

        // one query per vertex type: controllers look bulk vertices up by id and take the type from the first one
        Map<String, List<Vertex>> verticesByLabel = new LinkedHashMap<>();
        vertices.values().forEach(vertex -> verticesByLabel.computeIfAbsent(vertex.label(), k -> new ArrayList<>()).add(vertex));

        Iterator<Traverser.Admin<E>> traversersIterator = Stream.ofAll(verticesByLabel.values())
                .map(uniqueVertices -> !returnsVertex ?
                        new SearchVertexQuery(Edge.class, uniqueVertices, direction, predicates, limit, propertyKeys, orders, context, stepDescriptor) :
                        new SearchVertexQuery(Edge.class, uniqueVertices, direction, predicates, -1, propertyKeys, null, context, stepDescriptor))
                .flatMap(vertexQuery -> Stream.ofAll(this.controllers)
                        .map(controller -> controller.search(vertexQuery))
                        .flatMap(iterator -> () -> iterator))
                .flatMap(edge -> toTraversers(edge, idToTraverser))
                .iterator();

        if (!this.returnsVertex || (propertyKeys != null && propertyKeys.size() == 0))
            return traversersIterator;
        return getTraversersWithProperties(traversersIterator);
    }

    private Iterator<Traverser.Admin<E>> getTraversersWithProperties(Iterator<Traverser.Admin<E>> traversers) {
        List<Traverser.Admin<E>> copyTraversers = Stream.ofAll(() -> traversers).toJavaList(); // ConversionUtils.asStream(traversers).collect(Collectors.toList());

        List<DeferredVertex> deferredVertices = Stream.ofAll(copyTraversers)
                .map(Attachable::get)
                .filter(vertex -> vertex instanceof DeferredVertex)
                .map(vertex -> ((DeferredVertex) vertex))
                .filter(DeferredVertex::isDeferred)
                .toJavaList();

        if (deferredVertices.size() > 0) {
            DeferredVertexQuery query = new DeferredVertexQuery(deferredVertices, propertyKeys, orders, this.stepDescriptor);
            deferredVertexControllers.stream().forEach(controller -> controller.fetchProperties(query));
        }
        return copyTraversers.iterator();
    }

    private Iterable<Traverser.Admin<E>> toTraversers(Edge edge, Map<Object, List<Traverser<Vertex>>> traversers) {
        List<Traverser.Admin<E>> newTraversers = new ArrayList<>();
        Object expandedFrom = expandedEndKey(edge);

        edge.vertices(direction).forEachRemaining(originalVertex -> {
            if (expandedFrom != null && !expandedFrom.equals(vertexKey(originalVertex))) {
                return;
            }
            List<Traverser<Vertex>> vertexTraversers = traversers.get(vertexKey(originalVertex));
            if (vertexTraversers != null) {
                for (Traverser<Vertex> vertexTraverser : vertexTraversers) {
                    E result = getReturnElement(edge, originalVertex);
                    newTraversers.add(vertexTraverser.asAdmin().split(result, this));
                }
            }
        });

        return newTraversers;

        /*return Stream.ofAll(() -> edge.vertices(direction))
                .flatMap(originalVertex -> {
                    List<Traverser<Vertex>> vertexTraversers = traversers.get(originalVertex.id());
                    if (vertexTraversers == null) {
                        return null;
                    }

                    return Stream.ofAll(vertexTraversers).map(vertexTraverser -> {
                        E result = getReturnElement(edge, originalVertex);
                        return vertexTraverser.asAdmin().split(result, this);
                    });
                }).filter(Objects::nonNull);*/
    }

    /**
     * An undirected step ({@code bothE}) attaches an edge to every end of it that is in the bulk. An edge read from a
     * document that names its other end ({@link UniEdge#otherVertex()}) was read for the end opposite that one only:
     * attached to its other end as well, the path would come back to the vertex it started from (KNOWN_ISSUES Q37: a Fire
     * between two dragons of one bulk bound both pattern ends to the same dragon). Returns the key of the end the edge
     * was expanded from, or null to keep every end (a directed step, no recorded other end, or a self-loop).
     */
    private Object expandedEndKey(Edge edge) {
        if (direction != Direction.BOTH || !(edge instanceof UniEdge) || ((UniEdge) edge).otherVertex() == null) {
            return null;
        }
        Object outKey = vertexKey(edge.outVertex());
        Object inKey = vertexKey(edge.inVertex());
        Object otherKey = vertexKey(((UniEdge) edge).otherVertex());
        if (outKey.equals(inKey)) {
            return null;
        }
        if (otherKey.equals(inKey)) {
            return outKey;
        }
        if (otherKey.equals(outKey)) {
            return inKey;
        }
        return null;
    }

    /** vertices of different types may share an id, so the key is type and id */
    public static Object vertexKey(Element vertex) {
        return vertex.label() + "\u0000" + vertex.id();
    }

    private E getReturnElement(Edge edge, Vertex originalVertex) {
        if (!this.returnsVertex) return (E) edge;
        return (E) UniVertex.vertexToVertex(originalVertex, edge, this.direction);
    }

    @Override
    public void reset() {
        super.reset();
        this.results = EmptyIterator.instance();
    }

    @Override
    public String toString() {
        return StringFactory.stepString(this, this.direction, Arrays.asList(this.edgeLabels), this.returnClass.getSimpleName().toLowerCase());
    }

    @Override
    public Set<TraverserRequirement> getRequirements() {
        return Collections.singleton(TraverserRequirement.OBJECT);
    }

    @Override
    public void addPredicate(PredicatesHolder predicatesHolder) {
        this.predicates = PredicatesHolderFactory.and(this.predicates, predicatesHolder);
    }

    @Override
    public PredicatesHolder getPredicates() {
        return predicates;
    }

    @Override
    public void setLimit(int limit) {
        this.limit = limit;
    }

    @Override
    public void setMetrics(MutableMetrics metrics) {
        this.stepDescriptor = new StepDescriptor(this, metrics);
    }

    @Override
    public void setOrders(List<Pair<String, Order>> orders) {
        this.orders = orders;
    }

    public Class<E> getReturnClass() {
        return returnClass;
    }

    public Direction getDirection() {
        return direction;
    }
}
