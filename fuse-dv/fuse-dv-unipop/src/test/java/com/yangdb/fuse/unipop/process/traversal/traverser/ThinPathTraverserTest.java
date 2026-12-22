package com.yangdb.fuse.unipop.process.traversal.traverser;

import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.Traverser;
import org.apache.tinkerpop.gremlin.process.traversal.step.sideEffect.IdentityStep;
import org.apache.tinkerpop.gremlin.process.traversal.traverser.util.TraverserSet;
import org.apache.tinkerpop.gremlin.process.traversal.util.DefaultTraversal;
import org.junit.Assert;
import org.junit.Test;

/**
 * F2.2 PR 4: the thin path is part of a traverser's identity, so TinkerPop does not merge two traversers on the same
 * element with different paths (the loop-back starts of a repeat): each keeps its own path, and bulk counts the same.
 */
public class ThinPathTraverserTest {
    private static Step<Object, Object> step(String label) {
        Step<Object, Object> step = new IdentityStep<>(new DefaultTraversal<>());
        step.addLabel(label);
        return step;
    }

    /** start at {@code from}, then {@code via}, then {@code at}, labelled as the levels of a variable-length step */
    private static Traverser.Admin<Object> walk(ThinPathTraverserGenerator generator, String from, String via, String at) {
        Traverser.Admin<Object> start = generator.generate(from, step("A"), 1L);
        return start.split(via, step("A-->B")).split(at, step("A-->B_n"));
    }

    @Test
    public void testTraversersWithDifferentPathsToOneNodeAreNotMerged() {
        ThinPathTraverserGenerator generator = new ThinPathTraverserGenerator();
        Traverser.Admin<Object> viaK01 = walk(generator, "p0", "k01", "p1");
        Traverser.Admin<Object> viaK10 = walk(generator, "p0", "k10", "p1");
        Assert.assertNotEquals(viaK01, viaK10);

        TraverserSet<Object> set = new TraverserSet<>();
        set.add(viaK01);
        set.add(viaK10);
        Assert.assertEquals(2, set.size());
        Assert.assertEquals("k01", set.get(viaK01).path().objects().get(1));
        Assert.assertEquals("k10", set.get(viaK10).path().objects().get(1));
    }

    @Test
    public void testTraversersWithTheSamePathAreStillMerged() {
        ThinPathTraverserGenerator generator = new ThinPathTraverserGenerator();
        Traverser.Admin<Object> one = walk(generator, "p0", "k01", "p1");
        Traverser.Admin<Object> again = walk(generator, "p0", "k01", "p1");
        Assert.assertEquals(one, again);
        Assert.assertEquals(one.hashCode(), again.hashCode());

        TraverserSet<Object> set = new TraverserSet<>();
        set.add(one);
        set.add(again);
        Assert.assertEquals(1, set.size());
        Assert.assertEquals(2, set.iterator().next().bulk());
    }
}
