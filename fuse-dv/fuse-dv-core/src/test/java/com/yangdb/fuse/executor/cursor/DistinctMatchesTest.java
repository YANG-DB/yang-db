package com.yangdb.fuse.executor.cursor;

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

import com.yangdb.fuse.unipop.structure.discrete.DiscreteEdge;
import com.yangdb.fuse.unipop.structure.discrete.DiscreteVertex;
import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.ImmutablePath;
import org.apache.tinkerpop.gremlin.structure.Vertex;
import org.junit.Assert;
import org.junit.Test;

import java.util.*;
import java.util.function.IntFunction;

/** ROADMAP 7.13: one row per distinct match, by the element bound to each variable, across pages. */
public class DistinctMatchesTest {

    private static Vertex vertex(String label, String id) {
        return new DiscreteVertex(id, label, null, Collections.emptyMap());
    }

    /** (tagA)-[tagR]->(tagB) */
    private static Path path(String tagA, Vertex a, String tagR, String edgeId, String tagB, Vertex b) {
        return ImmutablePath.make()
                .extend(a, Collections.singleton(tagA))
                .extend(new DiscreteEdge(edgeId, "Fire", a, b, b, null, Collections.emptyMap()), Collections.singleton(tagR))
                .extend(b, Collections.singleton(tagB));
    }

    private static final Vertex A = vertex("Dragon", "1");
    private static final Vertex B = vertex("Dragon", "2");

    /** a traversal returning the paths in order, n at a time */
    private static IntFunction<List<Path>> source(Path... paths) {
        Iterator<Path> it = Arrays.asList(paths).iterator();
        return n -> {
            List<Path> out = new ArrayList<>();
            while (out.size() < n && it.hasNext()) out.add(it.next());
            return out;
        };
    }

    @Test
    public void sameElementsForEveryVariableIsOneRow() {
        DistinctMatches distinct = new DistinctMatches();
        Path one = path("d1", A, "f", "f1", "d2", B);
        Path again = path("d1", vertex("Dragon", "1"), "f", "f1", "d2", vertex("Dragon", "2"));
        Assert.assertEquals(1, distinct.next(source(one, again), 10).size());
    }

    @Test
    public void sameElementsBoundToOtherVariablesAreTwoRows() {
        // (d1)-[f]-(d2) over one relationship: d1 = 1, d2 = 2 and d1 = 2, d2 = 1 are two matches, as in Cypher; printed
        // without their tags the two rows would look alike
        Path forward = path("d1", A, "f", "f1", "d2", B);
        Path backward = path("d1", B, "f", "f1", "d2", A);
        Assert.assertEquals(2, new DistinctMatches().next(source(forward, backward), 10).size());
    }

    @Test
    public void sameTypeAndPropertiesButAnotherIdIsAnotherRow() {
        Path one = path("d1", A, "f", "f1", "d2", B);
        Path other = path("d1", A, "f", "f2", "d2", B); // another Fire between the same dragons
        Assert.assertEquals(2, new DistinctMatches().next(source(one, other), 10).size());
    }

    @Test
    public void entitiesOfDifferentTypesSharingAnIdAreDifferent() {
        Path dragon = path("a", A, "r", "r1", "b", B);
        Path person = path("a", vertex("Person", "1"), "r", "r1", "b", B);
        Assert.assertEquals(2, new DistinctMatches().next(source(dragon, person), 10).size());
    }

    @Test
    public void theWalkOrderDoesNotMatter() {
        Path walked = path("d1", A, "f", "f1", "d2", B);
        Path reversed = ImmutablePath.make()
                .extend(B, Collections.singleton("d2"))
                .extend(new DiscreteEdge("f1", "Fire", A, B, A, null, Collections.emptyMap()), Collections.singleton("f"))
                .extend(A, Collections.singleton("d1"));
        Assert.assertEquals(DistinctMatches.key(walked), DistinctMatches.key(reversed));
    }

    @Test
    public void aRelationshipUsedTwiceIsNotAMatch() {
        Path back = path("a", A, "r1", "e1", "b", B)
                .extend(new DiscreteEdge("e1", "Fire", A, B, A, null, Collections.emptyMap()), Collections.singleton("r2"))
                .extend(A, Collections.singleton("c"));
        Assert.assertFalse(new DistinctMatches().firstTime(back));
    }

    @Test
    public void aRepeatOnALaterPageIsDropped() {
        DistinctMatches distinct = new DistinctMatches();
        Path one = path("d1", A, "f", "f1", "d2", B);
        Path two = path("d1", B, "f", "f1", "d2", A);
        Path three = path("d1", A, "f", "f2", "d2", B);
        IntFunction<List<Path>> traversal = source(one, two, one, two, three);
        Assert.assertEquals(Arrays.asList(one, two), distinct.next(traversal, 2));
        // the page is filled past the repeats: they are read and dropped
        Assert.assertEquals(Collections.singletonList(three), distinct.next(traversal, 2));
        Assert.assertEquals(Collections.emptyList(), distinct.next(traversal, 2));
    }

    @Test
    public void pastTheCapNewMatchesAreKeptButNotRemembered() {
        DistinctMatches distinct = new DistinctMatches(1);
        Path one = path("d1", A, "f", "f1", "d2", B);
        Path two = path("d1", B, "f", "f1", "d2", A);
        Assert.assertTrue(distinct.firstTime(one));
        Assert.assertTrue(distinct.firstTime(two));
        Assert.assertFalse(distinct.firstTime(one)); // remembered
        Assert.assertTrue(distinct.firstTime(two));  // not remembered: past the cap
    }
}
