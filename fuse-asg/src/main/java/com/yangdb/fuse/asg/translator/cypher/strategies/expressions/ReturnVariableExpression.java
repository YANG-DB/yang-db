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
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import org.opencypher.v9_0.expressions.Property;
import org.opencypher.v9_0.expressions.Variable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Records a returned variable ({@code RETURN p}) or property ({@code RETURN d.name}) on
 * {@link AsgQuery#getReturnSpec()}: an empty list is the whole element, which wins over properties of the same tag.
 */
public class ReturnVariableExpression extends BaseExpressionStrategy {

    @Override
    public void apply(Optional<Expression> parent, Expression expression, AsgQuery query, CypherStrategyContext context) {
        final org.opencypher.v9_0.expressions.Expression e = cypher(expression);
        final Map<String, List<String>> spec = query.getReturnSpec();
        if (e instanceof Variable) {
            spec.put(((Variable) e).name(), new ArrayList<>());
        } else if (e instanceof Property && ((Property) e).map() instanceof Variable) {
            final String tag = ((Variable) ((Property) e).map()).name();
            final String prop = ((Property) e).propertyKey().name();
            final List<String> props = spec.get(tag);
            if (props == null) {
                final List<String> created = new ArrayList<>();
                created.add(prop);
                spec.put(tag, created);
            } else if (!props.isEmpty() && !props.contains(prop)) {
                props.add(prop);
            }
        }
    }

    @Override
    public boolean isApply(Expression expression) {
        final org.opencypher.v9_0.expressions.Expression e = cypher(expression);
        return e instanceof Variable || e instanceof Property;
    }

    private static org.opencypher.v9_0.expressions.Expression cypher(Expression expression) {
        if (!(expression instanceof com.bpodgursky.jbool_expressions.Variable)) return null;
        final Object value = ((com.bpodgursky.jbool_expressions.Variable) expression).getValue();
        return value instanceof CypherUtils.Wrapper ? ((CypherUtils.Wrapper) value).getExpression() : null;
    }
}
