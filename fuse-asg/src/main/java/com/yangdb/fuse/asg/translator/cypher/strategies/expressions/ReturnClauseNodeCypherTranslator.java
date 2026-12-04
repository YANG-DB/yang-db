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
import org.opencypher.v9_0.ast.AliasedReturnItem;
import org.opencypher.v9_0.ast.Return;
import org.opencypher.v9_0.ast.ReturnItem;
import org.opencypher.v9_0.expressions.FunctionInvocation;
import org.opencypher.v9_0.expressions.Property;
import org.opencypher.v9_0.expressions.Variable;

import java.util.*;
import java.util.function.Function;

import static scala.collection.JavaConverters.asJavaCollectionConverter;

/**
 * Reads the {@code RETURN} clause (7.11a). What it lists is recorded on {@link AsgQuery#getReturnSpec()} by
 * {@link ReturnVariableExpression}; anything it can't honour fails the query with "Unsupported Cypher RETURN"
 * (Q33 pattern) instead of being ignored.
 */
public class ReturnClauseNodeCypherTranslator implements CypherElementTranslatorStrategy<Return> {
    public static final String UNSUPPORTED = "Unsupported Cypher RETURN";
    private static final String SUPPORTED = "Supported: RETURN *, whole pattern variables (RETURN p, o) and "
            + "properties of pattern variables (RETURN d.name).";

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
        checkOrderSkipLimit(aReturn);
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
        final Ontology.Accessor ontology = ontologies == null ? null : ontologies.apply(query.getOnt()).orElse(null);
        for (ReturnItem item : items) {
            if (item instanceof AliasedReturnItem) {
                throw unsupported("the alias in '" + item.name() + " AS " + ((AliasedReturnItem) item).variable().name()
                        + "' is not supported");
            }
            final org.opencypher.v9_0.expressions.Expression e = item.expression();
            if (e instanceof Variable) {
                element(((Variable) e).name(), query, pathVariables);
            } else if (e instanceof Property && ((Property) e).map() instanceof Variable) {
                final String name = ((Variable) ((Property) e).map()).name();
                final String prop = ((Property) e).propertyKey().name();
                checkProperty(element(name, query, pathVariables), name, prop, ontology);
            } else if (e instanceof FunctionInvocation && ((FunctionInvocation) e).name().equals(DistinctExpression.DISTINCT)
                    && ((FunctionInvocation) e).args().size() == 1 && ((FunctionInvocation) e).args().head() instanceof Variable) {
                final String name = ((Variable) ((FunctionInvocation) e).args().head()).name();
                element(name, query, pathVariables);
                query.getReturnSpec().put(name, new ArrayList<>()); // distinct(x): x is returned whole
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
     * The one place that refuses {@code ORDER BY}, {@code SKIP} and {@code LIMIT} (Q34); F34.4 adds its single
     * accepted form ({@code ORDER BY search.score(n) DESC [LIMIT k]}) here.
     */
    protected void checkOrderSkipLimit(Return aReturn) {
        if (aReturn.orderBy().isDefined())
            throw unsupported("ORDER BY is not supported (it would be ignored)");
        if (aReturn.skip().isDefined())
            throw unsupported("SKIP is not supported (it would be ignored)");
        if (aReturn.limit().isDefined())
            throw unsupported("LIMIT is not supported (it would be ignored)");
    }

    private AsgEBase<EBase> element(String name, AsgQuery query, Set<String> pathVariables) {
        if (pathVariables.contains(name))
            throw unsupported("the path variable '" + name + "' is not supported");
        final Optional<AsgEBase<EBase>> byTag = AsgQueryUtil.getByTag(query.getStart(), name);
        if (!byTag.isPresent())
            throw unsupported("'" + name + "' is not a variable of the MATCH pattern");
        return byTag.get();
    }

    private void checkProperty(AsgEBase<EBase> element, String var, String prop, Ontology.Accessor ontology) {
        if (ontology == null) return;
        final Set<String> allowed = new HashSet<>();
        final EBase base = element.geteBase();
        if (base instanceof Rel) {
            final Optional<? extends BaseElement> r = ontology.$relation(((Rel) base).getrType());
            if (!r.isPresent()) return;
            add(allowed, r.get());
        } else {
            final Set<String> types = new HashSet<>();
            if (base instanceof ETyped) types.add(((ETyped) base).geteType());
            else if (base instanceof EConcrete) types.add(((EConcrete) base).geteType());
            else if (base instanceof EUntyped) types.addAll(((EUntyped) base).getvTypes());
            if (types.isEmpty()) {
                ontology.get().getEntityTypes().forEach(t -> add(allowed, t));
            } else {
                for (String t : types) {
                    final Optional<? extends BaseElement> et = ontology.$entity(t);
                    if (!et.isPresent()) return;
                    add(allowed, et.get());
                }
            }
        }
        final Optional<com.yangdb.fuse.model.ontology.Property> p = ontology.property(prop);
        if (allowed.contains(prop) || (p.isPresent() && allowed.contains(p.get().getpType()))) return;
        throw unsupported("'" + var + "." + prop + "': the type of '" + var + "' has no property '" + prop + "' in the ontology");
    }

    private void add(Set<String> allowed, BaseElement element) {
        if (element.getProperties() != null) allowed.addAll(element.getProperties());
        if (element.getIdField() != null) allowed.addAll(element.getIdField());
        if (element.getMetadata() != null) allowed.addAll(element.getMetadata());
    }

    public static FuseError.FuseErrorException unsupported(String why) {
        return new FuseError.FuseErrorException(UNSUPPORTED, new FuseError(UNSUPPORTED, why + ". " + SUPPORTED));
    }

    private final Iterable<ExpressionStrategies> strategies;
    private final Function<String, Optional<Ontology.Accessor>> ontologies;
}
