package com.yangdb.fuse.executor.cursor.discrete;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.provision.CursorRuntimeProvision;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.results.SubgraphQueryResult;
import com.yangdb.fuse.model.transport.cursor.CreatePathsCursorRequest;
import com.yangdb.fuse.model.transport.cursor.CreateSubgraphCursorRequest;
import com.yangdb.fuse.model.transport.cursor.SubgraphRank;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.*;
import static org.junit.Assert.*;

/**
 * F27: the subgraph cursor turns the rows of a paths cursor into the distinct nodes and edges they hold, each with
 * the hop it was reached at, and sends each node and edge once over the cursor's pages.
 */
public class SubgraphTraversalCursorTest {
    /** (A:Person)-[B:own]->(C:Dragon)-[D:fire]->(E:Dragon) */
    private static final Map<String, Integer> HOPS = new HashMap<String, Integer>() {{
        put("A", 0);
        put("C", 1);
        put("E", 2);
    }};

    /** hands out prepared pages of rows, as a paths cursor would */
    private static final class PagesCursor implements Cursor<TraversalCursorContext> {
        @SafeVarargs
        PagesCursor(List<Assignment<Entity, Relationship>>... pages) {
            this.pages = new ArrayDeque<>(Arrays.asList(pages));
            this.context = Mockito.mock(TraversalCursorContext.class);
            Mockito.when(context.getRuntimeProvision()).thenReturn(CursorRuntimeProvision.NoOpCursorRuntimeProvision.INSTANCE);
        }

        @Override
        public QueryResultBase getNextResults(int numResults) {
            if (breach != null) {
                throw new BudgetExceededException(breach);
            }
            return new AssignmentsQueryResult<>(pages.isEmpty() ? Collections.emptyList() : pages.poll());
        }

        PagesCursor breaching(BudgetBreach breach) {
            this.breach = breach;
            return this;
        }

        private BudgetBreach breach;

        @Override
        public TraversalCursorContext getContext() {
            return context;
        }

        @Override
        public int getActiveScrolls() {
            return 0;
        }

        @Override
        public boolean clearScrolls() {
            return true;
        }

        private final Deque<List<Assignment<Entity, Relationship>>> pages;
        private final TraversalCursorContext context;
    }

    private static Entity entity(String tag, String type, String id, Property... properties) {
        return Entity.Builder.instance().withETag(tag).withEType(type).withEID(id)
                .withProperties(Arrays.asList(properties)).build();
    }

    private static Relationship relationship(String tag, String type, String id, String tag1, String id1, String tag2,
                                             String id2, Property... properties) {
        return Relationship.Builder.instance().withRTag(tag).withRType(type).withRID(id)
                .withETag1(tag1).withEID1(id1).withETag2(tag2).withEID2(id2)
                .withProperties(Arrays.asList(properties)).build();
    }

    private static Assignment<Entity, Relationship> row(Entity person, Relationship own, Entity dragon) {
        return Assignment.Builder.instance().withEntity(person).withRelationship(own).withEntity(dragon).build();
    }

    private static Entity brandon() {
        return entity("A", "Person", "p1", new Property("name", "raw", "Brandon"));
    }

    private static Entity dragon(String id) {
        return entity("C", "Dragon", id, new Property("name", "raw", "D" + id));
    }

    private static Relationship own(String id, String dragon) {
        return relationship("B", "own", id, "A", "p1", "C", dragon, new Property("since", "raw", "2010"));
    }

    private static List<String> ids(List<? extends SubgraphQueryResult.End> nodes) {
        return nodes.stream().map(n -> n.getType() + ":" + n.getId()).collect(Collectors.toList());
    }

    @Test
    public void testHopsCountRelationshipsFromThePatternsFirstNode() {
        AsgQuery query = start("q", "Dragons")
                .next(typed(1, "Person", "A"))
                .next(rel(2, "own", Rel.Direction.R))
                .next(typed(3, "Dragon", "C"))
                .next(rel(4, "fire", Rel.Direction.R))
                .next(typed(5, "Dragon", "E"))
                .build();
        assertEquals(HOPS, SubgraphTraversalCursor.hops(query));
    }

    @Test
    public void testHopsOfQuantBranchesStartFromTheirCommonNode() {
        AsgQuery query = start("q", "Dragons")
                .next(typed(1, "Person", "A"))
                .next(quant1(2, QuantType.all))
                .in(rel(3, "own", Rel.Direction.R).next(typed(4, "Dragon", "B")),
                        rel(5, "know", Rel.Direction.R).next(typed(6, "Person", "C")
                                .next(rel(7, "own", Rel.Direction.R).next(typed(8, "Dragon", "D")))))
                .build();
        Map<String, Integer> hops = SubgraphTraversalCursor.hops(query);
        assertEquals(Integer.valueOf(0), hops.get("A"));
        assertEquals(Integer.valueOf(1), hops.get("B"));
        assertEquals(Integer.valueOf(1), hops.get("C"));
        assertEquals(Integer.valueOf(2), hops.get("D"));
    }

    @Test
    public void testRowsBecomeDistinctNodesAndEdgesWithEndsAndHops() {
        SubgraphTraversalCursor cursor = new SubgraphTraversalCursor(new PagesCursor(Arrays.asList(
                row(brandon(), own("o1", "d1"), dragon("d1")),
                row(brandon(), own("o2", "d2"), dragon("d2")))), HOPS);
        SubgraphQueryResult page = cursor.getNextResults(10);

        assertEquals(2, page.getRows());
        assertEquals(2, page.getSize());
        assertEquals(Arrays.asList("Person:p1", "Dragon:d1", "Dragon:d2"), ids(page.getNodes()));
        SubgraphQueryResult.Node person = page.getNodes().get(0);
        assertEquals(Integer.valueOf(0), person.getHop());
        assertEquals(Collections.singleton("A"), person.getTags());
        assertEquals("Brandon", person.getProperties().get("name"));
        assertEquals(Integer.valueOf(1), page.getNodes().get(1).getHop());

        assertEquals(2, page.getEdges().size());
        SubgraphQueryResult.Edge edge = page.getEdges().get(0);
        assertEquals("o1", edge.getId());
        assertEquals("own", edge.getType());
        assertEquals("B", edge.getTag());
        assertEquals(Integer.valueOf(1), edge.getHop());
        assertEquals("p1", edge.getSource().getId());
        assertEquals("Person", edge.getSource().getType());
        assertEquals("d1", edge.getTarget().getId());
        assertEquals("Dragon", edge.getTarget().getType());
        assertEquals("2010", edge.getProperties().get("since"));
    }

    @Test
    public void testLaterPagesSendOnlyNodesAndEdgesNotSentBefore() {
        SubgraphTraversalCursor cursor = new SubgraphTraversalCursor(new PagesCursor(
                Collections.singletonList(row(brandon(), own("o1", "d1"), dragon("d1"))),
                Arrays.asList(row(brandon(), own("o1", "d1"), dragon("d1")), row(brandon(), own("o3", "d3"), dragon("d3")))),
                HOPS);
        cursor.getNextResults(1);
        SubgraphQueryResult second = cursor.getNextResults(2);
        assertEquals(2, second.getRows());
        assertEquals(Collections.singletonList("Dragon:d3"), ids(second.getNodes()));
        assertEquals(Collections.singletonList("o3"), second.getEdges().stream().map(SubgraphQueryResult.Edge::getId)
                .collect(Collectors.toList()));
        SubgraphQueryResult last = cursor.getNextResults(2);
        assertEquals(0, last.getRows());
        assertTrue(last.getNodes().isEmpty() && last.getEdges().isEmpty());
    }

    @Test
    public void testSameIdOfTwoTypesIsTwoNodes() {
        Entity person = entity("A", "Person", "0");
        Entity dragon = entity("C", "Dragon", "0");
        SubgraphTraversalCursor cursor = new SubgraphTraversalCursor(new PagesCursor(Collections.singletonList(
                row(person, relationship("B", "own", "o0", "A", "0", "C", "0"), dragon))), HOPS);
        assertEquals(Arrays.asList("Person:0", "Dragon:0"), ids(cursor.getNextResults(1).getNodes()));
    }

    @Test
    public void testJsonShapeIsTheDocumentedOne() throws Exception {
        SubgraphTraversalCursor cursor = new SubgraphTraversalCursor(new PagesCursor(Collections.singletonList(
                row(brandon(), own("o1", "d1"), dragon("d1")))), HOPS);
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(cursor.getNextResults(1));
        JsonNode tree = mapper.readTree(json);
        assertEquals("subgraph", tree.get("resultType").asText());
        assertEquals(1, tree.get("rows").asInt());
        assertFalse(json, tree.has("size"));
        assertEquals(mapper.readTree("{\"id\":\"p1\",\"type\":\"Person\",\"hop\":0,\"tags\":[\"A\"],"
                + "\"properties\":{\"name\":\"Brandon\"}}"), tree.get("nodes").get(0));
        assertEquals(mapper.readTree("{\"id\":\"o1\",\"type\":\"own\",\"hop\":1,\"tag\":\"B\","
                + "\"source\":{\"id\":\"p1\",\"type\":\"Person\"},\"target\":{\"id\":\"d1\",\"type\":\"Dragon\"},"
                + "\"properties\":{\"since\":\"2010\"}}"), tree.get("edges").get(0));
        // as the data of a page (an Object), where the base class's type id is not written, it still says its type
        com.yangdb.fuse.model.resourceInfo.PageResourceInfo info =
                new com.yangdb.fuse.model.resourceInfo.PageResourceInfo("u", "1", 1, 1, 0, true);
        info.setData(cursor.getNextResults(1));
        assertEquals("subgraph", mapper.readTree(mapper.writeValueAsString(info)).get("data").get("resultType").asText());
        // and it reads back as a result
        SubgraphQueryResult back = (SubgraphQueryResult) mapper.readValue(json, QueryResultBase.class);
        assertEquals("o1", back.getEdges().get(0).getId());
    }

    // F25: ranked neighbourhoods -------------------------------------------------------------------------------------

    private static Entity person(String id) {
        return entity("A", "Person", id);
    }

    private static Entity dragonAt(String tag, String id) {
        return entity(tag, "Dragon", id);
    }

    private static Relationship link(String tag, String id, String tag1, String id1, String tag2, String id2, Object strength) {
        return strength == null ? relationship(tag, "link", id, tag1, id1, tag2, id2)
                : relationship(tag, "link", id, tag1, id1, tag2, id2, new Property("strength", "raw", strength));
    }

    /** a row (A)-[B]->(C)-[D]->(E) */
    private static Assignment<Entity, Relationship> row2(String p, Relationship b, String d, Relationship f, String t) {
        return Assignment.Builder.instance().withEntity(person(p)).withRelationship(b).withEntity(dragonAt("C", d))
                .withRelationship(f).withEntity(dragonAt("E", t)).build();
    }

    /**
     * the worked example of ranked-neighbourhoods.md: p1 -2-> d1 -1-> t1, p2 -1-> d1, p1 -1-> d2 -4-> t1;
     * decay 0.5, weights from strength
     */
    private static List<Assignment<Entity, Relationship>> example() {
        Relationship p1d1 = link("B", "b1", "A", "p1", "C", "d1", 2);
        Relationship p2d1 = link("B", "b2", "A", "p2", "C", "d1", 1);
        Relationship p1d2 = link("B", "b3", "A", "p1", "C", "d2", 1);
        Relationship d1t1 = link("D", "f1", "C", "d1", "E", "t1", 1);
        Relationship d2t1 = link("D", "f2", "C", "d2", "E", "t1", 4);
        return Arrays.asList(row2("p1", p1d1, "d1", d1t1, "t1"), row2("p2", p2d1, "d1", d1t1, "t1"),
                row2("p1", p1d2, "d2", d2t1, "t1"));
    }

    private static Map<String, Double> scores(SubgraphQueryResult page) {
        Map<String, Double> scores = new java.util.LinkedHashMap<>();
        page.getNodes().forEach(n -> scores.put(n.getType() + ":" + n.getId(), n.getScore()));
        return scores;
    }

    private static final double EPSILON = 1e-9;

    @Test
    public void testRankScoresTheDocumentedExampleWithDecayWeightsPathsAndTwoStartNodes() {
        SubgraphQueryResult page = new SubgraphTraversalCursor(new PagesCursor(example()), HOPS,
                new SubgraphRank(0.5, "strength", null)).getNextResults(10);
        Map<String, Double> scores = scores(page);
        assertEquals(1.0, scores.get("Person:p1"), EPSILON);
        assertEquals(1.0, scores.get("Person:p2"), EPSILON);
        // two start nodes: 0.5*2*1 + 0.5*1*1
        assertEquals(1.5, scores.get("Dragon:d1"), EPSILON);
        assertEquals(0.5, scores.get("Dragon:d2"), EPSILON);
        // two paths: 0.5*1*1.5 + 0.5*4*0.5
        assertEquals(1.75, scores.get("Dragon:t1"), EPSILON);
        // best first, ties (p1, p2) by hop, type, id
        assertEquals(Arrays.asList("Dragon:t1", "Dragon:d1", "Person:p1", "Person:p2", "Dragon:d2"), ids(page.getNodes()));
        assertEquals(5, page.getEdges().size());
    }

    @Test
    public void testRankDecayMultipliesEachHop() {
        SubgraphQueryResult page = new SubgraphTraversalCursor(new PagesCursor(Collections.singletonList(
                row2("p1", link("B", "b1", "A", "p1", "C", "d1", null), "d1", link("D", "f1", "C", "d1", "E", "t1", null), "t1"))),
                HOPS, new SubgraphRank(0.25, null, null)).getNextResults(10);
        Map<String, Double> scores = scores(page);
        assertEquals(1.0, scores.get("Person:p1"), EPSILON);
        assertEquals(0.25, scores.get("Dragon:d1"), EPSILON);
        assertEquals(0.0625, scores.get("Dragon:t1"), EPSILON);
    }

    @Test
    public void testRankDefaultsToDecayHalfAndWeightOne() {
        SubgraphQueryResult page = new SubgraphTraversalCursor(new PagesCursor(example()), HOPS, new SubgraphRank())
                .getNextResults(10);
        Map<String, Double> scores = scores(page);
        assertEquals(1.0, scores.get("Dragon:d1"), EPSILON);
        assertEquals(0.5, scores.get("Dragon:d2"), EPSILON);
        assertEquals(0.75, scores.get("Dragon:t1"), EPSILON);
    }

    @Test
    public void testRankCountsTwoEdgesBetweenTheSamePairAsTwoPathsAndARepeatedEdgeOnce() {
        Relationship own = link("B", "b1", "A", "p1", "C", "d1", null);
        SubgraphQueryResult page = new SubgraphTraversalCursor(new PagesCursor(Arrays.asList(
                row2("p1", own, "d1", link("D", "f1", "C", "d1", "E", "t1", null), "t1"),
                row2("p1", own, "d1", link("D", "f2", "C", "d1", "E", "t1", null), "t1"),
                row2("p1", own, "d1", link("D", "f2", "C", "d1", "E", "t1", null), "t1"))),
                HOPS, new SubgraphRank(0.5, null, null)).getNextResults(10);
        assertEquals(0.5, scores(page).get("Dragon:d1"), EPSILON);
        assertEquals(0.5, scores(page).get("Dragon:t1"), EPSILON);
    }

    @Test
    public void testRankEdgeBetweenNodesAtTheSameHopCarriesNothing() {
        // d1 is matched as C (hop 1) and as E (hop 2): it keeps hop 1, so the edge d2 -> d1 passes nothing to it
        SubgraphQueryResult page = new SubgraphTraversalCursor(new PagesCursor(Arrays.asList(
                row2("p1", link("B", "b1", "A", "p1", "C", "d1", null), "d1", link("D", "f1", "C", "d1", "E", "t9", null), "t9"),
                row2("p1", link("B", "b2", "A", "p1", "C", "d2", null), "d2", link("D", "f2", "C", "d2", "E", "d1", null), "d1"))),
                HOPS, new SubgraphRank(0.5, null, null)).getNextResults(10);
        Map<String, Double> scores = scores(page);
        assertEquals(0.5, scores.get("Dragon:d1"), EPSILON);
        assertEquals(0.25, scores.get("Dragon:t9"), EPSILON);
    }

    @Test
    public void testRankWeightReadsNumbersAndNumericStringsElseOneAndNegativeAsZero() {
        assertEquals(3.0, SpreadingActivation.weight(3), EPSILON);
        assertEquals(2.5, SpreadingActivation.weight(" 2.5 "), EPSILON);
        assertEquals(1.0, SpreadingActivation.weight(null), EPSILON);
        assertEquals(1.0, SpreadingActivation.weight("hot"), EPSILON);
        assertEquals(1.0, SpreadingActivation.weight(Double.NaN), EPSILON);
        assertEquals(0.0, SpreadingActivation.weight(-4L), EPSILON);
        // a zero-weight edge passes nothing
        SubgraphQueryResult page = new SubgraphTraversalCursor(new PagesCursor(Collections.singletonList(
                row2("p1", link("B", "b1", "A", "p1", "C", "d1", -1), "d1", link("D", "f1", "C", "d1", "E", "t1", "7"), "t1"))),
                HOPS, new SubgraphRank(0.5, "strength", null)).getNextResults(10);
        assertEquals(0.0, scores(page).get("Dragon:d1"), EPSILON);
        assertEquals(0.0, scores(page).get("Dragon:t1"), EPSILON);
    }

    @Test
    public void testRankTiesKeepTheNearestOrder() {
        SubgraphQueryResult page = new SubgraphTraversalCursor(new PagesCursor(Arrays.asList(
                row(brandon(), own("o2", "d2"), dragon("d2")), row(brandon(), own("o1", "d1"), dragon("d1")))),
                HOPS, new SubgraphRank(1.0, null, null)).getNextResults(10);
        // decay 1: every node scores 1; ties by hop, then type, then id
        assertEquals(Arrays.asList("Person:p1", "Dragon:d1", "Dragon:d2"), ids(page.getNodes()));
        page.getNodes().forEach(n -> assertEquals(1.0, n.getScore(), EPSILON));
    }

    @Test
    public void testRankTopKKeepsTheBestNodesAndOnlyTheEdgesBetweenThem() {
        SubgraphTraversalCursor cursor = new SubgraphTraversalCursor(new PagesCursor(example(),
                Collections.singletonList(row2("p1", link("B", "b3", "A", "p1", "C", "d2", 1), "d2",
                        link("D", "f3", "C", "d2", "E", "t3", 1), "t3"))),
                HOPS, new SubgraphRank(0.5, "strength", 3));
        SubgraphQueryResult page = cursor.getNextResults(10);
        assertEquals(Arrays.asList("Dragon:t1", "Dragon:d1", "Person:p1"), ids(page.getNodes()));
        assertEquals(Arrays.asList("b1", "f1"), page.getEdges().stream().map(SubgraphQueryResult.Edge::getId)
                .sorted().collect(Collectors.toList()));
        // a node left out is not sent later, nor an edge to it
        SubgraphQueryResult next = cursor.getNextResults(10);
        assertEquals(Collections.singletonList("Dragon:t3"), ids(next.getNodes()));
        assertTrue(next.getEdges().isEmpty());
    }

    @Test
    public void testRankScoresCountWhatEarlierPagesRead() {
        SubgraphTraversalCursor cursor = new SubgraphTraversalCursor(new PagesCursor(
                Collections.singletonList(example().get(0)), example().subList(1, 3)),
                HOPS, new SubgraphRank(0.5, "strength", null));
        SubgraphQueryResult first = cursor.getNextResults(1);
        assertEquals(1.0, scores(first).get("Dragon:d1"), EPSILON);
        SubgraphQueryResult second = cursor.getNextResults(2);
        assertEquals(Arrays.asList("Person:p2", "Dragon:d2"), ids(second.getNodes()));
        assertEquals(0.5, scores(second).get("Dragon:d2"), EPSILON);
    }

    @Test
    public void testWithoutRankTheOutputIsUnchanged() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String plain = mapper.writeValueAsString(new SubgraphTraversalCursor(new PagesCursor(example()), HOPS).getNextResults(10));
        String unranked = mapper.writeValueAsString(new SubgraphTraversalCursor(new PagesCursor(example()), HOPS, null)
                .getNextResults(10));
        assertEquals(plain, unranked);
        assertFalse(plain, plain.contains("score"));
        SubgraphQueryResult page = (SubgraphQueryResult) mapper.readValue(plain, QueryResultBase.class);
        assertEquals(Arrays.asList("Person:p1", "Person:p2", "Dragon:d1", "Dragon:d2", "Dragon:t1"), ids(page.getNodes()));
        // and the factory asks for no rank when the request has none, or is another cursor type
        assertNull(SubgraphTraversalCursor.Factory.rank(new CreateSubgraphCursorRequest()));
        assertNull(SubgraphTraversalCursor.Factory.rank(new CreatePathsCursorRequest()));
    }

    @Test
    public void testRankedNodeJsonHasItsScoreAfterTheHop() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode first = mapper.readTree(mapper.writeValueAsString(new SubgraphTraversalCursor(new PagesCursor(
                Collections.singletonList(row(brandon(), own("o1", "d1"), dragon("d1")))), HOPS, new SubgraphRank())
                .getNextResults(1))).get("nodes").get(0);
        assertEquals(mapper.readTree("{\"id\":\"p1\",\"type\":\"Person\",\"hop\":0,\"score\":1.0,\"tags\":[\"A\"],"
                + "\"properties\":{\"name\":\"Brandon\"}}"), first);
    }

    @Test
    public void testRankedCursorStillFailsOnABudgetBreach() {
        SubgraphTraversalCursor cursor = new SubgraphTraversalCursor(
                new PagesCursor(example()).breaching(new BudgetBreach("maxNodes", 3, "C")), HOPS, new SubgraphRank());
        try {
            cursor.getNextResults(10);
            fail("expected the budget breach to reach the caller");
        } catch (BudgetExceededException e) {
            assertEquals("maxNodes", e.getBreach().getBudget());
        }
    }

    @Test
    public void testFactoryRefusesABadRankAndReadsAGoodOne() {
        SubgraphRank good = new SubgraphRank(0.3, "strength", 5);
        assertSame(good, SubgraphTraversalCursor.Factory.rank(new CreateSubgraphCursorRequest().withRank(good)));
        try {
            SubgraphTraversalCursor.Factory.rank(new CreateSubgraphCursorRequest().withRank(new SubgraphRank(1.5, null, null)));
            fail("expected a decay above 1 to be refused");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("rank.decay"));
        }
    }
}
