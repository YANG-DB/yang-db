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
import com.bpodgursky.jbool_expressions.Not;
import com.bpodgursky.jbool_expressions.Variable;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherStrategyContext;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherUtils;
import com.yangdb.fuse.model.asgQuery.AsgQuery;

import java.util.Optional;

/**
 * {@code NOT} of a single condition (Q33). The DNF rewrite pushes every {@code NOT} down onto a single condition; this
 * strategy marks that condition negated and hands it to the strategy for its operator, which uses the operator's
 * negation ({@code =} becomes {@code ne}, {@code >} becomes {@code le}, {@code CONTAINS} becomes {@code not contains}).
 * A condition whose operator has no negation fails the query rather than being dropped.
 */
public class NotExpression implements ExpressionStrategies {

    public NotExpression(Iterable<ExpressionStrategies> strategies) {
        this.strategies = strategies;
    }

    @Override
    public void apply(Optional<Expression> parent, Expression expression, AsgQuery query, CypherStrategyContext context) {
        Expression inner = ((Not) expression).getE();
        if (!(inner instanceof Variable) || !(((Variable) inner).getValue() instanceof CypherUtils.Wrapper)) {
            throw CypherUtils.unsupportedCondition(expression, "NOT applies to a single condition here");
        }
        Expression negated = Variable.of(((CypherUtils.Wrapper) ((Variable) inner).getValue()).negate());
        boolean applied = false;
        for (ExpressionStrategies s : strategies) {
            if (s.isApply(negated)) {
                s.apply(parent, negated, query, context);
                applied = true;
            }
        }
        if (!applied) {
            throw CypherUtils.unsupportedCondition(expression, "this condition has no negated form");
        }
    }

    @Override
    public boolean isApply(Expression expression) {
        return expression instanceof Not;
    }

    private final Iterable<ExpressionStrategies> strategies;
}
