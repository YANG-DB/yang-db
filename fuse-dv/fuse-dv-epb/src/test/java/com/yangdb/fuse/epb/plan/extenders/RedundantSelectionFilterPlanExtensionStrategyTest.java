package com.yangdb.fuse.epb.plan.extenders;

import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.epb.utils.DfsTestUtils;
import com.yangdb.fuse.model.OntologyTestUtils;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.properties.EProp;
import com.yangdb.fuse.model.query.properties.RedundantSelectionRelProp;
import com.yangdb.fuse.model.query.properties.projection.IdentityProjection;
import javaslang.collection.Stream;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.yangdb.fuse.model.OntologyTestUtils.*;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Where the returned properties of a hop's target are read from (F47: a target of several types; Q79: the side). */
public class RedundantSelectionFilterPlanExtensionStrategyTest {
    /** (A)-[own]-(B: Dragon or Horse) with B's firstName returned; the number of properties left on B after planning */
    private static int leftOnTheTarget(Rel.Direction direction) {
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons")
                .next(typed(1, PERSON.type, "A"))
                .next(rel(2, OWN.getrType(), direction).below(relPropGroup(201)))
                .next(unTyped(3, "B", Arrays.asList(DRAGON.type, HORSE.type)))
                .next(ePropGroup(301, new EProp(0, "firstName", new IdentityProjection())))
                .build();
        Plan plan = new Plan(new EntityOp(AsgQueryUtil.element$(query, 1)), new RelationOp(AsgQueryUtil.element$(query, 2)),
                new RelationFilterOp(AsgQueryUtil.element$(query, 201)), new EntityOp(AsgQueryUtil.element$(query, 3)),
                new EntityFilterOp(AsgQueryUtil.element$(query, 301)));
        OntologyProvider provider = mock(OntologyProvider.class);
        when(provider.get(any())).thenReturn(Optional.of(OntologyTestUtils.createDragonsOntologyShort()));
        Plan extended = Stream.ofAll(new RedundantSelectionFilterPlanExtensionStrategy(provider,
                ontology -> DfsTestUtils.buildSchemaProvider(new Ontology.Accessor(ontology)))
                .extendPlan(Optional.of(plan), query)).get(0);
        return ((EntityFilterOp) extended.getOps().get(4)).getAsgEbase().geteBase().getProps().size();
    }

    @Test
    public void testAForwardHopReadsTheTargetsRedundantPropertyFromTheRelationship() {
        Assert.assertEquals(0, leftOnTheTarget(Rel.Direction.R));
    }

    @Test
    public void testABackwardOrUndirectedHopKeepsThePropertiesOfATargetOfSeveralTypesOnTheTarget() {
        Assert.assertEquals(1, leftOnTheTarget(Rel.Direction.L));
        Assert.assertEquals(1, leftOnTheTarget(Rel.Direction.RL));
    }

    /**
     * (from)-[rType]-(to) with the to node's properties returned: the relationship fields they are read from, and what
     * stays on the node. As in {@link RedundantFilterPlanExtensionStrategyTest}, firstName is declared on the first side
     * of every relationship and name on the second.
     */
    private static List<String> readFrom(String rType, Rel.Direction direction, String from, String to, String... properties) {
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons")
                .next(typed(1, from, "from"))
                .next(rel(2, rType, direction).below(relPropGroup(201)))
                .next(typed(3, to, "to"))
                .next(ePropGroup(301, Stream.of(properties).map(p -> new EProp(0, p, new IdentityProjection())).toJavaArray(EProp.class)))
                .build();
        Plan plan = new Plan(new EntityOp(AsgQueryUtil.element$(query, 1)), new RelationOp(AsgQueryUtil.element$(query, 2)),
                new RelationFilterOp(AsgQueryUtil.element$(query, 201)), new EntityOp(AsgQueryUtil.element$(query, 3)),
                new EntityFilterOp(AsgQueryUtil.element$(query, 301)));
        OntologyProvider provider = mock(OntologyProvider.class);
        when(provider.get(any())).thenReturn(Optional.of(OntologyTestUtils.createDragonsOntologyShort()));
        Plan extended = Stream.ofAll(new RedundantSelectionFilterPlanExtensionStrategy(provider,
                ontology -> RedundantFilterPlanExtensionStrategyTest.buildBothSidesSchemaProvider(new Ontology.Accessor(ontology)))
                .extendPlan(Optional.of(plan), query)).get(0);
        return Stream.ofAll(((RelationFilterOp) extended.getOps().get(2)).getAsgEbase().geteBase().getProps())
                .map(p -> ((RedundantSelectionRelProp) p).getRedundantPropName())
                .appendAll(Stream.ofAll(((EntityFilterOp) extended.getOps().get(4)).getAsgEbase().geteBase().getProps())
                        .map(EProp::getpType))
                .toJavaList();
    }

    @Test
    public void testAHopBetweenNodesOfOneTypeReadsTheTargetsPropertyFromTheTargetsSide() {
        // name is declared on the second side: a forward hop finds it there, a backward one must read the node itself
        Assert.assertEquals(Collections.singletonList("entityB.name"),
                readFrom(KNOW.getrType(), Rel.Direction.R, PERSON.type, PERSON.type, "name"));
        Assert.assertEquals(Collections.singletonList("name"),
                readFrom(KNOW.getrType(), Rel.Direction.L, PERSON.type, PERSON.type, "name"));
        Assert.assertEquals(Collections.singletonList("firstName"),
                readFrom(KNOW.getrType(), Rel.Direction.R, PERSON.type, PERSON.type, "firstName"));
    }

    @Test
    public void testABackwardHopReadsTheTargetsPropertyUnderTheSecondSideOfTheCopyItReads() {
        Assert.assertEquals(Collections.singletonList("entityB.firstName"),
                readFrom(OWN.getrType(), Rel.Direction.L, DRAGON.type, PERSON.type, "firstName"));
    }

    @Test
    public void testAnUndirectedHopReadsAPropertyDeclaredOnOneSideFromTheNode() {
        Assert.assertEquals(Arrays.asList("name", "firstName"),
                readFrom(KNOW.getrType(), Rel.Direction.RL, PERSON.type, PERSON.type, "name", "firstName"));
    }
}
