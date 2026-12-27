package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.Iterator;
import java.util.stream.IntStream;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.mockito.Mockito.when;

/** a graph hierarchy cursor's page is one row, the graph of the ids it counted: pages go on until no match is left (Q96) */
public class NewGraphHierarchyTraversalCursorTest {

    private static Path horse(int i) {
        Vertex horse = Mockito.mock(Vertex.class);
        when(horse.id()).thenReturn("h" + i);
        when(horse.label()).thenReturn("Horse");
        Mockito.doAnswer(call -> Collections.emptyIterator()).when(horse).properties();
        return ImmutablePath.make().extend(horse, Collections.singleton("h"));
    }

    /** a cursor over {@code horses} matches of {@code (h:Horse)} that counts the h's */
    private static NewGraphHierarchyTraversalCursor cursor(int horses) {
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        when(context.getOntology()).thenReturn(Ontology.OntologyBuilder.anOntology()
                .withProperties(Collections.singleton(new Property("type", "type", "string"))).build());
        when(context.getCursorRequest()).thenReturn(new CreateGraphHierarchyCursorRequest(Collections.singletonList("h")));
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Horse", "h")).build();
        when(context.getQueryResource().getAsgQuery()).thenReturn(query);
        when(context.getQueryResource().getQueryMetadata()).thenReturn(new QueryMetadata(null, "q", "q", false, 0L, 0L));
        AsgEBase<EEntityBase> horse = new AsgEBase<>(new ETyped(1, "h", "Horse", 0));
        when(context.getQueryResource().getExecutionPlan().getPlan()).thenReturn(new Plan(new EntityOp(horse)));
        Iterator<Path> paths = IntStream.range(0, horses).mapToObj(NewGraphHierarchyTraversalCursorTest::horse).iterator();
        // as TraversalCursorContext.next(): one path, or none at the end
        when(context.next()).thenAnswer(call -> paths.hasNext() ? Collections.singletonList(paths.next()) : Collections.emptyList());
        return new NewGraphHierarchyTraversalCursor(context, Collections.singletonList("h"));
    }

    @SuppressWarnings("unchecked")
    private static int entities(NewGraphHierarchyTraversalCursor cursor, int size) {
        AssignmentsQueryResult<Entity, Relationship> page = (AssignmentsQueryResult<Entity, Relationship>) cursor.getNextResults(size);
        Assert.assertEquals("one row a page", 1, page.getSize());
        return page.getAssignments().get(0).getEntities().size();
    }

    /** a page's size counts the ids of the pages before it too, so a client asks for more each time */
    @Test
    public void testHierarchyIsAtItsEndOnlyWhenNoMatchIsLeft() {
        NewGraphHierarchyTraversalCursor cursor = cursor(5);
        Assert.assertEquals(2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals(2, entities(cursor, 4));
        Assert.assertFalse(cursor.isExhausted(4, 1));
        Assert.assertEquals(1, entities(cursor, 6));
        Assert.assertTrue(cursor.isExhausted(6, 1));
    }
}
