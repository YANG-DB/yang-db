package com.yangdb.fuse.epb.plan;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.validation.QueryValidator;
import com.yangdb.fuse.epb.plan.estimation.CostEstimationConfig;
import com.yangdb.fuse.epb.plan.estimation.pattern.RegexPatternCostEstimator;
import com.yangdb.fuse.epb.plan.estimation.pattern.estimators.M1PatternCostEstimator;
import com.yangdb.fuse.epb.plan.extenders.M1.M1PlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.pruners.NoPruningPruneStrategy;
import com.yangdb.fuse.epb.plan.selectors.AllCompletePlanSelector;
import com.yangdb.fuse.epb.plan.selectors.CheapestPlanSelector;
import com.yangdb.fuse.epb.plan.statistics.Statistics;
import com.yangdb.fuse.epb.plan.statistics.StatisticsProvider;
import com.yangdb.fuse.epb.plan.validation.M1PlanValidator;
import com.yangdb.fuse.epb.utils.DfsTestUtils;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.execution.plan.Direction;
import com.yangdb.fuse.model.execution.plan.PlanCodec;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.CountEstimatesCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.validation.ValidationResult;
import javaslang.collection.Stream;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.model.OntologyTestUtils.DRAGON;
import static com.yangdb.fuse.model.OntologyTestUtils.FIRE;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.relProp;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * F2.2 PR 3: the planner plans a marked relationship as a {@link RelationRangeOp}, starts at the anchored end, and
 * costs a range by its levels (the rule in {@code EntityRelationEntityPatternCostEstimator.rangeEstimate}), on a stub
 * statistics provider: 1,000 dragons, 10 with a name filter, 5 fire relationships per dragon.
 */
public class VariableLengthPlannerTest {
    private static final Ontology ONTOLOGY = OntologyTestUtils.createDragonsOntologyShort();

    /** the stub: counts by whether the filter has properties, a fan-out of 5 */
    private static final StatisticsProvider STATS = new StatisticsProvider() {
        @Override
        public Statistics.SummaryStatistics getNodeStatistics(EEntityBase item) {
            return new Statistics.SummaryStatistics(1000, 1000);
        }

        @Override
        public Statistics.SummaryStatistics getNodeFilterStatistics(EEntityBase item, EPropGroup entityFilter) {
            return entityFilter != null && !entityFilter.getProps().isEmpty()
                    ? new Statistics.SummaryStatistics(10, 10) : new Statistics.SummaryStatistics(1000, 1000);
        }

        @Override
        public Statistics.SummaryStatistics getEdgeStatistics(Rel item, EEntityBase source) {
            return new Statistics.SummaryStatistics(5000, 5000);
        }

        @Override
        public Statistics.SummaryStatistics getEdgeFilterStatistics(Rel item, RelPropGroup entityFilter, EEntityBase source) {
            return new Statistics.SummaryStatistics(5000, 5000);
        }

        @Override
        public Statistics.SummaryStatistics getRedundantNodeStatistics(EEntityBase entity, RelPropGroup relPropGroup) {
            return new Statistics.SummaryStatistics(1000, 1000);
        }

        @Override
        public long getGlobalSelectivity(Rel rel, RelPropGroup filter, EBase entity, Direction direction) {
            return 5;
        }
    };

    private static BottomUpPlanSearcher<Plan, PlanDetailedCost, AsgQuery> planner(Long maxNodes) {
        OntologyProvider ontologyProvider = mock(OntologyProvider.class);
        when(ontologyProvider.get(any())).thenReturn(Optional.of(ONTOLOGY));
        return new BottomUpPlanSearcher<>(
                new M1PlanExtensionStrategy(ontologyProvider, ont -> DfsTestUtils.buildSchemaProvider(new Ontology.Accessor(ont))),
                new NoPruningPruneStrategy<>(),
                new NoPruningPruneStrategy<>(),
                new CheapestPlanSelector(),
                new AllCompletePlanSelector<>(),
                new M1PlanValidator(),
                new RegexPatternCostEstimator(new M1PatternCostEstimator(
                        new CostEstimationConfig(1.0, 0.001, maxNodes), ont -> STATS, ontologyProvider)));
    }

    /** (A:Dragon)-[2:fire*n..m]->(B:Dragon), the name filter on A or on B */
    private static AsgQuery fire(boolean anchorA, int n, int m) {
        AsgQuery query = AsgQuery.Builder.start("fire", "Dragons")
                .next(typed(1, DRAGON.type, "A"))
                .next(ePropGroup(101, anchorA ? nameFilter(101) : new EProp[0]))
                .next(rel(2, FIRE.getrType(), Rel.Direction.R).below(relProp(201)))
                .next(typed(3, DRAGON.type, "B"))
                .next(ePropGroup(301, anchorA ? new EProp[0] : nameFilter(301)))
                .build();
        query.setVariableLength(new AsgVariableLength(2, n, m));
        return query;
    }

    private static EProp[] nameFilter(int eNum) {
        return new EProp[]{EProp.of(eNum, "name", Constraint.of(eq, "x"))};
    }

    private static RelationRangeOp rangeOf(Plan plan) {
        List<RelationOp> ops = Stream.ofAll(plan.getOps()).filter(op -> op instanceof RelationOp).map(op -> (RelationOp) op).toJavaList();
        Assert.assertEquals(plan.toString(), 1, ops.size());
        Assert.assertEquals(plan.toString(), RelationRangeOp.class, ops.get(0).getClass());
        return (RelationRangeOp) ops.get(0);
    }

    private static int startENum(Plan plan) {
        return ((EntityOp) plan.getOps().get(0)).getAsgEbase().geteNum();
    }

    /** the estimated count of the range op's step */
    private static double rangeCount(PlanWithCost<Plan, PlanDetailedCost> plan) {
        for (PlanWithCost<Plan, CountEstimatesCost> step : plan.getCost().getPlanStepCosts()) {
            PlanOp first = step.getPlan().getOps().get(0);
            if (first instanceof RelationRangeOp) return step.getCost().peek();
        }
        throw new AssertionError("no range step in " + plan.getPlan());
    }

    @Test
    public void testAnchoredStartPlansTheRangeForwardFromIt() {
        PlanWithCost<Plan, PlanDetailedCost> plan = planner(null).search(fire(true, 1, 3));
        Assert.assertEquals(plan.getPlan().toString(), 1, startENum(plan.getPlan()));
        RelationRangeOp range = rangeOf(plan.getPlan());
        Assert.assertEquals(Rel.Direction.R, range.getAsgEbase().geteBase().getDir());
        Assert.assertEquals(1, range.getMinHops());
        Assert.assertEquals(3, range.getMaxHops());
        //10 start dragons, 5 per hop: 50 + 250 + 1,250
        Assert.assertEquals(1550, rangeCount(plan), 0.5);
    }

    @Test
    public void testAnchoredFarEndPlansTheRangeReversedWithItsHops() {
        PlanWithCost<Plan, PlanDetailedCost> plan = planner(null).search(fire(false, 2, 4));
        Assert.assertEquals(plan.getPlan().toString(), 3, startENum(plan.getPlan()));
        RelationRangeOp range = rangeOf(plan.getPlan());
        Assert.assertEquals(Rel.Direction.L, range.getAsgEbase().geteBase().getDir());
        Assert.assertEquals(2, range.getMinHops());
        Assert.assertEquals(4, range.getMaxHops());
    }

    @Test
    public void testLargerMaxHopsCostsMore() {
        double upTo2 = planner(null).search(fire(true, 1, 2)).getCost().getGlobalCost().cost;
        double upTo3 = planner(null).search(fire(true, 1, 3)).getCost().getGlobalCost().cost;
        double upTo5 = planner(null).search(fire(true, 1, 5)).getCost().getGlobalCost().cost;
        Assert.assertTrue(upTo2 + " < " + upTo3, upTo2 < upTo3);
        Assert.assertTrue(upTo3 + " < " + upTo5, upTo3 < upTo5);
    }

    @Test
    public void testMaxNodesBudgetCapsTheRangeEstimate() {
        Assert.assertEquals(400, rangeCount(planner(400L).search(fire(true, 1, 3))), 0);
        Assert.assertEquals("below the cap, the levels", 1550, rangeCount(planner(1_000_000L).search(fire(true, 1, 3))), 0.5);
    }

    @Test
    public void testChosenRangePlanIsStoredAndReadBack() throws Exception {
        //F35.3b stores the chosen plan; it must read back as the range op, not one hop
        AsgQuery query = fire(false, 1, 3);
        PlanWithCost<Plan, PlanDetailedCost> plan = planner(null).search(query);
        ObjectMapper mapper = new ObjectMapper();
        PlanCodec codec = new PlanCodec(mapper);
        AsgQuery restoredAsg = PlanCodec.relink(mapper.readValue(mapper.writeValueAsString(query), AsgQuery.class));
        Plan restored = codec.decode(codec.encodeOrThrow(plan, query), restoredAsg).get().getPlan();
        Assert.assertEquals(plan.getPlan().toString(), restored.toString());
        RelationRangeOp range = rangeOf(restored);
        Assert.assertEquals(Rel.Direction.L, range.getAsgEbase().geteBase().getDir());
        Assert.assertEquals(3, range.getMaxHops());
    }

    /**
     * The engine plans through {@link UnionPlanSearcher}, which splits the query and plans each split (KNOWN_ISSUES Q64):
     * each split keeps the mark, so the range op is planned, not one hop
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testUnionPlanSearcherKeepsTheMarkOfEachSplit() {
        OntologyProvider ontologyProvider = mock(OntologyProvider.class);
        when(ontologyProvider.get(any())).thenReturn(Optional.of(ONTOLOGY));
        QueryValidator<AsgQuery> validator = mock(QueryValidator.class);
        when(validator.validate(any())).thenReturn(ValidationResult.OK);
        PlanWithCost<Plan, PlanDetailedCost> plan = new UnionPlanSearcher(planner(null), validator, ontologyProvider)
                .search(fire(true, 1, 2));
        RelationRangeOp range = rangeOf(plan.getPlan());
        Assert.assertEquals(1, range.getMinHops());
        Assert.assertEquals(2, range.getMaxHops());
    }
}
