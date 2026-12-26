package com.yangdb.fuse.model.execution.plan;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.composite.CompositeFilterOp;
import com.yangdb.fuse.model.execution.plan.composite.CompositePlanOp;
import com.yangdb.fuse.model.execution.plan.composite.CountOp;
import com.yangdb.fuse.model.execution.plan.composite.OptionalOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.composite.UnionOp;
import com.yangdb.fuse.model.execution.plan.costs.DoubleCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityGroupByFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityGroupByOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityJoinOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityNoOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.entity.GoToEntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationGroupingOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.CountConstraintOp;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.agg;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.concrete;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.count;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.optional;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.quant1;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.relProp;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static com.yangdb.fuse.model.query.properties.constraint.Constraint.of;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static com.yangdb.fuse.model.query.quant.QuantType.all;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * F35.3b: a plan written by {@link PlanCodec} and read back on the ASG read back with it is the same plan, its ops
 * wrapping the nodes of that ASG.
 */
public class PlanCodecTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final PlanCodec codec = new PlanCodec(mapper);
    private AsgQuery asg;

    /** Start[0]:EConcrete[1]:EPropGroup[101]:Rel[2]:RelPropGroup[201]:ETyped[3]:Quant1[4]:{301|5|7|10}, Rel[5]:ETyped[6], Optional[7]:Rel[8]:ETyped[9]:Agg[11], Count[10]:Rel[12]:ETyped[13] */
    static AsgQuery asg() {
        return AsgQuery.Builder.start("Q1", "Dragons")
                .next(concrete(1, "p1", "Person", "entity1", "A"))
                .next(ePropGroup(101, EProp.of(101, "name", of(eq, "x"))))
                .next(rel(2, "own", Rel.Direction.R).below(relProp(201, RelProp.of(201, "since", of(eq, "2020")))))
                .next(typed(3, "Dragon", "B"))
                .next(quant1(4, all))
                .in(ePropGroup(301),
                        rel(5, "fire", Rel.Direction.R).next(typed(6, "Dragon", "C")),
                        optional(7).next(rel(8, "own", Rel.Direction.L).next(typed(9, "Person", "D")
                                .next(agg(11, of(CountConstraintOp.ge, 5), "G")))),
                        count(10).next(rel(12, "fire", Rel.Direction.R).next(typed(13, "Dragon", "E"))))
                .build();
    }

    @Before
    public void setUp() {
        asg = asg();
    }

    private <T extends EBase> AsgEBase<T> node(int eNum) {
        return AsgQueryUtil.element$(asg, eNum);
    }

    private static PlanWithCost<Plan, PlanDetailedCost> withCost(PlanOp... ops) {
        return new PlanWithCost<>(new Plan(ops), new PlanDetailedCost(new DoubleCost(7.5), Collections.emptyList()));
    }

    /** the ASG as the store writes and reads it */
    private AsgQuery readBack(AsgQuery query) throws Exception {
        return PlanCodec.relink(mapper.readValue(mapper.writeValueAsString(query), AsgQuery.class));
    }

    /** writes the plan, reads the ASG and the plan back, checks the plan reads back as written */
    private Restored roundTrip(PlanWithCost<Plan, PlanDetailedCost> plan) throws Exception {
        final String json = codec.encodeOrThrow(plan, asg);
        final AsgQuery restoredAsg = readBack(asg);
        final Optional<PlanWithCost<Plan, PlanDetailedCost>> decoded = codec.decode(json, restoredAsg);
        assertTrue("read back: " + json, decoded.isPresent());
        //(an AttachedPropertyFilterOp has no toString of its own: its object id differs)
        if (!plan.getPlan().toString().contains("@"))
            assertEquals(plan.getPlan().toString(), decoded.get().getPlan().toString());
        assertEquals("written again, the same", json, codec.encodeOrThrow(decoded.get(), restoredAsg));
        return new Restored(restoredAsg, decoded.get());
    }

    private static final class Restored {
        final AsgQuery asg;
        final PlanWithCost<Plan, PlanDetailedCost> plan;

        Restored(AsgQuery asg, PlanWithCost<Plan, PlanDetailedCost> plan) {
            this.asg = asg;
            this.plan = plan;
        }

        PlanOp op(int i) {
            return plan.getPlan().getOps().get(i);
        }

        AsgEBase<EBase> node(int eNum) {
            return AsgQueryUtil.element$(asg, eNum);
        }
    }

    @Test
    public void testEntityOpReadsBackOnTheSameNodeOfTheAsgReadBack() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(1))));
        assertSame(restored.node(1), ((EntityOp) restored.op(0)).getAsgEbase());
        assertEquals(EntityOp.class, restored.op(0).getClass());
    }

    @Test
    public void testEntityNoOpAndGoToEntityOpKeepTheirClassAndNode() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(1)), new EntityNoOp(node(3)), new GoToEntityOp(node(1))));
        assertEquals(EntityNoOp.class, restored.op(1).getClass());
        assertSame(restored.node(3), ((EntityNoOp) restored.op(1)).getAsgEbase());
        assertEquals(GoToEntityOp.class, restored.op(2).getClass());
        assertSame(restored.node(1), ((GoToEntityOp) restored.op(2)).getAsgEbase());
    }

    @Test
    public void testRelationOpAndRelationFilterOpWithItsRelReadBackOnTheAsg() throws Exception {
        RelationFilterOp filter = new RelationFilterOp(node(201));
        filter.setRel(node(2));
        Restored restored = roundTrip(withCost(new EntityOp(node(1)), new RelationOp(node(2)), filter));
        assertSame(restored.node(2), ((RelationOp) restored.op(1)).getAsgEbase());
        assertSame(restored.node(201), ((RelationFilterOp) restored.op(2)).getAsgEbase());
        assertSame(restored.node(2), ((RelationFilterOp) restored.op(2)).getRel());
    }

    @Test
    public void testEntityFilterOpWithAndWithoutItsEntityReadsBack() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(1)), new EntityFilterOp(node(101), node(1)),
                new EntityFilterOp(node(301))));
        assertSame(restored.node(101), ((EntityFilterOp) restored.op(1)).getAsgEbase());
        assertSame(restored.node(1), ((EntityFilterOp) restored.op(1)).getEntity());
        assertSame(restored.node(301), ((EntityFilterOp) restored.op(2)).getAsgEbase());
        assertEquals(null, ((EntityFilterOp) restored.op(2)).getEntity());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testGroupByOpsKeepTheirNameAndVertexTag() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(9)),
                new EntityGroupByOp("g", "D", (AsgEBase) node(11)),
                new EntityGroupByFilterOp("h", "D", (AsgEBase) node(11)),
                new RelationGroupingOp((AsgEBase) node(11))));
        EntityGroupByOp groupBy = (EntityGroupByOp) restored.op(1);
        assertEquals("g", groupBy.getName());
        assertEquals("D", groupBy.getVertexTag());
        assertSame(restored.node(11), groupBy.getAsgEbase());
        EntityGroupByFilterOp groupByFilter = (EntityGroupByFilterOp) restored.op(2);
        assertEquals("h", groupByFilter.getName());
        assertSame(restored.node(11), groupByFilter.getAsgEbase());
        assertSame(restored.node(11), ((RelationGroupingOp) restored.op(3)).getAsgEbase());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testUnionOpReadsBackItsBranchesWithAndWithoutItsNode() throws Exception {
        List<PlanOp> left = Arrays.asList(new EntityOp(node(3)), new RelationOp(node(5)), new EntityOp(node(6)));
        List<PlanOp> right = Arrays.asList(new EntityOp(node(3)), new EntityFilterOp(node(301)));
        Restored restored = roundTrip(withCost(new UnionOp((AsgEBase) node(4), left, right),
                new UnionOp(Arrays.asList(left, right))));
        UnionOp union = (UnionOp) restored.op(0);
        assertSame(restored.node(4), union.getAsgEbase());
        assertEquals(2, union.getPlans().size());
        assertSame(restored.node(6), ((EntityOp) union.getPlans().get(0).getOps().get(2)).getAsgEbase());
        UnionOp unnamed = (UnionOp) restored.op(1);
        assertEquals(null, unnamed.getAsgEbase().geteBase());
        assertSame(restored.node(301), ((EntityFilterOp) unnamed.getPlans().get(1).getOps().get(1)).getAsgEbase());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testCountOpAndOptionalOpReadBackTheirInnerOps() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(3)),
                new OptionalOp((AsgEBase) node(7), new EntityNoOp(node(3)), new RelationOp(node(8)), new EntityOp(node(9))),
                new CountOp((AsgEBase) node(10), new EntityNoOp(node(3)), new RelationOp(node(12)), new EntityOp(node(13)))));
        OptionalOp optionalOp = (OptionalOp) restored.op(1);
        assertSame(restored.node(7), optionalOp.getAsgEbase());
        assertSame(restored.node(8), ((RelationOp) optionalOp.getOps().get(1)).getAsgEbase());
        CountOp countOp = (CountOp) restored.op(2);
        assertSame(restored.node(10), countOp.getAsgEbase());
        assertSame(restored.node(13), ((EntityOp) countOp.getOps().get(2)).getAsgEbase());
    }

    @Test
    public void testNestedPlanAndEmptyCompositeReadBack() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(1)), new Plan(new RelationOp(node(2)), new EntityOp(node(3))),
                CompositePlanOp.empty()));
        assertEquals(Plan.class, restored.op(1).getClass());
        assertSame(restored.node(3), ((EntityOp) ((Plan) restored.op(1)).getOps().get(1)).getAsgEbase());
        assertSame(CompositePlanOp.empty(), restored.op(2));
    }

    @Test
    public void testAttachedPropertyFilterOpKeepsItsPropertyAndCondition() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(1)), new AttachedPropertyFilterOp("name", of(eq, "x")),
                new AttachedPropertyFilterOp("age", null)));
        AttachedPropertyFilterOp filter = (AttachedPropertyFilterOp) restored.op(1);
        assertEquals("name", filter.getPropName());
        assertEquals(of(eq, "x"), filter.getCondition());
        assertEquals(null, ((AttachedPropertyFilterOp) restored.op(2)).getCondition());
    }

    @Test
    public void testNodeThePlannerMadeOutsideTheAsgReadsBackAsItsOwnNode() throws Exception {
        //a relation walked from its other end (StepAdjacentDfsStrategy) and a filter with redundant properties
        AsgEBase<Rel> reversed = AsgQueryUtil.reverse(node(2));
        EPropGroup redundant = new EPropGroup(101, EProp.of(101, "name", of(eq, "x")), EProp.of(101, "color", of(eq, "red")));
        Restored restored = roundTrip(withCost(new EntityOp(node(3)), new RelationOp(reversed),
                new EntityOp(node(1)), new EntityFilterOp(AsgEBase.Builder.<EPropGroup>get().withEBase(redundant).build()),
                new RelationOp(node(5), Rel.Direction.L)));
        AsgEBase<Rel> relation = ((RelationOp) restored.op(1)).getAsgEbase();
        assertNotSame(restored.node(2), relation);
        assertEquals(Rel.Direction.L, relation.geteBase().getDir());
        assertEquals(Rel.Direction.R, ((Rel) restored.node(2).geteBase()).getDir());
        assertEquals(redundant, ((EntityFilterOp) restored.op(3)).getAsgEbase().geteBase());
        assertNotSame(restored.node(101), ((EntityFilterOp) restored.op(3)).getAsgEbase());
        assertEquals(Rel.Direction.L, ((RelationOp) restored.op(4)).getAsgEbase().geteBase().getDir());
    }

    @Test
    public void testRelationRangeOpReadsBackAsARangeWithItsHopsOnTheAsgOrReversed() throws Exception {
        //F2.2: a stored plan keeps the variable-length op, never a one-hop RelationOp in its place
        Restored restored = roundTrip(withCost(new EntityOp(node(1)), new RelationRangeOp(node(2), 1, 3), new EntityOp(node(3)),
                new RelationRangeOp(node(5), Rel.Direction.L, 2, 5), new EntityOp(node(6))));
        RelationRangeOp onAsg = (RelationRangeOp) restored.op(1);
        assertEquals(RelationRangeOp.class, onAsg.getClass());
        assertSame(restored.node(2), onAsg.getAsgEbase());
        assertEquals(1, onAsg.getMinHops());
        assertEquals(3, onAsg.getMaxHops());
        RelationRangeOp reversed = (RelationRangeOp) restored.op(3);
        assertNotSame(restored.node(5), reversed.getAsgEbase());
        assertEquals(Rel.Direction.L, reversed.getAsgEbase().geteBase().getDir());
        assertEquals(2, reversed.getMinHops());
        assertEquals(5, reversed.getMaxHops());
        assertTrue(codec.encodeOrThrow(withCost(new RelationRangeOp(node(2), 1, 3)), asg).contains("\"op\":\"RelationRangeOp\""));
    }

    @Test
    public void testCostReadsBackAsTheGlobalCostOnly() throws Exception {
        Restored restored = roundTrip(withCost(new EntityOp(node(1))));
        assertEquals(new DoubleCost(7.5), restored.plan.getCost().getGlobalCost());
        assertFalse(restored.plan.getCost().getPlanStepCosts().iterator().hasNext());
    }

    @Test
    public void testPlanWithAJoinIsNotWritten() {
        Plan left = new Plan(new EntityOp(node(1)), new RelationOp(node(2)), new EntityOp(node(3)));
        Plan right = new Plan(new EntityOp(node(3)));
        PlanWithCost<Plan, PlanDetailedCost> join = withCost(new EntityJoinOp(left, right));
        assertFalse(codec.encode(join, asg).isPresent());
        assertTrue(codec.explain(join, asg).get().contains("EntityJoinOp"));
    }

    @Test
    public void testPlanWithACompositeFilterOrAnUnknownOpIsNotWritten() {
        assertFalse(codec.encode(withCost(new EntityOp(node(1)), new CompositeFilterOp()), asg).isPresent());
        assertFalse(codec.encode(withCost(new EntityOp(node(1)), new PlanOp() {}), asg).isPresent());
        assertFalse(codec.encode(withCost(new EntityOp(node(1)), new EntityOp(node(1)) {}), asg).isPresent());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testNodeOfACopyOfTheAsgReadsBackOnTheAsgReadBack() throws Exception {
        //Q60: the engine plans a copy of the ASG; its nodes are other nodes, with children, that share their elements
        AsgEBase<EBase> copy = AsgQueryUtil.deepClone((AsgEBase) node(3), n -> true, n -> true);
        assertNotSame(node(3), copy);
        assertFalse(copy.getNext().isEmpty());
        Restored restored = roundTrip(withCost(new EntityOp((AsgEBase) copy)));
        assertSame(restored.node(3), ((EntityOp) restored.op(0)).getAsgEbase());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testNodeWithAnElementOfItsOwnAndChildrenReadsBackAsItsElement() throws Exception {
        AsgEBase<EBase> own = node(3).clone();
        ((ETyped) own.geteBase()).seteTag("other");
        assertFalse(own.getNext().isEmpty());
        Restored restored = roundTrip(withCost(new EntityOp((AsgEBase) own)));
        AsgEBase<?> read = ((EntityOp) restored.op(0)).getAsgEbase();
        assertNotSame(restored.node(3), read);
        assertEquals("other", ((ETyped) read.geteBase()).geteTag());
        assertTrue(read.getNext().isEmpty());
    }

    @Test
    public void testEmptyPlanIsNotWritten() {
        assertFalse(codec.encode(PlanWithCost.EMPTY_PLAN, asg).isPresent());
        assertFalse(codec.encode(null, asg).isPresent());
    }

    @Test
    public void testPlanSavedBeforeF353bOrOfAnotherVersionIsNotRead() throws Exception {
        PlanWithCost<Plan, PlanDetailedCost> plan = withCost(new EntityOp(node(1)));
        AsgQuery restoredAsg = readBack(asg);
        //F35.1 wrote the plan with Jackson as it is: no version
        assertFalse(codec.decode("{\"plan\":{\"ops\":[{\"asgEbase\":{\"eBase\":{\"type\":\"EConcrete\",\"eNum\":1}}}]}}", restoredAsg).isPresent());
        String json = codec.encodeOrThrow(plan, asg);
        assertFalse(codec.decode(json.replace("\"version\":2", "\"version\":1"), restoredAsg).isPresent());
        assertFalse(codec.decode(null, restoredAsg).isPresent());
        assertFalse(codec.decode("not json", restoredAsg).isPresent());
        assertTrue(codec.decode(json, restoredAsg).isPresent());
    }

    @Test
    public void testPlanNamingANodeTheAsgLacksIsNotRead() throws Exception {
        String json = codec.encodeOrThrow(withCost(new EntityOp(node(1))), asg);
        assertFalse(codec.decode(json.replace("\"eNum\":1", "\"eNum\":999"), readBack(asg)).isPresent());
        assertFalse(codec.decode(json.replace("EntityOp", "MysteryOp"), readBack(asg)).isPresent());
    }

    @Test
    public void testDuplicateENumIsWrittenWholeNotByNumber() throws Exception {
        //two nodes with one eNum: neither is named by its number
        AsgEBase<EBase> twin = new AsgEBase<>(new EPropGroup(301));
        node(6).addBChild(twin);
        String json = codec.encodeOrThrow(withCost(new EntityFilterOp((AsgEBase) twin)), asg);
        assertTrue(json, json.contains("\"eBase\""));
    }

    @Test
    public void testRelinkRestoresParentsOfTheAsgReadBack() throws Exception {
        AsgQuery restoredAsg = readBack(asg);
        AsgEBase<EBase> relProp201 = AsgQueryUtil.element$(restoredAsg, 201);
        assertNotNull(relProp201.getParents());
        assertSame(AsgQueryUtil.element$(restoredAsg, 2), relProp201.getParents().get(0));
        assertSame(AsgQueryUtil.element$(restoredAsg, 1), AsgQueryUtil.element$(restoredAsg, 101).getParents().get(0));
        assertEquals(1, AsgQueryUtil.element$(restoredAsg, 6).getParents().size());
        assertTrue(restoredAsg.getStart().getParents().isEmpty());
        assertEquals(asg.getStart().toString(), restoredAsg.getStart().toString());
    }

    @Test
    public void testNodesListsEveryNodeOnce() {
        assertEquals(17, PlanCodec.nodes(asg).size());
    }
}
