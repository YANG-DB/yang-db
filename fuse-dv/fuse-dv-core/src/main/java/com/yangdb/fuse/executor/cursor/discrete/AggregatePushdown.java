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
import com.yangdb.fuse.unipop.controller.discrete.VertexGroups;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalHasStepFinder;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.predicates.SelectP;
import com.yangdb.fuse.unipop.promise.TraversalConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.SchemaFields;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.NestedIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.Compare;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.HasStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.map.GraphStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.map.PathStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * F18: the groups of an aggregate over one node, computed by OpenSearch ({@link VertexGroups}) and not from the matches. The
 * table must be the one the fold ({@link AggregateCursor}) makes, which reads the documents. So a query, a mapping, a
 * document or a value for which that isn't certain is left to the fold, and the log says why. The rules are in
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

    /** @param mapping the one index the query's node is read from */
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
        for (Step<?, ?> step : context.getTraversal().asAdmin().getSteps()) {
            if (step instanceof HasStep) {
                for (HasContainer has : ((HasStep<?>) step).getHasContainers()) {
                    if (GlobalConstants.HasKeys.CONSTRAINT.equals(has.getKey()) && has.getBiPredicate() == Compare.eq && node == null) {
                        node = (TraversalConstraint) has.getValue();
                        tag = step.getPreviousStep().getLabels().stream().findFirst().orElse(null);
                    } else if (!(has.getBiPredicate() instanceof SelectP)) {
                        return "the search of the node is ordered or has a second condition";
                    }
                }
            } else if (!(step instanceof GraphStep || step instanceof PathStep)) {
                return "the plan does more than search one node";
            }
        }
        if (node != null && new TraversalHasStepFinder(step -> step.getHasContainers().stream()
                .anyMatch(has -> has.getBiPredicate() == Text.TextPredicate.KNN)).getValue(node.getTraversal()).iterator().hasNext()) {
            return "knn picks its nodes per shard";
        }
        Set<String> labels = node == null ? Collections.emptySet()
                : new TraversalValuesByKeyProvider().getValueByKey(node.getTraversal(), T.label.getAccessor());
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
        Set<String> renamed = SchemaFields.renames(schemas).keySet();
        Ontology.Accessor ontology = new Ontology.Accessor(context.getOntology());
        for (Column column : columns) {
            if (column.getProperty() == null) {
                continue;
            }
            Property property = ontology.property(column.getProperty()).orElse(null);
            String field = property == null || !property.getName().equals(property.getpType()) || renamed.contains(property.getName())
                    ? null : field(fields, property, column.isDistinct() || column.getFunction() != Function.count);
            if (field == null) {
                return "the indexed values of '" + column.getProperty() + "' may not be those of the documents";
            }
            if (column.isKey()) {
                keys.add(field);
                types.add(property.getType().toUpperCase());
            } else if (column.getFunction() == Function.count) {
                counted.add(field);
            } else {
                String type = property.getType().toUpperCase();
                if (type.equals("DOUBLE") && (column.getFunction() == Function.sum || column.getFunction() == Function.avg)) {
                    return "OpenSearch rounds each time it adds a decimal";
                }
                if (!measured.contains(field)) {
                    measured.add(field);
                }
                measures.put(column, new Measured(measured.indexOf(field), type));
            }
        }
        return null;
    }

    /**
     * the field whose indexed value is the property's value in the document, or null
     *
     * @param value the value itself is read, not only whether there is one
     */
    @SuppressWarnings("unchecked")
    private static String field(Map<String, Object> mapping, Property property, boolean value) {
        String name = property.getName();
        Map<String, Object> field = ProjectionAggregator.field(mapping, name);
        if (field == null || property.getType() == null || name.contains(".")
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
        switch (property.getType().toUpperCase()) {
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
                keys, counted, measured, size);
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
        for (VertexGroups.Group group : answer.groups()) {
            for (int i = 0; i < types.size(); i++) {
                if (!sameInDocument(group.key().get(i), types.get(i))) {
                    why = "the documents may write the key " + group.key().get(i) + " in another way";
                    return null;
                }
            }
            for (Map.Entry<Column, Measured> measure : measures.entrySet()) {
                if (!measure.getValue().type().equals("DOUBLE")
                        && !exact(group.measures().get(measure.getValue().field()).stats(), measure.getKey().getFunction())) {
                    why = "OpenSearch may round a number of '" + measure.getKey().getName() + "', it reaches 2^53";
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

    /**
     * no whole number was rounded: OpenSearch computes in doubles. Numbers of one sign never add up to more than their
     * sum on the way to it; for others the bound is that all are as large as the largest
     */
    static boolean exact(Stats stats, Function function) {
        if (stats.getCount() == 0) {
            return true;
        }
        double largest = Math.max(Math.abs(stats.getMin()), Math.abs(stats.getMax()));
        if (function == Function.sum || function == Function.avg) {
            largest = stats.getMin() >= 0 || stats.getMax() <= 0 ? Math.abs(stats.getSum()) : largest * stats.getCount();
        }
        return largest < EXACT_IN_A_DOUBLE;
    }

    private Object measure(Column column, Measured measure, Stats stats) {
        switch (column.getFunction()) {
            case sum:
            case avg:
                return AggregateMeasure.total(column, BigDecimal.valueOf(stats.getSum()), stats.getCount(), true);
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
