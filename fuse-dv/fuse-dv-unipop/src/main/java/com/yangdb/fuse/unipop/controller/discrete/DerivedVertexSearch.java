package com.yangdb.fuse.unipop.controller.discrete;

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

import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.converter.SearchHitScrollIterable;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphRedundantPropertySchema;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.Compare;
import org.apache.tinkerpop.gremlin.process.traversal.Contains;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.AndStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.HasStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import org.apache.tinkerpop.gremlin.structure.T;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.opensearch.action.search.SearchRequestBuilder;
import org.opensearch.action.search.SearchResponse;
import org.opensearch.index.query.BoolQueryBuilder;
import org.opensearch.index.query.QueryBuilders;
import org.opensearch.search.SearchHit;
import org.opensearch.search.aggregations.AggregationBuilders;
import org.opensearch.search.aggregations.bucket.terms.Terms;
import org.opensearch.search.aggregations.metrics.TopHits;
import org.opensearch.transport.client.Client;
import org.unipop.process.predicate.ExistsP;
import org.unipop.structure.UniGraph;

import java.util.*;

/**
 * Finds the vertices of an entity that has no documents of its own, an entity derived from a field (ROADMAP F21.4,
 * mapping "Derived"): its ids are the distinct values of the target-id field of the {@code Field} relationships that
 * point at it, its properties the relationship documents' side fields ({@code entityB} redundant properties).
 * <p>
 * One search per such relationship: the relationship's own constraint (which documents are its source entity), the
 * id and simple property conditions translated onto the source's fields, and a {@code terms} aggregation on the id
 * field with the first document of each value for the properties. The full constraint is then applied in memory
 * ({@link InMemoryConstraint}), so a condition that wasn't translated still can't produce a wrong vertex; it only
 * makes the aggregation wider. At most {@link #MAX_VALUES} distinct values are read per relationship.
 */
public final class DerivedVertexSearch {
    public static final int MAX_VALUES = 10000;

    /** @param pointInTime that of a consistent cursor: its indices must include those of the {@link #sources} */
    public DerivedVertexSearch(Client client, UniGraph graph, GraphElementSchemaProvider schemaProvider, Optional<PointInTimes.Handle> pointInTime) {
        this.client = client;
        this.graph = graph;
        this.schemaProvider = schemaProvider;
        this.pointInTime = pointInTime;
    }

    /** the relationships an entity is derived from: their end B is the entity, its id a document field */
    public static List<GraphEdgeSchema> sources(GraphElementSchemaProvider schemaProvider, String label) {
        Map<String, GraphEdgeSchema> sources = new LinkedHashMap<>();
        for (GraphEdgeSchema schema : schemaProvider.getEdgeSchemas()) {
            if (!schema.getEndB().isPresent() || !schema.getEndB().get().getLabel().isPresent()
                    || !schema.getEndB().get().getLabel().get().equals(label) || !schema.getIndexPartitions().isPresent()) {
                continue;
            }
            List<String> idFields = Stream.ofAll(schema.getEndB().get().getIdFields()).toJavaList();
            if (idFields.size() != 1 || idFields.get(0).equals(GlobalConstants._ID)) {
                continue;
            }
            String source = schema.getEndA().flatMap(GraphEdgeSchema.End::getLabel).orElse("");
            // a Filter entity's documents are its base's, and the schema requires the base's own pair (Q89)
            if (Stream.ofAll(schemaProvider.getVertexSchemas(source)).exists(vertex -> vertex.getFilterOf().isPresent())) {
                continue;
            }
            // one per source entity too: a relationship from several types (Log, Span -> Service) shares its indices
            String key = Stream.ofAll(schema.getIndexPartitions().get().getIndices()).mkString(",") + "|" + idFields.get(0)
                    + "|" + source;
            sources.putIfAbsent(key, schema);
        }
        return new ArrayList<>(sources.values());
    }

    /** a derived entity: no vertex schema of its own, the target of at least one Field relationship */
    public static boolean isDerived(GraphElementSchemaProvider schemaProvider, String label) {
        return Stream.ofAll(schemaProvider.getVertexSchemas(label)).isEmpty() && !sources(schemaProvider, label).isEmpty();
    }

    /**
     * Is a search for these labels answered from the relationships alone: a derived entity among them, and none with
     * documents. A label with neither (F47: a class above derived entities) has no vertices of its own.
     */
    public static boolean onlyDerived(GraphElementSchemaProvider schemaProvider, Iterable<String> labels) {
        return Stream.ofAll(labels).exists(label -> isDerived(schemaProvider, label))
                && Stream.ofAll(labels).forAll(label -> Stream.ofAll(schemaProvider.getVertexSchemas(label)).isEmpty());
    }

    public Iterator<Vertex> search(Set<String> labels, Optional<Traversal> constraint, int limit) {
        Map<String, DiscreteVertex> vertices = new LinkedHashMap<>();
        for (String label : labels) {
            for (GraphEdgeSchema source : sources(schemaProvider, label)) {
                collect(label, source, constraint, vertices);
            }
        }
        return Stream.ofAll(vertices.values())
                .filter(vertex -> !constraint.isPresent() || InMemoryConstraint.test(constraint.get(), vertex))
                .take(limit > 0 ? limit : Integer.MAX_VALUE)
                .map(vertex -> (Vertex) vertex)
                .iterator();
    }

    private void collect(String label, GraphEdgeSchema source, Optional<Traversal> constraint, Map<String, DiscreteVertex> vertices) {
        GraphEdgeSchema.End end = source.getEndB().get();
        String idField = end.getIdFields().iterator().next();
        Map<String, String> fieldOf = new HashMap<>();
        for (GraphRedundantPropertySchema property : end.getRedundantProperties()) {
            fieldOf.put(property.getName(), property.getPropertyRedundantName());
        }

        BoolQueryBuilder query = QueryBuilders.boolQuery().filter(QueryBuilders.existsQuery(idField));
        conditions(source.getConstraint().getTraversalConstraint()).forEach(c -> translate(c, null, query, fieldOf, idField));
        constraint.ifPresent(traversal -> conditions(traversal).forEach(c -> translate(c, label, query, fieldOf, idField)));

        List<String> include = new ArrayList<>(fieldOf.values());
        include.add(idField);
        SearchRequestBuilder search = client.prepareSearch(Stream.ofAll(source.getIndexPartitions().get().getIndices()).toJavaArray(String.class))
                .setQuery(query)
                .setSize(0)
                .addAggregation(AggregationBuilders.terms("ids").field(idField).size(MAX_VALUES)
                        .subAggregation(AggregationBuilders.topHits("first").size(1)
                                .fetchSource(com.yangdb.fuse.unipop.controller.utils.map.MapHelper.sourcePaths(include), null)));
        pointInTime.ifPresent(pit -> SearchHitScrollIterable.readPointInTime(search, pit));
        SearchResponse response = search.get();
        Terms ids = response.getAggregations().get("ids");
        BudgetScope scope = BudgetScope.current();
        if (scope != null && scope.isAggregate() && ids.getSumOfOtherDocCounts() > 0) {
            scope.flag(BudgetBreach.DERIVED_VALUES, MAX_VALUES, label); // F18: a count over the values read is too low
        }
        for (Terms.Bucket bucket : ids.getBuckets()) {
            String id = bucket.getKeyAsString();
            Map<String, Object> properties = new HashMap<>();
            SearchHit[] first = ((TopHits) bucket.getAggregations().get("first")).getHits().getHits();
            if (first.length > 0) {
                Map<String, Object> document = first[0].getSourceAsMap();
                fieldOf.forEach((property, field) -> {
                    Object value = document.get(field);
                    if (value != null) properties.put(property, value);
                });
            }
            // the first relationship that has this id supplies its properties
            vertices.putIfAbsent(label + "|" + id, new DiscreteVertex(id, label, graph, properties));
        }
    }

    /** the has-conditions of a constraint that apply to every match: top level, and inside and(...) */
    @SuppressWarnings("unchecked")
    private static List<HasContainer> conditions(Traversal<?, ?> traversal) {
        List<HasContainer> conditions = new ArrayList<>();
        for (Step<?, ?> step : traversal.asAdmin().getSteps()) {
            if (step instanceof HasStep) {
                conditions.addAll(((HasStep<?>) step).getHasContainers());
            } else if (step instanceof AndStep) {
                for (Traversal.Admin<?, ?> child : ((AndStep<?>) step).getLocalChildren()) {
                    conditions.addAll(conditions(child));
                }
            }
        }
        return conditions;
    }

    /**
     * Narrows the search with a condition that can be expressed on the source's fields: an id (T.id or the "id"
     * property) on the id field, a property on its side field, a source constraint's exists / type. Anything else is
     * left to the in-memory check.
     */
    private static void translate(HasContainer condition, String label, BoolQueryBuilder query, Map<String, String> fieldOf, String idField) {
        String key = condition.getKey();
        if (key.equals(T.label.getAccessor())) {
            if (label == null) { // the source's own constraint: documents with a type field
                values(condition).ifPresent(values -> query.filter(QueryBuilders.termsQuery(GlobalConstants.TYPE, values)));
            }
            return;
        }
        if (condition.getPredicate() instanceof ExistsP) {
            query.filter(QueryBuilders.existsQuery(key));
            return;
        }
        if (label == null) {
            return;
        }
        String field = key.equals(T.id.getAccessor()) || key.equals(GlobalConstants.ID) ? idField : fieldOf.get(key);
        if (field == null) {
            return;
        }
        String target = field;
        values(condition).ifPresent(values -> query.filter(QueryBuilders.termsQuery(target, values)));
    }

    /** the values of an eq / within condition, if it is one */
    private static Optional<Collection<?>> values(HasContainer condition) {
        if (condition.getPredicate() == null) {
            return Optional.empty();
        }
        Object value = condition.getPredicate().getValue();
        if (condition.getBiPredicate() == Compare.eq && value != null) {
            return Optional.of(Collections.singletonList(value));
        }
        if (condition.getBiPredicate() == Contains.within && value instanceof Collection) {
            return Optional.of((Collection<?>) value);
        }
        return Optional.empty();
    }

    private final Client client;
    private final UniGraph graph;
    private final GraphElementSchemaProvider schemaProvider;
    private final Optional<PointInTimes.Handle> pointInTime;
}
