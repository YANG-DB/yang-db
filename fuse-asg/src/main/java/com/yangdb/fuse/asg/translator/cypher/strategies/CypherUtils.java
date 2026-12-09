package com.yangdb.fuse.asg.translator.cypher.strategies;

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



import com.bpodgursky.jbool_expressions.NExpression;
import com.bpodgursky.jbool_expressions.Variable;
import com.bpodgursky.jbool_expressions.rules.RuleSet;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.quant.Quant1;
import com.yangdb.fuse.model.query.quant.QuantBase;
import com.yangdb.fuse.model.query.quant.QuantType;
import org.opencypher.v9_0.expressions.*;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.asgQuery.AsgQueryUtil.maxEntityNum;
import static com.yangdb.fuse.model.asgQuery.AsgQueryUtil.maxQuantNum;
import static scala.collection.JavaConverters.asJavaCollectionConverter;

//import org.opencypher.v9_0.expressions.*;


public interface CypherUtils {

    static <T> Collection<T> reverse(Collection<T> list) {
        List<T> target = new ArrayList<>(list);
        Collections.reverse(target);
        return target;

    }

    static QuantType type(Optional<com.bpodgursky.jbool_expressions.Expression> operation, Set<Variable> distinct) {
        if (!operation.isPresent())
            return QuantType.all;

        if (operation.get() instanceof com.bpodgursky.jbool_expressions.Or) {
            //if operator refers to a single operand -> accept some
            if (distinct.size() == 1)
                return QuantType.some;
            else
                //since other operand appear in different traversal pattern -> accept all
                return QuantType.all;
        }
        return QuantType.all;

    }

    static AsgEBase<? extends EBase> quant(AsgEBase<? extends EBase> byTag,
                                 Optional<com.bpodgursky.jbool_expressions.Expression> operation,
                                 AsgQuery query, CypherStrategyContext context) {
        //next find the quant associated with this element - if none found create one
        if (!AsgQueryUtil.nextAdjacentDescendant(byTag, QuantBase.class).isPresent()) {
            final int current = maxEntityNum(query);
            final int currentQuantMax = maxQuantNum(query);
            final int newCurrent = current * 100 > currentQuantMax ? (current * 100) : (current+1)*100;

            final Set<Variable> distinct = distinct(operation);
            //quants will get enum according to the next formula = scopeElement.enum * 100
            final AsgEBase<Quant1> quantAsg = new AsgEBase<>(new Quant1(newCurrent, CypherUtils.type(operation, distinct), new ArrayList<>(), 0));
            //is scope already has next - add them to the newly added quant
            if (context.getScope().hasNext()) {
                final List<AsgEBase<? extends EBase>> next = context.getScope().getNext();
                quantAsg.setNext(new ArrayList<>(next));
                context.getScope().setNext(new ArrayList<>());
            }
            context.getScope().addNext(quantAsg);
            context.scope(quantAsg);
        }
        return AsgQueryUtil.nextAdjacentDescendant(byTag, QuantBase.class).get();
    }

    static Set<Variable> distinct(Optional<com.bpodgursky.jbool_expressions.Expression> operation) {
        Set<Variable> vars = new HashSet<>();
        if (!operation.isPresent()) return Collections.emptySet();

        if (NExpression.class.isAssignableFrom(operation.get().getClass())) {
            final List<com.bpodgursky.jbool_expressions.Expression> children = ((NExpression) operation.get()).getChildren();
            children.forEach(c -> vars.addAll(distinct(Optional.of(c))));
        } else if (com.bpodgursky.jbool_expressions.Variable.class.isAssignableFrom(operation.get().getClass())) {
            return Collections.singleton(((Variable) operation.get()));
        }

        return vars;
    }

    static com.bpodgursky.jbool_expressions.Expression reWrite(org.opencypher.v9_0.expressions.Expression expression) {
        final com.bpodgursky.jbool_expressions.Expression traversal = Traversal.traversal(expression);
        final com.bpodgursky.jbool_expressions.Expression simplify = RuleSet.simplify(traversal);
        final com.bpodgursky.jbool_expressions.Expression dnf = RuleSet.toDNF(simplify);
        final com.bpodgursky.jbool_expressions.Expression simplifyDnf = RuleSet.simplify(dnf);
        return simplifyDnf;
    }


    static String asCanonicalStringVal(com.bpodgursky.jbool_expressions.Expression expression) {
        if (expression instanceof NExpression) {
            StringJoiner joiner = new StringJoiner(" " + expression.getExprType() + " ");
            ((NExpression) expression).getChildren().forEach(e ->
                    joiner.add(asCanonicalStringVal(((com.bpodgursky.jbool_expressions.Expression) e))));
            return joiner.toString();
        } else if (expression instanceof Variable) {
            final Expression value = (Expression) ((Variable) expression).getValue();
            if (value instanceof HasLabels) {
                return ((HasLabels) value).expression().asCanonicalStringVal();
            }
        }
        return "";
    }


    class Traversal {

        public static com.bpodgursky.jbool_expressions.Expression traversal(org.opencypher.v9_0.expressions.Expression expression) {
            if (expression instanceof Not) {
                return com.bpodgursky.jbool_expressions.Not.of(traversal(((Not) expression).rhs()));
            }
            if (expression instanceof Or) {
                return com.bpodgursky.jbool_expressions.Or.of(
                        traversal(((Or) expression).lhs()),
                        traversal(((Or) expression).rhs()));
            }

            if (expression instanceof And) {
                return com.bpodgursky.jbool_expressions.And.of(
                        traversal(((And) expression).lhs()),
                        traversal(((And) expression).rhs()));
            }
            return Variable.of(Wrapper.of(expression));
        }
    }


    static List<org.opencypher.v9_0.expressions.Variable> func(org.opencypher.v9_0.expressions.Expression expression) {
        return
                expression!=null ? asJavaCollectionConverter(expression.subExpressions()).asJavaCollection().stream()
                .filter(v -> org.opencypher.v9_0.expressions.FunctionInvocation.class.isAssignableFrom(v.getClass()))
                .collect(Collectors.toList()).stream()
                .map(p-> ((org.opencypher.v9_0.expressions.Variable) p))
                .collect(Collectors.toList()) : Collections.emptyList();

    }
    static List<org.opencypher.v9_0.expressions.Variable> var(org.opencypher.v9_0.expressions.Expression expression) {
        return
                expression!=null ? asJavaCollectionConverter(expression.subExpressions()).asJavaCollection().stream()
                .filter(v -> org.opencypher.v9_0.expressions.Variable.class.isAssignableFrom(v.getClass()))
                .collect(Collectors.toList()).stream()
                .map(p-> ((org.opencypher.v9_0.expressions.Variable) p))
                .collect(Collectors.toList()) : Collections.emptyList();

    }

    static List<org.opencypher.v9_0.expressions.Literal> literal(org.opencypher.v9_0.expressions.Expression expression) {
        return asJavaCollectionConverter(expression.subExpressions()).asJavaCollection().stream()
                .filter(v -> org.opencypher.v9_0.expressions.Literal.class.isAssignableFrom(v.getClass()))
                .collect(Collectors.toList()).stream()
                .map(p-> ((org.opencypher.v9_0.expressions.Literal) p))
                .collect(Collectors.toList());

    }

    /** True when the jbool variable wraps a negated condition ({@code NOT ...}, folded in by {@code NotExpression}). */
    static boolean negated(com.bpodgursky.jbool_expressions.Expression expression) {
        return expression instanceof Variable
                && ((Variable) expression).getValue() instanceof Wrapper
                && ((Wrapper) ((Variable) expression).getValue()).isNegated();
    }

    /** The condition as the user wrote it, for error messages. */
    static String describe(com.bpodgursky.jbool_expressions.Expression expression) {
        if (expression instanceof Variable && ((Variable) expression).getValue() instanceof Wrapper) {
            return ((Variable) expression).getValue().toString();
        }
        if (expression instanceof com.bpodgursky.jbool_expressions.Not) {
            return "NOT " + describe(((com.bpodgursky.jbool_expressions.Not) expression).getE());
        }
        if (expression instanceof NExpression) {
            StringJoiner joiner = new StringJoiner(" " + expression.getExprType().toUpperCase(Locale.ROOT) + " ", "(", ")");
            ((NExpression<?>) expression).getChildren().forEach(e -> joiner.add(describe(e)));
            return joiner.toString();
        }
        return String.valueOf(expression);
    }

    /**
     * Q33: runs every strategy that accepts the condition, and fails when none does, instead of dropping the condition
     * (which returned the rows it should have filtered out).
     */
    static void applyStrategies(Iterable<? extends com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ExpressionStrategies> strategies,
                                Optional<com.bpodgursky.jbool_expressions.Expression> parent,
                                com.bpodgursky.jbool_expressions.Expression expression,
                                AsgQuery query, CypherStrategyContext context) {
        boolean applied = false;
        for (com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ExpressionStrategies s : strategies) {
            if (s.isApply(expression)) {
                s.apply(parent, expression, query, context);
                applied = true;
            }
        }
        if (!applied) {
            throw unsupportedCondition(expression, null);
        }
    }

    static com.yangdb.fuse.model.resourceInfo.FuseError.FuseErrorException unsupportedCondition(
            com.bpodgursky.jbool_expressions.Expression expression, String why) {
        String description = "The WHERE condition '" + describe(expression) + "' is not supported"
                + (why == null ? "" : ": " + why) + ". Supported: comparisons (=, <>, <, <=, >, >=), IN, CONTAINS, "
                + "STARTS WITH, ENDS WITH and =~ on a property of a pattern variable, the full-text search functions "
                + "(search.match, search.match_phrase, search.query_string, search.fuzzy), labels (n:Label), "
                + "count(...) filters, and NOT of any of these but =~, labels and count(...).";
        return new com.yangdb.fuse.model.resourceInfo.FuseError.FuseErrorException("Unsupported Cypher condition",
                new com.yangdb.fuse.model.resourceInfo.FuseError.Refusal("Unsupported Cypher condition", description));
    }

    class Wrapper {
        private org.opencypher.v9_0.expressions.Expression expression;
        private boolean negated;

        private Wrapper(Expression expression) {
            this(expression, false);
        }

        private Wrapper(Expression expression, boolean negated) {
            this.expression = expression;
            this.negated = negated;
        }

        public static Wrapper of(Expression expression) {
            return new Wrapper(expression);
        }

        public Expression getExpression() {
            return expression;
        }

        /** {@code NOT} of this condition */
        public boolean isNegated() {
            return negated;
        }

        public Wrapper negate() {
            return new Wrapper(expression, !negated);
        }

        List<org.opencypher.v9_0.expressions.Variable> var() {
            return CypherUtils.var(expression);
        }

        public boolean isVar() {
            return var().size() > 0;
        }

        public Optional<String> getVar() {
            return isVar() ? Optional.of(var().get(0).name()) : Optional.empty();
        }

        @Override
        public String toString() {
            return (negated ? "NOT " : "") + expression.asCanonicalStringVal();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Wrapper wrapper = (Wrapper) o;
            return negated == wrapper.negated && Objects.equals(expression, wrapper.expression);
        }

        @Override
        public int hashCode() {
            // unchanged for a plain condition: jbool orders an AND / OR's children by hash, and so the ASG's shape
            return negated ? Objects.hash(expression, true) : Objects.hash(expression);
        }
    }
}
