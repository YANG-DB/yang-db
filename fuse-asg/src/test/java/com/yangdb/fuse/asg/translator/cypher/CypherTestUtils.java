package com.yangdb.fuse.asg.translator.cypher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.asg.translator.cypher.strategies.CypherElementTranslatorStrategy;
import com.yangdb.fuse.asg.translator.cypher.strategies.MatchCypherTranslatorStrategy;
import com.yangdb.fuse.asg.translator.cypher.strategies.NodePatternCypherTranslatorStrategy;
import com.yangdb.fuse.asg.translator.cypher.strategies.StepPatternCypherTranslatorStrategy;
import com.yangdb.fuse.asg.translator.cypher.strategies.expressions.*;
import com.yangdb.fuse.model.ontology.Ontology;
import org.junit.Before;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

class CypherTestUtils {

    @Before
    public CypherTestUtils setUp(String ontologyExpectedJson) throws Exception {
        return setUp(ontologyExpectedJson, com.yangdb.fuse.model.asgQuery.AsgShortestPath.DEFAULT_MAX_HOPS);
    }

    /** @param shortestPathMaxHops F2.1 engine maximum; the match strategy also gets the ontology (type rule) */
    public CypherTestUtils setUp(String ontologyExpectedJson, int shortestPathMaxHops) throws Exception {
        return setUp(ontologyExpectedJson, shortestPathMaxHops, com.yangdb.fuse.model.asgQuery.AsgVariableLength.DEFAULT_MAX_HOPS);
    }

    /** @param variableLengthMaxHops F2.2 engine maximum of m in [:T*n..m] */
    public CypherTestUtils setUp(String ontologyExpectedJson, int shortestPathMaxHops, int variableLengthMaxHops) throws Exception {
        ont = new Ontology.Accessor(new ObjectMapper().readValue(ontologyExpectedJson, Ontology.class));
        //translators
        translatorStrategies = Arrays.asList(
                new NodePatternCypherTranslatorStrategy(new EqualityExpression()),
                new StepPatternCypherTranslatorStrategy(
                        new NodePatternCypherTranslatorStrategy(new EqualityExpression()),
                        new EqualityExpression()
                ));

        //expressions
        whereExpressionStrategies = new ArrayList<>();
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
        whereExpressionStrategies.add(new SearchFunctionExpression());
        whereExpressionStrategies.add(new KnnFunctionExpression());
        whereExpressionStrategies.add(new LikeExpression());

        returnExpressionStrategies = new ArrayList<>();
        returnExpressionStrategies.add(new ReturnVariableExpression());
        returnExpressionStrategies.add(new DistinctExpression());

        whereClause = new WhereClauseNodeCypherTranslator(whereExpressionStrategies);
        returnClause = new ReturnClauseNodeCypherTranslator(returnExpressionStrategies, name -> java.util.Optional.of(ont));
        match = new MatchCypherTranslatorStrategy(translatorStrategies, whereClause, returnClause, shortestPathMaxHops, variableLengthMaxHops,
                name -> java.util.Optional.of(ont));
        return this;
    }


    //region Fields
    private Ontology.Accessor ont;
    private List<CypherElementTranslatorStrategy> translatorStrategies;
    private List<ExpressionStrategies> whereExpressionStrategies;
    private List<ExpressionStrategies> returnExpressionStrategies;

    private ReturnClauseNodeCypherTranslator returnClause;
    public MatchCypherTranslatorStrategy match;
    private WhereClauseNodeCypherTranslator whereClause;

    //endregion

}
