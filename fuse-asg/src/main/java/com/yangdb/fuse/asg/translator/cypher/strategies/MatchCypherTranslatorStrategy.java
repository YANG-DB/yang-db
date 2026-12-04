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
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import org.opencypher.v9_0.ast.*;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.opencypher.v9_0.expressions.NamedPatternPart;
import org.opencypher.v9_0.expressions.PatternElement;
import org.opencypher.v9_0.expressions.PatternPart;
import scala.collection.Seq;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Optional;

import static scala.collection.JavaConverters.asJavaCollectionConverter;

public class MatchCypherTranslatorStrategy implements CypherTranslatorStrategy {

    public MatchCypherTranslatorStrategy(Iterable<CypherElementTranslatorStrategy> strategies, WhereClauseNodeCypherTranslator whereClause, ReturnClauseNodeCypherTranslator returnClause) {
        this.strategies = strategies;
        this.whereClause = whereClause;
        this.returnClause = returnClause;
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
        //for multi patterns match clause
        patternParts.forEach(p -> applyPattern(p.element(), context, query));

        //manage where clause
        if (!match.where().isEmpty()) {
            Where where = match.where().get();
            whereClause.apply(where, query, context);
        }
    }

    protected void applyPattern(PatternElement patternPart, CypherStrategyContext context, AsgQuery query) {
        strategies.forEach(s -> s.apply(patternPart, query, context));
    }

    private Iterable<CypherElementTranslatorStrategy> strategies;
    private WhereClauseNodeCypherTranslator whereClause;
    private ReturnClauseNodeCypherTranslator returnClause;
}
