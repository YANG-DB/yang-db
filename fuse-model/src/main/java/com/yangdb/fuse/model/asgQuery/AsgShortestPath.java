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

import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.quant.Quant1;
import com.yangdb.fuse.model.query.quant.QuantType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * F2.1: the mark of a Cypher {@code shortestPath((a:L)-[:T*..n]-(b:L))} query (docs/revival/F2_PATHS.md).
 * <p>
 * The translator emits the pattern as one hop {@code (a)-[:T]-(b)} and marks the query with the relationship's eNum
 * and n. The query driver runs a ladder of rungs k = 1..n: {@link #rung(AsgQuery, int)} turns the one hop into the
 * fixed chain of k hops that the translator emits for {@code (a)-[:T]-(:L)-...-[:T]-(b)}; the first rung that returns
 * a row is the answer.
 */
public class AsgShortestPath {
    /** Config key of the engine maximum of n. */
    public static final String MAX_HOPS_KEY = "query.shortestPath.maxHops";
    public static final int DEFAULT_MAX_HOPS = 4;
    /** The highest value {@link #MAX_HOPS_KEY} may take. */
    public static final int MAX_HOPS_LIMIT = 6;

    public AsgShortestPath() {
    }

    public AsgShortestPath(int relENum, int maxHops) {
        this.relENum = relENum;
        this.maxHops = maxHops;
    }

    /** the eNum of the pattern's one relationship */
    public int getRelENum() {
        return relENum;
    }

    /** n of {@code [:T*..n]} */
    public int getMaxHops() {
        return maxHops;
    }

    /**
     * Expands the marked one-hop relationship of {@code query} (as translated, before rewrite) into a chain of
     * {@code hops} relationships of the same type and direction, joined by anonymous nodes of the end node's type.
     * The end node, with its filters, stays at the end of the chain. Changes {@code query} in place.
     */
    public static AsgQuery rung(AsgQuery query, int hops) {
        final AsgShortestPath mark = query.getShortestPath();
        if (mark == null) throw new IllegalArgumentException("not a shortestPath query");
        if (hops < 1 || hops > mark.getMaxHops())
            throw new IllegalArgumentException("rung " + hops + " is outside 1.." + mark.getMaxHops());
        final AsgEBase<Rel> first = AsgQueryUtil.<Rel>element(query, mark.getRelENum())
                .orElseThrow(() -> new IllegalArgumentException("no relationship " + mark.getRelENum()));
        if (first.getNext().size() != 1 || !(first.getNext().get(0).geteBase() instanceof ETyped))
            throw new IllegalArgumentException("the shortestPath relationship must end on one typed node");
        final AsgEBase<? extends EBase> end = first.getNext().get(0);
        final String nodeType = ((ETyped) end.geteBase()).geteType();
        final Rel rel = first.geteBase();

        int eNum = AsgQueryUtil.maxEntityNum(query);
        AsgEBase<? extends EBase> last = first;
        last.removeNextChild(end);
        for (int hop = 2; hop <= hops; hop++) {
            final int nodeNum = ++eNum;
            final AsgEBase<ETyped> node = new AsgEBase<>(new ETyped(nodeNum, "Node_#" + nodeNum, nodeType, 0, 0));
            final AsgEBase<Quant1> quant = new AsgEBase<>(new Quant1(nodeNum * 100, QuantType.all, new ArrayList<>(), 0));
            final int relNum = ++eNum;
            final String relTag = "Rel_#" + relNum;
            final AsgEBase<Rel> next = new AsgEBase<>(new Rel(relNum, rel.getrType(), rel.getDir(), relTag, 0, 0));
            last.addNext(node);
            node.addNext(quant);
            quant.addNext(next);
            project(query, node);
            project(query, next);
            last = next;
        }
        last.addNext(end);
        return query;
    }

    @SuppressWarnings("unchecked")
    private static void project(AsgQuery query, AsgEBase<? extends EBase> element) {
        final String tag = element.geteBase() instanceof ETyped ? ((ETyped) element.geteBase()).geteTag()
                : ((Rel) element.geteBase()).getWrapper();
        query.getProjectedFields().put(tag, Collections.singletonList((AsgEBase<EBase>) element));
    }

    //region Fields
    private int relENum;
    private int maxHops;
    //endregion
}
