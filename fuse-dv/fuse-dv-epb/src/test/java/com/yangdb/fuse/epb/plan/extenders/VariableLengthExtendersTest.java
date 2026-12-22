package com.yangdb.fuse.epb.plan.extenders;

import com.yangdb.fuse.dispatcher.epb.PlanExtensionStrategy;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.epb.plan.extenders.M1.M1DfsNonRedundantPlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.extenders.M1.M1DfsRedundantPlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.extenders.M1.M1NonRedundantPlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.extenders.M1.M1PlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.extenders.M2.M2PlanExtensionStrategy;
import com.yangdb.fuse.epb.utils.DfsTestUtils;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.asgQuery.AsgVariableLength;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.composite.CompositePlanOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityJoinOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import javaslang.collection.Stream;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.yangdb.fuse.model.OntologyTestUtils.DRAGON;
import static com.yangdb.fuse.model.OntologyTestUtils.FIRE;
import static com.yangdb.fuse.model.OntologyTestUtils.OWN;
import static com.yangdb.fuse.model.OntologyTestUtils.PERSON;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.relProp;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * F2.2 PR 3: every extender that creates a {@link RelationOp} plans a marked relationship ({@link AsgVariableLength})
 * as a {@link RelationRangeOp}, never as one hop. The {@code testUnmarked...} tests pin today's one-hop behaviour of
 * the same extenders (written before the change).
 */
public class VariableLengthExtendersTest {
    private OntologyProvider ontologyProvider;
    private GraphElementSchemaProviderFactory schemaProviderFactory;

    @Before
    public void setup() {
        ontologyProvider = mock(OntologyProvider.class);
        when(ontologyProvider.get(any())).thenReturn(Optional.of(OntologyTestUtils.createDragonsOntologyShort()));
        schemaProviderFactory = ontology -> DfsTestUtils.buildSchemaProvider(new Ontology.Accessor(ontology));
    }

    /** (A:Dragon {name:'x'})-[2:fire]->(B:Dragon) */
    private static AsgQuery fire() {
        return AsgQuery.Builder.start("fire", "Dragons")
                .next(typed(1, DRAGON.type, "A"))
                .next(ePropGroup(101, EProp.of(101, "name", Constraint.of(eq, "x"))))
                .next(rel(2, FIRE.getrType(), Rel.Direction.R).below(relProp(201)))
                .next(typed(3, DRAGON.type, "B"))
                .next(ePropGroup(301))
                .build();
    }

    /** (A:Person {name:'x'})-[2:own]->(B:Dragon)-[4:fire]->(C:Dragon): a variable step in the middle of a chain */
    private static AsgQuery chain() {
        return AsgQuery.Builder.start("chain", "Dragons")
                .next(typed(1, PERSON.type, "A"))
                .next(ePropGroup(101, EProp.of(101, "name", Constraint.of(eq, "x"))))
                .next(rel(2, OWN.getrType(), Rel.Direction.R).below(relProp(201)))
                .next(typed(3, DRAGON.type, "B"))
                .next(ePropGroup(301))
                .next(rel(4, FIRE.getrType(), Rel.Direction.R).below(relProp(401)))
                .next(typed(5, DRAGON.type, "C"))
                .next(ePropGroup(501))
                .build();
    }

    /** (A:Dragon)-[2:fire]->(B:Dragon), no property groups (the shape AllDirectionsPlanExtensionStrategy handles) */
    private static AsgQuery bare() {
        return AsgQuery.Builder.start("bare", "Dragons")
                .next(typed(1, DRAGON.type, "A"))
                .next(rel(2, FIRE.getrType(), Rel.Direction.R))
                .next(typed(3, DRAGON.type, "B"))
                .build();
    }

    private static AsgQuery marked(AsgQuery query, int relENum, int n, int m) {
        query.setVariableLength(new AsgVariableLength(relENum, n, m));
        return query;
    }

    private static <T extends com.yangdb.fuse.model.query.EBase> AsgEBase<T> node(AsgQuery query, int eNum) {
        return AsgQueryUtil.element$(query, eNum);
    }

    /** the relationship op of the only plan the extender returns that has one */
    private static RelationOp relationOf(Iterable<Plan> plans) {
        List<RelationOp> ops = Stream.ofAll(plans).flatMap(plan -> relationOps(plan.getOps())).toJavaList();
        Assert.assertEquals("one relationship op: " + ops, 1, ops.size());
        return ops.get(0);
    }

    /** every relationship op of the ops, those inside composite ops and join branches included */
    private static List<RelationOp> relationOps(List<PlanOp> ops) {
        List<RelationOp> found = new ArrayList<>();
        for (PlanOp op : ops) {
            if (op instanceof RelationOp) found.add((RelationOp) op);
            if (op instanceof EntityJoinOp) {
                found.addAll(relationOps(((EntityJoinOp) op).getLeftBranch().getOps()));
                found.addAll(relationOps(((EntityJoinOp) op).getRightBranch().getOps()));
            }
            if (op instanceof CompositePlanOp) found.addAll(relationOps(((CompositePlanOp) op).getOps()));
        }
        return found;
    }

    private static void assertRange(RelationOp op, int relENum, Rel.Direction direction, int n, int m) {
        Assert.assertEquals(op.toString(), RelationRangeOp.class, op.getClass());
        Assert.assertEquals(relENum, op.getAsgEbase().geteNum());
        Assert.assertEquals(direction, op.getAsgEbase().geteBase().getDir());
        Assert.assertEquals(n, ((RelationRangeOp) op).getMinHops());
        Assert.assertEquals(m, ((RelationRangeOp) op).getMaxHops());
    }

    private static void assertOneHop(RelationOp op, int relENum, Rel.Direction direction) {
        Assert.assertEquals(op.toString(), RelationOp.class, op.getClass());
        Assert.assertEquals(relENum, op.getAsgEbase().geteNum());
        Assert.assertEquals(direction, op.getAsgEbase().geteBase().getDir());
    }

    private static Plan fromA(AsgQuery query) {
        return new Plan(new EntityOp(node(query, 1)), new EntityFilterOp(node(query, 101)));
    }

    private static Plan fromB(AsgQuery query) {
        return new Plan(new EntityOp(node(query, 3)), new EntityFilterOp(node(query, 301)));
    }

    //region characterization: unmarked queries plan one hop

    @Test
    public void testUnmarkedDescendantsAdjacentPlansOneHopOnTheAsgNode() {
        AsgQuery query = fire();
        RelationOp op = relationOf(new StepDescendantsAdjacentStrategy().extendPlan(Optional.of(fromA(query)), query));
        assertOneHop(op, 2, Rel.Direction.R);
        Assert.assertSame(node(query, 2), op.getAsgEbase());
    }

    @Test
    public void testUnmarkedAncestorAdjacentPlansOneHopReversed() {
        AsgQuery query = fire();
        assertOneHop(relationOf(new StepAncestorAdjacentStrategy().extendPlan(Optional.of(fromB(query)), query)), 2, Rel.Direction.L);
    }

    @Test
    public void testUnmarkedAdjacentDfsPlansOneHopFromEitherEnd() {
        AsgQuery query = fire();
        assertOneHop(relationOf(new StepAdjacentDfsStrategy().extendPlan(Optional.of(fromA(query)), query)), 2, Rel.Direction.R);
        assertOneHop(relationOf(new StepAdjacentDfsStrategy().extendPlan(Optional.of(fromB(query)), query)), 2, Rel.Direction.L);
    }

    @Test
    public void testUnmarkedAllDirectionsPlansOneHopFromEitherEnd() {
        AsgQuery query = bare();
        AllDirectionsPlanExtensionStrategy strategy = new AllDirectionsPlanExtensionStrategy();
        assertOneHop(relationOf(strategy.extendPlan(Optional.of(new Plan(new EntityOp(node(query, 1)))), query)), 2, Rel.Direction.R);
        assertOneHop(relationOf(strategy.extendPlan(Optional.of(new Plan(new EntityOp(node(query, 3)))), query)), 2, Rel.Direction.L);
    }
    //endregion

    //region marked queries plan the range op

    @Test
    public void testMarkedDescendantsAdjacentPlansTheRangeOnTheAsgNode() {
        AsgQuery query = marked(fire(), 2, 1, 3);
        RelationOp op = relationOf(new StepDescendantsAdjacentStrategy().extendPlan(Optional.of(fromA(query)), query));
        assertRange(op, 2, Rel.Direction.R, 1, 3);
        Assert.assertSame(node(query, 2), op.getAsgEbase());
    }

    @Test
    public void testMarkedAncestorAdjacentPlansTheRangeReversedWithItsHops() {
        AsgQuery query = marked(fire(), 2, 2, 4);
        assertRange(relationOf(new StepAncestorAdjacentStrategy().extendPlan(Optional.of(fromB(query)), query)), 2, Rel.Direction.L, 2, 4);
        Assert.assertEquals("the ASG node keeps its direction", Rel.Direction.R, ((Rel) node(query, 2).geteBase()).getDir());
    }

    @Test
    public void testMarkedAdjacentDfsPlansTheRangeFromEitherEnd() {
        AsgQuery query = marked(fire(), 2, 1, 5);
        assertRange(relationOf(new StepAdjacentDfsStrategy().extendPlan(Optional.of(fromA(query)), query)), 2, Rel.Direction.R, 1, 5);
        assertRange(relationOf(new StepAdjacentDfsStrategy().extendPlan(Optional.of(fromB(query)), query)), 2, Rel.Direction.L, 1, 5);
    }

    @Test
    public void testMarkedAllDirectionsPlansTheRangeFromEitherEnd() {
        AsgQuery query = marked(bare(), 2, 2, 2);
        AllDirectionsPlanExtensionStrategy strategy = new AllDirectionsPlanExtensionStrategy();
        assertRange(relationOf(strategy.extendPlan(Optional.of(new Plan(new EntityOp(node(query, 1)))), query)), 2, Rel.Direction.R, 2, 2);
        assertRange(relationOf(strategy.extendPlan(Optional.of(new Plan(new EntityOp(node(query, 3)))), query)), 2, Rel.Direction.L, 2, 2);
    }

    @Test
    public void testMarkedMidChainStepIsTheOnlyRangeOp() {
        AsgQuery query = marked(chain(), 4, 1, 2);
        Plan fromB = new Plan(new EntityOp(node(query, 3)), new EntityFilterOp(node(query, 301)));
        List<RelationOp> ops = Stream.ofAll(new StepDescendantsAdjacentStrategy().extendPlan(Optional.of(fromB), query))
                .appendAll(new StepAncestorAdjacentStrategy().extendPlan(Optional.of(fromB), query))
                .flatMap(plan -> relationOps(plan.getOps())).toJavaList();
        Assert.assertEquals(ops.toString(), 2, ops.size());
        assertRange(ops.get(0), 4, Rel.Direction.R, 1, 2);
        assertOneHop(ops.get(1), 2, Rel.Direction.L);
    }

    /** the redundant-filter extenders must not copy the far end's filter onto a range op's edges (it would hold on every hop) */
    @Test
    public void testRedundantFilterExtendersLeaveARangeOpPlanAsItIs() {
        AsgQuery query = marked(fire(), 2, 1, 3);
        Plan plan = new Plan(new EntityOp(node(query, 3)), new EntityFilterOp(node(query, 301)),
                RelationRangeOp.of(query, node(query, 2), Rel.Direction.L), new RelationFilterOp(node(query, 201)),
                new EntityOp(node(query, 1)), new EntityFilterOp(node(query, 101)));
        for (PlanExtensionStrategy<Plan, AsgQuery> strategy : Arrays.<PlanExtensionStrategy<Plan, AsgQuery>>asList(
                new RedundantFilterPlanExtensionStrategy(ontologyProvider, schemaProviderFactory),
                new RedundantSelectionFilterPlanExtensionStrategy(ontologyProvider, schemaProviderFactory))) {
            List<Plan> plans = Stream.ofAll(strategy.extendPlan(Optional.of(plan), query)).toJavaList();
            Assert.assertEquals(1, plans.size());
            Assert.assertSame(strategy.getClass().getSimpleName(), plan, plans.get(0));
        }
    }
    //endregion

    //region every registered extender set

    /** the extender sets the engine's configurations name, and the all-directions builder */
    private Map<String, PlanExtensionStrategy<Plan, AsgQuery>> extenderSets() {
        Map<String, PlanExtensionStrategy<Plan, AsgQuery>> sets = new LinkedHashMap<>();
        sets.put("M1", new M1PlanExtensionStrategy(ontologyProvider, schemaProviderFactory));
        sets.put("M1NonRedundant", new M1NonRedundantPlanExtensionStrategy());
        sets.put("M1DfsNonRedundant", new M1DfsNonRedundantPlanExtensionStrategy());
        sets.put("M1DfsRedundant", new M1DfsRedundantPlanExtensionStrategy(ontologyProvider, schemaProviderFactory));
        sets.put("M2", new M2PlanExtensionStrategy(ontologyProvider, schemaProviderFactory));
        sets.put("AllDirections", new CompositePlanExtensionStrategy<>(
                new InitialPlanGeneratorExtensionStrategy(), new AllDirectionsPlanExtensionStrategy()));
        return sets;
    }

    /** every plan the set builds from nothing, extending each plan again up to {@code rounds} times */
    private static List<Plan> allPlans(PlanExtensionStrategy<Plan, AsgQuery> set, AsgQuery query, int rounds) {
        List<Plan> all = new ArrayList<>();
        List<Plan> frontier = Stream.ofAll(set.extendPlan(Optional.empty(), query)).toJavaList();
        for (int i = 0; i < rounds && !frontier.isEmpty(); i++) {
            all.addAll(frontier);
            frontier = Stream.ofAll(frontier).flatMap(plan -> set.extendPlan(Optional.of(plan), query)).toJavaList();
        }
        return all;
    }

    @Test
    public void testNoRegisteredExtenderSetPlansAMarkedRelationshipAsOneHop() {
        for (AsgQuery query : Arrays.asList(marked(fire(), 2, 1, 3), marked(chain(), 4, 2, 3), marked(bare(), 2, 1, 3))) {
            int markedENum = query.getVariableLength().getRelENum();
            for (Map.Entry<String, PlanExtensionStrategy<Plan, AsgQuery>> set : extenderSets().entrySet()) {
                if (query.getName().equals("bare") != set.getKey().equals("AllDirections")) continue;
                String where = set.getKey() + " on " + query.getName();
                List<RelationOp> ops = Stream.ofAll(allPlans(set.getValue(), query, 5))
                        .flatMap(plan -> relationOps(plan.getOps()))
                        .filter(op -> op.getAsgEbase().geteNum() == markedENum).toJavaList();
                Assert.assertFalse(where + ": plans the marked relationship", ops.isEmpty());
                for (RelationOp op : ops) {
                    Assert.assertEquals(where + ": " + op, RelationRangeOp.class, op.getClass());
                    Assert.assertEquals(where, query.getVariableLength().getMinHops(), ((RelationRangeOp) op).getMinHops());
                    Assert.assertEquals(where, query.getVariableLength().getMaxHops(), ((RelationRangeOp) op).getMaxHops());
                }
            }
        }
    }
    //endregion
}
