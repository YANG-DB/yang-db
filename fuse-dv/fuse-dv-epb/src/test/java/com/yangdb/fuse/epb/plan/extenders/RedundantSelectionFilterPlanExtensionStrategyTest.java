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
import com.yangdb.fuse.model.query.properties.projection.IdentityProjection;
import javaslang.collection.Stream;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Optional;

import static com.yangdb.fuse.model.OntologyTestUtils.*;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** F47: where the properties of a hop's target of several types are read from. */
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
}
