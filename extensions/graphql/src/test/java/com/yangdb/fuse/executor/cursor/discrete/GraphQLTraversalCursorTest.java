package com.yangdb.fuse.executor.cursor.discrete;

import com.yangdb.fuse.graphql.cursor.GraphQLTraversalCursor;
import com.yangdb.fuse.model.logical.CompositeLogicalNode;
import com.yangdb.fuse.model.logical.LogicalNode;
import com.yangdb.fuse.model.query.Rel;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.results.Assignment;
import com.yangdb.fuse.model.results.Relationship;
import javaslang.Tuple3;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedEdge;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedVertex;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Characterization of the GraphQL cursor's path mapping (F2.2 PR 4 changed the paths cursor's tag-based
 * {@code toEntity}/{@code toRelationship} signatures it calls): the first node is an entity, the next one its child
 * under the relationship's label, and the relationship keeps its pattern tags. In the paths cursor's package for its
 * protected fields.
 */
public class GraphQLTraversalCursorTest {

    @Test
    public void testPathMapsToEntityWithChildAndTaggedRelationship() {
        PathsTraversalCursor cursor = Mockito.mock(GraphQLTraversalCursor.class, Mockito.CALLS_REAL_METHODS);
        ETyped eA = new ETyped(1, "A", "Dragon", 2);
        ETyped eB = new ETyped(3, "B", "Dragon", 0);
        Rel rel = new Rel(2, "Fire", Rel.Direction.R, null, 3);
        rel.seteTag("r");
        Map<String, EEntityBase> entities = new HashMap<>();
        entities.put("A", eA);
        entities.put("B", eB);
        Map<String, Tuple3<EEntityBase, Rel, EEntityBase>> rels = new HashMap<>();
        rels.put("A-->B", new Tuple3<>(eA, rel, eB));
        cursor.eEntityBases = entities;
        cursor.eRels = rels;
        cursor.includeEntities = true;
        cursor.includeRelationships = true;

        DetachedVertex a = DetachedVertex.build().setId("1").setLabel("Dragon").create();
        DetachedVertex b = DetachedVertex.build().setId("2").setLabel("Dragon").create();
        DetachedEdge.Builder edge = DetachedEdge.build();
        edge.setId("Fire:f1");
        edge.setLabel("Fire");
        edge.setOutV(a);
        edge.setInV(b);
        Path path = ImmutablePath.make()
                .extend(a, Collections.singleton("A"))
                .extend(edge.create(), Collections.singleton("A-->B"))
                .extend(b, Collections.singleton("B"));

        Assignment assignment = cursor.toAssignment(path);

        Assert.assertEquals("the end node is a child, not a second entity", 1, assignment.getEntities().size());
        CompositeLogicalNode node = (CompositeLogicalNode) assignment.getEntities().get(0);
        Assert.assertEquals("A", node.getTag());
        LogicalNode child = node.getChildren().get("Fire");
        Assert.assertNotNull(node.getChildren().toString(), child);
        Assert.assertEquals("B", child.getTag());
        Relationship relationship = (Relationship) assignment.getRelationships().get(0);
        Assert.assertEquals("r", relationship.getrTag());
        Assert.assertEquals("A", relationship.geteTag1());
        Assert.assertEquals("B", relationship.geteTag2());
    }
}
