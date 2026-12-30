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

import com.fasterxml.jackson.databind.JsonNode;
import com.yangdb.fuse.executor.ontology.schema.ProjectionTransformer;
import com.yangdb.fuse.executor.ontology.schema.load.GraphDataLoader;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.AssignmentsQueryResult;
import com.yangdb.fuse.model.results.Entity;
import com.yangdb.fuse.model.results.Relationship;
import javaslang.Tuple3;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedEdge;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedVertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Relationship end tags for an undirected pattern {@code (A)-[r]-(B)} (KNOWN_ISSUES Q1): eID1/eID2 are the stored
 * out/in vertices, so eTag1/eTag2 must name whichever pattern entity each of them is.
 */
public class PathsTraversalCursorTest {

    private static Relationship undirectedRelationship(Vertex a, Vertex b, Vertex out, Vertex in) {
        PathsTraversalCursor cursor = Mockito.mock(PathsTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        ETyped eA = new ETyped(1, "A", "Dragon", 2);
        ETyped eB = new ETyped(3, "B", "Dragon", 0);
        Rel rel = new Rel(2, "Fire", Rel.Direction.RL, null, 3);
        rel.seteTag("r");

        Map<String, EEntityBase> entities = new HashMap<>();
        entities.put("A", eA);
        entities.put("B", eB);
        Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> rels = new HashMap<>();
        rels.put("A--B", new Tuple3<>(eA, rel, eB));
        cursor.eEntityBases = entities;
        cursor.eRels = rels;
        cursor.includeEntities = true;
        cursor.includeRelationships = true;

        DetachedEdge.Builder edgeBuilder = DetachedEdge.build();
        edgeBuilder.setId("Fire:f1");
        edgeBuilder.setLabel("Fire");
        edgeBuilder.setOutV((DetachedVertex) out);
        edgeBuilder.setInV((DetachedVertex) in);
        DetachedEdge edge = edgeBuilder.create();
        Path path = ImmutablePath.make()
                .extend(a, Collections.singleton("A"))
                .extend(edge, Collections.singleton("A--B"))
                .extend(b, Collections.singleton("B"));

        Assignment assignment = cursor.toAssignment(path);
        Assert.assertEquals(1, assignment.getRelationships().size());
        return (Relationship) assignment.getRelationships().get(0);
    }

    private static Vertex dragon(String id) {
        return DetachedVertex.build().setId(id).setLabel("Dragon").create();
    }

    @Test
    public void testUndirectedRelationshipStoredFromAToB() {
        Vertex d4 = dragon("4"), d465 = dragon("465");
        Relationship r = undirectedRelationship(d4, d465, d4, d465);
        Assert.assertEquals("4", r.geteID1());
        Assert.assertEquals("465", r.geteID2());
        Assert.assertEquals("A", r.geteTag1());
        Assert.assertEquals("B", r.geteTag2());
    }

    @Test
    public void testUndirectedRelationshipStoredFromBToA() {
        Vertex d465 = dragon("465"), d4 = dragon("4");
        // pattern entity A is Dragon 465, but the stored relationship is 4 -> 465
        Relationship r = undirectedRelationship(d465, d4, d4, d465);
        Assert.assertEquals("4", r.geteID1());
        Assert.assertEquals("465", r.geteID2());
        Assert.assertEquals("B", r.geteTag1());
        Assert.assertEquals("A", r.geteTag2());
    }

    /**
     * {@code (A)-[r]-(B), (A)-[s]-(C)} planned as A, r, B, back to A, s, C: the path has B before s, yet s was reached
     * from A (Q109: a saved projection finds a relationship's ends by these tags)
     */
    @Test
    public void testUndirectedRelationshipReachedByGoingBackToAnEarlierEntity() {
        Vertex a = dragon("1"), b = dragon("2"), c = dragon("3");

        Relationship fromA = goingBack(a, b, c, fire("Fire:s", a, c)).getRelationByTag("s").get();
        Assert.assertEquals("1", fromA.geteID1());
        Assert.assertEquals("A", fromA.geteTag1());
        Assert.assertEquals("C", fromA.geteTag2());

        Relationship toA = goingBack(a, b, c, fire("Fire:s", c, a)).getRelationByTag("s").get();
        Assert.assertEquals("3", toA.geteID1());
        Assert.assertEquals("C", toA.geteTag1());
        Assert.assertEquals("A", toA.geteTag2());
    }

    @Test
    public void testASavedRowKeepsARelationshipReachedByGoingBack() {
        Vertex a = dragon("1"), b = dragon("2"), c = dragon("3");
        AssignmentsQueryResult.Builder<Entity, Relationship> results = AssignmentsQueryResult.Builder.instance();
        AssignmentsQueryResult<Entity, Relationship> page = results
                .withAssignments(Collections.singletonList(goingBack(a, b, c, fire("Fire:s", a, c)))).build();

        JsonNode dragons = new ProjectionTransformer(null).transform(page, GraphDataLoader.Directive.INSERT)
                .getEntities().get(0).getNode().get("Dragon");
        Map<String, String> targets = new HashMap<>();
        dragons.forEach(dragon -> dragon.path("Fire").forEach(fire ->
                targets.put(fire.get("id").asText(), dragon.get("id").asText() + " to " + fire.get("entityB.id").asText())));

        Map<String, String> expected = new HashMap<>();
        expected.put("Fire:r", "1 to 2");
        expected.put("Fire:s", "1 to 3");
        Assert.assertEquals(expected, targets);
    }

    private static Assignment<Entity, Relationship> goingBack(Vertex a, Vertex b, Vertex c, DetachedEdge s) {
        PathsTraversalCursor cursor = Mockito.mock(PathsTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        ETyped eA = new ETyped(1, "A", "Dragon", 2);
        Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> rels = new HashMap<>();
        rels.put("A--B", new Tuple3<>(eA, undirected("r"), new ETyped(3, "B", "Dragon", 0)));
        rels.put("A--C", new Tuple3<>(eA, undirected("s"), new ETyped(5, "C", "Dragon", 0)));
        cursor.eRels = rels;
        cursor.includeEntities = true;
        cursor.includeRelationships = true;

        return cursor.toAssignment(ImmutablePath.make()
                .extend(a, Collections.singleton("A"))
                .extend(fire("Fire:r", a, b), Collections.singleton("A--B"))
                .extend(b, Collections.singleton("B"))
                .extend(s, Collections.singleton("A--C"))
                .extend(c, Collections.singleton("C")));
    }

    private static Rel undirected(String tag) {
        Rel rel = new Rel(2, "Fire", Rel.Direction.RL, null, 3);
        rel.seteTag(tag);
        return rel;
    }

    private static DetachedEdge fire(String id, Vertex out, Vertex in) {
        DetachedEdge.Builder edge = DetachedEdge.build();
        edge.setId(id);
        edge.setLabel("Fire");
        edge.setOutV((DetachedVertex) out);
        edge.setInV((DetachedVertex) in);
        return edge.create();
    }
}
