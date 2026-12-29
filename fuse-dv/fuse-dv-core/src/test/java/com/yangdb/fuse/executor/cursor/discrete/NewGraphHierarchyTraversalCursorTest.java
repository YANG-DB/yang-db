package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.executor.cursor.DistinctMatches;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.executor.utils.ConversionUtil;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.budget.BudgetScope;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.execution.plan.relation.RelationOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.ontology.Property;
import com.yangdb.fuse.model.query.QueryMetadata;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.transport.cursor.CreateCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateGraphHierarchyCursorRequest;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteEdge;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.mockito.Mockito.when;

/**
 * a graph hierarchy cursor's page is one row, the graph of the elements it counted: a repeated page size reaches the end
 * (Q96, Q96b). An element is its type and id: a Person 0 and a Dragon 0 are two (Q36, Q105)
 */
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
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Horse", "h")).build();
        return cursor(CreateCursorRequest.Include.all, countTags, query, new Plan(entityOp(1, "h", "Horse")), matches);
    }

    /** a cursor over matches of {@code (p:Person)-[o:Own]->(d:Dragon)} that counts p and d and returns the {@code returned} tags, or all */
    private static NewGraphHierarchyTraversalCursor ownCursor(CreateCursorRequest.Include include, List<String> returned, Path... matches) {
        return ownCursor(Rel.Direction.R, include, returned, matches);
    }

    private static NewGraphHierarchyTraversalCursor ownCursor(Rel.Direction direction, CreateCursorRequest.Include include,
                                                              List<String> returned, Path... matches) {
        Map<String, List<String>> returnSpec = new LinkedHashMap<>();
        returned.forEach(tag -> returnSpec.put(tag, Collections.emptyList()));
        AsgQuery query = AsgQuery.Builder.start("q", "Dragons").next(typed(1, "Person", "p")).build();
        query.setReturnSpec(returnSpec);
        Rel own = new Rel(2, "Own", direction, null, 3);
        own.seteTag("o");
        Plan plan = new Plan(entityOp(1, "p", "Person"), new RelationOp(new AsgEBase<>(own)), entityOp(3, "d", "Dragon"));
        return cursor(include, Arrays.asList("p", "d"), query, plan, Arrays.asList(matches));
    }

    private static NewGraphHierarchyTraversalCursor ownCursor(Path... matches) {
        return ownCursor(CreateCursorRequest.Include.all, Collections.emptyList(), matches);
    }

    private static EntityOp entityOp(int eNum, String tag, String type) {
        return new EntityOp(new AsgEBase<EEntityBase>(new ETyped(eNum, tag, type, 0)));
    }

    private static Vertex vertex(String type, String id) {
        return new DiscreteVertex(id, type, null, Collections.singletonMap("name", type + " " + id));
    }

    /** a match of {@code (p)-[o]->(d)}: the relationship {@code type:id} from p to {@code end}, which was read as d */
    private static Path own(Vertex p, String type, String id, Vertex end, Vertex d) {
        return ImmutablePath.make().extend(p, Collections.singleton("p"))
                .extend(new DiscreteEdge(id, type, p, end, end, null, Collections.emptyMap()), Collections.singleton("p-->d"))
                .extend(d, Collections.singleton("d"));
    }

    private static Path own(Vertex p, String id, Vertex d) {
        return own(p, "Own", id, d, d);
    }

    private static NewGraphHierarchyTraversalCursor cursor(CreateCursorRequest.Include include, List<String> countTags,
                                                           AsgQuery query, Plan plan, List<Path> matches) {
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        when(context.getOntology()).thenReturn(Ontology.OntologyBuilder.anOntology()
                .withProperties(new HashSet<>(Arrays.asList(new Property("type", "type", "string"), new Property("name", "name", "string")))).build());
        when(context.getCursorRequest()).thenReturn(new CreateGraphHierarchyCursorRequest(include, countTags, null));
        when(context.getQueryResource().getAsgQuery()).thenReturn(query);
        when(context.getQueryResource().getQueryMetadata()).thenReturn(new QueryMetadata(null, "q", "q", false, 0L, 0L));
        when(context.getQueryResource().getExecutionPlan().getPlan()).thenReturn(plan);
        AtomicReference<Iterator<Path>> paths = new AtomicReference<>();
        // as TraversalCursorContext.next(): one path, or none at the end, counted by the budget of the first page call as a controller does
        when(context.next()).thenAnswer(call -> {
            if (paths.get() == null) {
                BudgetScope scope = BudgetScope.current();
                paths.set(scope == null ? matches.iterator() : scope.nodes("h", matches.iterator()));
            }
            return paths.get().hasNext() ? Collections.singletonList(paths.get().next()) : Collections.emptyList();
        });
        return new NewGraphHierarchyTraversalCursor(context, countTags);
    }

    @SuppressWarnings("unchecked")
    private static Assignment<Entity, Relationship> graph(NewGraphHierarchyTraversalCursor cursor, int size) {
        return ((AssignmentsQueryResult<Entity, Relationship>) cursor.getNextResults(size)).getAssignments().get(0);
    }

    /** the graph's entities as {@code type:id tags names}, sorted */
    private static List<String> described(Assignment<Entity, Relationship> graph) {
        return graph.getEntities().stream().map(e -> e.geteType() + ":" + e.geteID() + " " + e.geteTag().stream().sorted().collect(Collectors.toList())
                + " " + e.getProperties().stream().map(p -> p.getValue()).collect(Collectors.toList())).sorted().collect(Collectors.toList());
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

    /** Q106: no budget bounds the ids of a plain scan over its pages, so none are kept: past the matches remembered, a repeat counts again */
    @Test
    public void testAPlainScanKeepsNoIdsOfItsPages() {
        System.setProperty(DistinctMatches.MAX_TRACKED_PROPERTY, "0");
        try {
            NewGraphHierarchyTraversalCursor cursor = cursor(Collections.singletonList("h"), IntStream.of(0, 0, 1).mapToObj(i ->
                    (Path) ImmutablePath.make().extend(horse(i), Collections.singleton("h"))).collect(Collectors.toList()));
            BudgetScope plainScan = new BudgetScope(new TraversalBudget(), true);
            Assert.assertEquals("h0 twice", 1, (int) plainScan.run(() -> entities(cursor, 2)));
            Assert.assertFalse(cursor.isExhausted(2, 1));
            Assert.assertEquals("h1", 1, (int) plainScan.run(() -> entities(cursor, 2)));
            Assert.assertTrue(cursor.isExhausted(2, 1));
        } finally {
            System.clearProperty(DistinctMatches.MAX_TRACKED_PROPERTY);
        }
    }

    /** a query's row cap can lower the size a page is read with: the end is told from the size asked for */
    @Test
    public void testAPageReadWithALowerSizeThanAskedIsTheLast() {
        NewGraphHierarchyTraversalCursor cursor = cursor(5);
        Assert.assertEquals(1, entities(cursor, 1));
        Assert.assertTrue(cursor.isExhausted(10, 1));
    }

    @Test
    public void testEntitiesOfTwoTypesWithTheSameIdStayApart() {
        NewGraphHierarchyTraversalCursor cursor = ownCursor(own(vertex("Person", "0"), "Own:0", vertex("Dragon", "0")));
        Assert.assertEquals(Arrays.asList("Dragon:0 [d] [Dragon 0]", "Person:0 [p] [Person 0]"), described(graph(cursor, 10)));
    }

    @Test
    public void testAnIdOfTwoTypesCountsAsTwoTowardsThePageSize() {
        NewGraphHierarchyTraversalCursor cursor = ownCursor(
                own(vertex("Person", "0"), "Own:0", vertex("Dragon", "0")),
                own(vertex("Person", "1"), "Own:1", vertex("Dragon", "1")),
                own(vertex("Person", "0"), "Own:2", vertex("Dragon", "2")));
        Assert.assertEquals("Person 0 and Dragon 0 fill a page of 2", 2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals("Person 1 and Dragon 1", 2, entities(cursor, 2));
        Assert.assertFalse(cursor.isExhausted(2, 1));
        Assert.assertEquals("Dragon 2 is new, Person 0 is not", 2, entities(cursor, 2));
        Assert.assertTrue(cursor.isExhausted(2, 1));
        assertNoRow(cursor, 2);
    }

    @Test
    public void testOneEntityMatchedByTwoTagsStaysOneWithBothTags() {
        NewGraphHierarchyTraversalCursor cursor = ownCursor(own(vertex("Person", "0"), "Own:0", vertex("Person", "0")));
        Assert.assertEquals(Collections.singletonList("Person:0 [d, p] [Person 0]"), described(graph(cursor, 10)));
        Assert.assertTrue("it counts once", cursor.isExhausted(2, 1));
    }

    /** 7.11b: the end of a returned relationship is not left out because the other end has its id */
    @Test
    public void testAnUnreturnedEndWithTheIdOfAReturnedEntityIsAStub() {
        NewGraphHierarchyTraversalCursor cursor = ownCursor(CreateCursorRequest.Include.all, Arrays.asList("p", "o"),
                own(vertex("Person", "0"), "Own:0", vertex("Dragon", "0")));
        Assert.assertEquals(Arrays.asList("Dragon:0 [d] []", "Person:0 [p] [Person 0]"), described(graph(cursor, 10)));
    }

    /** {@code (p)<-[o]-(d)} and {@code (p)-[o]-(d)} over a relationship stored from d to p: the stub has the tag its entity matched */
    @Test
    public void testAStubHasTheTagItMatchedWhateverTheDirection() {
        Vertex person = vertex("Person", "0");
        Vertex dragon = vertex("Dragon", "0");
        for (Rel.Direction direction : Arrays.asList(Rel.Direction.L, Rel.Direction.RL)) {
            Path match = ImmutablePath.make().extend(person, Collections.singleton("p"))
                    .extend(new DiscreteEdge("Own:0", "Own", dragon, person, dragon, null, Collections.emptyMap()),
                            Collections.singleton("p" + ConversionUtil.convertDirectionGraphic(direction) + "d"))
                    .extend(dragon, Collections.singleton("d"));
            Assert.assertEquals(direction.toString(), Arrays.asList("Dragon:0 [d] []", "Person:0 [p] [Person 0]"), described(graph(
                    ownCursor(direction, CreateCursorRequest.Include.all, Arrays.asList("p", "o"), match), 10)));
        }
    }

    /** F51.1: a Filter entity (OldDragon) is reached as its base, so the relationship's own end has the base's type */
    @Test
    public void testAReturnedFilterEntityHasNoStubOfItsBase() {
        NewGraphHierarchyTraversalCursor cursor = ownCursor(CreateCursorRequest.Include.all, Arrays.asList("p", "o", "d"),
                own(vertex("Person", "0"), "Own", "Own:0", vertex("Dragon", "1"), vertex("OldDragon", "1")));
        Assert.assertEquals(Arrays.asList("OldDragon:1 [d] [OldDragon 1]", "Person:0 [p] [Person 0]"), described(graph(cursor, 10)));
    }

    @Test
    public void testStubsOnlyForTheEndsOfAReturnedRelationship() {
        Path match = own(vertex("Person", "0"), "Own:0", vertex("Dragon", "1"));
        Assert.assertEquals("o is not returned", Collections.singletonList("Person:0 [p] [Person 0]"),
                described(graph(ownCursor(CreateCursorRequest.Include.all, Collections.singletonList("p"), match), 10)));
        Assert.assertEquals("entities only", Collections.singletonList("Person:0 [p] [Person 0]"),
                described(graph(ownCursor(CreateCursorRequest.Include.entities, Arrays.asList("p", "o"), match), 10)));
        Assert.assertEquals("relationships only", Arrays.asList("Dragon:1 [d] []", "Person:0 [p] []"),
                described(graph(ownCursor(CreateCursorRequest.Include.relationships, Arrays.asList("p", "o"), match), 10)));
    }
}
