package org.unipop.process;

/*-
 * #%L
 * unipop-core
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

/*-
 *
 * UniBulkStep.java - unipop-core - yangdb - 2,016
 * org.codehaus.mojo-license-maven-plugin-1.16
 * $Id$
 * $HeadURL$
 * %%
 * Copyright (C) 2016 - 2019 yangdb   ------ www.yangdb.org ------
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
 *
 */

import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.Traverser;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.AbstractStep;
import org.apache.tinkerpop.gremlin.util.iterator.EmptyIterator;
//import org.unipop.process.traversal.QueueExpandableStepIterator;
import org.unipop.common.valueSuppliers.GrowingValueSupplierFactory;
import org.unipop.common.valueSuppliers.CompiledSupplierFactory;
import org.unipop.process.bulk.BulkIterator;
import org.unipop.common.valueSuppliers.FixedValueSupplierFactory;
import org.unipop.common.valueSuppliers.LinearDecayingValueSupplierFactory;
import org.unipop.structure.UniGraph;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

import static org.unipop.process.Profiler.PROFILER;

public abstract class UniBulkStep<S, E> extends AbstractStep<S, E> {
    private static Supplier<Supplier<Integer>> cachedBulkSizeSupplierFactory = null;

    //region Constructors
    public UniBulkStep(Traversal.Admin traversal, UniGraph graph) {
        super(traversal);

        int maxBulkSize = graph.configuration().getInt("bulk.max", 100);
        int minBulkSize = graph.configuration().getInt("bulk.min", maxBulkSize);
        long decayInterval = graph.configuration().getLong("bulk.decayInterval", 200L);

        if (cachedBulkSizeSupplierFactory == null) {
            if (maxBulkSize == minBulkSize) {
                cachedBulkSizeSupplierFactory = new FixedValueSupplierFactory(maxBulkSize);
            } else {
                cachedBulkSizeSupplierFactory = new CompiledSupplierFactory(
                        new LinearDecayingValueSupplierFactory(maxBulkSize, minBulkSize, decayInterval),
                        decayInterval,
                        100,
                        CompiledSupplierFactory.ValueAggMethod.max);
            }
        }

        this.bulkSizeSupplierFactory = cachedBulkSizeSupplierFactory;
        // growing bulks (bulk.start < bulk.max, bulk.multiplier > 1): a new factory per step execution, see process()
        this.bulkStart = graph.configuration().getInt("bulk.start", maxBulkSize);
        this.bulkMultiplier = graph.configuration().getInt("bulk.multiplier", 1);
        this.bulkMax = maxBulkSize;

        this.results = EmptyIterator.instance();

        this.profiler = this.traversal.getSideEffects().exists(PROFILER) ?
                this.traversal.getSideEffects().get(PROFILER) :
                Profiler.Noop.instance;
    }
    //endregion

    //region AbstractStep Implementation
    @Override
    protected Traverser.Admin<E> processNextStart() throws NoSuchElementException {
        // read the starts again once the results ran out: a step inside repeat() gets new starts after that (F2.2).
        // The results of a read that found no starts are empty for good (javaslang's flatMap checks its source once)
        if (!this.results.hasNext()) {
            this.results = process();
        }

        return results.next();
    }

    @Override
    public void reset() {
        super.reset();
        this.results = EmptyIterator.instance();
    }
    //endregion

    //region Abstract Methods
    protected abstract Iterator<Traverser.Admin<E>> process(List<Traverser.Admin<S>> traversers);
    //endregion

    //region Private Methods
    protected Iterator<Traverser.Admin<E>> process() {
        Supplier<Supplier<Integer>> sizes = bulkSizes();
        // Q61: a javaslang Iterator, not a Stream: Stream.flatMap keeps its source's head, so every element read
        // stayed in memory until the whole result was read (2,000,000 rows filled a 2 GB heap)
        return javaslang.collection.Iterator.ofAll(new BulkIterator<>(this.starts, sizes))
                .flatMap(bulk -> (Iterable<Traverser.Admin<E>>) () -> process(bulk));
    }
    /**
     * The bulk sizes for one execution of this step: growing from bulk.start by bulk.multiplier up to bulk.max when
     * configured (a new factory each call, so each execution starts small), otherwise the fixed or decaying sizes.
     */
    protected Supplier<Supplier<Integer>> bulkSizes() {
        return this.bulkStart < this.bulkMax && this.bulkMultiplier > 1
                ? new GrowingValueSupplierFactory(this.bulkStart, this.bulkMultiplier, this.bulkMax)
                : this.bulkSizeSupplierFactory;
    }

    //endregion

    //region Fields
    protected Supplier<Supplier<Integer>> bulkSizeSupplierFactory;
    private int bulkStart;
    private int bulkMultiplier;
    private int bulkMax;
    protected Iterator<Traverser.Admin<E>> results = null;

    protected Profiler profiler;
    //endregion
}
