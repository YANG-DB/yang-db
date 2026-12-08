package com.yangdb.fuse.unipop.controller.common;

import com.yangdb.fuse.model.profile.ProfileScope;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.GraphTraversal;
import org.apache.tinkerpop.gremlin.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.apache.tinkerpop.gremlin.structure.util.detached.DetachedVertex;
import org.junit.Assert;
import org.junit.Test;
import org.unipop.query.StepDescriptor;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** F3: which plan step a controller's search is counted under */
public class ProfiledSearchTest {
    private static Step<?, ?> step(GraphTraversal<?, ?> traversal, int index) {
        return (Step<?, ?>) traversal.asAdmin().getSteps().get(index);
    }

    @Test
    public void testTheLabelIsTheStepsOwnElseTheNextStepsElseNone() {
        GraphTraversal<?, ?> traversal = __.identity().as("A").identity().identity().as("B").identity();
        Assert.assertEquals("A", ProfiledSearch.label(new StepDescriptor(step(traversal, 0))));
        // an entity filter has no label: it is the entity's, labelled on the step after it
        Assert.assertEquals("B", ProfiledSearch.label(new StepDescriptor(step(traversal, 1))));
        Assert.assertNull(ProfiledSearch.label(new StepDescriptor(step(traversal, 3))));
        Assert.assertNull(ProfiledSearch.label(null));
    }

    @Test
    public void testTheSearchAndItsResultsCountUnderTheStep() {
        GraphTraversal<?, ?> traversal = __.identity().as("A");
        ProfileScope scope = ProfileScope.open(ProfileScope.PAGE);
        try {
            List<Vertex> vertices = Arrays.asList(
                    new DetachedVertex("1", "Person", Collections.emptyMap()),
                    new DetachedVertex("1", "Person", Collections.emptyMap()),
                    new DetachedVertex("2", "Person", Collections.emptyMap()));
            Iterator<Vertex> results = ProfiledSearch.search(scope, new StepDescriptor(step(traversal, 0)), () -> {
                scope.sent("search");
                return vertices.iterator();
            });
            int read = 0;
            while (results.hasNext()) {
                results.next();
                read++;
            }
            Assert.assertEquals(3, read);
            // no plan attached: the step's counts are unattributed, two distinct vertices
            Assert.assertEquals(Integer.valueOf(1), scope.toProfile().getUnattributed().getRequests().get("search"));
        } finally {
            scope.close();
        }
    }
}
