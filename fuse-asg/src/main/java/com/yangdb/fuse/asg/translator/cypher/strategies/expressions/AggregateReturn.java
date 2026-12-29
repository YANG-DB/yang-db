package com.yangdb.fuse.asg.translator.cypher.strategies.expressions;

/*-
 * #%L
 * fuse-asg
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

import com.bpodgursky.jbool_expressions.ExprUtil;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherStrategyContext;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherUtils;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgAggregation;
import com.yangdb.fuse.model.asgQuery.AsgAggregation.Function;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.ontology.Ontology;
import org.opencypher.v9_0.ast.DescSortItem;
import org.opencypher.v9_0.ast.Return;
import org.opencypher.v9_0.ast.ReturnItem;
import org.opencypher.v9_0.ast.SortItem;
import org.opencypher.v9_0.expressions.CountStar;
import org.opencypher.v9_0.expressions.Expression;
import org.opencypher.v9_0.expressions.FunctionInvocation;
import org.opencypher.v9_0.expressions.Property;
import org.opencypher.v9_0.expressions.Variable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ReturnClauseNodeCypherTranslator.checkProperty;
import static com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ReturnClauseNodeCypherTranslator.element;
import static com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ReturnClauseNodeCypherTranslator.isScore;
import static com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ReturnClauseNodeCypherTranslator.unsupported;
import static com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ReturnClauseNodeCypherTranslator.wholeNumber;
import static scala.collection.JavaConverters.seqAsJavaListConverter;

/**
 * F18: reads a {@code RETURN} that has an aggregate, {@code RETURN p.id, count(*) AS n ORDER BY n DESC LIMIT 10}, into
 * {@link AsgAggregation}. The return spec gets the properties the groups are computed from, so nothing else is fetched.
 * A form that isn't supported is refused with its own message, as the rest of {@code RETURN} is.
 */
final class AggregateReturn {
    /** Cypher's aggregating functions that are not supported; the others are {@link AsgAggregation.Function} */
    private static final Set<String> UNSUPPORTED = Set.of("collect", "stdev", "stdevp", "percentilecont", "percentiledisc");
    private static final Set<String> NUMBERS = Set.of("INT", "LONG", "FLOAT", "DOUBLE");

    static boolean isAggregate(Return aReturn) {
        return items(aReturn).stream().anyMatch(item -> item.expression().containsAggregate());
    }

    AggregateReturn(Return aReturn, AsgQuery query, CypherStrategyContext context, Set<String> pathVariables,
                    Ontology.Accessor ontology) {
        this.aReturn = aReturn;
        this.query = query;
        this.context = context;
        this.pathVariables = pathVariables;
        this.ontology = ontology;
    }

    void apply() {
        checkQuery();
        final List<ReturnItem> items = items(aReturn);
        final List<AsgAggregation.Column> columns = new ArrayList<>();
        final Set<String> names = new HashSet<>();
        for (ReturnItem item : items) {
            if (!names.add(item.name())) {
                throw unsupported("two columns are named '" + item.name() + "': name one with AS");
            }
            columns.add(item.expression().containsAggregate() ? aggregate(item) : key(item));
        }
        final long skip = aReturn.skip().isDefined() ? wholeNumber("SKIP", aReturn.skip().get().expression()) : 0;
        final Long limit = aReturn.limit().isDefined() ? wholeNumber("LIMIT", aReturn.limit().get().expression()) : null;
        query.setAggregation(new AsgAggregation(columns, orderBy(items), skip, limit));
        columns.forEach(this::fetch);
    }

    /** what an aggregate can't be combined with: each needs its own check of what a match is */
    private void checkQuery() {
        if (query.getShortestPath() != null) {
            throw unsupported("an aggregate with shortestPath() is not supported");
        }
        if (query.getVariableLength() != null) {
            throw unsupported("an aggregate with a variable-length relationship is not supported: write the hops out");
        }
        if (context.getWhere().isPresent() && ExprUtil.getVariables(context.getWhere().get()).stream()
                .anyMatch(condition -> ((CypherUtils.Wrapper) condition).getExpression().containsAggregate())) {
            throw unsupported("an aggregate with count(...) in the WHERE is not supported");
        }
        if (aReturn.returnItems().includeExisting()) {
            throw unsupported("RETURN * can't be combined with an aggregate");
        }
        if (aReturn.distinct()) {
            throw unsupported("RETURN DISTINCT can't be combined with an aggregate (each group is one row already)");
        }
    }

    private AsgAggregation.Column key(ReturnItem item) {
        final Expression e = item.expression();
        if (e instanceof Variable) {
            final String name = ((Variable) e).name();
            element(name, query, pathVariables);
            throw unsupported("grouping by the whole element '" + name + "' is not supported: group by its id and the "
                    + "properties you need, such as RETURN " + name + ".id, count(*)");
        }
        if (!isProperty(e)) {
            throw unsupported("the grouping key '" + text(item) + "' is not supported: a key is a property of a pattern "
                    + "variable, such as p.id");
        }
        return AsgAggregation.Column.key(item.name(), tag(e), property(e));
    }

    private AsgAggregation.Column aggregate(ReturnItem item) {
        final Expression e = item.expression();
        if (e instanceof CountStar) {
            return new AsgAggregation.Column(item.name(), Function.count, false, null, null);
        }
        final String name = e instanceof FunctionInvocation ? ((FunctionInvocation) e).functionName().name().toLowerCase() : "";
        if (UNSUPPORTED.contains(name)) {
            throw unsupported("the aggregate '" + text(item) + "' is not supported: only count, sum, avg, min and max are");
        }
        final Optional<Function> function = Arrays.stream(Function.values()).filter(f -> f.name().equals(name)).findFirst();
        if (!function.isPresent()) {
            throw unsupported("an expression on an aggregate, '" + text(item) + "', is not supported: return the aggregate "
                    + "and compute the rest yourself");
        }
        final FunctionInvocation call = (FunctionInvocation) e;
        final Expression argument = call.args().size() == 1 ? call.args().head() : null;
        if (function.get() != Function.count) {
            return measure(item, function.get(), argument, call.distinct());
        }
        if (argument instanceof Variable) {
            final String variable = ((Variable) argument).name();
            element(variable, query, pathVariables);
            return new AsgAggregation.Column(item.name(), Function.count, call.distinct(), variable, null);
        }
        if (!isProperty(argument)) {
            throw unsupported("'" + text(item) + "' is not supported: count a pattern variable or a property of one");
        }
        return new AsgAggregation.Column(item.name(), Function.count, call.distinct(), tag(argument), property(argument));
    }

    /** sum and avg of a number, min and max of a number or a date */
    private AsgAggregation.Column measure(ReturnItem item, Function function, Expression argument, boolean distinct) {
        if (!isProperty(argument)) {
            throw unsupported("'" + text(item) + "' is not supported: " + function + " takes a property of a pattern variable, "
                    + "such as " + function + "(p.age)");
        }
        final boolean adds = function == Function.sum || function == Function.avg;
        if (distinct && adds) {
            throw unsupported("'" + function + "(DISTINCT " + argument.asCanonicalStringVal() + ")' is not supported: only count takes DISTINCT");
        }
        final String tag = tag(argument);
        if (ontology != null) {
            // an id that is not among the ontology's properties is a string
            final String type = ontology.property(property(argument)).map(p -> String.valueOf(p.getType())).orElse("string");
            if (!NUMBERS.contains(type.toUpperCase()) && (adds || !type.equalsIgnoreCase("DATE"))) {
                throw unsupported("'" + text(item) + "' is not supported: " + function + " needs a number" + (adds ? "" : " or a date")
                        + ", and the type of '" + property(argument) + "' is " + type);
            }
        }
        // the smallest of the different values is the smallest value, so a DISTINCT in min or max says nothing
        return new AsgAggregation.Column(item.name(), function, false, tag, property(argument));
    }

    /** each item names a returned column: its alias, or the same expression */
    private List<AsgAggregation.Order> orderBy(List<ReturnItem> items) {
        final List<AsgAggregation.Order> order = new ArrayList<>();
        if (!aReturn.orderBy().isDefined()) {
            return order;
        }
        for (SortItem sort : seqAsJavaListConverter(aReturn.orderBy().get().sortItems()).asJava()) {
            final Expression by = sort.expression();
            if (isScore(by)) {
                throw unsupported("ORDER BY search.score(...) can't be combined with an aggregate: a group has no score");
            }
            int column = -1;
            for (int i = 0; i < items.size() && column < 0; i++) {
                if (by instanceof Variable ? ((Variable) by).name().equals(items.get(i).name()) : by.equals(items.get(i).expression())) {
                    column = i;
                }
            }
            if (column < 0) {
                throw unsupported("ORDER BY '" + by.asCanonicalStringVal() + "' is not a returned column: with an aggregate, "
                        + "order by an alias or by an item written as in the RETURN");
            }
            order.add(new AsgAggregation.Order(column, sort instanceof DescSortItem));
        }
        return order;
    }

    /** the column's property is fetched; an element only counted by its identity needs its id, which always comes */
    private void fetch(AsgAggregation.Column column) {
        if (column.getProperty() == null && !column.isDistinct()) {
            return;
        }
        final String property = column.getProperty() == null ? GlobalConstants.ID : column.getProperty();
        final List<String> listed = query.getReturnSpec().computeIfAbsent(column.getTag(), tag -> new ArrayList<>());
        if (!listed.contains(property)) {
            listed.add(property);
        }
    }

    private static List<ReturnItem> items(Return aReturn) {
        return seqAsJavaListConverter(aReturn.returnItems().items()).asJava();
    }

    private static boolean isProperty(Expression e) {
        return e instanceof Property && ((Property) e).map() instanceof Variable;
    }

    /** the variable of a property, checked to be in the pattern */
    private String tag(Expression property) {
        final String name = ((Variable) ((Property) property).map()).name();
        checkProperty(element(name, query, pathVariables), name, property(property), ontology, false);
        return name;
    }

    private static String property(Expression property) {
        return ((Property) property).propertyKey().name();
    }

    private static String text(ReturnItem item) {
        return item.expression().asCanonicalStringVal();
    }

    private final Return aReturn;
    private final AsgQuery query;
    private final CypherStrategyContext context;
    private final Set<String> pathVariables;
    private final Ontology.Accessor ontology;
}
