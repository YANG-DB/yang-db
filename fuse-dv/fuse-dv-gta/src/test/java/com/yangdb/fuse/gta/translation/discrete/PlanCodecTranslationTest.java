package com.yangdb.fuse.gta.translation.discrete;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.gta.PlanTraversalTranslator;
import com.yangdb.fuse.dispatcher.gta.TranslationContext;
import com.yangdb.fuse.gta.strategy.discrete.M1PlanOpTranslationStrategy;
import com.yangdb.fuse.gta.translation.ChainedPlanOpTraversalTranslator;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.PlanCodec;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.OptionalOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.composite.UnionOp;
import com.yangdb.fuse.model.execution.plan.costs.DoubleCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityNoOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.entity.GoToEntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.FunctionRelProp;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.properties.constraint.CountConstraintOp;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.unipop.structure.FuseUniGraph;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.util.DefaultTraversalStrategies;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;
import org.unipop.structure.UniGraph;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

import static com.yangdb.fuse.model.OntologyTestUtils.DRAGON;
import static com.yangdb.fuse.model.OntologyTestUtils.FIRE;
import static com.yangdb.fuse.model.OntologyTestUtils.OWN;
import static com.yangdb.fuse.model.OntologyTestUtils.PERSON;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.concrete;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.optional;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.quant1;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.relProp;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.relPropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.distinct;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.gt;

/**
 * F35.3b: a plan read back by {@link PlanCodec} on the ASG read back from JSON translates to the same Gremlin traversal
 * as the plan the planner chose, so a cursor built after a restart runs the query it ran before.
 */
public class PlanCodecTranslationTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final PlanCodec codec = new PlanCodec(mapper);
    private final Ontology.Accessor ont = new Ontology.Accessor(OntologyTestUtils.createDragonsOntologyShort());
    private PlanTraversalTranslator translator;
    private UniGraph graph;

    @Before
    public void setUp() throws Exception {
        translator = new ChainedPlanOpTraversalTranslator(new M1PlanOpTranslationStrategy());
        graph = new FuseUniGraph(null, g -> new ControllerManager() {
            @Override
            public Set<UniQueryController> getControllers() {
                return Collections.emptySet();
            }

            @Override
            public void close() {
            }
        }, DefaultTraversalStrategies::new);
    }

    /** Start[0]:EConcrete[1]:EPropGroup[101]:Rel[2]:RelPropGroup[201]:ETyped[3]:Quant1[4]:{301|5|7}, Rel[5]:ETyped[6], Optional[7]:Rel[8]:ETyped[9] */
    private static AsgQuery asg() {
        return AsgQuery.Builder.start("q", "Dragons")
                .next(concrete(1, "p1", PERSON.type, "Jon", "A"))
                .next(ePropGroup(101, EProp.of(101, "firstName", Constraint.of(eq, "Jon"))))
                .next(rel(2, OWN.getrType(), Rel.Direction.R).below(relProp(201, RelProp.of(201, "startDate", Constraint.of(gt, 3)))))
                .next(typed(3, DRAGON.type, "B"))
                .next(quant1(4, QuantType.all))
                .in(ePropGroup(301, EProp.of(301, "name", Constraint.of(eq, "Balerion"))),
                        rel(5, FIRE.getrType(), Rel.Direction.R).below(relProp(501)).next(typed(6, DRAGON.type, "C")),
                        optional(7).next(rel(8, FIRE.getrType(), Rel.Direction.L).below(relProp(801))
                                .next(typed(9, DRAGON.type, "D"))))
                .build();
    }

    private Traversal translate(PlanWithCost<Plan, PlanDetailedCost> plan) {
        return translator.translate(plan, new TranslationContext(ont, graph.traversal()));
    }

    private void assertSameTraversalAfterReadBack(AsgQuery asg, PlanOp... ops) throws Exception {
        PlanWithCost<Plan, PlanDetailedCost> chosen = new PlanWithCost<>(new Plan(ops),
                new PlanDetailedCost(new DoubleCost(1.0), Collections.emptyList()));
        Traversal before = translate(chosen);
        String json = codec.encodeOrThrow(chosen, asg);
        AsgQuery restoredAsg = PlanCodec.relink(mapper.readValue(mapper.writeValueAsString(asg), AsgQuery.class));
        PlanWithCost<Plan, PlanDetailedCost> restored = codec.decode(json, restoredAsg).get();
        Assert.assertEquals(before, translate(restored));
        Assert.assertEquals(before.toString(), translate(restored).toString());
    }

    private static <T extends EBase> AsgEBase<T> at(AsgQuery asg, int eNum) {
        return AsgQueryUtil.element$(asg, eNum);
    }

    @Test
    public void testChainTranslatesTheSameAfterReadBack() throws Exception {
        AsgQuery asg = asg();
        assertSameTraversalAfterReadBack(asg, new EntityOp(at(asg, 1)), new EntityFilterOp(at(asg, 101)),
                new RelationOp(at(asg, 2)), new RelationFilterOp(at(asg, 201)),
                new EntityOp(at(asg, 3)), new EntityFilterOp(at(asg, 301)));
    }

    @Test
    public void testReversedRelationAndRedundantFilterTranslateTheSameAfterReadBack() throws Exception {
        //the nodes the planner makes outside the ASG: a relation walked from its other end, a filter with a redundant property
        AsgQuery asg = asg();
        EPropGroup redundant = new EPropGroup(301, EProp.of(301, "name", Constraint.of(eq, "Balerion")),
                EProp.of(301, "color", Constraint.of(eq, "red")));
        assertSameTraversalAfterReadBack(asg, new EntityOp(at(asg, 3)),
                new EntityFilterOp(AsgEBase.Builder.<EPropGroup>get().withEBase(redundant).build()),
                new RelationOp(AsgQueryUtil.reverse(at(asg, 2))), new RelationFilterOp(at(asg, 201)),
                new EntityOp(at(asg, 1)), new EntityFilterOp(at(asg, 101)));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testGoToAndOptionalTranslateTheSameAfterReadBack() throws Exception {
        AsgQuery asg = asg();
        assertSameTraversalAfterReadBack(asg, new EntityOp(at(asg, 1)), new RelationOp(at(asg, 2)),
                new EntityOp(at(asg, 3)), new RelationOp(at(asg, 5)), new EntityOp(at(asg, 6)),
                new GoToEntityOp(at(asg, 3)),
                new OptionalOp((AsgEBase) at(asg, 7), new EntityNoOp(at(asg, 3)), new RelationOp(at(asg, 8)),
                        new EntityOp(at(asg, 9))));
    }

    /** Q60: a count filter ({@code WHERE count(o) > 15}) is the aggregation the engine runs; each operator is kept */
    @Test
    public void testCountFilterTranslatesTheSameAfterReadBackForEveryCountOperator() throws Exception {
        for (CountConstraintOp op : new CountConstraintOp[]{CountConstraintOp.eq, CountConstraintOp.ne, CountConstraintOp.gt,
                CountConstraintOp.ge, CountConstraintOp.lt, CountConstraintOp.le}) {
            assertAggregationTranslatesTheSameAfterReadBack(FunctionRelProp.of(201, "count", Constraint.of(op, "15")));
        }
    }

    @Test
    public void testDistinctTranslatesTheSameAfterReadBack() throws Exception {
        assertAggregationTranslatesTheSameAfterReadBack(FunctionRelProp.of(201, "distinct:o", Constraint.of(distinct, "o")));
    }

    /** {@code WHERE count(o) < 5 OR count(o) > 20}: a branch per count filter */
    @Test
    public void testUnionOfCountFiltersTranslatesTheSameAfterReadBack() throws Exception {
        AsgQuery asg = AsgQuery.Builder.start("union", "Dragons")
                .next(typed(1, PERSON.type, "A"))
                .next(quant1(4, QuantType.some))
                .in(rel(5, OWN.getrType(), Rel.Direction.R)
                                .below(relPropGroup(500, FunctionRelProp.of(501, "count", Constraint.of(CountConstraintOp.lt, "5"))))
                                .next(typed(6, DRAGON.type, "B")),
                        rel(7, OWN.getrType(), Rel.Direction.R)
                                .below(relPropGroup(700, FunctionRelProp.of(701, "count", Constraint.of(CountConstraintOp.gt, "20"))))
                                .next(typed(8, DRAGON.type, "C")))
                .build();
        assertSameTraversalAfterReadBack(asg, new UnionOp(Arrays.asList(
                Arrays.asList(new EntityOp(at(asg, 1)), new RelationOp(at(asg, 5)), new RelationFilterOp(at(asg, 500)), new EntityOp(at(asg, 6))),
                Arrays.asList(new EntityOp(at(asg, 1)), new RelationOp(at(asg, 7)), new RelationFilterOp(at(asg, 700)), new EntityOp(at(asg, 8))))));
    }

    private void assertAggregationTranslatesTheSameAfterReadBack(RelProp aggregation) throws Exception {
        AsgQuery asg = AsgQuery.Builder.start("aggregation", "Dragons")
                .next(typed(1, PERSON.type, "A"))
                .next(rel(2, OWN.getrType(), Rel.Direction.R).below(relPropGroup(200, aggregation)))
                .next(typed(3, DRAGON.type, "B"))
                .build();
        assertSameTraversalAfterReadBack(asg, new EntityOp(at(asg, 1)), new RelationOp(at(asg, 2)),
                new RelationFilterOp(at(asg, 200)), new EntityOp(at(asg, 3)));
    }
}
