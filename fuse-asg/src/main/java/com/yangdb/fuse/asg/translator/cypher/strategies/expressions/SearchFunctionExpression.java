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
import com.bpodgursky.jbool_expressions.Variable;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherStrategyContext;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherUtils;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import org.opencypher.v9_0.expressions.FunctionInvocation;
import org.opencypher.v9_0.expressions.Property;
import org.opencypher.v9_0.expressions.StringLiteral;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static scala.collection.JavaConverters.asJavaCollectionConverter;
import static scala.collection.JavaConverters.seqAsJavaListConverter;

/**
 * Full-text search predicates in Cypher (ROADMAP F34.2): {@code search.match(x.p, 'words')},
 * {@code search.match_phrase}, {@code search.query_string} and {@code search.fuzzy}, each a filter on the property
 * with the V1 operator of the same name, so it runs as the OpenSearch query of that name on the analysed field, at
 * any position of a pattern. Under {@code NOT} it uses the negated operator. Design:
 * docs/revival/F34_SEARCH_IN_CYPHER.md.
 */
public class SearchFunctionExpression extends BaseExpressionStrategy {
    public static final String NAMESPACE = "search";

    /** function name → { operator, operator under NOT } */
    static final Map<String, ConstraintOp[]> FUNCTIONS = new LinkedHashMap<>();

    static {
        FUNCTIONS.put("match", new ConstraintOp[]{ConstraintOp.match, ConstraintOp.notMatch});
        FUNCTIONS.put("match_phrase", new ConstraintOp[]{ConstraintOp.match_phrase, ConstraintOp.notMatchPhrase});
        FUNCTIONS.put("query_string", new ConstraintOp[]{ConstraintOp.query_string, ConstraintOp.notQueryString});
        FUNCTIONS.put("fuzzy", new ConstraintOp[]{ConstraintOp.fuzzyEq, ConstraintOp.fuzzyNe});
    }

    @Override
    public void apply(Optional<Expression> parent, Expression expression, AsgQuery query, CypherStrategyContext context) {
        FunctionInvocation f = (FunctionInvocation) ((CypherUtils.Wrapper) ((Variable) expression).getValue()).getExpression();
        String name = f.functionName().name().toLowerCase(Locale.ROOT);
        ConstraintOp[] ops = FUNCTIONS.get(name);
        if (ops == null) {
            throw CypherUtils.unsupportedCondition(expression, "there is no function search." + f.functionName().name()
                    + "; the search functions are " + names());
        }
        List<org.opencypher.v9_0.expressions.Expression> args = new ArrayList<>(asJavaCollectionConverter(f.args()).asJavaCollection());
        if (args.size() == 3) {
            throw CypherUtils.unsupportedCondition(expression, "search." + name
                    + " takes two arguments, a property and a string; options such as {fuzziness: 1} are not supported yet");
        }
        if (args.size() != 2) {
            throw CypherUtils.unsupportedCondition(expression, "search." + name
                    + " takes two arguments, a property and a string, as in search." + name + "(g.description, 'words')");
        }
        if (!(args.get(0) instanceof Property)
                || !(((Property) args.get(0)).map() instanceof org.opencypher.v9_0.expressions.Variable)) {
            throw CypherUtils.unsupportedCondition(expression, "the first argument of search." + name
                    + " must be a property of a pattern variable, such as g.description");
        }
        if (!(args.get(1) instanceof StringLiteral)) {
            throw CypherUtils.unsupportedCondition(expression, "the second argument of search." + name + " must be a string");
        }
        Property property = (Property) args.get(0);
        String tag = ((org.opencypher.v9_0.expressions.Variable) property.map()).name();
        String keyName = property.propertyKey().name();
        Constraint constraint = Constraint.of(ops[CypherUtils.negated(expression) ? 1 : 0], ((StringLiteral) args.get(1)).value());
        addFilter(parent, expression, query, context, tag, keyName, () -> constraint, () -> constraint);
    }

    @Override
    public boolean isApply(Expression expression) {
        if (!(expression instanceof Variable) || !(((Variable) expression).getValue() instanceof CypherUtils.Wrapper)) {
            return false;
        }
        org.opencypher.v9_0.expressions.Expression e = ((CypherUtils.Wrapper) ((Variable) expression).getValue()).getExpression();
        if (!(e instanceof FunctionInvocation)) {
            return false;
        }
        List<String> parts = seqAsJavaListConverter(((FunctionInvocation) e).namespace().parts()).asJava();
        // search.knn is KnnFunctionExpression's (F16)
        return parts.size() == 1 && parts.get(0).equalsIgnoreCase(NAMESPACE) && !KnnFunctionExpression.isKnn(expression);
    }

    static String names() {
        StringBuilder b = new StringBuilder();
        FUNCTIONS.keySet().forEach(n -> b.append(b.length() == 0 ? "" : ", ").append("search.").append(n));
        return b.toString();
    }
}
