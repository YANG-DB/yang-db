package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.executor.cursor.DistinctMatches;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Relationship;
import javaslang.Tuple3;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedEdge;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedVertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.*;
import java.util.stream.Collectors;

/**
 * F2.2 PR 4: a variable-length relationship {@code (A)-[r:Know*n..m]->(B)} comes out of the traversal with the same
 * labels at every level ({@code A-->B} for the relationship, {@code A-->B_n} for the node it reaches). The paths
 * cursors (paths and forwardPaths, which share the mapping) show its i-th relationship as {@code r_r<i>} and the node
 * between level i and i + 1 as {@code r_n<i>}; the last level's node is B. The count cursor counts each path once.
 */
public class VariableLengthCursorTagsTest {
    private static final String HOP = "A-->B", NODE = "A-->B_n";

    private static <C extends PathsTraversalCursor> C cursor(Class<C> type, Rel.Direction dir) {
        C cursor = Mockito.mock(type, Mockito.CALLS_REAL_METHODS);
        ETyped a = new ETyped(1, "A", "Person", 2);
        ETyped b = new ETyped(3, "B", "Person", 0);
        Rel rel = new Rel(2, "Know", dir, null, 3);
        rel.seteTag("r");
        Map<String, EEntityBase> entities = new HashMap<>();
        entities.put("A", a);
        entities.put("B", b);
        Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> rels = new HashMap<>();
        rels.put(HOP, new Tuple3<>(a, rel, b));
        cursor.eEntityBases = entities;
        cursor.eRels = rels;
        cursor.ranges = rels;
        cursor.includeEntities = true;
        cursor.includeRelationships = true;
        return cursor;
    }

    private static DetachedVertex person(String id) {
        return DetachedVertex.build().setId(id).setLabel("Person").create();
    }

    private static DetachedEdge know(String id, DetachedVertex out, DetachedVertex in) {
        DetachedEdge.Builder edge = DetachedEdge.build();
        edge.setId(id);
        edge.setLabel("Know");
        edge.setOutV(out);
        edge.setInV(in);
        return edge.create();
    }

    /** start, then (relationship, node) per level, as the GTA labels them; {@code end}: B after the last node */
    private static Path path(boolean separateEnd, DetachedVertex... nodes) {
        Path path = ImmutablePath.make().extend(nodes[0], Collections.singleton("A"));
        for (int i = 1; i < nodes.length; i++) {
            path = path.extend(know("Know:k" + i, nodes[i - 1], nodes[i]), Collections.singleton(HOP));
            boolean last = i == nodes.length - 1;
            path = path.extend(nodes[i], last && !separateEnd
                    ? new LinkedHashSet<>(Arrays.asList(NODE, "B")) : Collections.singleton(NODE));
        }
        return separateEnd ? path.extend(nodes[nodes.length - 1], Collections.singleton("B")) : path;
    }

    private static Map<String, String> entityIds(Assignment row) {
        Map<String, String> ids = new HashMap<>();
        ((List<Entity>) row.getEntities()).forEach(e -> e.geteTag().forEach(tag -> ids.put(tag, e.geteID())));
        return ids;
    }

    private static Map<String, Relationship> relationships(Assignment row) {
        return ((List<Relationship>) row.getRelationships()).stream().collect(Collectors.toMap(Relationship::getrTag, r -> r));
    }

    private static void assertThreeLevels(Assignment row) {
        Map<String, String> ids = entityIds(row);
        Map<String, String> expected = new HashMap<>();
        expected.put("A", "a");
        expected.put("r_n1", "x");
        expected.put("r_n2", "y");
        expected.put("B", "b");
        Assert.assertEquals(row.toString(), expected, ids);
        Map<String, Relationship> rels = relationships(row);
        Assert.assertEquals(row.toString(), new HashSet<>(Arrays.asList("r_r1", "r_r2", "r_r3")), rels.keySet());
        Assert.assertEquals("A", rels.get("r_r1").geteTag1());
        Assert.assertEquals("r_n1", rels.get("r_r1").geteTag2());
        Assert.assertEquals("r_n1", rels.get("r_r2").geteTag1());
        Assert.assertEquals("r_n2", rels.get("r_r2").geteTag2());
        Assert.assertEquals("r_n2", rels.get("r_r3").geteTag1());
        Assert.assertEquals("B", rels.get("r_r3").geteTag2());
        Assert.assertEquals("Know:k3", rels.get("r_r3").getrID());
    }

    @Test
    public void testPathsCursorNumbersTheLevels() {
        Path path = path(true, person("a"), person("x"), person("y"), person("b"));
        assertThreeLevels(cursor(PathsTraversalCursor.class, Rel.Direction.R).toAssignment(path));
    }

    @Test
    public void testForwardPathsCursorNumbersTheLevels() {
        Path path = path(true, person("a"), person("x"), person("y"), person("b"));
        assertThreeLevels(cursor(ForwardOnlyPathsTraversalCursor.class, Rel.Direction.R).toAssignment(path));
    }

    @Test
    public void testEndLabelledOnTheLastLevelsNodeIsB() {
        // with no filter step on b, b's label is on the node the last level reached
        Path path = path(false, person("a"), person("x"), person("y"), person("b"));
        assertThreeLevels(cursor(PathsTraversalCursor.class, Rel.Direction.R).toAssignment(path));
    }

    @Test
    public void testOneLevelHasNoIntermediateNode() {
        Assignment row = cursor(PathsTraversalCursor.class, Rel.Direction.R).toAssignment(path(true, person("a"), person("b")));
        Map<String, String> expected = new HashMap<>();
        expected.put("A", "a");
        expected.put("B", "b");
        Assert.assertEquals(expected, entityIds(row));
        Relationship r = relationships(row).get("r_r1");
        Assert.assertEquals("A", r.geteTag1());
        Assert.assertEquals("B", r.geteTag2());
    }

    @Test
    public void testLeftDirectionPutsTheFarEndFirst() {
        Assignment row = cursor(PathsTraversalCursor.class, Rel.Direction.L).toAssignment(path(true, person("a"), person("x"), person("b")));
        Map<String, Relationship> rels = relationships(row);
        Assert.assertEquals("r_n1", rels.get("r_r1").geteTag1());
        Assert.assertEquals("A", rels.get("r_r1").geteTag2());
        Assert.assertEquals("B", rels.get("r_r2").geteTag1());
        Assert.assertEquals("r_n1", rels.get("r_r2").geteTag2());
    }

    @Test
    public void testUndirectedEndTagsFollowTheWalk() {
        DetachedVertex a = person("a"), x = person("x"), b = person("b");
        // a <-k1- x -k2-> b: the first relationship is stored from x to a
        Path path = ImmutablePath.make().extend(a, Collections.singleton("A"))
                .extend(know("Know:k1", x, a), Collections.singleton(HOP)).extend(x, Collections.singleton(NODE))
                .extend(know("Know:k2", x, b), Collections.singleton(HOP)).extend(b, Collections.singleton(NODE))
                .extend(b, Collections.singleton("B"));
        Map<String, Relationship> rels = relationships(cursor(PathsTraversalCursor.class, Rel.Direction.RL).toAssignment(path));
        Assert.assertEquals("x", rels.get("r_r1").geteID1());
        Assert.assertEquals("r_n1", rels.get("r_r1").geteTag1());
        Assert.assertEquals("A", rels.get("r_r1").geteTag2());
        Assert.assertEquals("r_n1", rels.get("r_r2").geteTag1());
        Assert.assertEquals("B", rels.get("r_r2").geteTag2());
    }

    @Test
    public void testCountCursorCountsEachPathOnce() {
        CountTraversalCursor count = cursor(CountTraversalCursor.class, Rel.Direction.R);
        List<Element> counted = count.returnedElements(path(true, person("a"), person("x"), person("y"), person("b")));
        // A, the relationship variable r once, B: not the 3 relationships and 2 inner nodes the path walked
        Assert.assertEquals(Arrays.asList("a", "Know:k1", "b"),
                counted.stream().map(e -> e.id().toString()).collect(Collectors.toList()));
    }

    @Test
    public void testOneHopPathsAreMappedAsBefore() {
        PathsTraversalCursor cursor = cursor(PathsTraversalCursor.class, Rel.Direction.R);
        cursor.ranges = Collections.emptyMap();
        DetachedVertex a = person("a"), b = person("b");
        Path path = ImmutablePath.make().extend(a, Collections.singleton("A"))
                .extend(know("Know:k1", a, b), Collections.singleton(HOP)).extend(b, Collections.singleton("B"));
        Assignment row = cursor.toAssignment(path);
        Relationship r = relationships(row).get("r");
        Assert.assertEquals("A", r.geteTag1());
        Assert.assertEquals("B", r.geteTag2());
        Assert.assertEquals(new HashSet<>(Arrays.asList("A", "B")), entityIds(row).keySet());
    }

    @Test
    public void testDistinctMatchesKeepsTheSameRelationshipsInAnotherOrder() {
        // a-x-y-z-x-b and a-x-z-y-x-b: the same relationships and nodes, walked in another order (Cypher: two rows)
        DetachedVertex a = person("a"), x = person("x"), y = person("y"), z = person("z"), b = person("b");
        DetachedEdge ax = know("Know:ax", a, x), xy = know("Know:xy", x, y), yz = know("Know:yz", y, z),
                zx = know("Know:zx", z, x), xb = know("Know:xb", x, b);
        Path one = walk(a, ax, x, xy, y, yz, z, zx, x, xb, b);
        Path other = walk(a, ax, x, zx, z, yz, y, xy, x, xb, b);
        DistinctMatches matches = new DistinctMatches();
        Assert.assertNotEquals(DistinctMatches.key(one), DistinctMatches.key(other));
        Assert.assertTrue(matches.firstTime(one));
        Assert.assertTrue(matches.firstTime(other));
        Assert.assertFalse("the same path again is a repeat", matches.firstTime(walk(a, ax, x, xy, y, yz, z, zx, x, xb, b)));
    }

    /** a start node, then relationship and node pairs under the range's labels, then B */
    private static Path walk(Object... elements) {
        Path path = ImmutablePath.make().extend(elements[0], Collections.singleton("A"));
        for (int i = 1; i < elements.length; i += 2) {
            path = path.extend(elements[i], Collections.singleton(HOP)).extend(elements[i + 1], Collections.singleton(NODE));
        }
        return path.extend(elements[elements.length - 1], Collections.singleton("B"));
    }
}
