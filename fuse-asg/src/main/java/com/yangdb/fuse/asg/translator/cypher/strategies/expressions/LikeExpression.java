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
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import org.opencypher.v9_0.expressions.RegexMatch;
import org.opencypher.v9_0.expressions.StringLiteral;

import java.util.regex.Pattern;

import static com.yangdb.fuse.model.query.properties.constraint.Constraint.of;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.like;

public class LikeExpression extends BaseEqualityExpression<RegexMatch> {
    /** what is left of a pattern without its {@code .*} must have none of these */
    private static final Pattern REGEX_SYNTAX = Pattern.compile("[\\\\.\\[\\]{}()*+?^$|]");

    @Override
    protected RegexMatch get(org.opencypher.v9_0.expressions.Expression expression) {
        return (RegexMatch) expression;
    }

    protected Constraint constraint(String operator, org.opencypher.v9_0.expressions.Expression literal) {
        switch (operator) {
            case "=~": return of(like,literal.asCanonicalStringVal()
                    .replace(".*","*"));
        }
        throw new IllegalArgumentException("condition "+literal.asCanonicalStringVal()+" doesn't match any supported V1 constraints");
    }

    /** Q119: {@code .*} is the only part of a regular expression that the {@code like} filter can run */
    @Override
    protected void checkValue(Expression expression, org.opencypher.v9_0.expressions.Expression value) {
        super.checkValue(expression, value);
        if (!(value instanceof StringLiteral)
                || REGEX_SYNTAX.matcher(((StringLiteral) value).value().replace(".*", "")).find()) {
            throw CypherUtils.unsupportedCondition(expression, "=~ takes a string in which '.*' (any text) is the only "
                    + "regular-expression syntax, as in p.name =~ 'a.*b'; for text that holds other special characters "
                    + "use =, CONTAINS, STARTS WITH or ENDS WITH");
        }
    }

    @Override
    public boolean isApply(Expression expression) {
        return ((expression instanceof com.bpodgursky.jbool_expressions.Variable) &&
                ((CypherUtils.Wrapper) ((com.bpodgursky.jbool_expressions.Variable) expression).getValue()).getExpression() instanceof RegexMatch);
    }
}
