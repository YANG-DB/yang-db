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
import org.opencypher.v9_0.expressions.Literal;
import org.opencypher.v9_0.expressions.Property;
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
            throw CypherUtils.unsupportedCondition(expression, "its left side must be a property of a pattern variable, such as p.name");
        }

        if (rhs instanceof Variable) {
            // Q44: a bare name is a variable, not a string; an undefined one is refused earlier (checkScope)
            throw CypherUtils.unsupportedCondition(expression, "its right side '" + ((Variable) rhs).name()
                    + "' is a pattern element, not a value; a string value must be quoted: '" + ((Variable) rhs).name() + "'");
        }
        String keyName = keyNameOp.get();
        String tag = getTagName(lhs);
        addFilter(parent, expression, query, context, tag, keyName,
                () -> negateIf(expression, constraint(exp.canonicalOperatorSymbol(), rhs)),
                () -> negateIf(expression, constraint(exp.canonicalOperatorSymbol(), (org.opencypher.v9_0.expressions.Expression) literal(lhs, rhs))));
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

    protected Optional<String> getExpressionName(org.opencypher.v9_0.expressions.Expression lhs) {

        Property property = null;
        if (Property.class.isAssignableFrom(lhs.getClass())) {
            property = ((Property) lhs);
        }

        if (CypherUtils.var(property).isEmpty()) return Optional.empty();

        Variable variable = CypherUtils.var(property).get(0);
        //first find the node element by its var name in the query

        return Optional.of(variable.name());
    }

    protected Object literal(org.opencypher.v9_0.expressions.Expression lhs,
                             org.opencypher.v9_0.expressions.Expression rhs) {
        return Literal.class.isAssignableFrom(lhs.getClass()) ? ((Literal) lhs) :
                Literal.class.isAssignableFrom(rhs.getClass()) ? ((Literal) rhs) : null;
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
