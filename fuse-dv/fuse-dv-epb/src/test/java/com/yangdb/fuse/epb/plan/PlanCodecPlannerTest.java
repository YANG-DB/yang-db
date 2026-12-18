package com.yangdb.fuse.epb.plan;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.epb.plan.estimation.pattern.PredicateCostEstimator;
import com.yangdb.fuse.epb.plan.estimation.pattern.RegexPatternCostEstimator;
import com.yangdb.fuse.epb.plan.extenders.M1.M1DfsRedundantPlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.pruners.CheapestPlanPruneStrategy;
import com.yangdb.fuse.epb.plan.pruners.NoPruningPruneStrategy;
import com.yangdb.fuse.epb.plan.selectors.AllCompletePlanSelector;
import com.yangdb.fuse.epb.plan.validation.M1PlanValidator;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.AsgEBaseContainer;
import com.yangdb.fuse.model.execution.plan.PlanCodec;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.PlanWithCost;
import com.yangdb.fuse.model.execution.plan.composite.CompositePlanOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.composite.UnionOp;
import com.yangdb.fuse.model.execution.plan.costs.PlanDetailedCost;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.RelProp;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.epb.utils.DfsTestUtils.buildSchemaProvider;
import static com.yangdb.fuse.epb.utils.DfsTestUtils.ruleBaseEstimator;
import static com.yangdb.fuse.model.OntologyTestUtils.DRAGON;
import static com.yangdb.fuse.model.OntologyTestUtils.FIRE;
import static com.yangdb.fuse.model.OntologyTestUtils.FREEZE;
import static com.yangdb.fuse.model.OntologyTestUtils.OWN;
import static com.yangdb.fuse.model.OntologyTestUtils.PERSON;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.concrete;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.optional;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.quant1;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.relProp;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.unTyped;
import static com.yangdb.fuse.model.query.Rel.Direction.L;
import static com.yangdb.fuse.model.query.Rel.Direction.R;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.eq;
import static com.yangdb.fuse.model.query.properties.constraint.ConstraintOp.gt;
import static com.yangdb.fuse.model.query.quant.QuantType.all;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * F35.3b: the plans the rule-based redundant DFS planner chooses (the M1 family the Dragons engine runs) are written by
 * {@link PlanCodec}, and read back on the ASG read back from JSON, as the store does after a restart: the same plan,
 * each op on the node of the ASG read back, and the nodes the planner made outside the ASG (redundant filters,
 * reversed relations) read back whole.
 */
public class PlanCodecPlannerTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final PlanCodec codec = new PlanCodec(mapper);
    private final Ontology.Accessor ont = new Ontology.Accessor(OntologyTestUtils.createDragonsOntologyShort());
    private OntologyProvider ontologyProvider;
    private GraphElementSchemaProviderFactory schemaProviderFactory;

    @Before
    public void setup() {
        this.ontologyProvider = mock(OntologyProvider.class);
        when(ontologyProvider.get(any())).thenReturn(Optional.of(OntologyTestUtils.createDragonsOntologyShort()));
        this.schemaProviderFactory = ontology -> buildSchemaProvider(new Ontology.Accessor(ontology));
    }

    private BottomUpPlanSearcher<Plan, PlanDetailedCost, AsgQuery> planner() {
        return new BottomUpPlanSearcher<>(
                new M1DfsRedundantPlanExtensionStrategy(ontologyProvider, schemaProviderFactory),
                new NoPruningPruneStrategy<>(),
                new CheapestPlanPruneStrategy(),
                new AllCompletePlanSelector<>(),
                new AllCompletePlanSelector<>(),
                new M1PlanValidator(),
                new PredicateCostEstimator<>(plan -> plan.getOps().size() <= 2,
                        new RegexPatternCostEstimator(ruleBaseEstimator(ont)),
                        (plan, context) -> new PlanWithCost<>(plan, context.getPreviousCost().get().getCost())));
    }

    /** the queries of the planner tests: a chain, a filter the planner copies onto the edge, a quantifier, an optional */
    private static List<AsgQuery> corpus() {
        return Arrays.asList(
                AsgQuery.Builder.start("chain", "Dragons")
                        .next(concrete(1, "p1", PERSON.type, "Jomala", "A"))
                        .next(ePropGroup(101))
                        .next(rel(2, OWN.getrType(), R).below(relProp(201)))
                        .next(typed(3, DRAGON.type, "B"))
                        .next(ePropGroup(301))
                        .build(),
                AsgQuery.Builder.start("redundant", "Dragons")
                        .next(typed(1, PERSON.type, "A"))
                        .next(ePropGroup(101, EProp.of(101, "firstName", Constraint.of(eq, "Jon"))))
                        .next(rel(2, OWN.getrType(), L).below(relProp(201)))
                        .next(concrete(3, "d1", DRAGON.type, "Balerion", "B"))
                        .next(ePropGroup(301))
                        .build(),
                AsgQuery.Builder.start("quant", "Dragons")
                        .next(concrete(1, "p1", PERSON.type, "Jomala", "A"))
                        .next(ePropGroup(101))
                        .next(rel(2, OWN.getrType(), R).below(relProp(201)))
                        .next(typed(3, DRAGON.type, "B"))
                        .next(quant1(4, all))
                        .in(ePropGroup(301, EProp.of(301, "name", Constraint.of(eq, "smith")), EProp.of(301, "gender", Constraint.of(gt, "MALE"))),
                                rel(5, FREEZE.getrType(), R).below(relProp(501)).next(unTyped(6, "C").next(ePropGroup(601))),
                                rel(7, FIRE.getrType(), R).below(relProp(701, RelProp.of(701, "temperature", Constraint.of(gt, 100))))
                                        .next(typed(8, DRAGON.type, "D").next(ePropGroup(801))))
                        .build(),
                AsgQuery.Builder.start("optional", "Dragons")
                        .next(typed(1, PERSON.type, "A"))
                        .next(ePropGroup(101))
                        .next(rel(2, OWN.getrType(), R).below(relProp(201, RelProp.of(2, "2", Constraint.of(eq, "value2")))))
                        .next(typed(3, PERSON.type, "B"))
                        .next(quant1(4, all))
                        .in(ePropGroup(301, EProp.of(3, "type", Constraint.of(eq, "value1"))),
                                rel(5, OWN.getrType(), R).below(relProp(501))
                                        .next(concrete(6, "eId00001", PERSON.type, "entity1", "C").next(ePropGroup(601))),
                                optional(7).next(rel(8, OWN.getrType(), R).below(relProp(801))
                                        .next(typed(9, PERSON.type, "E").next(ePropGroup(901)))))
                        .build());
    }

    /** every op of the plan, inner ones included, that wraps a node */
    private static List<AsgEBase<? extends EBase>> nodesOf(List<PlanOp> ops) {
        List<AsgEBase<? extends EBase>> nodes = new ArrayList<>();
        for (PlanOp op : ops) {
            if (op instanceof AsgEBaseContainer && ((AsgEBaseContainer<?>) op).getAsgEbase() != null
                    && ((AsgEBaseContainer<?>) op).getAsgEbase().geteBase() != null)
                nodes.add(((AsgEBaseContainer<?>) op).getAsgEbase());
            if (op instanceof CompositePlanOp) nodes.addAll(nodesOf(((CompositePlanOp) op).getOps()));
            if (op instanceof UnionOp) ((UnionOp) op).getPlans().forEach(plan -> nodes.addAll(nodesOf(plan.getOps())));
        }
        return nodes;
    }

    private static boolean inAsg(AsgQuery asg, AsgEBase<? extends EBase> node) {
        return PlanCodec.nodes(asg).stream().anyMatch(n -> n == node);
    }

    @Test
    public void testPlansThePlannerChoosesReadBackOnTheAsgReadBack() throws Exception {
        int outside = 0;
        for (AsgQuery query : corpus()) {
            PlanWithCost<Plan, PlanDetailedCost> chosen = planner().search(query);
            Assert.assertNotNull(query.getName(), chosen);
            String json = codec.encodeOrThrow(chosen, query);

            AsgQuery restoredAsg = PlanCodec.relink(mapper.readValue(mapper.writeValueAsString(query), AsgQuery.class));
            PlanWithCost<Plan, PlanDetailedCost> restored = codec.decode(json, restoredAsg).get();
            Assert.assertEquals(query.getName(), chosen.getPlan().toString(), restored.getPlan().toString());
            Assert.assertEquals(query.getName(), json, codec.encodeOrThrow(restored, restoredAsg));
            Assert.assertEquals(chosen.getCost().getGlobalCost(), restored.getCost().getGlobalCost());

            //an op on a node of the ASG is on the same node of the ASG read back; one outside it stays outside
            List<AsgEBase<? extends EBase>> before = nodesOf(chosen.getPlan().getOps());
            List<AsgEBase<? extends EBase>> after = nodesOf(restored.getPlan().getOps());
            Assert.assertEquals(before.size(), after.size());
            for (int i = 0; i < before.size(); i++) {
                if (inAsg(query, before.get(i))) {
                    Assert.assertSame(query.getName() + " op " + i, AsgQueryUtil.element$(restoredAsg, before.get(i).geteNum()), after.get(i));
                } else {
                    outside++;
                    Assert.assertFalse(inAsg(restoredAsg, after.get(i)));
                    Assert.assertEquals(before.get(i).geteBase().getClass(), after.get(i).geteBase().getClass());
                }
            }
        }
        Assert.assertTrue("the corpus has a node the planner made outside the ASG", outside > 0);
    }
}
