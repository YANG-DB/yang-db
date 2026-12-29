package com.yangdb.fuse.executor.cursor.discrete;

/*-
 * #%L
 * fuse-dv-core
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.yangdb.fuse.executor.cursor.BaseCursor;
import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.aggregation.AggLOp;
import com.yangdb.fuse.model.query.properties.CalculatedEProp;
import com.yangdb.fuse.model.query.properties.projection.CalculatedFieldProjection;
import com.yangdb.fuse.model.query.quant.QuantType;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Property;
import com.yangdb.fuse.model.results.Relationship;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.ePropGroup;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.quant1;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.rel;
import static com.yangdb.fuse.model.asgQuery.AsgQuery.Builder.typed;
import static org.mockito.Matchers.anyInt;
import static org.mockito.Mockito.when;

/**
 * Q36: the graph cursors merge elements into one graph; an element is identified by its type and id, not by its id
 * alone (the tutorial data has a Person 0 and a Dragon 0).
 */
public class GraphTraversalCursorTest {

    private static Entity entity(String type, String id, String tag, Property... properties) {
        return Entity.Builder.instance().withEID(id).withEType(type)
                .withETag(new HashSet<>(Collections.singletonList(tag)))
                .withProperties(Arrays.asList(properties)).build();
    }

    private static Relationship relationship(String type, String id, String tag) {
        return Relationship.Builder.instance().withRID(id).withRType(type).withRTag(tag)
                .withEID1("1").withEID2("2").withETag1("p").withETag2("d").build();
    }

    @SuppressWarnings("unchecked")
    private static AssignmentsQueryResult<Entity, Relationship> page(List<Entity> entities, List<Relationship> relationships) {
        return AssignmentsQueryResult.Builder.instance().withAssignment(
                Assignment.Builder.instance().withEntities(entities).withRelationships(relationships).build()).build();
    }

    public static BaseCursor inner(AssignmentsQueryResult... pages) {
        return inner(AsgQuery.Builder.start("q", "Dragons")
                .next(typed(1, "Person", "p"))
                .next(rel(2, "Own", Rel.Direction.R))
                .next(typed(3, "Dragon", "d"))
                .build(), pages);
    }

    private static BaseCursor inner(AsgQuery asg, AssignmentsQueryResult... pages) {
        BaseCursor inner = Mockito.mock(BaseCursor.class);
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        when(context.getQueryResource().getAsgQuery()).thenReturn(asg);
        when(inner.getContext()).thenReturn(context);
        when(inner.getNextResults(anyInt())).thenReturn(pages[0], Arrays.copyOfRange(pages, 1, pages.length));
        return inner;
    }

    private static List<String> keys(AssignmentsQueryResult<Entity, Relationship> graph) {
        return graph.getAssignments().get(0).getEntities().stream()
                .map(e -> e.geteType() + ":" + e.geteID()).sorted().collect(Collectors.toList());
    }

    @Test
    public void testGraphKeepsEntitiesOfTwoTypesWithTheSameIdApart() {
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(page(
                Arrays.asList(entity("Person", "5", "p", new Property("name", "raw", "Ann")),
                        entity("Dragon", "5", "d", new Property("power", "raw", 7))),
                Collections.emptyList())));

        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(10);

        Assert.assertEquals(Arrays.asList("Dragon:5", "Person:5"), keys(graph));
        Entity person = graph.getAssignments().get(0).getEntities().stream()
                .filter(e -> e.geteType().equals("Person")).findFirst().get();
        Assert.assertEquals(Collections.singleton("p"), person.geteTag());
        Assert.assertEquals(1, person.getProperties().size());
    }

    @Test
    public void testGraphKeepsRelationshipsOfTwoTypesWithTheSameIdApart() {
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(page(
                Collections.emptyList(),
                Arrays.asList(relationship("Own", "7", "r1"), relationship("Know", "7", "r2")))));

        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(10);

        Assert.assertEquals(Arrays.asList("Know", "Own"), graph.getAssignments().get(0).getRelationships().stream()
                .map(Relationship::getrType).sorted().collect(Collectors.toList()));
    }

    @Test
    public void testGraphMergesOneEntityMatchedByTwoTags() {
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(page(
                Arrays.asList(entity("Person", "5", "p"), entity("Person", "5", "d")),
                Collections.emptyList())));

        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(10);

        Assert.assertEquals(Collections.singletonList("Person:5"), keys(graph));
        Assert.assertEquals(new HashSet<>(Arrays.asList("p", "d")), graph.getAssignments().get(0).getEntities().get(0).geteTag());
    }

    @Test
    public void testGraphAddsAnEntityOnceAcrossPagesButKeepsAnotherTypeWithItsId() {
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(
                page(Collections.singletonList(entity("Person", "5", "p")), Collections.singletonList(relationship("Own", "7", "r"))),
                page(Arrays.asList(entity("Person", "5", "p"), entity("Dragon", "5", "d")),
                        Arrays.asList(relationship("Own", "7", "r"), relationship("Know", "7", "r")))));

        cursor.getNextResults(10);
        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(10);

        Assert.assertEquals(Arrays.asList("Dragon:5", "Person:5"), keys(graph));
        Assert.assertEquals(2, graph.getAssignments().get(0).getRelationships().size());
    }

    /** Q96: a graph page is one row whatever it read, so its size says nothing about the end */
    @Test
    public void testGraphIsAtItsEndWhenAPageReadsFewerRowsThanAsked() {
        AssignmentsQueryResult<Entity, Relationship> two = AssignmentsQueryResult.Builder.instance()
                .withAssignment(Assignment.Builder.instance().withEntity(entity("Person", "1", "p")).build())
                .withAssignment(Assignment.Builder.instance().withEntity(entity("Person", "2", "p")).build()).build();
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(two,
                page(Collections.singletonList(entity("Person", "3", "p")), Collections.emptyList()),
                AssignmentsQueryResult.Builder.instance().build()));

        Assert.assertEquals(1, cursor.getNextResults(2).getSize());
        Assert.assertFalse("a full page of rows was read", cursor.isExhausted(2, 1));
        Assert.assertEquals(1, cursor.getNextResults(2).getSize());
        Assert.assertTrue("one row of two", cursor.isExhausted(2, 1));
        Assert.assertEquals(1, cursor.getNextResults(1).getSize());
        Assert.assertTrue("no row, though the page is not empty", cursor.isExhausted(1, 1));
    }

    private static final AssignmentsQueryResult NO_ROWS = AssignmentsQueryResult.Builder.instance().build();

    /** reads pages of one row until one has no row, as the Python client's pages() does; fails when none comes */
    private static List<List<String>> readToTheEnd(GraphTraversalCursor cursor) {
        List<List<String>> graphs = new ArrayList<>();
        while (graphs.size() < 10) {
            AssignmentsQueryResult<Entity, Relationship> page = cursor.getNextResults(1);
            if (page.getSize() == 0) {
                Assert.assertTrue(cursor.isExhausted(1, 0));
                Assert.assertEquals("and so does every later page", 0, cursor.getNextResults(1).getSize());
                return graphs;
            }
            graphs.add(keys(page));
        }
        throw new AssertionError("no page without rows: " + graphs);
    }

    /** Q104: the graph is repeated once, for a client that reads until it stops growing */
    @Test
    public void testGraphEndsWithAPageWithoutRowsAfterRepeatingTheGraphOnce() {
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(
                page(Collections.singletonList(entity("Person", "1", "p")), Collections.emptyList()),
                page(Collections.singletonList(entity("Person", "2", "p")), Collections.emptyList()), NO_ROWS));

        List<String> whole = Arrays.asList("Person:1", "Person:2");
        Assert.assertEquals(Arrays.asList(Collections.singletonList("Person:1"), whole, whole), readToTheEnd(cursor));
    }

    @Test
    public void testGraphPageWhoseRowsAddNothingIsNotTheEnd() {
        AssignmentsQueryResult<Entity, Relationship> one = page(
                Collections.singletonList(entity("Person", "1", "p")), Collections.emptyList());
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(one, one, one,
                page(Collections.singletonList(entity("Person", "2", "p")), Collections.emptyList()), NO_ROWS));

        List<List<String>> graphs = readToTheEnd(cursor);

        Assert.assertEquals(5, graphs.size());
        Assert.assertEquals(Arrays.asList("Person:1", "Person:2"), graphs.get(4));
    }

    @Test
    public void testGraphOfAQueryWithoutMatchesIsAnEmptyGraphAndEnds() {
        Assert.assertEquals(Arrays.asList(Collections.emptyList(), Collections.emptyList()),
                readToTheEnd(new GraphTraversalCursor(inner(NO_ROWS))));
    }

    @Test
    public void testGraphKeepsAVariableLengthLevelNodeWhoseTagIsNotInTheQuery() {
        // Q66: (p)-[:Know*1..2]->(d) - the level node is tagged Rel_#2_n1 by the paths cursor; the query has no such
        // tag. The graph cursor looked the tag up for calculated fields and failed with "No value present" (HTTP 500).
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(page(
                Arrays.asList(entity("Person", "1", "p"), entity("Person", "2", "Rel_#2_n1"), entity("Person", "3", "d")),
                Arrays.asList(relationship("Know", "1_2", "Rel_#2_r1"), relationship("Know", "2_3", "Rel_#2_r2")))));

        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(10);

        Assert.assertEquals(Arrays.asList("Person:1", "Person:2", "Person:3"), keys(graph));
        Assert.assertEquals(2, graph.getAssignments().get(0).getRelationships().size());
    }

    @Test
    public void testGraphCountsAnEntitysRelationshipsOnTheEntityOfThatTag() {
        // p: Person, with a calculated field that counts its relationships to d
        AsgQuery asg = AsgQuery.Builder.start("q", "Dragons")
                .next(typed(1, "Person", "p"))
                .next(quant1(100, QuantType.all))
                .in(ePropGroup(101, new CalculatedEProp(101, "d", new CalculatedFieldProjection(AggLOp.count))),
                        rel(2, "Own", Rel.Direction.R).next(typed(3, "Dragon", "d")))
                .build();
        GraphTraversalCursor cursor = new GraphTraversalCursor(inner(asg, page(
                Arrays.asList(entity("Person", "1", "p"), entity("Dragon", "1", "d")),
                Arrays.asList(relationship("Own", "7", "r"), relationship("Own", "8", "r")))));

        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(10);

        Entity person = graph.getAssignments().get(0).getEntities().stream()
                .filter(e -> e.geteType().equals("Person")).findFirst().get();
        Entity dragon = graph.getAssignments().get(0).getEntities().stream()
                .filter(e -> e.geteType().equals("Dragon")).findFirst().get();
        Assert.assertEquals(2, person.getProperty("count[d]").get().getValue());
        Assert.assertFalse(dragon.getProperty("count[d]").isPresent());
    }

    @Test
    public void testHierarchyGraphKeepsEntitiesOfTwoTypesWithTheSameIdApart() {
        GraphHierarchyTraversalCursor cursor = new GraphHierarchyTraversalCursor(inner(
                page(Arrays.asList(entity("Person", "5", "p"), entity("Dragon", "5", "d")),
                        Arrays.asList(relationship("Own", "7", "r"), relationship("Know", "7", "r"))),
                AssignmentsQueryResult.Builder.instance().build()), Arrays.asList("p", "d"));

        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(10);

        Assert.assertEquals(Arrays.asList("Dragon:5", "Person:5"), keys(graph));
        Assert.assertEquals(2, graph.getAssignments().get(0).getRelationships().size());
    }

    @Test
    public void testHierarchyGraphCountsEntitiesOfTwoTypesWithTheSameIdAsTwo() {
        // two counted elements fill a page of 2, so the cursor stops before the second page
        GraphHierarchyTraversalCursor cursor = new GraphHierarchyTraversalCursor(inner(
                page(Arrays.asList(entity("Person", "5", "p"), entity("Dragon", "5", "d")), Collections.emptyList()),
                page(Collections.singletonList(entity("Person", "6", "p")), Collections.emptyList()),
                AssignmentsQueryResult.Builder.instance().build()), Arrays.asList("p", "d"));

        AssignmentsQueryResult<Entity, Relationship> graph = cursor.getNextResults(2);

        Assert.assertEquals(Arrays.asList("Dragon:5", "Person:5"), keys(graph));
    }
}
