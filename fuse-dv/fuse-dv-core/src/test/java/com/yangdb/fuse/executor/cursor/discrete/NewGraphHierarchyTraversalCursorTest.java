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

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.mockito.Mockito.when;

/** a graph hierarchy cursor's page is one row, the graph of the ids it counted: a repeated page size reaches the end (Q96, Q96b) */
public class NewGraphHierarchyTraversalCursorTest {

    private static Vertex horse(int i) {
        Vertex horse = Mockito.mock(Vertex.class);
        when(horse.id()).thenReturn("h" + i);
        when(horse.label()).thenReturn("Horse");
        Mockito.doAnswer(call -> Collections.emptyIterator()).when(horse).properties();
        return horse;
    }

    /** a match of {@code (h:Horse)..(k:Horse)} */
    private static Path horses(int h, int k) {
        return ImmutablePath.make().extend(horse(h), Collections.singleton("h")).extend(horse(k), Collections.singleton("k"));
    }

    /** a cursor over {@code horses} matches of {@code (h:Horse)} that counts the h's */
    public static NewGraphHierarchyTraversalCursor cursor(int horses) {
        return cursor(Collections.singletonList("h"), IntStream.range(0, horses).mapToObj(i ->
                (Path) ImmutablePath.make().extend(horse(i), Collections.singleton("h"))).collect(Collectors.toList()));
    }

    private static NewGraphHierarchyTraversalCursor cursor(List<String> countTags, List<Path> matches) {
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        when(context.getOntology()).thenReturn(Ontology.OntologyBuilder.anOntology()
                .withProperties(Collections.singleton(new Property("type", "type", "string"))).build());
        when(context.getCursorRequest()).thenReturn(new CreateGraphHierarchyCursorRequest(countTags));
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Horse", "h")).build();
        when(context.getQueryResource().getAsgQuery()).thenReturn(query);
        when(context.getQueryResource().getQueryMetadata()).thenReturn(new QueryMetadata(null, "q", "q", false, 0L, 0L));
        AsgEBase<EEntityBase> horse = new AsgEBase<>(new ETyped(1, "h", "Horse", 0));
        when(context.getQueryResource().getExecutionPlan().getPlan()).thenReturn(new Plan(new EntityOp(horse)));
        Iterator<Path> paths = matches.iterator();
        // as TraversalCursorContext.next(): one path, or none at the end
        when(context.next()).thenAnswer(call -> paths.hasNext() ? Collections.singletonList(paths.next()) : Collections.emptyList());
        return new NewGraphHierarchyTraversalCursor(context, countTags);
    }

    @SuppressWarnings("unchecked")
    private static int entities(NewGraphHierarchyTraversalCursor cursor, int size) {
        AssignmentsQueryResult<Entity, Relationship> page = (AssignmentsQueryResult<Entity, Relationship>) cursor.getNextResults(size);
        Assert.assertEquals("one row a page", 1, page.getSize());
        return page.getAssignments().get(0).getEntities().size();
    }

    private static void assertNoRow(NewGraphHierarchyTraversalCursor cursor, int size) {
        Assert.assertEquals("no row after the last match", 0, cursor.getNextResults(size).getSize());
        Assert.assertTrue(cursor.isExhausted(size, 0));
    }

    @Test
    public void testARepeatedPageSizeReachesTheEnd() {
        NewGraphHierarchyTraversalCursor cursor = cursor(5);
        Assert.assertEquals(2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals(2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals(1, entities(cursor, 2));
        Assert.assertTrue(cursor.isExhausted(2, 1));
        assertNoRow(cursor, 2);
    }

    @Test
    public void testAFullLastPageIsFollowedByAPageWithoutRows() {
        NewGraphHierarchyTraversalCursor cursor = cursor(4);
        Assert.assertEquals(2, entities(cursor, 2));
        Assert.assertEquals(2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        assertNoRow(cursor, 2);
    }

    /** how a client had to read before Q96b: it still gets every match, in fewer pages */
    @Test
    public void testAGrowingPageSizeReadsEveryMatch() {
        NewGraphHierarchyTraversalCursor cursor = cursor(7);
        Assert.assertEquals(2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals(4, entities(cursor, 4));
        Assert.assertFalse(cursor.isExhausted(4, 1));
        Assert.assertEquals(1, entities(cursor, 6));
        Assert.assertTrue(cursor.isExhausted(6, 1));
    }

    @Test
    public void testTheFirstPageOfAQueryWithoutMatchesIsAnEmptyGraph() {
        NewGraphHierarchyTraversalCursor cursor = cursor(0);
        Assert.assertEquals(0, entities(cursor, 2));
        Assert.assertTrue(cursor.isExhausted(2, 1));
        assertNoRow(cursor, 2);
    }

    /** an id matched by two counted tags counts once, and not again on a later page, which still returns it */
    @Test
    public void testAPageCountsOnlyIdsNoEarlierPageCounted() {
        NewGraphHierarchyTraversalCursor cursor = cursor(Arrays.asList("h", "k"),
                Arrays.asList(horses(0, 1), horses(1, 0), horses(1, 2), horses(2, 3), horses(3, 4)));
        Assert.assertEquals("h0, h1", 2, entities(cursor, 2));
        Assert.assertEquals("h2 and h3 are new, h0 and h1 are not", 4, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals("h4 is new, h3 is not", 2, entities(cursor, 2));
        Assert.assertTrue(cursor.isExhausted(2, 1));
    }

    @Test
    public void testALastPageWithoutNewIdsStillReturnsItsMatches() {
        NewGraphHierarchyTraversalCursor cursor = cursor(Arrays.asList("h", "k"), Arrays.asList(horses(0, 1), horses(1, 0)));
        Assert.assertEquals(2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals("h1 and h0 again, in a new match", 2, entities(cursor, 2));
        Assert.assertTrue(cursor.isExhausted(2, 1));
        assertNoRow(cursor, 2);
    }

    /** a query's row cap can lower the size a page is read with: the end is told from the size asked for */
    @Test
    public void testAPageReadWithALowerSizeThanAskedIsTheLast() {
        NewGraphHierarchyTraversalCursor cursor = cursor(5);
        Assert.assertEquals(1, entities(cursor, 1));
        Assert.assertTrue(cursor.isExhausted(10, 1));
    }
}
