package com.yangdb.fuse.epb.plan.extenders.M1;

import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.unTyped;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** F47: Flight has documents, Airport is derived from the flights' field, and Place (a class) has neither. */
public class M1DfsRedundantDerivedStartTest {
    private static GraphElementSchemaProvider schema() {
        Optional<com.yangdb.fuse.unipop.schemaProviders.indexPartitions.IndexPartitions> index = Optional.of(new StaticIndexPartitions("flights"));
        GraphElementConstraint constraint = new GraphElementConstraint.Impl(__.start());
        return new GraphElementSchemaProvider.Impl(
                Collections.singletonList(new GraphVertexSchema.Impl("Flight", constraint, Optional.empty(), index, Collections.emptyList())),
                Collections.singletonList(new GraphEdgeSchema.Impl("DepartsFrom", constraint,
                        Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("_id"), Optional.of("Flight"))),
                        Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("OriginAirportID"), Optional.of("Airport"))),
                        Direction.OUT, Optional.empty(), Optional.empty(), index, Collections.emptyList(),
                        Collections.singleton(GraphEdgeSchema.Application.endA))));
    }

    private static boolean canStartAt(String... types) {
        OntologyProvider provider = mock(OntologyProvider.class);
        when(provider.get(any())).thenReturn(Optional.of(new Ontology()));
        AsgQuery query = AsgQuery.Builder.start("q", "o").next(unTyped(1, "a", Arrays.asList(types))).build();
        return M1DfsRedundantPlanExtensionStrategy.startsAtSearchableEntity(
                new Plan(new EntityOp(AsgQueryUtil.element$(query, 1))), query, provider, ontology -> schema());
    }

    @Test
    public void testAPatternStartsAtTypesWithDocumentsOrAtDerivedTypesButNotAtBoth() {
        Assert.assertTrue(canStartAt("Place", "Flight"));
        Assert.assertTrue(canStartAt("Place", "Airport"));
        Assert.assertFalse("one search would leave the airports out", canStartAt("Place", "Airport", "Flight"));
        Assert.assertTrue("no listed types: as before", canStartAt());
    }
}
