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
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import org.opencypher.v9_0.ast.*;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.opencypher.v9_0.expressions.LogicalVariable;
import org.opencypher.v9_0.expressions.NamedPatternPart;
import org.opencypher.v9_0.expressions.NodePattern;
import org.opencypher.v9_0.expressions.RelationshipPattern;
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
        this.variableLengthMaxHops = AsgVariableLength.DEFAULT_MAX_HOPS;
        this.ontologies = null;
    }

    /**
     * @param maxHops               F2.1: the engine maximum n of {@code shortestPath((a)-[:T*..n]-(b))}
     * @param variableLengthMaxHops F2.2: the engine maximum m of {@code (a)-[:T*n..m]-(b)}
     * @param ontologies            the ontology of a query by name, for the shortestPath type rule
     */
    public MatchCypherTranslatorStrategy(Iterable<CypherElementTranslatorStrategy> strategies, WhereClauseNodeCypherTranslator whereClause,
                                         ReturnClauseNodeCypherTranslator returnClause, int maxHops, int variableLengthMaxHops,
                                         Function<String, Optional<Ontology.Accessor>> ontologies) {
        this(strategies, whereClause, returnClause);
        this.maxHops = maxHops;
        this.variableLengthMaxHops = variableLengthMaxHops;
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
            checkScope((SingleQuery) part);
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

    /**
     * Q44: every variable the WHERE, a property map or the RETURN uses must be bound by the MATCH pattern. A bare name
     * used to be read as a string ({@code s.name = typo} filtered on the text "typo"), a silent wrong answer; a string
     * must be quoted ({@code p.gender = 'FEMALE'}). {@code RETURN *} is refused when the pattern has no variable and no
     * label ({@code MATCH () RETURN *}).
     */
    static void checkScope(SingleQuery part) {
        final Set<String> bound = new HashSet<>();
        final List<LogicalVariable> used = new java.util.ArrayList<>();
        final boolean[] labelled = {false};
        Match match = null;
        Return aReturn = null;
        for (Clause clause : asJavaCollectionConverter(part.clauses()).asJavaCollection()) {
            if (clause instanceof Match && match == null) match = (Match) clause;
            if (clause instanceof Return) aReturn = (Return) clause;
        }
        if (match != null) {
            collectPattern(match.pattern(), bound, used, labelled);
            if (match.where().isDefined()) {
                used.addAll(asJavaCollectionConverter(match.where().get().expression().dependencies()).asJavaCollection());
            }
        }
        if (aReturn != null) {
            if (aReturn.returnItems().includeExisting() && bound.isEmpty() && !labelled[0]) {
                throw invalid("RETURN * is not allowed when there are no variables in scope: name an element of the "
                        + "pattern or give it a label, such as MATCH (n) RETURN *");
            }
            final Set<String> aliases = new HashSet<>();
            for (ReturnItem item : asJavaCollectionConverter(aReturn.returnItems().items()).asJavaCollection()) {
                used.addAll(asJavaCollectionConverter(item.expression().dependencies()).asJavaCollection());
                if (item.alias().isDefined()) aliases.add(item.alias().get().name());
            }
            if (aReturn.orderBy().isDefined()) {
                for (SortItem sort : asJavaCollectionConverter(aReturn.orderBy().get().sortItems()).asJavaCollection()) {
                    for (LogicalVariable v : asJavaCollectionConverter(sort.expression().dependencies()).asJavaCollection()) {
                        if (!aliases.contains(v.name())) used.add(v); // ORDER BY may name a RETURN alias
                    }
                }
            }
        }
        for (LogicalVariable v : used) {
            if (!bound.contains(v.name())) {
                throw invalid("Variable `" + v.name() + "` not defined: it is not an element of the MATCH pattern. "
                        + "A string value must be quoted: '" + v.name() + "'");
            }
        }
    }

    /** the names the pattern binds, the variables its property maps use, and whether any element has a label or type */
    private static void collectPattern(Object node, Set<String> bound, List<LogicalVariable> used, boolean[] labelled) {
        if (node instanceof NodePattern || node instanceof RelationshipPattern) {
            final boolean isNode = node instanceof NodePattern;
            final scala.Option<LogicalVariable> variable = isNode
                    ? ((NodePattern) node).variable() : ((RelationshipPattern) node).variable();
            final scala.Option<org.opencypher.v9_0.expressions.Expression> properties = isNode
                    ? ((NodePattern) node).properties() : ((RelationshipPattern) node).properties();
            if (variable.isDefined()) bound.add(variable.get().name());
            if (properties.isDefined()) {
                used.addAll(asJavaCollectionConverter(properties.get().dependencies()).asJavaCollection());
            }
            if (isNode ? ((NodePattern) node).labels().nonEmpty() : ((RelationshipPattern) node).types().nonEmpty()) {
                labelled[0] = true;
            }
            return;
        }
        if (node instanceof NamedPatternPart) bound.add(((NamedPatternPart) node).variable().name());
        if (node instanceof scala.collection.Iterable) {
            asJavaCollectionConverter((scala.collection.Iterable<?>) node).asJavaCollection()
                    .forEach(child -> collectPattern(child, bound, used, labelled));
        } else if (node instanceof scala.Product) {
            final scala.collection.Iterator<Object> children = ((scala.Product) node).productIterator();
            while (children.hasNext()) collectPattern(children.next(), bound, used, labelled);
        }
    }

    static FuseError.FuseErrorException invalid(String description) {
        return new FuseError.FuseErrorException(INVALID, new FuseError.Refusal(INVALID, description));
    }

    public static final String INVALID = "Invalid Cypher query";

    private static String clauseName(Clause clause) {
        if (clause instanceof Match) return ((Match) clause).optional() ? "OPTIONAL MATCH" : "MATCH";
        return clause.name().toUpperCase();
    }

    static FuseError.FuseErrorException unsupportedClause(String name, String why) {
        return new FuseError.FuseErrorException("Unsupported Cypher clause", new FuseError.Refusal("Unsupported Cypher clause",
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

    private static int patternParts(SingleQuery part) {
        return asJavaCollectionConverter(part.clauses()).asJavaCollection().stream()
                .filter(c -> c instanceof Match && !((Match) c).optional()).findFirst()
                .map(m -> ((Match) m).pattern().patternParts().size()).orElse(0);
    }

    private void manageReturnStatement(AsgQuery query, CypherStrategyContext context, SingleQuery part) {
        final Seq<Clause> clauses = part.clauses();
        final Optional<Clause> clause = asJavaCollectionConverter(clauses).asJavaCollection()
                .stream().filter(c -> c.getClass().isAssignableFrom(Return.class)).findAny();

        if (!clause.isPresent()) return;

        Return aReturn = (Return) clause.get();
        if (query.getShortestPath() != null && pathReturn(aReturn, pathVariables(part), ShortestPathCypherRules::notSupported)) return;
        // F2.2: with one pattern part, p is the whole result; beside other parts, ReturnClause refuses p as before
        if (query.getVariableLength() != null && patternParts(part) == 1
                && pathReturn(aReturn, pathVariables(part), VariableLengthCypherRules::notSupported)) return;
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
            // F2.2: the variable-length relationship, if any, is checked before anything is translated
            context.variableLength(VariableLengthCypherRules.check(patternParts,
                    match.where().isEmpty() ? Optional.empty() : Optional.of(match.where().get().expression()),
                    asJavaCollectionConverter(part.clauses()).asJavaCollection().stream()
                            .filter(c -> c instanceof Return).map(c -> (Return) c).findFirst(),
                    variableLengthMaxHops).orElse(null));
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
     * F2.1, F2.2: {@code RETURN p}, p bound to the shortestPath or to a pattern with a variable-length relationship,
     * means the whole path, like {@code RETURN *}. Any other use of p ({@code length(p)}, {@code nodes(p)}, p beside
     * other items) is refused with {@code notSupported}.
     *
     * @return true when the RETURN is {@code RETURN p} and needs no further translation
     */
    private static boolean pathReturn(Return aReturn, Set<String> pathVariables,
                                      Function<String, FuseError.FuseErrorException> notSupported) {
        final List<ReturnItem> items = new java.util.ArrayList<>(asJavaCollectionConverter(aReturn.returnItems().items()).asJavaCollection());
        if (items.size() == 1 && items.get(0).expression() instanceof Variable
                && pathVariables.contains(((Variable) items.get(0).expression()).name())
                && !aReturn.distinct() && aReturn.orderBy().isEmpty() && aReturn.skip().isEmpty() && aReturn.limit().isEmpty()) {
            return true;
        }
        for (ReturnItem item : items) {
            for (LogicalVariable v : asJavaCollectionConverter(item.expression().dependencies()).asJavaCollection()) {
                if (pathVariables.contains(v.name())) {
                    throw notSupported.apply("the path variable '" + v.name() + "' in '" + item.name()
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
    private int variableLengthMaxHops;
    private Function<String, Optional<Ontology.Accessor>> ontologies;
}
