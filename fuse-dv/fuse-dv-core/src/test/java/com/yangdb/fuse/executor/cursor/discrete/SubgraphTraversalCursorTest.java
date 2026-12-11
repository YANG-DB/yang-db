package com.yangdb.fuse.executor.cursor.discrete;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.cursor.Cursor;
import com.yangdb.fuse.dispatcher.provision.CursorRuntimeProvision;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.QueryResultBase;
import com.yangdb.fuse.model.results.Relationship;
import com.yangdb.fuse.model.results.SubgraphQueryResult;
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
            return new AssignmentsQueryResult<>(pages.isEmpty() ? Collections.emptyList() : pages.poll());
        }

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
}
