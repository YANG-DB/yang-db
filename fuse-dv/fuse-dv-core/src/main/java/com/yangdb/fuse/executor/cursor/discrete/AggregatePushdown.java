package com.yangdb.fuse.executor.cursor.discrete;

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

import com.yangdb.fuse.dispatcher.provision.PointInTimes;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.projection.ProjectionAggregator;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Column;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Function;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.profile.ProfileScope;
import com.yangdb.fuse.unipop.controller.discrete.DerivedVertexSearch;
import com.yangdb.fuse.unipop.controller.discrete.VertexGroups;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalHasStepFinder;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.predicates.SelectP;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementPropertySchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.SchemaFields;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.NestedIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.Compare;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.HasStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.map.EdgeOtherVertexStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.map.GraphStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.map.PathStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.map.VertexStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.apache.tinkerpop.gremlin.structure.T;
import org.opensearch.ExceptionsHelper;
import org.opensearch.OpenSearchException;
import org.opensearch.cluster.metadata.MappingMetadata;
import org.opensearch.search.aggregations.metrics.Stats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.unipop.process.predicate.Text;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * F18: the groups of an aggregate over one node, or over one hop from a node to an entity derived from a field of its
 * documents, computed by OpenSearch ({@link VertexGroups}) and not from the matches. In such a hop each document of the
 * node with a value in the field is one match, because the derived end has no document that could be missing. The
 * table must be the one the fold ({@link AggregateCursor}) makes, which reads the documents. So a query, a mapping, a
 * document or a value for which that isn't certain is left to the fold, and the log says why. One difference is allowed:
 * the last digits of a sum or avg of decimals ({@link #sameLeadingDigits}). The rules are in
 * docs/revival/F18_AGGREGATIONS_DESIGN.md, 4.3.
 */
final class AggregatePushdown {
    private static final Logger logger = LoggerFactory.getLogger(AggregatePushdown.class);
    /** the settings of a field that don't make its indexed value another than the document's */
    private static final Set<String> HARMLESS = Set.of("type", "format", "index", "store", "doc_values", "fields", "norms",
            "index_options", "similarity", "eager_global_ordinals", "split_queries_on_whitespace", "coerce", "ignore_malformed",
            "boost", "meta");
    private static final String MAX_BUCKETS = "search.max_buckets";
    /** from here on a double, which is how a document's decimals are read, can't hold every whole number */
    static final long EXACT_IN_A_DOUBLE = 1L << 53;
    /** how many times larger than a sum of decimals its numbers may be together, signs aside */
    private static final double MOST_CANCELLED = 1e6;
    private static final Pattern DECIMAL = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?");
    private static final Pattern WHOLE = Pattern.compile("0|-?[1-9]\\d*");

    /**
     * a column with a sum, avg, min or max
     *
     * @param field its place in {@link #measured}
     * @param type  its ontology type
     */
    private record Measured(int field, String type) {
    }

    /** @param mapping the one index the query's node, and its relationship, are read from */
    static AggregatePushdown of(TraversalCursorContext context, MappingMetadata mapping) {
        AggregatePushdown pushdown = new AggregatePushdown(context);
        pushdown.why = pushdown.resolve(mapping);
        return pushdown;
    }

    private AggregatePushdown(TraversalCursorContext context) {
        this.context = context;
        this.columns = context.getQueryResource().getAsgQuery().getAggregation().getColumns();
    }

    /** one row per group, in no order; empty when the fold must count them */
    Optional<List<List<Object>>> groups(long maxGroups) {
        List<List<Object>> rows = why == null ? count(maxGroups) : null;
        if (rows == null) {
            logger.info("query {}: the aggregate reads the matches, OpenSearch doesn't compute it: {}",
                    context.getQueryResource().getQueryMetadata().getId(), why);
        }
        return Optional.ofNullable(rows);
    }

    //region The query and the mapping
    /** finds the node's condition and the field of each property; returns why that can't be done, else null */
    private String resolve(MappingMetadata mapping) {
        List<TraversalConstraint> constraints = new ArrayList<>(); // in the plan's order: node, or node, relationship, node
        List<String> tags = new ArrayList<>();
        List<Direction> hops = new ArrayList<>();
        for (Step<?, ?> step : context.getTraversal().asAdmin().getSteps()) {
            if (step instanceof HasStep) {
                for (HasContainer has : ((HasStep<?>) step).getHasContainers()) {
                    if (GlobalConstants.HasKeys.CONSTRAINT.equals(has.getKey()) && has.getBiPredicate() == Compare.eq) {
                        constraints.add((TraversalConstraint) has.getValue());
                    } else if (!(has.getBiPredicate() instanceof SelectP)) {
                        return "the search of a node is ordered";
                    }
                }
            } else if (step instanceof VertexStep) {
                if (!Arrays.asList(((VertexStep<?>) step).getEdgeLabels()).contains(GlobalConstants.Labels.PROMISE_FILTER)) {
                    hops.add(((VertexStep<?>) step).getDirection());
                }
            } else if (step instanceof GraphStep || step instanceof EdgeOtherVertexStep) {
                tags.addAll(step.getLabels());
            } else if (!(step instanceof PathStep)) {
                return "the plan does more than search nodes and follow a relationship";
            }
        }
        if (hops.size() > 1 || hops.contains(Direction.BOTH) || constraints.size() != 2 * hops.size() + 1 || tags.size() != hops.size() + 1) {
            return "the plan is not one node, or one directed hop, with one condition each";
        }
        int from = hops.contains(Direction.IN) ? 2 : 0; // the plan may start at either end
        node = constraints.get(from);
        tag = tags.get(from / 2);
        if (new TraversalHasStepFinder(step -> step.getHasContainers().stream()
                .anyMatch(has -> has.getBiPredicate() == Text.TextPredicate.KNN)).getValue(node.getTraversal()).iterator().hasNext()) {
            return "knn picks its nodes per shard";
        }
        Set<String> labels = labels(node);
        List<GraphVertexSchema> schemas = SchemaFields.vertexSchemas(context.getSchemaProvider(), labels);
        if (labels.size() != 1 || schemas.size() != 1
                || schemas.get(0).getIndexPartitions().orElse(null) instanceof NestedIndexPartitions) {
            return "the node is not of one type with documents of its own";
        }
        Map<String, Object> fields = mapping.sourceAsMap();
        // _source leaves values out, _routing allows an id twice, _field_names hides which documents have a routing value
        if (fields.keySet().stream().anyMatch(setting -> setting.startsWith("_") && !setting.equals("_meta")) || mapping.source().string().contains("\"copy_to\"")) {
            return "the index's mapping changes _source, _routing or _field_names, or copies values";
        }
        if (!hops.isEmpty()) {
            String refusal = hop(schemas.get(0), constraints.get(1), constraints.get(2 - from), fields);
            if (refusal != null) {
                return refusal;
            }
            endTag = tags.get(1 - from / 2);
        }
        Set<String> renamed = SchemaFields.renames(schemas).keySet();
        Ontology.Accessor ontology = new Ontology.Accessor(context.getOntology());
        for (Column column : columns) {
            if (column.getProperty() == null) {
                continue;
            }
            Property property = ontology.property(column.getProperty()).orElse(null);
            if (end != null && !column.getTag().equals(tag)) {
                String field = property == null || !column.getTag().equals(endTag) ? null : endField(fields, property, column);
                if (field == null) {
                    return "'" + column.getProperty() + "' is not the id of the derived end, nor a text the end is grouped by";
                }
                if (!column.isKey()) {
                    counted.add(field);
                    continue;
                }
                if (GlobalConstants.ID.equals(property.getName())) {
                    endId = keys.size();
                } else {
                    endProperties.add(keys.size());
                }
                keys.add(field);
                types.add("STRING");
                continue;
            }
            if (end != null && schemas.get(0).getIdField().isPresent()) {
                return "two documents may have one id in the field '" + schemas.get(0).getIdField().get() + "', and a match has the properties of one of them";
            }
            String field = property == null || !property.getName().equals(property.getpType()) || renamed.contains(property.getName())
                    ? null : field(fields, property.getName(), property.getType(), column.getFunction() != Function.count && !isTotal(column.getFunction()));
            if (field == null) {
                return "the indexed values of '" + column.getProperty() + "' may not be those of the documents";
            }
            if (column.isKey()) {
                keys.add(field);
                types.add(property.getType().toUpperCase());
            } else if (column.getFunction() == Function.count) {
                counted.add(field);
            } else {
                if (!measured.contains(field)) {
                    measured.add(field);
                }
                measures.put(column, new Measured(measured.indexOf(field), property.getType().toUpperCase()));
            }
        }
        if (endProperties.isEmpty()) {
            return null;
        }
        // the engine takes an end's properties from the first document that has its id or from each match's own, as the
        // plan goes. The groups of each id show whether its documents agree, if they are all counted
        if (endId < 0 || !everyDocumentOfTheEnd) {
            return "the documents of a derived end that aren't in its group may give it other properties";
        }
        // the engine then reads the relationship from the node's fetched fields, which leave the end's properties out
        return columns.stream().anyMatch(column -> tag.equals(column.getTag()) && ids.get(0).equals(column.getProperty()))
                ? "the field of the derived end's id is also a returned property of the node" : null;
    }

    private static Set<String> labels(TraversalConstraint constraint) {
        return new TraversalValuesByKeyProvider().getValueByKey(constraint.getTraversal(), T.label.getAccessor());
    }

    private static boolean onlyLabel(TraversalConstraint constraint) {
        return !new TraversalHasStepFinder(step -> step.getHasContainers().stream()
                .anyMatch(has -> !T.label.getAccessor().equals(has.getKey()))).getValue(constraint.getTraversal()).iterator().hasNext();
    }

    /**
     * finds the end of a hop whose relationship is a field of the node's own document and whose far node is derived from
     * that field; returns why it isn't such a hop, or not one that can be counted by documents, else null
     */
    private String hop(GraphVertexSchema source, TraversalConstraint relationship, TraversalConstraint target, Map<String, Object> mapping) {
        Set<String> relationships = labels(relationship);
        Set<String> targets = labels(target);
        if (relationships.size() != 1 || targets.size() != 1
                || !DerivedVertexSearch.isDerived(context.getSchemaProvider(), targets.iterator().next())) {
            return "the hop doesn't end at one type of entity derived from a field";
        }
        if (!onlyLabel(relationship) || !onlyLabel(target)) {
            return "the relationship or the derived end has a condition";
        }
        Optional<String> idField = source.getIdField();
        if (idField.isPresent() && (!onlyLabel(node) || source.getFilterOf().isPresent())) {
            return "two documents may have one id in the field '" + idField.get() + "', and a condition then holds for both";
        }
        // a document whose type field names another entity is that entity, though it has the id field. Unless the mapping
        // takes in new fields, a document may have a type that the mapping doesn't show
        if (idField.isPresent() && (ProjectionAggregator.field(mapping, GlobalConstants.TYPE) != null
                || !Set.of("true", "strict").contains(String.valueOf(mapping.getOrDefault("dynamic", true))))) {
            return "a document may be of another type than '" + source.getLabel() + "'";
        }
        List<GraphEdgeSchema> schemas = new ArrayList<>();
        context.getSchemaProvider().getEdgeSchemas(source.getLabel(), Direction.OUT, relationships.iterator().next()).forEach(schemas::add);
        if (schemas.size() != 1
                || !schemas.get(0).getEndB().get().getLabel().equals(Optional.of(targets.iterator().next()))
                || !ids(schemas.get(0).getEndA().get()).equals(Collections.singletonList(idField.orElse(GlobalConstants._ID)))) {
            return "the relationship is not one field of the node's document";
        }
        // the engine reads the relationship from its own index, which may be a filtered alias of the node's
        if (!indices(schemas.get(0).getIndexPartitions()).equals(indices(source.getIndexPartitions()))) {
            return "the relationship is read from another index or alias than the node";
        }
        end = schemas.get(0).getEndB().get();
        List<GraphEdgeSchema> sources = DerivedVertexSearch.sources(context.getSchemaProvider(), targets.iterator().next());
        everyDocumentOfTheEnd = onlyLabel(node) && source.getFilterOf().isEmpty()
                && sources.size() == 1 && sources.get(0).getLabel().equals(schemas.get(0).getLabel());
        ids.addAll(ids(end));
        idField.ifPresent(ids::add);
        // the engine reads the field itself, not a sub-field
        if (new HashSet<>(ids).size() != ids.size() || !ids.stream().allMatch(id -> id.equals(field(mapping, id, "STRING", true)))) {
            return "the indexed ids " + ids + " may not be those of the documents";
        }
        return null;
    }

    private static Set<String> indices(Optional<IndexPartitions> partitions) {
        Set<String> indices = new HashSet<>();
        partitions.ifPresent(p -> p.getIndices().forEach(indices::add));
        return indices;
    }

    private static List<String> ids(GraphEdgeSchema.End end) {
        List<String> fields = new ArrayList<>();
        end.getIdFields().forEach(fields::add);
        return fields;
    }

    /** the field of the node's document that holds the derived end's id, or a text to group by; null for any other */
    private String endField(Map<String, Object> mapping, Property property, Column column) {
        if (GlobalConstants.ID.equals(property.getName())) {
            return ids.get(0);
        }
        // the fold reads other types by the mapping of a field with the property's own name, which this one hasn't
        // and an entity's type is its own, whatever the document says
        if (!column.isKey() || GlobalConstants.TYPE.equals(property.getName()) || property.getType() == null
                || !Set.of("STRING", "TEXT").contains(property.getType().toUpperCase())) {
            return null;
        }
        return end.getRedundantProperty(new GraphElementPropertySchema.Impl(property.getName(), property.getType()))
                .map(copy -> field(mapping, copy.getPropertyRedundantName(), property.getType(), true)).orElse(null);
    }

    /**
     * the field whose indexed value is the value of this name in the document, or null
     *
     * @param ontologyType the type of the property
     * @param value        the value itself is in the answer, not only added to others or counted
     */
    @SuppressWarnings("unchecked")
    private static String field(Map<String, Object> mapping, String name, String ontologyType, boolean value) {
        Map<String, Object> field = ProjectionAggregator.field(mapping, name);
        if (field == null || ontologyType == null || name.contains(".")
                || name.equals(GlobalConstants.ID) || name.equals(GlobalConstants.TYPE)) {
            return null;
        }
        if ("text".equals(field.get("type"))) {
            Object exact = field.get("fields") instanceof Map ? ((Map<String, Object>) field.get("fields")).get("keyword") : null;
            if (!(exact instanceof Map)) {
                return null;
            }
            field = (Map<String, Object>) exact;
            name = name + ".keyword";
        }
        if (!HARMLESS.containsAll(field.keySet()) || "false".equals(String.valueOf(field.get("doc_values")))) {
            return null;
        }
        String type = String.valueOf(field.get("type"));
        switch (ontologyType.toUpperCase()) {
            case "STRING":
            case "TEXT":
                return "keyword".equals(type) ? name : null;
            case "INT":
            case "LONG":
                return AggregateCursor.WHOLE_NUMBERS.contains(type) ? name : null;
            case "DOUBLE":
                return "double".equals(type) ? name : null;
            case "FLOAT": // a value near the middle of two floats may round another way in the document's reader
                return "float".equals(type) && !value ? name : null;
            case "DATE":
                return "date".equals(type) && !readsDecimals(String.valueOf(field.get("format"))) ? name : null;
            default:
                return null;
        }
    }
    /**
     * a pattern such as {@code yyyy.MM} reads the number 2020.10 as October, but the document's reader returns 2020.1. One
     * with another separator reads no number, and the epoch formats read both as one
     */
    static boolean readsDecimals(String format) {
        return Arrays.stream(format.split("\\|\\|")).anyMatch(pattern -> pattern.contains(".") && !pattern.matches(".*[-:/ '].*"));
    }
    //endregion

    //region The answer
    /** the rows, or null with {@link #why} set */
    private List<List<Object>> count(long maxGroups) {
        // one more than the limit shows that there are more; OpenSearch's default limit on buckets is the ceiling
        int size = (int) Math.min(maxGroups, AggregateCursor.MAX_GROUPS_CEILING - 1) + 1;
        Supplier<VertexGroups.Answer> search = () -> VertexGroups.count(context.getClient(), context.getSchemaProvider(), node,
                PointInTimes.get(PointInTimes.cursorContext(context.getQueryResource().getQueryMetadata().getId(), context.getCursorId())),
                ids, keys, counted, measured, size);
        ProfileScope profile = ProfileScope.current();
        VertexGroups.Answer answer;
        try {
            answer = profile == null ? search.get() : profile.inStep(tag, search);
        } catch (OpenSearchException e) {
            // by its text: the REST client doesn't keep the type of this error
            if (!ExceptionsHelper.stackTrace(e).contains(MAX_BUCKETS)) {
                throw e;
            }
            why = "the cluster's " + MAX_BUCKETS + " is lower than " + size;
            return null;
        }
        if (!keys.isEmpty() && answer.groups().size() >= size) {
            why = "there are more groups than " + AggregateCursor.MAX_GROUPS_CONFIG;
            return null;
        }
        if (answer.unproven() != null) {
            why = answer.unproven();
            return null;
        }
        List<List<Object>> rows = new ArrayList<>();
        Map<Object, List<Object>> ends = new HashMap<>();
        for (VertexGroups.Group group : answer.groups()) {
            if (!endProperties.isEmpty()) {
                List<Object> properties = endProperties.stream().map(group.key()::get).collect(Collectors.toList());
                List<Object> others = ends.putIfAbsent(group.key().get(endId), properties);
                if (others != null && !others.equals(properties)) {
                    why = "the documents give the derived end " + group.key().get(endId) + " several values of a property";
                    return null;
                }
            }
            for (int i = 0; i < types.size(); i++) {
                if (!sameInDocument(group.key().get(i), types.get(i)) || i == endId && decimal(group.key().get(i))) {
                    why = "the documents may write the key " + group.key().get(i) + " in another way";
                    return null;
                }
            }
            for (Map.Entry<Column, Measured> measure : measures.entrySet()) {
                Stats stats = group.measures().get(measure.getValue().field()).stats();
                if (!isDecimal(measure.getValue().type())) {
                    if (!exact(stats, measure.getKey().getFunction())) {
                        why = "OpenSearch may round a number of '" + measure.getKey().getName() + "', it reaches 2^53";
                        return null;
                    }
                } else if (isTotal(measure.getKey().getFunction()) && !sameLeadingDigits(stats)) {
                    why = "the decimals of '" + measure.getKey().getName() + "' nearly cancel out, or pass the range of a double";
                    return null;
                }
            }
            rows.add(row(group));
        }
        return rows;
    }

    /**
     * the documents with this indexed value all have the one key in the fold. A number in a text field is indexed as the
     * document writes it ({@code 1.10}) and read as a number ({@code 1.1}); a whole number written as a decimal is read as
     * a double; and 0.0 and -0.0 are two indexed values
     */
    static boolean sameInDocument(Object key, String type) {
        if (key == null) {
            return true;
        }
        switch (type) {
            case "STRING":
            case "TEXT":
                String text = key.toString();
                return WHOLE.matcher(text).matches() || !DECIMAL.matcher(text).matches()
                        || Double.valueOf(text).toString().equals(text);
            case "INT":
            case "LONG":
                long number = ((Number) key).longValue();
                return number > -EXACT_IN_A_DOUBLE && number < EXACT_IN_A_DOUBLE;
            case "DOUBLE":
                return !Double.valueOf(((Number) key).doubleValue()).equals(-0.0);
            default:
                return true;
        }
    }

    /** the engine finds no end by an id that a document writes as a decimal, and the index doesn't show how it is written */
    private static boolean decimal(Object id) {
        return DECIMAL.matcher(id.toString()).matches() && !WHOLE.matcher(id.toString()).matches();
    }

    private static boolean isTotal(Function function) {
        return function == Function.sum || function == Function.avg;
    }

    private static boolean isDecimal(String type) {
        return "DOUBLE".equals(type) || "FLOAT".equals(type);
    }

    /** no whole number was rounded: OpenSearch computes in doubles */
    static boolean exact(Stats stats, Function function) {
        if (stats.getCount() == 0) {
            return true;
        }
        return (isTotal(function) ? magnitude(stats) : largest(stats)) < EXACT_IN_A_DOUBLE;
    }

    /**
     * OpenSearch's sum of decimals differs from the exact one in its last digits only. It adds with a correction (Kahan)
     * in each shard and again over the shards, so the error is at most about 2^-50 of the numbers' magnitude. Next to a sum
     * that is up to {@link #MOST_CANCELLED} times smaller, that is less than 1e-9 of it; next to one of numbers of one sign,
     * about 1e-15. The numbers are the indexed ones: a {@code float} may be one 32-bit step from the one the fold reads, if
     * the document writes it with many digits, near the middle of two
     */
    static boolean sameLeadingDigits(Stats stats) {
        return Double.isFinite(stats.getSum()) && magnitude(stats) / MOST_CANCELLED <= Math.abs(stats.getSum());
    }

    /**
     * the most that the numbers add up to, signs aside, and so at any point on the way to their sum: for numbers of one
     * sign that is the sum; for others the bound is that all are as large as the largest
     */
    private static double magnitude(Stats stats) {
        return stats.getMin() >= 0 || stats.getMax() <= 0 ? Math.abs(stats.getSum()) : largest(stats) * stats.getCount();
    }

    private static double largest(Stats stats) {
        return Math.max(Math.abs(stats.getMin()), Math.abs(stats.getMax()));
    }

    private Object measure(Column column, Measured measure, Stats stats) {
        switch (column.getFunction()) {
            case sum:
            case avg:
                return AggregateMeasure.total(column, new BigDecimal(stats.getSum()), stats.getCount(), AggregateMeasure.isWhole(measure.type()));
            default:
                return stats.getCount() == 0 ? null
                        : value(column.getFunction() == Function.min ? stats.getMin() : stats.getMax(), measure.type());
        }
    }

    private List<Object> row(VertexGroups.Group group) {
        List<Object> row = new ArrayList<>();
        int key = 0;
        int property = 0;
        for (Column column : columns) {
            if (column.isKey()) {
                row.add(value(group.key().get(key), types.get(key++)));
            } else if (measures.containsKey(column)) {
                Measured measure = measures.get(column);
                row.add(measure(column, measure, group.measures().get(measure.field()).stats()));
            } else {
                row.add(column.getProperty() == null ? group.nodes() : group.having()[property++]);
            }
        }
        return row;
    }

    /** an indexed value as the key {@link AggregateValue} makes of the document's */
    private static Object value(Object key, String type) {
        return key == null || !"DATE".equals(type) ? AggregateValue.of(key, type, null)
                : AggregateValue.date(Instant.ofEpochMilli(((Number) key).longValue()));
    }
    //endregion

    //region Fields
    private final TraversalCursorContext context;
    private final List<Column> columns;
    /** the type and the conditions of the node */
    private TraversalConstraint node;
    private String tag;
    /** the derived end of the hop; null when the query is one node */
    private GraphEdgeSchema.End end;
    private String endTag;
    /** the documents that are counted are all those that the derived end is read from */
    private boolean everyDocumentOfTheEnd;
    /** the fields of a hop's ids: the derived end's, then the node's if it isn't the document's; a match needs one value in each */
    private final List<String> ids = new ArrayList<>();
    /** the places in {@link #keys} of the derived end's id and of its properties */
    private int endId = -1;
    private final List<Integer> endProperties = new ArrayList<>();
    /** the field of each key */
    private final List<String> keys = new ArrayList<>();
    /** the ontology type of each key */
    private final List<String> types = new ArrayList<>();
    /** the field of each counted property */
    private final List<String> counted = new ArrayList<>();
    /** the fields with a sum, avg, min or max, each once */
    private final List<String> measured = new ArrayList<>();
    private final Map<Column, Measured> measures = new HashMap<>();
    /** why the fold must count; null as long as OpenSearch may */
    private String why;
    //endregion
}
