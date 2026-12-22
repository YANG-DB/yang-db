package com.yangdb.fuse.model.execution.plan.relation;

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

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.query.Rel;

/**
 * F2.2: a relationship walked n..m times, the plan op of a Cypher {@code (a)-[:T*n..m]->(b)}
 * (docs/revival/F2_2_IMPLEMENTATION_PLAN.md). The translator marks the relationship ({@link AsgVariableLength}); the
 * extenders build this op for it with {@link #of}, never a one-hop {@link RelationOp}. Planned from the far end, the
 * direction is reversed and (n, m) are kept.
 * <p>
 * A subclass, so the planner's {@code instanceof RelationOp} checks see it as a relationship; the translators that
 * match {@code RelationOp.class} exactly do not take it as one hop.
 */
public class RelationRangeOp extends RelationOp {
    //region Constructors
    /** on the relationship's node itself */
    public RelationRangeOp(AsgEBase<Rel> relation, int minHops, int maxHops) {
        super(relation);
        this.minHops = minHops;
        this.maxHops = maxHops;
    }

    /** on a copy of the relationship walked in {@code direction} */
    public RelationRangeOp(AsgEBase<Rel> relation, Rel.Direction direction, int minHops, int maxHops) {
        super(relation, direction);
        this.minHops = minHops;
        this.maxHops = maxHops;
    }
    //endregion

    //region Static
    /**
     * The traversal label of the node each level reaches is the hop's label and this suffix. Every level has the same
     * labels (labels added per level are not reliable inside {@code repeat()}: the phase 0 spike), so the position in
     * the path is the level; the paths cursors number them.
     */
    public static final String NODE_LABEL_SUFFIX = "_n";

    /** the tag of the i-th relationship (1-based) of a variable-length step in a result row: {@code <relTag>_r<i>} */
    public static String relationshipTag(String relTag, int level) {
        return relTag + "_r" + level;
    }

    /** the tag of the node between level i and level i + 1 in a result row: {@code <relTag>_n<i>} */
    public static String nodeTag(String relTag, int level) {
        return relTag + "_n" + level;
    }

    /** the op of {@code relation}: a range op when {@code query} marks it as variable-length, else a one-hop op */
    public static RelationOp of(AsgQuery query, AsgEBase<Rel> relation) {
        AsgVariableLength mark = markOf(query, relation);
        return mark == null ? new RelationOp(relation) : new RelationRangeOp(relation, mark.getMinHops(), mark.getMaxHops());
    }

    /** as {@link #of(AsgQuery, AsgEBase)}, on a copy of {@code relation} walked in {@code direction} */
    public static RelationOp of(AsgQuery query, AsgEBase<Rel> relation, Rel.Direction direction) {
        AsgVariableLength mark = markOf(query, relation);
        return mark == null ? new RelationOp(relation, direction)
                : new RelationRangeOp(relation, direction, mark.getMinHops(), mark.getMaxHops());
    }

    private static AsgVariableLength markOf(AsgQuery query, AsgEBase<Rel> relation) {
        AsgVariableLength mark = query.getVariableLength();
        return mark != null && mark.getRelENum() == relation.geteNum() ? mark : null;
    }
    //endregion

    //region Override Methods
    @Override
    public String toString() {
        return super.toString() + "*" + minHops + ".." + maxHops;
    }
    //endregion

    //region Properties
    /** n of {@code [:T*n..m]} */
    public int getMinHops() {
        return minHops;
    }

    /** m of {@code [:T*n..m]} */
    public int getMaxHops() {
        return maxHops;
    }
    //endregion

    //region Fields
    private final int minHops;
    private final int maxHops;
    //endregion
}
