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


import com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ExpressionStrategies;
import com.yangdb.fuse.asg.translator.cypher.strategies.expressions.ReturnClauseNodeCypherTranslator;
import com.yangdb.fuse.asg.translator.cypher.strategies.expressions.WhereClauseNodeCypherTranslator;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import org.opencypher.v9_0.ast.*;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.opencypher.v9_0.expressions.LogicalVariable;
import org.opencypher.v9_0.expressions.NamedPatternPart;
import org.opencypher.v9_0.expressions.PatternElement;
import org.opencypher.v9_0.expressions.PatternPart;
import org.opencypher.v9_0.expressions.ShortestPaths;
import org.opencypher.v9_0.expressions.Variable;
import scala.collection.Seq;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static scala.collection.JavaConverters.asJavaCollectionConverter;

public class MatchCypherTranslatorStrategy implements CypherTranslatorStrategy {

    public MatchCypherTranslatorStrategy(Iterable<CypherElementTranslatorStrategy> strategies, WhereClauseNodeCypherTranslator whereClause, ReturnClauseNodeCypherTranslator returnClause) {
        this.strategies = strategies;
        this.whereClause = whereClause;
        this.returnClause = returnClause;
        this.maxHops = AsgShortestPath.DEFAULT_MAX_HOPS;
        this.ontologies = null;
    }

    /**
     * @param maxHops    F2.1: the engine maximum n of {@code shortestPath((a)-[:T*..n]-(b))}
     * @param ontologies the ontology of a query by name, for the shortestPath type rule
     */
    public MatchCypherTranslatorStrategy(Iterable<CypherElementTranslatorStrategy> strategies, WhereClauseNodeCypherTranslator whereClause,
                                         ReturnClauseNodeCypherTranslator returnClause, int maxHops,
                                         Function<String, Optional<Ontology.Accessor>> ontologies) {
        this(strategies, whereClause, returnClause);
        this.maxHops = maxHops;
        this.ontologies = ontologies;
    }

    @Override
    public void apply(AsgQuery query, CypherStrategyContext context) {
        final Statement statement = context.getStatement();
        if (!(statement instanceof Query)) return;

        Query cypherQuery = (Query) statement;
        final QueryPart part = cypherQuery.part();
        if (!(part instanceof SingleQuery)) {
            throw unsupportedClause("UNION", "a query must be one MATCH ... RETURN");
        }
        if (part instanceof SingleQuery) {
            checkClauses((SingleQuery) part);
            manageMatchStatement(query, context, (SingleQuery) part);
            manageReturnStatement(query, context, (SingleQuery) part);
        }
    }

    /**
     * Q35: only the first MATCH and the RETURN are translated; every other clause used to be dropped without an
     * error, so the query returned rows it shouldn't. Anything else is refused, naming the clause.
     */
    private void checkClauses(SingleQuery part) {
        boolean seenMatch = false;
        for (Clause clause : asJavaCollectionConverter(part.clauses()).asJavaCollection()) {
            if (clause instanceof Return) continue;
            if (clause instanceof Match && !((Match) clause).optional() && !seenMatch) {
                seenMatch = true;
                continue;
            }
            final String name = clauseName(clause);
            throw unsupportedClause(name, name.contains("MATCH") && seenMatch
                    ? "only one MATCH clause is translated (list further patterns in the same MATCH, separated by commas)"
                    : "only MATCH ... [WHERE ...] RETURN is translated");
        }
    }

    private static String clauseName(Clause clause) {
        if (clause instanceof Match) return ((Match) clause).optional() ? "OPTIONAL MATCH" : "MATCH";
        return clause.name().toUpperCase();
    }

    static FuseError.FuseErrorException unsupportedClause(String name, String why) {
        return new FuseError.FuseErrorException("Unsupported Cypher clause", new FuseError("Unsupported Cypher clause",
                "The " + name + " clause is not supported: " + why + ". It would be ignored, so the query is refused."));
    }

    private Set<String> pathVariables(SingleQuery part) {
        final Set<String> names = new HashSet<>();
        asJavaCollectionConverter(part.clauses()).asJavaCollection().stream()
                .filter(c -> c instanceof Match && !((Match) c).optional()).findFirst()
                .ifPresent(m -> asJavaCollectionConverter(((Match) m).pattern().patternParts()).asJavaCollection()
                        .forEach(p -> {
                            if (p instanceof NamedPatternPart) names.add(((NamedPatternPart) p).variable().name());
                        }));
        return names;
    }

    private void manageReturnStatement(AsgQuery query, CypherStrategyContext context, SingleQuery part) {
        final Seq<Clause> clauses = part.clauses();
        final Optional<Clause> clause = asJavaCollectionConverter(clauses).asJavaCollection()
                .stream().filter(c -> c.getClass().isAssignableFrom(Return.class)).findAny();

        if (!clause.isPresent()) return;

        Return aReturn = (Return) clause.get();
        if (query.getShortestPath() != null && shortestPathReturn(aReturn, pathVariables(part))) return;
        // handle return aliases and functions (distinct / groupBy )
        returnClause.apply(aReturn, query, context, pathVariables(part));
    }

    private void manageMatchStatement(AsgQuery query, CypherStrategyContext context, SingleQuery part) {
        final Seq<Clause> clauses = part.clauses();
        final Optional<Clause> matchClause = asJavaCollectionConverter(clauses).asJavaCollection()
                .stream().filter(c -> c.getClass().isAssignableFrom(Match.class)).findAny();

        if (!matchClause.isPresent()) return;

        //manage patterns
        final Match match = (Match) matchClause.get();

        if (!match.where().isEmpty()) {
            context.where(match.where().get());
        }

        final Collection<PatternPart> patternParts = asJavaCollectionConverter(match.pattern().patternParts()).asJavaCollection();
        final List<ShortestPaths> shortestPaths = patternParts.stream().map(MatchCypherTranslatorStrategy::shortestPaths)
                .filter(java.util.Objects::nonNull).collect(Collectors.toList());
        if (!shortestPaths.isEmpty()) {
            applyShortestPath(shortestPaths, patternParts.size(), match, context, query);
        } else {
            //for multi patterns match clause
            patternParts.forEach(p -> applyPattern(p.element(), context, query));
        }

        //manage where clause
        if (!match.where().isEmpty()) {
            Where where = match.where().get();
            whereClause.apply(where, query, context);
        }
    }

    /**
     * F2.1: {@code shortestPath((a:L)-[:T*..n]-(b:L))} is translated as the one hop {@code (a)-[:T]-(b)} and the query
     * is marked with n; the query driver runs it as a ladder of fixed-length rungs (docs/revival/F2_PATHS.md).
     */
    private void applyShortestPath(List<ShortestPaths> shortestPaths, int parts, Match match,
                                   CypherStrategyContext context, AsgQuery query) {
        for (ShortestPaths sp : shortestPaths) {
            if (!sp.single()) ShortestPathCypherRules.check(sp, Optional.empty(), maxHops, null); // allShortestPaths
        }
        if (parts > 1) {
            throw ShortestPathCypherRules.notSupported("another pattern beside shortestPath() in the same MATCH");
        }
        final ShortestPaths sp = shortestPaths.get(0);
        final Ontology.Accessor ontology = ontologies == null || query.getOnt() == null ? null
                : ontologies.apply(query.getOnt()).orElse(null);
        final ShortestPathCypherRules.Form form = ShortestPathCypherRules.check(sp,
                match.where().isEmpty() ? Optional.empty() : Optional.of(match.where().get().expression()), maxHops, ontology);
        context.shortestPath(true);
        try {
            applyPattern(sp.element(), context, query);
        } finally {
            context.shortestPath(false);
        }
        final List<AsgEBase<Rel>> rels = AsgQueryUtil.elements(query, Rel.class);
        query.setShortestPath(new AsgShortestPath(rels.get(0).geteNum(), form.hops));
    }

    private static ShortestPaths shortestPaths(PatternPart part) {
        final Object inner = part instanceof NamedPatternPart ? ((NamedPatternPart) part).patternPart() : part;
        return inner instanceof ShortestPaths ? (ShortestPaths) inner : null;
    }

    /**
     * F2.1: {@code RETURN p}, p bound to the shortestPath, means the whole path, like {@code RETURN *}. Any other use
     * of p ({@code length(p)}, {@code nodes(p)}, p beside other items) is refused.
     *
     * @return true when the RETURN is {@code RETURN p} and needs no further translation
     */
    private static boolean shortestPathReturn(Return aReturn, Set<String> pathVariables) {
        final List<ReturnItem> items = new java.util.ArrayList<>(asJavaCollectionConverter(aReturn.returnItems().items()).asJavaCollection());
        if (items.size() == 1 && items.get(0).expression() instanceof Variable
                && pathVariables.contains(((Variable) items.get(0).expression()).name())
                && !aReturn.distinct() && aReturn.orderBy().isEmpty() && aReturn.skip().isEmpty() && aReturn.limit().isEmpty()) {
            return true;
        }
        for (ReturnItem item : items) {
            for (LogicalVariable v : asJavaCollectionConverter(item.expression().dependencies()).asJavaCollection()) {
                if (pathVariables.contains(v.name())) {
                    throw ShortestPathCypherRules.notSupported("the path variable '" + v.name() + "' in '" + item.name()
                            + "' (only RETURN " + v.name() + " is)");
                }
            }
        }
        return false;
    }

    protected void applyPattern(PatternElement patternPart, CypherStrategyContext context, AsgQuery query) {
        strategies.forEach(s -> s.apply(patternPart, query, context));
    }

    private Iterable<CypherElementTranslatorStrategy> strategies;
    private WhereClauseNodeCypherTranslator whereClause;
    private ReturnClauseNodeCypherTranslator returnClause;
    private int maxHops;
    private Function<String, Optional<Ontology.Accessor>> ontologies;
}
