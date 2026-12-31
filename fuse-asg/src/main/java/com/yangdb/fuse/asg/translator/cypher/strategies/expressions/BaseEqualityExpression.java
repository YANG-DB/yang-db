package com.yangdb.fuse.asg.translator.cypher.strategies.expressions;

/*-
 * #%L
 * fuse-asg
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


import com.bpodgursky.jbool_expressions.Expression;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherStrategyContext;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherUtils;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import org.opencypher.v9_0.expressions.BinaryOperatorExpression;
import org.opencypher.v9_0.expressions.ListLiteral;
import org.opencypher.v9_0.expressions.Literal;
import org.opencypher.v9_0.expressions.Null;
import org.opencypher.v9_0.expressions.NumberLiteral;
import org.opencypher.v9_0.expressions.Parameter;
import org.opencypher.v9_0.expressions.Property;
import org.opencypher.v9_0.expressions.UnaryAdd;
import org.opencypher.v9_0.expressions.UnarySubtract;
import org.opencypher.v9_0.expressions.Variable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.*;

public abstract class BaseEqualityExpression<T extends BinaryOperatorExpression> extends BaseExpressionStrategy {

    @Override
    public void apply(Optional<Expression> parent, Expression expression, AsgQuery query, CypherStrategyContext context) {
        T exp = get((((CypherUtils.Wrapper) ((com.bpodgursky.jbool_expressions.Variable) expression).getValue()).getExpression()));
        org.opencypher.v9_0.expressions.Expression lhs = getLhs(exp);
        org.opencypher.v9_0.expressions.Expression rhs = getRhs(exp);

        Optional<String> keyNameOp = getKeyName(lhs);
        if (!keyNameOp.isPresent()) {
            throw CypherUtils.unsupportedCondition(expression, "its left side must be a property of a pattern variable, such as p.name, or count(r) of a variable");
        }

        checkValue(expression, rhs);
        addFilter(parent, expression, query, context, getTagName(lhs), keyNameOp.get(),
                negateIf(expression, constraint(exp.canonicalOperatorSymbol(), rhs)));
    }

    /**
     * Q119: the right side must be a value this operator can read; anything else fails the query, since the filter
     * would compare the property with its text. Here one literal; {@code IN} and {@code =~} have their own rule.
     */
    protected void checkValue(Expression expression, org.opencypher.v9_0.expressions.Expression value) {
        checkLiteral(expression, "its right side", value);
    }

    protected static void checkLiteral(Expression expression, String where, org.opencypher.v9_0.expressions.Expression value) {
        if (value instanceof Literal && !(value instanceof Null)) return;
        throw CypherUtils.unsupportedCondition(expression, where + " " + text(value) + " " + notALiteral(value));
    }

    /** what the value is, and what to write instead */
    private static String notALiteral(org.opencypher.v9_0.expressions.Expression value) {
        if (value instanceof Variable) {
            // Q44: a bare name is a variable, not a string; an undefined one is refused earlier (checkScope)
            return "is a pattern element, not a value; a string value must be quoted: " + text(value);
        }
        if (value instanceof Parameter) {
            return "is a parameter, which only knn() reads; write the value itself in the query";
        }
        if (value instanceof Null) {
            return "is not a value: a comparison with null never matches a row";
        }
        if (value instanceof Property) {
            return "is a property, not a value; return both properties and compare them in the client";
        }
        if (value instanceof ListLiteral) {
            return "is a list, not one value; to match any value of a list use IN, as in p.name IN ['a', 'b']";
        }
        if ((value instanceof UnarySubtract && ((UnarySubtract) value).rhs() instanceof NumberLiteral)
                || (value instanceof UnaryAdd && ((UnaryAdd) value).rhs() instanceof NumberLiteral)) {
            return "is an expression, not a value; write a negative number without a space (-5) and a positive one without a sign (5)";
        }
        return "is an expression, not a value; compute it first and write the result in the query";
    }

    /** the value as written, quoted, for error messages */
    protected static String text(org.opencypher.v9_0.expressions.Expression value) {
        return "'" + (value instanceof Parameter ? "$" + ((Parameter) value).name() : value.asCanonicalStringVal()) + "'";
    }

    /**
     * Q33: {@code NOT} of the condition, as its operator's negation. An operator without one ({@code =~}) fails the
     * query, since dropping the {@code NOT} would return the rows it excludes.
     */
    protected Constraint negateIf(Expression expression, Constraint constraint) {
        if (!CypherUtils.negated(expression)) return constraint;
        ConstraintOp negation = constraint.getOp() == null ? null : NEGATION.get(constraint.getOp());
        if (negation == null) {
            throw CypherUtils.unsupportedCondition(expression, constraint.getOp() == like
                    ? "there is no negated regular-expression filter" : "this operator has no negated form");
        }
        Constraint negated = constraint.clone();
        negated.setOp(negation);
        return negated;
    }

    /** each operator the Cypher strategies produce, and its negation */
    static final Map<ConstraintOp, ConstraintOp> NEGATION;

    static {
        Map<ConstraintOp, ConstraintOp> m = new EnumMap<>(ConstraintOp.class);
        m.put(eq, ne);
        m.put(ne, eq);
        m.put(gt, le);
        m.put(ge, lt);
        m.put(lt, ge);
        m.put(le, gt);
        m.put(inSet, notInSet);
        m.put(contains, notContains);
        m.put(startsWith, notStartsWith);
        m.put(endsWith, notEndsWith);
        NEGATION = Collections.unmodifiableMap(m);
    }

    protected String getTagName(org.opencypher.v9_0.expressions.Expression prop) {
        return CypherUtils.var(prop).get(0).name();
    }

    protected Optional<String> getKeyName(org.opencypher.v9_0.expressions.Expression prop) {
        Property property = null;
        if(Property.class.isAssignableFrom(prop.getClass())) {
            property = ((Property) prop);
        }

        if (CypherUtils.var(property).isEmpty())
            return Optional.empty();

        return Optional.of(((Property) prop).propertyKey().name());
    }

    protected abstract T get(org.opencypher.v9_0.expressions.Expression expression);

    protected org.opencypher.v9_0.expressions.Expression getRhs(T exp) {
        return exp.rhs();
    }

    protected org.opencypher.v9_0.expressions.Expression getLhs(T exp) {
        return exp.lhs();
    }

    protected abstract Constraint constraint(String operator, org.opencypher.v9_0.expressions.Expression literal);

    @Override
    public abstract boolean isApply(Expression expression);


}
