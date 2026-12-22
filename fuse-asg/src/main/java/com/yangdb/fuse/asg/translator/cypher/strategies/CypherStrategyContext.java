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

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.query.EBase;
import org.opencypher.v9_0.ast.Statement;
import org.opencypher.v9_0.ast.Where;

import java.util.Optional;

public class CypherStrategyContext {

    public CypherStrategyContext(Statement statement, AsgEBase<? extends EBase> scope) {
        this.statement = statement;
        this.scope = scope;
        this.where = Optional.empty();
    }

    public AsgEBase<? extends EBase> getScope() {
        return scope;
    }

    public Statement getStatement() {
        return statement;
    }

    public CypherStrategyContext where(Where where) {
        this.where = Optional.of(CypherUtils.reWrite(where.expression()));
        return this;
    }

    public CypherStrategyContext scope(AsgEBase<? extends EBase> scope) {
        this.scope = scope;
        return this;
    }

    public Optional<com.bpodgursky.jbool_expressions.Expression> getWhere() {
        return where;
    }

    /** F2.1: true while the pattern inside a checked {@code shortestPath(...)} is translated */
    public boolean isShortestPath() {
        return shortestPath;
    }

    public CypherStrategyContext shortestPath(boolean shortestPath) {
        this.shortestPath = shortestPath;
        return this;
    }

    /** F2.2: the MATCH's checked variable-length relationship; null when it has none */
    public VariableLengthCypherRules.Form getVariableLength() {
        return variableLength;
    }

    public CypherStrategyContext variableLength(VariableLengthCypherRules.Form variableLength) {
        this.variableLength = variableLength;
        return this;
    }

    /** the query's named parameters, for {@code $name} in a condition (ROADMAP F16): never null */
    public java.util.Map<String, Object> getParameters() {
        return parameters;
    }

    public CypherStrategyContext parameters(java.util.Map<String, Object> parameters) {
        this.parameters = parameters == null ? java.util.Collections.emptyMap() : parameters;
        return this;
    }

    //region Fields
    private java.util.Map<String, Object> parameters = java.util.Collections.emptyMap();
    private boolean shortestPath;
    private VariableLengthCypherRules.Form variableLength;
    private Statement statement;
    private Optional<com.bpodgursky.jbool_expressions.Expression> where ;

    private AsgEBase<? extends EBase> scope;

    //endregion
}
