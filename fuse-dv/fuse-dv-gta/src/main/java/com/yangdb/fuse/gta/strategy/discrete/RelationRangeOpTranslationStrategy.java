package com.yangdb.fuse.gta.strategy.discrete;

/*-
 * #%L
 * fuse-dv-gta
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

import com.yangdb.fuse.dispatcher.gta.TranslationContext;
import com.yangdb.fuse.dispatcher.utils.PlanUtil;
import com.yangdb.fuse.executor.cursor.DistinctMatches;
import com.yangdb.fuse.gta.strategy.PlanOpTranslationStrategy;
import com.yangdb.fuse.gta.strategy.PlanOpTranslationStrategyBase;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.process.traversal.Traverser;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.process.traversal.Step;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * F2.2: a variable-length relationship {@code (a)-[:T*n..m]->(b)} ({@link RelationRangeOp}) as a bounded repeat of its
 * one hop: {@code repeat(<hop> .otherV().as(<hop>_n) .filter(each relationship once) .filter(within maxPaths))
 * .emit(loops >= n).times(m)}.
 * <p>
 * The hop is what the strategy set makes of the one-hop {@link RelationOp} and its {@link RelationFilterOp} (type,
 * direction and inline properties), so it is not a copy of that code. Every level carries the same labels (the phase 0
 * spike: labels added per level are not reliable), the cursors number the levels by position. A path that uses one
 * relationship twice is dropped at the level it does so (Cypher: relationships unique, nodes may repeat); the cursors
 * drop it too ({@link DistinctMatches}), this only keeps it from growing. The paths kept at each level count against the
 * cursor's {@code maxPaths} budget ({@link WithinPathBudget}). The end node is b's: the entity strategies
 * label it and check its type and filter after the repeat.
 */
public class RelationRangeOpTranslationStrategy extends PlanOpTranslationStrategyBase {
    //region Constructors
    /** @param hop the strategy set that translates the one hop (the set this strategy is part of) */
    public RelationRangeOpTranslationStrategy(PlanOpTranslationStrategy hop) {
        super(planOp -> planOp.getClass().equals(RelationRangeOp.class));
        this.hop = hop;
    }
    //endregion

    //region PlanOpTranslationStrategyBase Implementation
    @Override
    protected GraphTraversal<?, ?> translateImpl(GraphTraversal traversal, PlanWithCost<Plan, PlanDetailedCost> plan, PlanOp planOp, TranslationContext context) {
        RelationRangeOp range = (RelationRangeOp) planOp;

        // the plan with the one hop in the range op's place: the hop's strategies look at its neighbours for labels
        List<PlanOp> ops = new ArrayList<>(plan.getPlan().getOps());
        RelationOp oneHop = new RelationOp(range.getAsgEbase());
        ops.set(ops.indexOf(planOp), oneHop);
        PlanWithCost<Plan, PlanDetailedCost> hopPlan = new PlanWithCost<>(new Plan(ops), plan.getCost());

        GraphTraversal body = this.hop.translate(__.start(), hopPlan, oneHop, context);
        Optional<PlanOp> filter = PlanUtil.adjacentNext(hopPlan.getPlan(), oneHop);
        if (filter.isPresent() && filter.get() instanceof RelationFilterOp) {
            body = this.hop.translate(body, hopPlan, filter.get(), context);
        }
        List<Step<?, ?>> steps = body.asAdmin().getSteps();
        String hopLabel = steps.stream().flatMap(step -> step.getLabels().stream()).findFirst()
                .orElseThrow(() -> new IllegalStateException("the hop of " + range + " has no label"));
        body.otherV().as(hopLabel + RelationRangeOp.NODE_LABEL_SUFFIX).filter(new EachRelationshipOnce()).filter(new WithinPathBudget(hopLabel));

        return traversal.repeat(body).emit(new FromLevel(range.getMinHops())).times(range.getMaxHops());
    }
    //endregion

    //region Predicates
    /**
     * {@code emit(loops >= n)}. TinkerPop's {@code LoopTraversal} tests the same, but it prints {@code loops(n)} like
     * {@code times(m)}'s until, so the plan's string couldn't tell emit from until; the predicate form is the one the spike ran.
     */
    public static final class FromLevel implements Predicate<Traverser<?>> {
        public FromLevel(int minHops) {
            this.minHops = minHops;
        }

        @Override
        public boolean test(Traverser<?> traverser) {
            return traverser.loops() >= minHops;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof FromLevel && ((FromLevel) o).minHops == minHops;
        }

        @Override
        public int hashCode() {
            return minHops;
        }

        @Override
        public String toString() {
            return "loops>=" + minHops;
        }

        private final int minHops;
    }

    /** the partial path uses each relationship once ({@link DistinctMatches#usesEachRelationshipOnce}) */
    public static final class EachRelationshipOnce implements Predicate<Traverser<?>> {
        @Override
        public boolean test(Traverser<?> traverser) {
            return DistinctMatches.usesEachRelationshipOnce(traverser.path());
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof EachRelationshipOnce;
        }

        @Override
        public int hashCode() {
            return EachRelationshipOnce.class.hashCode();
        }

        @Override
        public String toString() {
            return "eachRelationshipOnce";
        }
    }

    /**
     * the partial path is one more held at its level, counted against the cursor's {@code maxPaths} budget
     * ({@link BudgetScope#path}); without a budget every path passes. Inside the repeat a traverser's {@code loops()}
     * is the number of levels before this one.
     */
    public static final class WithinPathBudget implements Predicate<Traverser<?>> {
        public WithinPathBudget(String hop) {
            this.hop = hop;
        }

        @Override
        public boolean test(Traverser<?> traverser) {
            BudgetScope budget = BudgetScope.current();
            return budget == null || budget.path(hop, traverser.loops() + 1);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof WithinPathBudget && ((WithinPathBudget) o).hop.equals(hop);
        }

        @Override
        public int hashCode() {
            return hop.hashCode();
        }

        @Override
        public String toString() {
            return "maxPaths";
        }

        private final String hop;
    }
    //endregion

    //region Fields
    private final PlanOpTranslationStrategy hop;
    //endregion
}
