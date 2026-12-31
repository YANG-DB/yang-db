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
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherUtils;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.FunctionEProp;
import com.yangdb.fuse.model.query.properties.FunctionRelProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.CountConstraintOp;
import org.opencypher.v9_0.expressions.BinaryOperatorExpression;
import org.opencypher.v9_0.expressions.Equals;
import org.opencypher.v9_0.expressions.FunctionInvocation;
import org.opencypher.v9_0.expressions.NotEquals;
import org.opencypher.v9_0.expressions.NumberLiteral;
import org.opencypher.v9_0.expressions.Variable;

import java.util.Optional;

import static com.yangdb.fuse.model.query.properties.constraint.Constraint.of;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.*;

/**
 * A count filter on a relationship: {@code count(r) op n} for every comparison op ({@code <, <=, >, >=, =, <>}).
 * {@link EqualityExpression} and {@link NotEqualExpression} leave {@code count(...)} comparisons to this strategy.
 */
public class CountExpression extends BaseEqualityExpression<BinaryOperatorExpression> {

    public static final String COUNT = "count";

    @Override
    protected BinaryOperatorExpression get(org.opencypher.v9_0.expressions.Expression expression) {
        return (BinaryOperatorExpression) expression;
    }

    @Override
    protected Optional<String> getKeyName(org.opencypher.v9_0.expressions.Expression prop) {
        return Optional.of(((FunctionInvocation) prop).name());
    }

    @Override
    protected String getTagName(org.opencypher.v9_0.expressions.Expression prop) {
        return ((Variable) ((FunctionInvocation) prop).args().head()).name();
    }

    /** a number only: the value of a count filter is written into a script */
    @Override
    protected void checkValue(Expression expression, org.opencypher.v9_0.expressions.Expression value) {
        super.checkValue(expression, value);
        if (!(value instanceof NumberLiteral)) {
            throw CypherUtils.unsupportedCondition(expression, "a count is compared with a number, not with " + text(value));
        }
    }

    protected Constraint constraint(String operator, org.opencypher.v9_0.expressions.Expression literal) {
        switch (operator) {
            case "<": return of(CountConstraintOp.lt,literal.asCanonicalStringVal());
            case "<=":return of(CountConstraintOp.le,literal.asCanonicalStringVal());
            case ">": return of(CountConstraintOp.gt,literal.asCanonicalStringVal());
            case ">=":return of(CountConstraintOp.ge,literal.asCanonicalStringVal());
            case "=": return of(CountConstraintOp.eq,literal.asCanonicalStringVal());
            case "<>":return of(CountConstraintOp.ne,literal.asCanonicalStringVal());
        }
        throw new IllegalArgumentException("condition "+literal.asCanonicalStringVal()+" doesn't match any supported V1 constraints");
    }

    @Override
    protected FunctionEProp addPredicate(int current, String propery, Constraint constraint) {
        return new FunctionEProp(current,propery,constraint);
    }
    @Override
    protected FunctionRelProp addRelPredicate(int current, String propery, Constraint constraint) {
        return new FunctionRelProp(current,propery,constraint);
    }

    @Override
    public boolean isApply(Expression expression) {
        if (!(expression instanceof com.bpodgursky.jbool_expressions.Variable) || CypherUtils.negated(expression)) return false;
        org.opencypher.v9_0.expressions.Expression cypher =
                ((CypherUtils.Wrapper) ((com.bpodgursky.jbool_expressions.Variable) expression).getValue()).getExpression();
        return (cypher instanceof org.opencypher.v9_0.expressions.InequalityExpression
                || cypher instanceof Equals
                || cypher instanceof NotEquals)
                && isCount(cypher);
    }

    /** true when the left side of the comparison is {@code count(x)} of a variable */
    public static boolean isCount(org.opencypher.v9_0.expressions.Expression cypher) {
        org.opencypher.v9_0.expressions.Expression lhs = ((BinaryOperatorExpression) cypher).lhs();
        return lhs instanceof FunctionInvocation
                && ((FunctionInvocation) lhs).name().equalsIgnoreCase(COUNT)
                && ((FunctionInvocation) lhs).args().size() == 1
                && ((FunctionInvocation) lhs).args().head() instanceof Variable;
    }
}
