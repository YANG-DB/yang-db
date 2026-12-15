package com.yangdb.fuse.epb.plan.validation;

import com.yangdb.fuse.dispatcher.epb.CostEstimator;
import com.yangdb.fuse.dispatcher.epb.PlanPruneStrategy;
import com.yangdb.fuse.dispatcher.epb.PlanSelector;
import com.yangdb.fuse.dispatcher.epb.PlanValidator;
import com.yangdb.fuse.epb.plan.BottomUpPlanSearcher;
import com.yangdb.fuse.epb.plan.estimation.IncrementalEstimationContext;
import com.yangdb.fuse.epb.plan.estimation.dummy.DummyCostEstimator;
import com.yangdb.fuse.epb.plan.extenders.CompositePlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.extenders.InitialPlanGeneratorExtensionStrategy;
import com.yangdb.fuse.epb.plan.extenders.StepAdjacentDfsStrategy;
import com.yangdb.fuse.epb.plan.pruners.NoPruningPruneStrategy;
import com.yangdb.fuse.epb.plan.selectors.AllCompletePlanSelector;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.ConstraintOp;
import com.yangdb.fuse.model.query.properties.constraint.KnnValue;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;

import static com.yangdb.fuse.model.OntologyTestUtils.*;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.Rel.Direction.R;
import static com.yangdb.fuse.model.query.quant.QuantType.all;

/**
 * ROADMAP F16: a pattern with a knn condition starts at the knn node, where one scoring search returns the exact k
 * nearest; plans that start elsewhere are invalid.
 */
public class KnnStartPlanValidatorTest {
    /** (Person 1)-[own 2]->(Dragon 3 {knn on 9}) */
    private static AsgQuery knnOnDragon() {
        return AsgQuery.Builder.start("q", "ont")
                .next(typed(1, PERSON.type))
                .next(rel(2, OWN.getrType(), R))
                .next(typed(3, DRAGON.type))
                .next(quant1(4, all))
                .in(ePropGroup(9, EProp.of(9, NAME.type, Constraint.of(ConstraintOp.knn, KnnValue.of(Arrays.asList(1f, 0f), 5)))))
                .build();
    }

    @Test
    public void testAPlanStartingAtTheKnnNodeIsValid() {
        AsgQuery q = knnOnDragon();
        Plan plan = new Plan(new EntityOp(AsgQueryUtil.<EEntityBase>element(q, 3).get()),
                new EntityFilterOp(AsgQueryUtil.<EPropGroup>element(q, 9).get()));
        Assert.assertTrue(new KnnStartPlanValidator().isPlanValid(plan, q).valid());
        Assert.assertTrue(new M1PlanValidator().isPlanValid(plan, q).valid());
        Assert.assertTrue(new M2PlanValidator().isPlanValid(plan, q).valid());
    }

    @Test
    public void testAPlanStartingElsewhereIsInvalid() {
        AsgQuery q = knnOnDragon();
        Plan plan = new Plan(new EntityOp(AsgQueryUtil.<EEntityBase>element(q, 1).get()),
                new RelationOp(AsgQueryUtil.<Rel>element(q, 2).get()));
        Assert.assertFalse(new KnnStartPlanValidator().isPlanValid(plan, q).valid());
        Assert.assertFalse(new M1PlanValidator().isPlanValid(plan, q).valid());
        Assert.assertFalse(new M2PlanValidator().isPlanValid(plan, q).valid());
    }

    @Test
    public void testWithoutKnnAnyStartIsValid() {
        AsgQuery q = AsgQuery.Builder.start("q", "ont").next(typed(1, PERSON.type)).next(rel(2, OWN.getrType(), R))
                .next(typed(3, DRAGON.type)).build();
        Plan plan = new Plan(new EntityOp(AsgQueryUtil.<EEntityBase>element(q, 1).get()),
                new RelationOp(AsgQueryUtil.<Rel>element(q, 2).get()));
        Assert.assertTrue(new KnnStartPlanValidator().isPlanValid(plan, q).valid());
        Assert.assertTrue(new KnnStartPlanValidator().isPlanValid(new Plan(), q).valid());
    }

    @Test
    public void testThePlannerStartsAtTheKnnNode() {
        AsgQuery q = knnOnDragon();
        PlanWithCost<Plan, PlanDetailedCost> plan = searcher().search(q);
        Assert.assertNotNull(plan);
        Assert.assertEquals(plan.getPlan().toString(), 3,
                ((EntityOp) plan.getPlan().getOps().get(0)).getAsgEbase().geteNum());
    }

    @Test
    public void testWithATextConditionNextToKnnThePlannerStartsAtTheKnnNodeWithBoth() {
        // KNOWN_ISSUES Q52, the hop version: (Person)-[own]->(Dragon {knn AND match}) starts at the Dragon, and the
        // start search holds both conditions, so the match is folded into the knn filter with the start's other ones
        AsgQuery q = AsgQuery.Builder.start("q", "ont")
                .next(typed(1, PERSON.type))
                .next(rel(2, OWN.getrType(), R))
                .next(typed(3, DRAGON.type))
                .next(quant1(4, all))
                .in(ePropGroup(9, EProp.of(9, NAME.type, Constraint.of(ConstraintOp.knn, KnnValue.of(Arrays.asList(1f, 0f), 5))),
                        EProp.of(9, NAME.type, Constraint.of(ConstraintOp.match, "segmentation"))))
                .build();
        PlanWithCost<Plan, PlanDetailedCost> plan = searcher().search(q);
        Assert.assertNotNull(plan);
        Assert.assertEquals(plan.getPlan().toString(), 3,
                ((EntityOp) plan.getPlan().getOps().get(0)).getAsgEbase().geteNum());
        EntityFilterOp startFilter = (EntityFilterOp) plan.getPlan().getOps().get(1);
        Assert.assertEquals(2, startFilter.getAsgEbase().geteBase().getProps().size());
    }

    private static BottomUpPlanSearcher<Plan, PlanDetailedCost, AsgQuery> searcher() {
        CompositePlanExtensionStrategy<Plan, AsgQuery> extension = new CompositePlanExtensionStrategy<>(
                new InitialPlanGeneratorExtensionStrategy(), new StepAdjacentDfsStrategy());
        PlanPruneStrategy<PlanWithCost<Plan, PlanDetailedCost>> prune = new NoPruningPruneStrategy<>();
        PlanValidator<Plan, AsgQuery> validator = new M1PlanValidator();
        CostEstimator<Plan, PlanDetailedCost, IncrementalEstimationContext<Plan, PlanDetailedCost, AsgQuery>> cost =
                new DummyCostEstimator<>(new PlanDetailedCost());
        PlanSelector<PlanWithCost<Plan, PlanDetailedCost>, AsgQuery> selector = new AllCompletePlanSelector<>();
        return new BottomUpPlanSearcher<>(extension, prune, prune, selector, selector, validator, cost);
    }
}
