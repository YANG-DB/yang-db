package com.yangdb.fuse.asg.translator.cypher;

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


import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.yangdb.fuse.asg.translator.cypher.strategies.*;
import com.yangdb.fuse.asg.translator.cypher.strategies.expressions.*;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.asgQuery.AsgShortestPath;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.dispatcher.ontology.OntologyTransformerProvider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class M1CypherAsgStrategyRegistrar implements CypherAsgStrategyRegistrar {
    private final OntologyProvider ontologyProvider;
    private final OntologyTransformerProvider transformerProvider;
    private final int shortestPathMaxHops;
    private final int variableLengthMaxHops;

    //region Constructors
    public M1CypherAsgStrategyRegistrar(OntologyProvider ontologyProvider, OntologyTransformerProvider transformerProvider) {
        this(ontologyProvider, transformerProvider, AsgShortestPath.DEFAULT_MAX_HOPS, AsgVariableLength.DEFAULT_MAX_HOPS);
    }

    /**
     * @param shortestPathMaxHops   F2.1: {@value AsgShortestPath#MAX_HOPS_KEY}, checked by {@link AsgCypherModule}
     * @param variableLengthMaxHops F2.2: {@value AsgVariableLength#MAX_HOPS_KEY}, checked by {@link AsgCypherModule}
     */
    @Inject
    public M1CypherAsgStrategyRegistrar(OntologyProvider ontologyProvider, OntologyTransformerProvider transformerProvider,
                                        @Named(AsgShortestPath.MAX_HOPS_KEY) int shortestPathMaxHops,
                                        @Named(AsgVariableLength.MAX_HOPS_KEY) int variableLengthMaxHops) {
        this.ontologyProvider = ontologyProvider;
        this.transformerProvider = transformerProvider;
        this.shortestPathMaxHops = shortestPathMaxHops;
        this.variableLengthMaxHops = variableLengthMaxHops;
    }

    //endregion

    /**
     * Builds new strategies on each call and keeps none: this registrar is a singleton, called by every request while
     * others run (Q82).
     */
    @Override
    public Iterable<CypherTranslatorStrategy> register() {
        //translators
        final List<CypherElementTranslatorStrategy> translatorStrategies = Arrays.asList(
                new NodePatternCypherTranslatorStrategy(new EqualityExpression()),
                new StepPatternCypherTranslatorStrategy(
                        new NodePatternCypherTranslatorStrategy(new EqualityExpression()),
                        new EqualityExpression()
                )
        );

        //expressions
        final List<ExpressionStrategies> whereExpressionStrategies = new ArrayList<>();
        whereExpressionStrategies.add(new OrExpression(whereExpressionStrategies));
        whereExpressionStrategies.add(new AndExpression(whereExpressionStrategies));
        whereExpressionStrategies.add(new NotExpression(whereExpressionStrategies));
        whereExpressionStrategies.add(new HasLabelExpression());
        whereExpressionStrategies.add(new HasRelationLabelExpression());
        whereExpressionStrategies.add(new InequalityExpression());
        whereExpressionStrategies.add(new EqualityExpression());
        whereExpressionStrategies.add(new NotEqualExpression());
        whereExpressionStrategies.add(new StartsWithExpression());
        whereExpressionStrategies.add(new EndsWithExpression());
        whereExpressionStrategies.add(new InExpression());
        whereExpressionStrategies.add(new ContainsExpression());
        whereExpressionStrategies.add(new CountExpression());
        whereExpressionStrategies.add(new DistinctExpression());
        whereExpressionStrategies.add(new SearchFunctionExpression());
        whereExpressionStrategies.add(new KnnFunctionExpression());
        whereExpressionStrategies.add(new LikeExpression());

        final List<ExpressionStrategies> returnExpressionStrategies = new ArrayList<>();
        returnExpressionStrategies.add(new DistinctExpression());
        returnExpressionStrategies.add(new ReturnVariableExpression());

        final WhereClauseNodeCypherTranslator whereClause = new WhereClauseNodeCypherTranslator(whereExpressionStrategies);
        final ReturnClauseNodeCypherTranslator returnClause = new ReturnClauseNodeCypherTranslator(returnExpressionStrategies,
                name -> ontologyProvider == null ? java.util.Optional.empty()
                        : ontologyProvider.get(name).map(com.yangdb.fuse.model.ontology.Ontology.Accessor::new));
        final MatchCypherTranslatorStrategy match = new MatchCypherTranslatorStrategy(translatorStrategies, whereClause, returnClause, shortestPathMaxHops, variableLengthMaxHops,
                name -> ontologyProvider == null ? java.util.Optional.empty()
                        : ontologyProvider.get(name).map(com.yangdb.fuse.model.ontology.Ontology.Accessor::new));


        return Collections.singleton(match);
    }
}
