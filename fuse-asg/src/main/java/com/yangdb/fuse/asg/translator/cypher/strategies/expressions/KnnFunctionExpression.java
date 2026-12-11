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

import com.bpodgursky.jbool_expressions.Expression;
import com.bpodgursky.jbool_expressions.Or;
import com.bpodgursky.jbool_expressions.Variable;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherStrategyContext;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherUtils;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.properties.constraint.KnnValue;
import org.opencypher.v9_0.expressions.FunctionInvocation;
import org.opencypher.v9_0.expressions.IntegerLiteral;
import org.opencypher.v9_0.expressions.ListLiteral;
import org.opencypher.v9_0.expressions.NumberLiteral;
import org.opencypher.v9_0.expressions.Parameter;
import org.opencypher.v9_0.expressions.Property;
import org.opencypher.v9_0.expressions.UnarySubtract;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static scala.collection.JavaConverters.asJavaCollectionConverter;
import static scala.collection.JavaConverters.seqAsJavaListConverter;

/**
 * ROADMAP F16: vector similarity in a pattern, {@code knn(d.embedding, $v, 10)} (also {@code search.knn(...)}): the
 * k nearest neighbours of the vector by OpenSearch k-NN on a {@code knn_vector} field. It becomes an {@link EProp}
 * with {@link ConstraintOp#knn} and the value {@code {vector, k}}; the planner then starts the pattern at that node
 * (the k nearest, one scoring search) and expands from them. The vector is a {@code $parameter} of the query (a list
 * of numbers) or a list literal; k is an integer literal.
 * <p>
 * Refused: under {@code NOT} or {@code OR} (the k nearest are a starting set, not a filter), on a relationship, and a
 * second knn in the same query.
 */
public class KnnFunctionExpression extends BaseExpressionStrategy {
    public static final String NAME = "knn";

    @Override
    public void apply(Optional<Expression> parent, Expression expression, AsgQuery query, CypherStrategyContext context) {
        FunctionInvocation f = (FunctionInvocation) ((CypherUtils.Wrapper) ((Variable) expression).getValue()).getExpression();
        if (CypherUtils.negated(expression)) {
            throw CypherUtils.unsupportedCondition(expression, "knn can't be negated: it finds the k nearest nodes the "
                    + "pattern starts from");
        }
        if (parent.isPresent() && parent.get() instanceof Or) {
            throw CypherUtils.unsupportedCondition(expression, "knn can't be inside an OR: join it to the other "
                    + "conditions with AND");
        }
        List<org.opencypher.v9_0.expressions.Expression> args = new ArrayList<>(asJavaCollectionConverter(f.args()).asJavaCollection());
        if (args.size() != 3) {
            throw CypherUtils.unsupportedCondition(expression, "knn takes three arguments, a vector property, a vector "
                    + "and k, as in knn(d.embedding, $v, 10)");
        }
        if (!(args.get(0) instanceof Property)
                || !(((Property) args.get(0)).map() instanceof org.opencypher.v9_0.expressions.Variable)) {
            throw CypherUtils.unsupportedCondition(expression, "the first argument of knn must be a vector property of "
                    + "a node, such as d.embedding");
        }
        Property property = (Property) args.get(0);
        String tag = ((org.opencypher.v9_0.expressions.Variable) property.map()).name();
        Optional<AsgEBase<EBase>> element = AsgQueryUtil.getByTag(query.getStart(), tag);
        if (element.isPresent() && element.get().geteBase() instanceof Rel) {
            throw CypherUtils.unsupportedCondition(expression, "knn works on a node's vector property, '" + tag
                    + "' is a relationship");
        }
        if (AsgQueryUtil.elements(query, EPropGroup.class).stream().anyMatch(g -> hasKnn(g.geteBase()))) {
            throw CypherUtils.unsupportedCondition(expression, "only one knn condition per query is supported");
        }
        List<Number> vector = vector(expression, args.get(1), context);
        int k = k(expression, args.get(2));
        Constraint constraint;
        try {
            constraint = Constraint.of(ConstraintOp.knn, KnnValue.of(vector, k));
        } catch (IllegalArgumentException e) {
            throw CypherUtils.unsupportedCondition(expression, e.getMessage());
        }
        addFilter(parent, expression, query, context, tag, property.propertyKey().name(), () -> constraint, () -> constraint);
    }

    /** a knn condition in the group or in one of its nested groups */
    public static boolean hasKnn(EPropGroup group) {
        return group.getProps().stream().anyMatch(p -> KnnValue.isKnn(p.getCon()))
                || group.getGroups().stream().anyMatch(KnnFunctionExpression::hasKnn);
    }

    private static List<Number> vector(Expression expression, org.opencypher.v9_0.expressions.Expression arg,
                                       CypherStrategyContext context) {
        List<Number> vector = new ArrayList<>();
        if (arg instanceof Parameter) {
            String name = ((Parameter) arg).name();
            if (!context.getParameters().containsKey(name)) {
                throw CypherUtils.unsupportedCondition(expression, "the query has no parameter '" + name + "': send it "
                        + "in the request's \"parameters\", as {\"" + name + "\": [0.1, 0.2, ...]}");
            }
            Object value = context.getParameters().get(name);
            if (!(value instanceof List)) {
                throw CypherUtils.unsupportedCondition(expression, "the parameter '" + name + "' must be a list of numbers");
            }
            for (Object n : (List<?>) value) {
                if (!(n instanceof Number)) {
                    throw CypherUtils.unsupportedCondition(expression, "the parameter '" + name
                            + "' must be a list of numbers, it has '" + n + "'");
                }
                vector.add((Number) n);
            }
            return vector;
        }
        if (arg instanceof ListLiteral) {
            for (org.opencypher.v9_0.expressions.Expression e : seqAsJavaListConverter(((ListLiteral) arg).expressions()).asJava()) {
                Number n = number(e);
                if (n == null) {
                    throw CypherUtils.unsupportedCondition(expression, "the vector of knn must hold numbers only");
                }
                vector.add(n);
            }
            return vector;
        }
        throw CypherUtils.unsupportedCondition(expression, "the second argument of knn must be a $parameter or a list "
                + "of numbers");
    }

    private static Number number(org.opencypher.v9_0.expressions.Expression e) {
        if (e instanceof NumberLiteral) {
            return (Number) ((NumberLiteral) e).value();
        }
        if (e instanceof UnarySubtract && ((UnarySubtract) e).rhs() instanceof NumberLiteral) {
            return -((Number) ((NumberLiteral) ((UnarySubtract) e).rhs()).value()).doubleValue();
        }
        return null;
    }

    private static int k(Expression expression, org.opencypher.v9_0.expressions.Expression arg) {
        if (!(arg instanceof IntegerLiteral)) {
            throw CypherUtils.unsupportedCondition(expression, "the third argument of knn, k, must be an integer number");
        }
        long k;
        try {
            k = ((IntegerLiteral) arg).value();
        } catch (NumberFormatException e) {
            k = Long.MAX_VALUE;
        }
        if (k < 1 || k > KnnValue.MAX_K) {
            throw CypherUtils.unsupportedCondition(expression, "k must be between 1 and " + KnnValue.MAX_K);
        }
        return (int) k;
    }

    @Override
    public boolean isApply(Expression expression) {
        return isKnn(expression);
    }

    /** {@code knn(...)} or {@code search.knn(...)} */
    static boolean isKnn(Expression expression) {
        if (!(expression instanceof Variable) || !(((Variable) expression).getValue() instanceof CypherUtils.Wrapper)) {
            return false;
        }
        org.opencypher.v9_0.expressions.Expression e = ((CypherUtils.Wrapper) ((Variable) expression).getValue()).getExpression();
        if (!(e instanceof FunctionInvocation)) {
            return false;
        }
        FunctionInvocation f = (FunctionInvocation) e;
        List<String> parts = seqAsJavaListConverter(f.namespace().parts()).asJava();
        return f.functionName().name().equalsIgnoreCase(NAME)
                && (parts.isEmpty() || (parts.size() == 1 && parts.get(0).equalsIgnoreCase(SearchFunctionExpression.NAMESPACE)));
    }
}
