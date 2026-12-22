package com.yangdb.fuse.gta.strategy.discrete;

import com.yangdb.fuse.dispatcher.gta.PlanTraversalTranslator;
import com.yangdb.fuse.dispatcher.gta.TranslationContext;
import com.yangdb.fuse.gta.strategy.PlanOpTranslationStrategy;
import com.yangdb.fuse.gta.translation.ChainedPlanOpTraversalTranslator;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.OptionalOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.costs.DoubleCost;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityNoOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationRangeOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.unipop.structure.FuseUniGraph;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.Traverser;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.process.traversal.util.DefaultTraversalStrategies;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedEdge;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedVertex;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.unipop.query.controller.ControllerManager;
import org.unipop.query.controller.UniQueryController;
import org.unipop.structure.UniGraph;

import java.util.Collections;
import java.util.Set;

import static com.yangdb.fuse.model.OntologyTestUtils.*;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.gt;

/**
 * F2.2 PR 4: the Gremlin a variable-length relationship ({@link RelationRangeOp}) translates to, for each form, on the
 * discrete translators (M1 ships with the Dragons assembly, M2 is the other discrete set); the promise translators
 * refuse it. The hop inside the repeat is the one a {@link RelationOp} of the same relationship translates to.
 */
public class RelationRangeOpTranslationStrategyTest {
    private final Ontology.Accessor ont = new Ontology.Accessor(createDragonsOntologyShort());
    private UniGraph graph;

    @Before
    public void setUp() throws Exception {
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

    /** (A:Person {firstName: 'Jon'})-[:Know*n..m {startDate > 3}]-(B:Person {name}), then optionally (B)<-[:Fire]-(C:Dragon) */
    private static AsgQuery asg(Rel.Direction dir) {
        return AsgQuery.Builder.start("q", "Dragons")
                .next(typed(1, PERSON.type, "A"))
                .next(ePropGroup(101, EProp.of(101, "firstName", Constraint.of(eq, "Jon"))))
                .next(rel(2, KNOW.getrType(), dir).below(relProp(201, RelProp.of(201, "startDate", Constraint.of(gt, 3)))))
                .next(typed(3, PERSON.type, "B"))
                .next(quant1(4, QuantType.all))
                .in(ePropGroup(301, EProp.of(301, "name", Constraint.of(eq, "Bob"))),
                        rel(5, FIRE.getrType(), Rel.Direction.L).below(relProp(501)).next(typed(6, DRAGON.type, "C")),
                        optional(7).next(rel(8, KNOW.getrType(), Rel.Direction.R).below(relProp(801))
                                .next(typed(9, PERSON.type, "D"))))
                .build();
    }

    private static <T extends EBase> AsgEBase<T> at(AsgQuery asg, int eNum) {
        return AsgQueryUtil.element$(asg, eNum);
    }

    private String translate(PlanOpTranslationStrategy strategy, PlanOp... ops) {
        PlanTraversalTranslator translator = new ChainedPlanOpTraversalTranslator(strategy);
        return translator.translate(new PlanWithCost<>(new Plan(ops), new PlanDetailedCost(new DoubleCost(1.0), Collections.emptyList())),
                new TranslationContext(ont, graph.traversal())).toString();
    }

    private String m1(PlanOp... ops) {
        return translate(new M1PlanOpTranslationStrategy(), ops);
    }

    private static final String START = "[GraphStep(vertex,[])@[A], HasStep([constraint.eq(Constraint.by([AndStep([[HasStep([~label.eq(Person)])], [HasStep([firstName.eq(Jon)])]])]))]), ";
    private static final String HOP_FILTER = "HasStep([constraint.eq(Constraint.by([AndStep([[HasStep([~label.eq(know)])], [HasStep([startDate.gt(3)])]])]))])";

    private static String repeat(String direction, String hop, int n, int m) {
        return "RepeatStep([" + direction + "@[" + hop + "], " + HOP_FILTER + ", EdgeOtherVertexStep@[" + hop + "_n], "
                + "LambdaFilterStep(eachRelationshipOnce), LambdaFilterStep(maxPaths), RepeatEndStep],until(loops(" + m + ")),emit([LambdaFilterStep(loops>=" + n + ")]))";
    }

    private static final String B_FILTER = "VertexStep(OUT,[promiseFilter],edge), HasStep([constraint.eq(Constraint.by([AndStep([[HasStep([~label.eq(Person)])], [HasStep([name.eq(Bob)])]])]))]), EdgeOtherVertexStep@[B]";

    private PlanOp[] chain(AsgQuery asg, RelationOp hop, int to, int toFilter) {
        return new PlanOp[]{new EntityOp(at(asg, 1)), new EntityFilterOp(at(asg, 101)),
                hop, new RelationFilterOp(at(asg, 201)), new EntityOp(at(asg, to)), new EntityFilterOp(at(asg, toFilter))};
    }

    @Test
    public void testDirectedRangeIsABoundedRepeatOfTheOneHop() {
        AsgQuery asg = asg(Rel.Direction.R);
        Assert.assertEquals(START + repeat("VertexStep(OUT,edge)", "A-->B", 1, 3) + ", " + B_FILTER + "]",
                m1(chain(asg, new RelationRangeOp(at(asg, 2), 1, 3), 3, 301)));
    }

    @Test
    public void testUndirectedAndLeftRangesWalkBothAndIn() {
        AsgQuery undirected = asg(Rel.Direction.RL);
        Assert.assertEquals(START + repeat("VertexStep(BOTH,edge)", "A<-->B", 2, 2) + ", " + B_FILTER + "]",
                m1(chain(undirected, new RelationRangeOp(at(undirected, 2), 2, 2), 3, 301)));
        AsgQuery left = asg(Rel.Direction.L);
        Assert.assertEquals(START + repeat("VertexStep(IN,edge)", "A<--B", 1, 2) + ", " + B_FILTER + "]",
                m1(chain(left, new RelationRangeOp(at(left, 2), 1, 2), 3, 301)));
    }

    @Test
    public void testM2TranslatesTheRangeAsM1Does() {
        AsgQuery asg = asg(Rel.Direction.R);
        PlanOp[] ops = chain(asg, new RelationRangeOp(at(asg, 2), 1, 3), 3, 301);
        Assert.assertEquals(m1(ops), translate(new M2PlanOpTranslationStrategy(), ops));
    }

    @Test
    public void testTheHopInsideTheRepeatIsTheOneHopTranslation() {
        AsgQuery asg = asg(Rel.Direction.R);
        String oneHop = m1(chain(asg, new RelationOp(at(asg, 2)), 3, 301));
        String hop = oneHop.substring(START.length(), oneHop.indexOf(", EdgeOtherVertexStep"));
        Assert.assertTrue(m1(chain(asg, new RelationRangeOp(at(asg, 2), 1, 3), 3, 301)).contains("RepeatStep([" + hop + ", "));
    }

    @Test
    public void testPlannedFromTheFarEndTheRangeIsReversed() {
        AsgQuery asg = asg(Rel.Direction.R);
        String translated = m1(new EntityOp(at(asg, 3)), new EntityFilterOp(at(asg, 301)),
                new RelationRangeOp(AsgQueryUtil.reverse(at(asg, 2)), 1, 3), new RelationFilterOp(at(asg, 201)),
                new EntityOp(at(asg, 1)), new EntityFilterOp(at(asg, 101)));
        Assert.assertTrue(translated, translated.contains("RepeatStep([VertexStep(IN,edge)@[B<--A]"));
        Assert.assertTrue(translated, translated.endsWith("EdgeOtherVertexStep@[A]]"));
    }

    @Test
    public void testMidChainRangeIsFollowedByTheNextHopFromItsEnd() {
        AsgQuery asg = asg(Rel.Direction.R);
        PlanOp[] ops = chain(asg, new RelationRangeOp(at(asg, 2), 1, 2), 3, 301);
        String translated = m1(ops[0], ops[1], ops[2], ops[3], ops[4], ops[5],
                new RelationOp(at(asg, 5)), new RelationFilterOp(at(asg, 501)), new EntityOp(at(asg, 6)));
        Assert.assertEquals(START + repeat("VertexStep(OUT,edge)", "A-->B", 1, 2) + ", " + B_FILTER
                + ", VertexStep(IN,edge)@[B<--C], HasStep([constraint.eq(Constraint.by([HasStep([~label.eq(fire)])]))]), "
                + "EdgeOtherVertexStep@[C], HasStep([constraint.eq(Constraint.by([HasStep([~label.eq(Dragon)])]))])]", translated);
    }

    @Test
    public void testEndWithoutAFilterOpIsTypeCheckedAfterTheRepeat() {
        AsgQuery asg = asg(Rel.Direction.R);
        Assert.assertEquals(START + repeat("VertexStep(OUT,edge)", "A-->B", 1, 3) + ", VertexStep(OUT,[promiseFilter],edge), "
                        + "HasStep([constraint.eq(Constraint.by([HasStep([~label.eq(Person)])]))]), EdgeOtherVertexStep@[B]]",
                m1(new EntityOp(at(asg, 1)), new EntityFilterOp(at(asg, 101)), new RelationRangeOp(at(asg, 2), 1, 3),
                        new RelationFilterOp(at(asg, 201)), new EntityOp(at(asg, 3))));
    }

    @Test
    public void testFilterOfAnEarlierEntityIsKeptAfterTheRepeat() {
        // (C:Dragon)-[:Fire]->(B:Person {name})-[:Know*1..2]->(A {firstName}): B's filter step comes before the repeat
        AsgQuery asg = asg(Rel.Direction.L);
        String translated = m1(new EntityOp(at(asg, 6)), new RelationOp(AsgQueryUtil.reverse(at(asg, 5))),
                new RelationFilterOp(at(asg, 501)), new EntityOp(at(asg, 3)), new EntityFilterOp(at(asg, 301)),
                new RelationRangeOp(AsgQueryUtil.reverse(at(asg, 2)), 1, 2), new RelationFilterOp(at(asg, 201)),
                new EntityOp(at(asg, 1)), new EntityFilterOp(at(asg, 101)));
        Assert.assertTrue(translated, translated.contains(B_FILTER + ", RepeatStep("));
        Assert.assertTrue(translated, translated.endsWith("RepeatEndStep],until(loops(2)),emit([LambdaFilterStep(loops>=1)])), "
                + "VertexStep(OUT,[promiseFilter],edge), HasStep([constraint.eq(Constraint.by([AndStep([[HasStep([~label.eq(Person)])], "
                + "[HasStep([firstName.eq(Jon)])]])]))]), EdgeOtherVertexStep@[A]]"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testRangeInsideOptionalMatchIsARepeatInsideTheOptional() {
        AsgQuery asg = asg(Rel.Direction.R);
        String translated = m1(new EntityOp(at(asg, 1)), new EntityFilterOp(at(asg, 101)),
                new RelationOp(at(asg, 2)), new RelationFilterOp(at(asg, 201)), new EntityOp(at(asg, 3)),
                new OptionalOp((AsgEBase) at(asg, 7), new EntityNoOp(at(asg, 3)), new RelationRangeOp(at(asg, 8), 1, 2),
                        new RelationFilterOp(at(asg, 801)), new EntityOp(at(asg, 9))));
        Assert.assertTrue(translated, translated.contains("ChooseStep([RepeatStep([VertexStep(OUT,edge)@[B-->D]"));
        Assert.assertTrue(translated, translated.contains("until(loops(2)),emit([LambdaFilterStep(loops>=1)])), "
                + "VertexStep(OUT,[promiseFilter],edge), HasStep([constraint.eq(Constraint.by([HasStep([~label.eq(Person)])]))]), EdgeOtherVertexStep@[D]"));
    }

    @Test
    public void testPromiseTranslatorsRefuseTheRangeInsteadOfOneHop() {
        AsgQuery asg = asg(Rel.Direction.R);
        for (PlanOpTranslationStrategy promise : new PlanOpTranslationStrategy[]{
                new com.yangdb.fuse.gta.strategy.promise.M1PlanOpTranslationStrategy(),
                new com.yangdb.fuse.gta.strategy.promise.M2PlanOpTranslationStrategy()}) {
            try {
                translate(promise, chain(asg, new RelationRangeOp(at(asg, 2), 1, 3), 3, 301));
                Assert.fail("a promise translator ran the range op as one hop: " + promise.getClass().getName());
            } catch (FuseError.FuseErrorException e) {
                Assert.assertTrue(e.getError() instanceof FuseError.Refusal);
                Assert.assertTrue(e.getError().getErrorDescription(), e.getError().getErrorDescription().contains("discrete plan translators only"));
            }
        }
    }

    // the predicates, on stub paths

    private static Traverser<?> traverser(Path path, int loops) {
        Traverser<?> traverser = Mockito.mock(Traverser.class);
        Mockito.when(traverser.path()).thenReturn(path);
        Mockito.when(traverser.loops()).thenReturn(loops);
        return traverser;
    }

    private static DetachedVertex person(String id) {
        return DetachedVertex.build().setId(id).setLabel("Person").create();
    }

    private static DetachedEdge know(String id, DetachedVertex out, DetachedVertex in) {
        DetachedEdge.Builder edge = DetachedEdge.build();
        edge.setId(id);
        edge.setLabel("Know");
        edge.setOutV(out);
        edge.setInV(in);
        return edge.create();
    }

    @Test
    public void testPruningDropsAPartialPathThatUsesARelationshipTwice() {
        DetachedVertex a = person("a"), x = person("x");
        // a -k1- x -k1- a: back over the relationship it came by, read from the other end's document (one logical id)
        Path back = ImmutablePath.make().extend(a, Collections.singleton("A"))
                .extend(know("Know:k1", a, x), Collections.singleton("A--B")).extend(x, Collections.singleton("A--B_n"))
                .extend(know("Know:k1", a, x), Collections.singleton("A--B")).extend(a, Collections.singleton("A--B_n"));
        // a -k1- x -k2- a: a node repeats, relationships do not (Cypher keeps it)
        Path cycle = ImmutablePath.make().extend(a, Collections.singleton("A"))
                .extend(know("Know:k1", a, x), Collections.singleton("A--B")).extend(x, Collections.singleton("A--B_n"))
                .extend(know("Know:k2", x, a), Collections.singleton("A--B")).extend(a, Collections.singleton("A--B_n"));
        RelationRangeOpTranslationStrategy.EachRelationshipOnce once = new RelationRangeOpTranslationStrategy.EachRelationshipOnce();
        Assert.assertFalse(once.test(traverser(back, 2)));
        Assert.assertTrue(once.test(traverser(cycle, 2)));
    }

    @Test
    public void testPathBudgetCountsEachLevelOnItsOwn() {
        RelationRangeOpTranslationStrategy.WithinPathBudget within = new RelationRangeOpTranslationStrategy.WithinPathBudget("A--B");
        Path empty = ImmutablePath.make();
        // no budget bound: every path passes
        Assert.assertTrue(within.test(traverser(empty, 0)));
        BudgetScope scope = new BudgetScope(new TraversalBudget().withMaxPaths(2L));
        scope.run(() -> {
            // loops() inside the repeat is the levels before this one: 0 is level 1
            Assert.assertTrue(within.test(traverser(empty, 0)));
            Assert.assertTrue(within.test(traverser(empty, 0)));
            Assert.assertTrue(within.test(traverser(empty, 1)));
            Assert.assertTrue(within.test(traverser(empty, 1)));
            try {
                within.test(traverser(empty, 1));
                Assert.fail("a third path at level 2 passes maxPaths=2");
            } catch (BudgetExceededException e) {
                Assert.assertEquals(TraversalBudget.MAX_PATHS, e.getBreach().getBudget());
                Assert.assertEquals("A--B", e.getBreach().getHop());
            }
            return null;
        });
    }

    @Test
    public void testEmitFromLevelN() {
        RelationRangeOpTranslationStrategy.FromLevel fromTwo = new RelationRangeOpTranslationStrategy.FromLevel(2);
        Path empty = ImmutablePath.make();
        Assert.assertFalse(fromTwo.test(traverser(empty, 1)));
        Assert.assertTrue(fromTwo.test(traverser(empty, 2)));
        Assert.assertTrue(fromTwo.test(traverser(empty, 3)));
        Assert.assertEquals("loops>=2", fromTwo.toString());
    }
}
