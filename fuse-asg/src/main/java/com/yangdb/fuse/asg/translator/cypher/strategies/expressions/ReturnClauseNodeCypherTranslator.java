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
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherElementTranslatorStrategy;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherStrategyContext;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherUtils;
import com.yangdb.fuse.model.GlobalConstants;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.ontology.BaseElement;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EConcrete;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import org.opencypher.v9_0.ast.DescSortItem;
import org.opencypher.v9_0.ast.SortItem;
import org.opencypher.v9_0.ast.AliasedReturnItem;
import org.opencypher.v9_0.ast.Return;
import org.opencypher.v9_0.ast.ReturnItem;
import org.opencypher.v9_0.expressions.FunctionInvocation;
import org.opencypher.v9_0.expressions.Property;
import org.opencypher.v9_0.expressions.Variable;

import java.util.*;
import java.util.function.Function;

import static scala.collection.JavaConverters.asJavaCollectionConverter;
import static scala.collection.JavaConverters.seqAsJavaListConverter;

/**
 * Reads the {@code RETURN} clause (7.11a). What it lists is recorded on {@link AsgQuery#getReturnSpec()} by
 * {@link ReturnVariableExpression}; anything it can't honour fails the query with "Unsupported Cypher RETURN"
 * (Q33 pattern) instead of being ignored.
 */
public class ReturnClauseNodeCypherTranslator implements CypherElementTranslatorStrategy<Return> {
    public static final String UNSUPPORTED = "Unsupported Cypher RETURN";
    private static final String SUPPORTED = "Supported: RETURN *, whole pattern variables (RETURN p, o), "
            + "properties of pattern variables (RETURN d.name), counts, sums, averages, minimums and maximums "
            + "(RETURN p.id, count(*) AS n).";

    public ReturnClauseNodeCypherTranslator(Iterable<ExpressionStrategies> strategies) {
        this(strategies, null);
    }

    /** @param ontologies resolves an ontology by name, to check returned properties; null skips that check */
    public ReturnClauseNodeCypherTranslator(Iterable<ExpressionStrategies> strategies,
                                            Function<String, Optional<Ontology.Accessor>> ontologies) {
        this.strategies = strategies;
        this.ontologies = ontologies;
    }

    public void apply(Return aReturn, AsgQuery query, CypherStrategyContext context) {
        apply(aReturn, query, context, Collections.emptySet());
    }

    /** @param pathVariables names of path variables ({@code MATCH x = ...}) of the pattern, refused if returned */
    public void apply(Return aReturn, AsgQuery query, CypherStrategyContext context, Set<String> pathVariables) {
        final Ontology.Accessor ontology = ontologies == null ? null : ontologies.apply(query.getOnt()).orElse(null);
        if (AggregateReturn.isAggregate(aReturn)) {
            new AggregateReturn(aReturn, query, context, pathVariables, ontology).apply();
            return;
        }
        checkOrderSkipLimit(aReturn, query);
        if (aReturn.distinct()) {
            throw unsupported("RETURN DISTINCT is not supported (the result already has no duplicate rows)");
        }
        final Collection<ReturnItem> items = asJavaCollectionConverter(aReturn.returnItems().items()).asJavaCollection();
        if (aReturn.returnItems().includeExisting()) {
            if (!items.isEmpty()) {
                throw unsupported("RETURN * can't be combined with other items");
            }
            return; // RETURN *: no spec, everything is returned
        }
        for (ReturnItem item : items) {
            if (item instanceof AliasedReturnItem) {
                throw unsupported("the alias in '" + item.expression().asCanonicalStringVal() + " AS " + item.name()
                        + "' is not supported without an aggregate");
            }
            final org.opencypher.v9_0.expressions.Expression e = item.expression();
            if (e instanceof Variable) {
                element(((Variable) e).name(), query, pathVariables);
            } else if (e instanceof Property && ((Property) e).map() instanceof Variable) {
                final String name = ((Variable) ((Property) e).map()).name();
                final String prop = ((Property) e).propertyKey().name();
                checkProperty(element(name, query, pathVariables), name, prop, ontology, true);
            } else if (e instanceof FunctionInvocation && ((FunctionInvocation) e).name().equals(DistinctExpression.DISTINCT)
                    && ((FunctionInvocation) e).args().size() == 1 && ((FunctionInvocation) e).args().head() instanceof Variable) {
                final String name = ((Variable) ((FunctionInvocation) e).args().head()).name();
                element(name, query, pathVariables);
                query.getReturnSpec().put(name, new ArrayList<>()); // distinct(x): x is returned whole
            } else if (isScore(e)) {
                throw unsupported("RETURN search.score(...) is not supported yet; the score only orders the rows: "
                        + "ORDER BY search.score(n) DESC");
            } else {
                throw unsupported("the expression '" + item.name() + "' is not supported");
            }
        }
        // translated only after every item is known to be valid
        for (ReturnItem item : items) {
            Expression c = CypherUtils.reWrite(item.expression());
            strategies.forEach(s -> {
                if (s.isApply(c)) s.apply(Optional.empty(), c, query, context);
            });
        }
    }

    /**
     * The one place that refuses {@code ORDER BY}, {@code SKIP} and {@code LIMIT} (Q34), except F34.4's single
     * accepted form: {@code MATCH (n:T) WHERE ...search.match(n.p, ...)... RETURN n ORDER BY search.score(n) DESC
     * [LIMIT k]}, which sets {@link AsgQuery#setScoreOrder} (one scoring search of the single entity).
     */
    protected void checkOrderSkipLimit(Return aReturn, AsgQuery query) {
        if (aReturn.skip().isDefined())
            throw unsupported("SKIP is not supported (it would be ignored)");
        if (!aReturn.orderBy().isDefined()) {
            if (aReturn.limit().isDefined())
                throw unsupported("LIMIT is not supported without ORDER BY search.score(n) DESC (it would be ignored)");
            return;
        }
        final String form = "ORDER BY is supported only as 'ORDER BY search.score(n) DESC [LIMIT k]' on a query of one "
                + "node with a search predicate";
        final List<SortItem> sorts = new ArrayList<>(asJavaCollectionConverter(aReturn.orderBy().get().sortItems()).asJavaCollection());
        if (sorts.size() != 1 || !isScore(sorts.get(0).expression())) {
            throw unsupported("this ORDER BY is not supported (it would be ignored); " + form);
        }
        if (!(sorts.get(0) instanceof DescSortItem)) {
            throw unsupported("ORDER BY search.score(...) ASC is not supported, the best matches come first: use DESC");
        }
        final String tag = ((Variable) ((FunctionInvocation) sorts.get(0).expression()).args().head()).name();
        final List<AsgEBase<EEntityBase>> entities = AsgQueryUtil.elements(query, EEntityBase.class);
        if (entities.size() != 1 || !AsgQueryUtil.elements(query, Rel.class).isEmpty()) {
            throw unsupported("ORDER BY search.score(...) is supported on a pattern of a single node only; " + form);
        }
        if (!tag.equals(entities.get(0).geteBase().geteTag())) {
            throw unsupported("'" + tag + "' in ORDER BY search.score(" + tag + ") is not the node of the MATCH pattern ("
                    + entities.get(0).geteBase().geteTag() + ")");
        }
        if (!hasSearchPredicate(entities.get(0))) {
            throw unsupported("ORDER BY search.score(" + tag + ") needs a search predicate in the WHERE clause, such as "
                    + "search.match(" + tag + ".description, 'words') or knn(" + tag + ".embedding, $v, 10), joined to the other "
                    + "conditions with AND");
        }
        long limit = AsgQuery.SCORE_ORDER_NO_LIMIT;
        if (aReturn.limit().isDefined()) {
            limit = wholeNumber("LIMIT", aReturn.limit().get().expression());
            if (limit < 1 || limit > MAX_SCORE_LIMIT) {
                throw unsupported("LIMIT with ORDER BY search.score(...) must be between 1 and " + MAX_SCORE_LIMIT
                        + " (one search returns at most that many hits)");
            }
        }
        query.setScoreOrder(limit);
    }

    /** the number of a SKIP or LIMIT; one too large for 64 bits is the largest */
    static long wholeNumber(String clause, org.opencypher.v9_0.expressions.Expression e) {
        if (!(e instanceof org.opencypher.v9_0.expressions.IntegerLiteral)) {
            throw unsupported(clause + " must be an integer number, not an expression or a parameter");
        }
        try {
            return ((org.opencypher.v9_0.expressions.IntegerLiteral) e).value().longValue();
        } catch (NumberFormatException ex) {
            return Long.MAX_VALUE;
        }
    }

    /** the largest k: OpenSearch's default {@code index.max_result_window} */
    public static final long MAX_SCORE_LIMIT = 10000;

    static boolean isScore(org.opencypher.v9_0.expressions.Expression e) {
        if (!(e instanceof FunctionInvocation)) return false;
        final FunctionInvocation f = (FunctionInvocation) e;
        final List<String> parts = seqAsJavaListConverter(f.namespace().parts()).asJava();
        return parts.size() == 1 && parts.get(0).equalsIgnoreCase(SearchFunctionExpression.NAMESPACE)
                && f.functionName().name().equalsIgnoreCase("score")
                && f.args().size() == 1 && f.args().head() instanceof Variable;
    }

    /** a positive search predicate among the AND-ed conditions of the entity (not inside an OR or a NOT) */
    private static boolean hasSearchPredicate(AsgEBase<? extends EBase> entity) {
        return AsgQueryUtil.nextDescendants(entity, EPropGroup.class).stream()
                .map(g -> (EPropGroup) g.geteBase())
                .anyMatch(g -> g.getQuantType() == QuantType.all && g.getProps().stream().anyMatch(p -> p.getCon() != null
                        && SEARCH_OPS.contains(p.getCon().getOp())));
    }

    private static final Set<ConstraintOp> SEARCH_OPS = EnumSet.of(ConstraintOp.match, ConstraintOp.match_phrase,
            ConstraintOp.query_string, ConstraintOp.fuzzyEq, ConstraintOp.knn);

    static AsgEBase<EBase> element(String name, AsgQuery query, Set<String> pathVariables) {
        if (pathVariables.contains(name))
            throw unsupported("the path variable '" + name + "' is not supported");
        final Optional<AsgEBase<EBase>> byTag = AsgQueryUtil.getByTag(query.getStart(), name);
        if (!byTag.isPresent())
            throw unsupported("'" + name + "' is not a variable of the MATCH pattern");
        return byTag.get();
    }

    /** @param metadata metadata fields are accepted too; they are not fetched, so a group can't be computed from them */
    static void checkProperty(AsgEBase<EBase> element, String var, String prop, Ontology.Accessor ontology, boolean metadata) {
        if (ontology == null) return;
        final Set<String> allowed = new HashSet<>();
        if (!metadata) allowed.addAll(Arrays.asList(GlobalConstants.ID, GlobalConstants.TYPE)); // every element has them
        final EBase base = element.geteBase();
        if (base instanceof Rel) {
            final Optional<? extends BaseElement> r = ontology.$relation(((Rel) base).getrType());
            if (!r.isPresent()) return;
            add(allowed, r.get(), metadata);
        } else {
            final Set<String> types = new HashSet<>();
            if (base instanceof ETyped) types.add(((ETyped) base).geteType());
            else if (base instanceof EConcrete) types.add(((EConcrete) base).geteType());
            else if (base instanceof EUntyped) types.addAll(((EUntyped) base).getvTypes());
            if (types.isEmpty()) {
                ontology.get().getEntityTypes().forEach(t -> add(allowed, t, metadata));
            } else {
                for (String t : types) {
                    final Optional<? extends BaseElement> et = ontology.$entity(t);
                    if (!et.isPresent()) return;
                    // F47: a node of the type may be of any of its subtypes
                    ontology.subTypes(t).forEach(subType -> ontology.$entity(subType).ifPresent(e -> add(allowed, e, metadata)));
                }
            }
        }
        final Optional<com.yangdb.fuse.model.ontology.Property> p = ontology.property(prop);
        if (allowed.contains(prop) || (p.isPresent() && allowed.contains(p.get().getpType()))) return;
        throw unsupported("'" + var + "." + prop + "': the type of '" + var + "' has no property '" + prop + "' in the ontology");
    }

    private static void add(Set<String> allowed, BaseElement element, boolean metadata) {
        if (element.getProperties() != null) allowed.addAll(element.getProperties());
        if (!metadata) return;
        if (element.getIdField() != null) allowed.addAll(element.getIdField());
        if (element.getMetadata() != null) allowed.addAll(element.getMetadata());
    }

    public static FuseError.FuseErrorException unsupported(String why) {
        return new FuseError.FuseErrorException(UNSUPPORTED, new FuseError.Refusal(UNSUPPORTED, why + ". " + SUPPORTED));
    }

    private final Iterable<ExpressionStrategies> strategies;
    private final Function<String, Optional<Ontology.Accessor>> ontologies;
}
