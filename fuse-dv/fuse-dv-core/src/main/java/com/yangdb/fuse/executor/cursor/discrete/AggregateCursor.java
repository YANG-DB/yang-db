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

import com.typesafe.config.Config;
import com.yangdb.fuse.core.driver.StandardCursorDriver;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.cursor.CursorFactory;
import com.yangdb.fuse.dispatcher.utils.PlanUtil;
import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgAggregation;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Column;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Order;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.composite.UnionOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.results.TableQueryResult;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * F18: answers a Cypher {@code RETURN} with an aggregate. It reads the query's matches as the {@code paths} cursor does,
 * keeps one counter per group and not the matches, then orders the groups and returns them as a table. The first page
 * computes every group; later pages read them from memory.
 * <p>
 * A limit that runs out leaves the numbers incomplete. The answer is then flagged {@code truncated} on every page, with
 * what the cut does to the numbers and how to get the full answer; with {@code onBreach: fail} in the request the call
 * is refused instead. The limits are the traversal budgets (F26), the engine's caps on a search, the matches
 * {@link com.yangdb.fuse.executor.cursor.DistinctMatches} can tell from repeats, and {@value #MAX_GROUPS_CONFIG}.
 */
public class AggregateCursor extends BaseCursor {
    public static final String MAX_GROUPS_CONFIG = "fuse.aggregate.maxGroups";
    public static final long DEFAULT_MAX_GROUPS = 10_000;
    /** the engine's ceiling on its own cap: OpenSearch's default limit on the buckets of one answer */
    public static final long MAX_GROUPS_CEILING = 65_535;
    /** matches read from the traversal per call */
    static final int TRAVERSAL_PAGE = 1000;

    /** the cap from {@value #MAX_GROUPS_CONFIG}: default {@value #DEFAULT_MAX_GROUPS}, at most {@value #MAX_GROUPS_CEILING} */
    public static long maxGroups(Config config) {
        long cap = config.hasPath(MAX_GROUPS_CONFIG) ? config.getLong(MAX_GROUPS_CONFIG) : DEFAULT_MAX_GROUPS;
        return cap < 1 ? DEFAULT_MAX_GROUPS : Math.min(cap, MAX_GROUPS_CEILING);
    }

    /** the cursor of a query with an aggregate; for any other query, the one {@code matches} makes */
    public static class Factory implements CursorFactory {
        public Factory(CursorFactory matches, long maxGroups) {
            this.matches = matches;
            this.maxGroups = maxGroups;
        }

        @Override
        public Cursor createCursor(Context context) {
            AsgQuery query = context.getQueryResource().getAsgQuery();
            if (query == null || query.getAggregation() == null) {
                return matches.createCursor(context);
            }
            TraversalCursorContext traversal = (TraversalCursorContext) context;
            // the groups need nodes and relationships, whatever the request's include says
            TraversalCursorContext everything = traversal.clone();
            everything.setCursorRequest(new CreatePathsCursorRequest());
            PathsTraversalCursor paths = new PathsTraversalCursor(everything);
            boolean unbounded = query.getAggregation().getColumns().stream().noneMatch(Column::isDistinct)
                    && readsEachMatchOnce(traversal.getQueryResource().getExecutionPlan().getPlan(), traversal.getSchemaProvider());
            return new AggregateCursor(traversal, paths, maxGroups,
                    unbounded ? Long.MAX_VALUE : paths.distinctMatches().maxTracked());
        }

        private final CursorFactory matches;
        private final long maxGroups;
    }

    /** the plan is one search of one index, so no match comes twice and none has to be remembered */
    static boolean readsEachMatchOnce(Plan plan, GraphElementSchemaProvider schemaProvider) {
        List<PlanOp> ops = PlanUtil.<Plan>flat(plan).getOps();
        if (ops.stream().filter(op -> op instanceof EntityOp).count() != 1
                || ops.stream().anyMatch(op -> op instanceof RelationOp || op instanceof UnionOp)) {
            return false;
        }
        Set<String> indices = StandardCursorDriver.planIndices(plan, schemaProvider);
        return indices.size() == 1 && !indices.iterator().next().contains("*");
    }

    /** @param maxMatches the matches read before the count stops, because later ones may be repeats */
    AggregateCursor(TraversalCursorContext context, Cursor<TraversalCursorContext> matches, long maxGroups, long maxMatches) {
        super(context);
        this.matches = matches;
        this.maxGroups = maxGroups;
        this.maxMatches = maxMatches;
        AsgQuery query = context.getQueryResource().getAsgQuery();
        this.aggregation = query.getAggregation();
        Ontology.Accessor ontology = new Ontology.Accessor(context.getOntology());
        for (Column column : aggregation.getColumns()) {
            if (column.getProperty() == null) {
                values.add(null);
                continue;
            }
            Property property = ontology.property(column.getProperty()).orElse(null);
            boolean rel = AsgQueryUtil.getByTag(query.getStart(), column.getTag()).get().geteBase() instanceof Rel;
            values.add(new CsvTraversalCursor.SpecColumn(column.getName(), column.getTag(), rel,
                    property == null ? column.getProperty() : property.getpType()));
            types.put(column, property == null ? null : property.getType());
        }
    }

    @Override
    public TableQueryResult getNextResults(int numResults) {
        if (failure != null) {
            throw failure; // the matches read before it are gone: a number computed from the rest would be wrong
        }
        if (rows == null) {
            try {
                rows = ordered(groups());
            } catch (RuntimeException e) {
                failure = e;
                throw e;
            }
        }
        int end = (int) Math.min(rows.size(), (long) next + numResults);
        TableQueryResult page = new TableQueryResult(
                aggregation.getColumns().stream().map(Column::getName).collect(Collectors.toList()),
                new ArrayList<>(rows.subList(next, end)));
        next = end;
        page.setQueryId(context.getQueryResource().getQueryMetadata().getId());
        page.setCursorId(context.getCursorId());
        page.setTimestamp(context.getQueryResource().getQueryMetadata().getCreationTime());
        page.setTruncated(truncated);
        return page;
    }

    //region Groups
    /** the counters of one group: per column, the matches counted or, with DISTINCT, the different values */
    private static final class Group {
        Group(int columns) {
            this.counts = new long[columns];
            this.distinct = new HashMap<>();
        }

        final long[] counts;
        final Map<Integer, Set<Object>> distinct;
    }

    /** reads every match, in the budget scope of the page call, and returns one row per group in the order found */
    @SuppressWarnings("unchecked")
    private List<List<Object>> groups() {
        BudgetScope scope = BudgetScope.current();
        boolean strict = scope.getBudget().getOnBreach() != TraversalBudget.OnBreach.truncate;
        List<Column> columns = aggregation.getColumns();
        Map<List<Object>, Group> groups = new java.util.LinkedHashMap<>();
        if (columns.stream().noneMatch(Column::isKey)) {
            groups.put(new ArrayList<>(), new Group(columns.size())); // without keys, no match is one row of zeros
        }
        BudgetBreach tooManyGroups = null;
        long read = 0;
        boolean more = true;
        while (more) {
            List<Assignment<Entity, Relationship>> page =
                    ((AssignmentsQueryResult<Entity, Relationship>) matches.getNextResults(TRAVERSAL_PAGE)).getAssignments();
            more = page.size() == TRAVERSAL_PAGE;
            for (Assignment<Entity, Relationship> match : page) {
                if (++read > maxMatches) {
                    more = scope.breached(BudgetBreach.MAX_MATCHES, maxMatches, null);
                    break;
                }
                List<Object> key = new ArrayList<>();
                for (int i = 0; i < columns.size(); i++) {
                    if (columns.get(i).isKey()) {
                        key.add(value(match, i));
                    }
                }
                Group group = groups.get(key);
                if (group == null && groups.size() >= maxGroups) {
                    tooManyGroups = new BudgetBreach(BudgetBreach.MAX_GROUPS, maxGroups, null);
                    if (strict) {
                        throw new BudgetExceededException(tooManyGroups);
                    }
                    continue; // the groups found so far are still counted to the end
                }
                if (group == null) {
                    group = new Group(columns.size());
                    groups.put(key, group);
                }
                count(match, group);
            }
        }
        BudgetBreach incomplete = scope.getBreach() != null ? scope.getBreach() : scope.getFlagged();
        if (strict && incomplete != null) {
            throw new BudgetExceededException(incomplete);
        }
        truncated = explained(incomplete, tooManyGroups);
        return groups.entrySet().stream().map(group -> row(group.getKey(), group.getValue())).collect(Collectors.toList());
    }

    private void count(Assignment<Entity, Relationship> match, Group group) {
        for (int i = 0; i < aggregation.getColumns().size(); i++) {
            Column column = aggregation.getColumns().get(i);
            if (column.isKey()) {
                continue;
            }
            if (column.isDistinct()) {
                Object value = column.getProperty() == null ? identity(match, column.getTag()) : value(match, i);
                Set<Object> seen = group.distinct.computeIfAbsent(i, c -> new HashSet<>());
                if (value != null) {
                    seen.add(value);
                }
            } else if (column.getProperty() == null || value(match, i) != null) {
                group.counts[i]++;
            }
        }
    }

    private List<Object> row(List<Object> key, Group group) {
        List<Object> row = new ArrayList<>();
        int keys = 0;
        for (int i = 0; i < aggregation.getColumns().size(); i++) {
            Column column = aggregation.getColumns().get(i);
            if (column.isKey()) {
                row.add(key.get(keys++));
            } else {
                row.add(column.isDistinct() ? (long) group.distinct.getOrDefault(i, Set.of()).size() : group.counts[i]);
            }
        }
        return row;
    }

    private Object value(Assignment<Entity, Relationship> match, int column) {
        return AggregateValue.of(CsvTraversalCursor.value(match, values.get(column)), types.get(aggregation.getColumns().get(column)));
    }

    /** ids are unique per type only (Q36): an element is its type and id */
    private static Object identity(Assignment<Entity, Relationship> match, String tag) {
        return match.getRelationByTag(tag).map(r -> Arrays.asList(r.getrType(), r.getrID()))
                .orElseGet(() -> match.getEntities().stream().filter(e -> e.geteTag().contains(tag)).findFirst()
                        .map(e -> Arrays.asList(e.geteType(), e.geteID())).orElse(null));
    }
    //endregion

    /** ORDER BY (stable, nulls as the largest value, as in Cypher), then SKIP and LIMIT */
    private List<List<Object>> ordered(List<List<Object>> rows) {
        Comparator<List<Object>> order = (a, b) -> 0;
        for (Order by : aggregation.getOrderBy()) {
            Comparator<List<Object>> column = Comparator.comparing(row -> row.get(by.getColumn()),
                    Comparator.nullsLast(AggregateValue::compare));
            order = order.thenComparing(by.isDescending() ? column.reversed() : column);
        }
        return rows.stream().sorted(order).skip(aggregation.getSkip())
                .limit(aggregation.getLimit() == null ? Long.MAX_VALUE : aggregation.getLimit()).collect(Collectors.toList());
    }

    /**
     * the flag of a partial answer: what was cut, what that does to the numbers, and the ways to the full answer; null
     * for a complete one
     */
    static BudgetBreach explained(BudgetBreach incomplete, BudgetBreach tooManyGroups) {
        List<String> effects = new ArrayList<>();
        List<String> alternatives = new ArrayList<>();
        if (incomplete != null) {
            effects.add("not every match was read: each count can be too low, and groups can be missing");
            alternatives.add(incomplete.setting() == null ? "this limit is not a setting" : "raise " + incomplete.setting());
        }
        if (tooManyGroups != null) {
            effects.add("only the first " + tooManyGroups.getLimit() + " groups found are counted and the others are missing, "
                    + "so ORDER BY with LIMIT can leave out a group that belongs in the answer");
            alternatives.add("raise " + tooManyGroups.setting() + " (at most " + MAX_GROUPS_CEILING + ")");
            alternatives.add("group by a property with fewer values");
            alternatives.add("for the most frequent values of one property only, run the pattern with the projection cursor "
                    + "and read GET /fuse/query/{queryId}/projection/aggregate (OpenSearch counts the saved rows)");
        }
        if (effects.isEmpty()) {
            return null;
        }
        alternatives.add("narrow the pattern with a WHERE, or count one part of the data at a time");
        return (incomplete != null ? incomplete : tooManyGroups).explained(String.join("; ", effects), alternatives);
    }

    //region Fields
    private final Cursor<TraversalCursorContext> matches;
    private final AsgAggregation aggregation;
    private final long maxGroups;
    private final long maxMatches;
    /** per column, where its value is in a match; null for a column that reads none */
    private final List<CsvTraversalCursor.SpecColumn> values = new ArrayList<>();
    /** the ontology type of each column that reads a property */
    private final Map<Column, String> types = new HashMap<>();
    private List<List<Object>> rows;
    private int next;
    private BudgetBreach truncated;
    private RuntimeException failure;
    //endregion
}
