package org.unipop.process;

/*-
 * #%L
 * fuse-dv-unipop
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

import org.apache.commons.configuration.BaseConfiguration;
import org.apache.tinkerpop.gremlin.process.traversal.Traverser;
import org.apache.tinkerpop.gremlin.process.traversal.traverser.B_O_Traverser;
import org.apache.tinkerpop.gremlin.process.traversal.util.DefaultTraversal;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.unipop.structure.UniGraph;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * KNOWN_ISSUES Q61: a bulk step (every hop of a traversal) reads its input bulk by bulk; the bulks already answered
 * must not stay in memory while the rest is read. Before the fix every bulk was kept until the step's input ended, so
 * a hop over many rows held all of them.
 */
public class UniBulkStepMemoryTest {
    private static final int INPUT = 20_000;
    private static final int WATCHED = 1_000;

    @Test
    public void testBulkStepReleasesTheBulksItAlreadyAnswered() {
        UniGraph graph = Mockito.mock(UniGraph.class);
        Mockito.when(graph.configuration()).thenReturn(new BaseConfiguration());
        UniBulkStep<Object, Object> step = new UniBulkStep<Object, Object>(new DefaultTraversal<>(), graph) {
            @Override
            protected Iterator<Traverser.Admin<Object>> process(List<Traverser.Admin<Object>> traversers) {
                return traversers.iterator();
            }
        };

        List<WeakReference<Object>> firstRows = new ArrayList<>();
        step.addStarts(new Iterator<Traverser.Admin<Object>>() {
            private int i = 0;

            @Override
            public boolean hasNext() {
                return i < INPUT;
            }

            @Override
            public Traverser.Admin<Object> next() {
                Object row = new byte[1024];
                if (i++ < WATCHED) {
                    firstRows.add(new WeakReference<>(row));
                }
                return new B_O_Traverser<>(row, 1L);
            }
        });

        // half the input read: the step is still running, so what it holds now is what it keeps
        for (int i = 0; i < INPUT / 2; i++) {
            step.next();
        }
        long kept = keptAfterGc(firstRows);
        Assert.assertEquals("rows of bulks already answered still held by the step", 0, kept);

        int rest = 0;
        while (step.hasNext()) {
            step.next();
            rest++;
        }
        Assert.assertEquals(INPUT / 2, rest);
    }

    private static long keptAfterGc(List<WeakReference<Object>> refs) {
        long kept = refs.size();
        for (int attempt = 0; attempt < 10 && kept > 0; attempt++) {
            System.gc();
            kept = refs.stream().filter(ref -> ref.get() != null).count();
        }
        return kept;
    }
}
