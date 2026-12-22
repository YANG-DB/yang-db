package com.yangdb.fuse.model.asgQuery;

/*-
 * #%L
 * fuse-model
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

/**
 * F2.2: the mark of a Cypher variable-length relationship {@code (a)-[:T*n..m]->(b)}
 * (docs/revival/F2_2_IMPLEMENTATION_PLAN.md).
 * <p>
 * The translator emits the relationship as one hop {@code (a)-[:T]->(b)} and marks the query with the relationship's
 * eNum and its bounds n..m. The planner turns the marked hop into a range op; until it does, the query driver refuses
 * a marked query rather than run it as one hop.
 */
public class AsgVariableLength {
    /** Config key of the engine maximum of m. */
    public static final String MAX_HOPS_KEY = "query.variableLength.maxHops";
    public static final int DEFAULT_MAX_HOPS = 5;
    /** The highest value {@link #MAX_HOPS_KEY} may take. */
    public static final int MAX_HOPS_LIMIT = 8;

    public AsgVariableLength() {
    }

    public AsgVariableLength(int relENum, int minHops, int maxHops) {
        this.relENum = relENum;
        this.minHops = minHops;
        this.maxHops = maxHops;
    }

    /** the eNum of the marked relationship */
    public int getRelENum() {
        return relENum;
    }

    /** n of {@code [:T*n..m]} */
    public int getMinHops() {
        return minHops;
    }

    /** m of {@code [:T*n..m]} */
    public int getMaxHops() {
        return maxHops;
    }

    //region Fields
    private int relENum;
    private int minHops;
    private int maxHops;
    //endregion
}
