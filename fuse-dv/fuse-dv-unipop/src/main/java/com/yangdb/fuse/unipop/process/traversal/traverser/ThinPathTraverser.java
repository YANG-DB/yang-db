package com.yangdb.fuse.unipop.process.traversal.traverser;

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

import org.apache.tinkerpop.gremlin.process.traversal.Path;
import org.apache.tinkerpop.gremlin.process.traversal.Pop;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.traverser.B_O_S_SE_SL_Traverser;

import java.util.Set;

/**
 * Created by Roman on 1/25/2018.
 */
public class ThinPathTraverser<T> extends B_O_S_SE_SL_Traverser<T> {
    //region Constructors
    protected ThinPathTraverser() {

    }

    public ThinPathTraverser(T t, Step<T, ?> step, StringOrdinalDictionary stringOrdinalDictionary) {
        super(t, step, 1L);
        this.path = new ThinPath(stringOrdinalDictionary).extend(t, step.getLabels());
    }
    //endregion

    //region Abstract Traverser Implementation
    @Override
    public Path path() {
        return this.path;
    }

    @Override
    public <A> A path(String stepLabel) {
        return this.path.get(stepLabel);
    }

    @Override
    public <A> A path(Pop pop, String stepLabel) {
        return this.path.get(pop, stepLabel);
    }

    @Override
    public <R> Admin<R> split(R r, Step<T, R> step) {
        ThinPathTraverser<R> clone = (ThinPathTraverser)super.split(r, step);

        clone.path = step.getLabels().isEmpty() ? this.path : this.path.clone().extend(r, step.getLabels());
        return clone;
    }

    @Override
    public Admin<T> split() {
        ThinPathTraverser<T> clone = (ThinPathTraverser)super.split();

        clone.path = this.path.clone();
        return clone;
    }

    @Override
    public void addLabels(final Set<String> labels) {
        this.path = this.path.extend(labels);
    }

    /**
     * The path is part of a traverser's identity. TinkerPop merges equal traversers into one with a larger bulk where
     * they meet in a set (the starts of a repeat body, of a branch); without the path, two traversers on the same
     * element with different paths became one, and the rows of the second were the first's (F2.2: two paths that
     * reach a node at the same level of a variable-length relationship).
     */
    @Override
    public int hashCode() {
        return super.hashCode() * 31 + this.path.hashCode();
    }

    @Override
    public boolean equals(Object object) {
        return super.equals(object) && object instanceof ThinPathTraverser
                && ((ThinPathTraverser<?>) object).path.equals(this.path);
    }
    //endregion

    //region Fields
    private Path path;
    //endregion
}
