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

import com.yangdb.fuse.executor.cursor.TraversalCursorContext;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteEdge;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import javaslang.Tuple3;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.*;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/**
 * The forward-only cursor drops paths that revisit an element (KNOWN_ISSUES Q3: an edge between two entities that
 * share an id, e.g. Guild 0 -> Kingdom 0, was taken for a cycle and dropped).
 */
public class ForwardOnlyPathsTraversalCursorTest {

    private static Vertex vertex(String label, String id) {
        return new DiscreteVertex(id, label, null, Collections.emptyMap());
    }

    private static Path path(Vertex a, Vertex b, String edgeId) {
        DiscreteEdge edge = new DiscreteEdge(edgeId, "RegisteredIn", a, b, b, null, Collections.emptyMap());
        return ImmutablePath.make()
                .extend(a, Collections.singleton("A"))
                .extend(edge, Collections.singleton("A-->B"))
                .extend(b, Collections.singleton("B"));
    }

    /** A -[r1]-> B <-[r2]- C */
    private static Path path(Vertex a, Vertex b, Vertex c, String r1, String r2) {
        return path(a, b, r1)
                .extend(new DiscreteEdge(r2, "RegisteredIn", c, b, c, null, Collections.emptyMap()), Collections.singleton("B<--C"))
                .extend(c, Collections.singleton("C"));
    }

    private static List<String> results(Path... paths) {
        return results(new HashMap<>(), paths);
    }

    private static List<String> results(Map<String, List<String>> spec, Path... paths) {
        ForwardOnlyPathsTraversalCursor cursor = Mockito.mock(ForwardOnlyPathsTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        TraversalCursorContext context = Mockito.mock(TraversalCursorContext.class, Mockito.RETURNS_DEEP_STUBS);
        when(context.getTraversal().next(anyInt())).thenReturn(Arrays.asList(paths));
        when(context.getQueryResource().getQueryMetadata())
                .thenReturn(new com.yangdb.fuse.model.query.QueryMetadata(null, "q1", "q1", false, 0L, 0L));
        try {
            java.lang.reflect.Field field = com.yangdb.fuse.executor.cursor.BaseCursor.class.getDeclaredField("context");
            field.setAccessible(true);
            field.set(cursor, context);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }

        ETyped a = new ETyped(1, "A", "Guild", 2);
        ETyped b = new ETyped(3, "B", "Kingdom", 0);
        Rel rel = new Rel(2, "RegisteredIn", Rel.Direction.R, null, 3);
        rel.seteTag("r");
        Map<String, EEntityBase> entities = new HashMap<>();
        entities.put("A", a);
        entities.put("B", b);
        entities.put("C", new ETyped(5, "C", "Guild", 0));
        Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> rels = new HashMap<>();
        rels.put("A-->B", new Tuple3<>(a, rel, b));
        Rel back = new Rel(4, "RegisteredIn", Rel.Direction.L, null, 5);
        back.seteTag("r2");
        rels.put("B<--C", new Tuple3<>(b, back, entities.get("C")));
        cursor.eEntityBases = entities;
        cursor.eRels = rels;
        cursor.includeEntities = true;
        cursor.includeRelationships = true;
        cursor.returnProjection = new com.yangdb.fuse.executor.cursor.ReturnProjection(spec, null);

        AssignmentsQueryResult<Entity, ?> result = cursor.toQuery(100);
        return result.getAssignments().stream()
                .map(assignment -> ((Assignment<Entity, ?>) assignment).getEntities().stream()
                        .map(e -> e.geteType() + ":" + e.geteID()).sorted().collect(Collectors.joining(",")))
                .sorted().collect(Collectors.toList());
    }

    @Test
    public void testRelationshipBetweenEntitiesSharingAnIdIsKept() {
        Assert.assertEquals(Collections.singletonList("Guild:0,Kingdom:0"),
                results(path(vertex("Guild", "0"), vertex("Kingdom", "0"), "RegisteredIn:r1")));
    }

    @Test
    public void testRelationshipFromAnEntityToItselfIsKept() {
        // (a)-[r]->(b) matches a relationship whose ends are the same entity, as in Cypher
        Vertex guild = vertex("Guild", "0");
        Assert.assertEquals(Collections.singletonList("Guild:0"), results(path(guild, guild, "RegisteredIn:r2")));
    }

    @Test
    public void testPathReturningToAnEntityByAnotherRelationshipIsKept() {
        // Q24: (s)<-[:Of]-(p)<-[:ChildOf]-(x)-[:Of]->(t) with t = s; here Guild 1 and Guild 2 in Kingdom 0, from Guild 1
        Vertex guild = vertex("Guild", "1");
        Vertex kingdom = vertex("Kingdom", "0");
        Assert.assertEquals(Arrays.asList("Guild:1,Guild:2,Kingdom:0", "Guild:1,Kingdom:0"),
                results(path(guild, kingdom, guild, "RegisteredIn:r1", "RegisteredIn:r1b"),
                        path(guild, kingdom, vertex("Guild", "2"), "RegisteredIn:r1", "RegisteredIn:r2")));
    }

    @Test
    public void testPathWalkingBackOverTheSameRelationshipIsDropped() {
        Vertex guild = vertex("Guild", "1");
        Vertex kingdom = vertex("Kingdom", "0");
        Assert.assertEquals(Collections.emptyList(), results(path(guild, kingdom, guild, "RegisteredIn:r1", "RegisteredIn:r1")));
    }

    @Test
    public void testSelectiveReturnKeepsOneRowPerMatchEvenWhenTrimmedRowsAreEqual() {
        // RETURN B: two different matches (Guild 1 and Guild 2 in Kingdom 0) give the same row, both are kept (7.11b)
        Vertex kingdom = vertex("Kingdom", "0");
        Map<String, List<String>> spec = new HashMap<>();
        spec.put("B", new ArrayList<>());
        Path one = path(vertex("Guild", "1"), kingdom, "RegisteredIn:r1");
        Path two = path(vertex("Guild", "2"), kingdom, "RegisteredIn:r2");
        Assert.assertEquals(Arrays.asList("Kingdom:0", "Kingdom:0"), results(spec, one, two));
        // the very same match twice is still one row, as RETURN * does
        Assert.assertEquals(Collections.singletonList("Kingdom:0"), results(spec, one, one));
        // RETURN *: unchanged, rows with equal content are collapsed as before
        Assert.assertEquals(Arrays.asList("Guild:1,Kingdom:0", "Guild:2,Kingdom:0"), results(one, two));
    }
}
