package com.yangdb.fuse.core.driver;

import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityFilterOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityJoinOp;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationFilterOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.RelPropGroup;
import com.yangdb.fuse.unipop.schemaProviders.GraphEdgeSchema;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.indexPartitions.StaticIndexPartitions;
import org.apache.tinkerpop.gremlin.structure.Direction;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

/** Q132: an Airport has no documents. Flights go to it, and weather reports are of it */
public class StandardCursorDriverPointInTimeIndicesTest {
    private final GraphElementSchemaProvider schema = new GraphElementSchemaProvider.Impl(
            Arrays.asList(new GraphVertexSchema.Impl("Flight", new StaticIndexPartitions("flights")),
                    new GraphVertexSchema.Impl("Weather", new StaticIndexPartitions("weather"))),
            Arrays.asList(relationship("To", "Flight", "flights"), relationship("Of", "Weather", "weather")));

    private static GraphEdgeSchema relationship(String label, String source, String index) {
        return new GraphEdgeSchema.Impl(label, Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("_id"), Optional.of(source))),
                Optional.of(new GraphEdgeSchema.End.Impl(Collections.singletonList("airport"), Optional.of("Airport"))),
                Direction.OUT, Optional.empty(), new StaticIndexPartitions(index));
    }

    private static EntityOp entity(String type) {
        return new EntityOp(new AsgEBase<>(new ETyped(1, "e", type, 0)));
    }

    private static EntityFilterOp filter() {
        return new EntityFilterOp(new AsgEBase<>(new EPropGroup()));
    }

    private static RelationOp to(Rel.Direction direction) {
        return new RelationOp(new AsgEBase<>(new Rel(2, "To", direction, "r", 3)));
    }

    private String indices(Plan plan) {
        return new TreeSet<>(StandardCursorDriver.pointInTimeIndices(plan, schema)).toString();
    }

    @Test
    public void testASearchOfADerivedEntityReadsEveryRelationshipItIsDerivedFrom() {
        Plan alone = new Plan(entity("Airport"), filter());
        assertEquals("[flights, weather]", indices(alone));
        assertEquals("the entity has no index of its own", Collections.emptySet(), StandardCursorDriver.planIndices(alone, schema));
        assertEquals("[flights, weather]", indices(new Plan(entity("Airport"), filter(), to(Rel.Direction.L), entity("Flight"))));
    }

    @Test
    public void testADerivedEndOfARelationshipAddsNoIndex() {
        assertEquals("[flights]", indices(new Plan(entity("Flight"), filter(), to(Rel.Direction.R), entity("Airport"), filter())));
        assertEquals("[flights]", indices(new Plan(entity("Flight"), to(Rel.Direction.R),
                new RelationFilterOp(new AsgEBase<>(new RelPropGroup())), entity("Airport"))));
    }

    @Test
    public void testABranchOfAJoinThatStartsAtADerivedEntityIsASearch() {
        assertEquals("[flights, weather]", indices(new Plan(new EntityJoinOp(
                new Plan(entity("Flight"), to(Rel.Direction.R), entity("Airport")), new Plan(entity("Airport"))))));
    }

    @Test
    public void testAnEntityWithDocumentsOrWithoutATypeReadsItsOwnIndices() {
        assertEquals("[weather]", indices(new Plan(entity("Weather"))));
        assertEquals("[flights, weather]", indices(new Plan(new EntityOp(new AsgEBase<>(new EUntyped(1, "e", 0, 0))))));
    }
}
