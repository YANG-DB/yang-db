package com.yangdb.fuse.unipop.controller.discrete;

/*-
 * #%L
 * fuse-dv-unipop
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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

import com.yangdb.fuse.unipop.predicates.SelectP;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.AndStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.HasStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.NotStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.OrStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.sideEffect.StartStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import org.apache.tinkerpop.gremlin.structure.Element;

import java.util.List;

/**
 * Evaluates a filter constraint against an element in memory, for vertices that have no documents of their own to
 * search (an entity derived from a field, ROADMAP F21): its id and properties are already on the vertex, read from the
 * relationship document that reached it.
 * <p>
 * Supports {@code has} conditions (label, id, properties, any predicate) combined with {@code and}, {@code or} and
 * {@code not}. Anything else is rejected with an error rather than guessed, so a filter is never silently dropped.
 */
public final class InMemoryConstraint {
    private InMemoryConstraint() {
    }

    public static boolean test(Traversal<?, ?> constraint, Element element) {
        for (Step<?, ?> step : constraint.asAdmin().getSteps()) {
            if (!test(step, element)) {
                return false;
            }
        }
        return true;
    }

    /**
     * A condition on the {@code id} property tests the element id when the element has no such property: a derived
     * entity's id is its element id (read from the relationship's target field), not a stored field as in documents
     * written by YANG-DB's loaders. Cypher's {@code (a:Airport {id: 'AICM'})} becomes such a condition.
     */
    @SuppressWarnings("unchecked")
    private static boolean test(HasContainer container, Element element) {
        if (ID.equals(container.getKey()) && !element.property(ID).isPresent() && container.getPredicate() != null) {
            return ((org.apache.tinkerpop.gremlin.process.traversal.P<Object>) container.getPredicate()).test(element.id());
        }
        return container.test(element);
    }

    private static final String ID = "id";

    @SuppressWarnings("unchecked")
    private static boolean test(Step<?, ?> step, Element element) {
        if (step instanceof StartStep) {
            return true;
        }
        if (step instanceof HasStep) {
            for (HasContainer container : (List<HasContainer>) ((HasStep<?>) step).getHasContainers()) {
                // a projection request (SelectP) selects a property; it doesn't filter
                if (container.getPredicate() != null && container.getPredicate().getBiPredicate() instanceof SelectP) {
                    continue;
                }
                if (!test(container, element)) {
                    return false;
                }
            }
            return true;
        }
        if (step instanceof AndStep) {
            for (Traversal.Admin<?, ?> child : ((AndStep<?>) step).getLocalChildren()) {
                if (!test(child, element)) return false;
            }
            return true;
        }
        if (step instanceof OrStep) {
            for (Traversal.Admin<?, ?> child : ((OrStep<?>) step).getLocalChildren()) {
                if (test(child, element)) return true;
            }
            return false;
        }
        if (step instanceof NotStep) {
            return !test((Traversal<?, ?>) ((NotStep<?>) step).getLocalChildren().get(0), element);
        }
        throw new UnsupportedOperationException("Filtering an entity without documents of its own (" + element.label()
                + ") by " + step.getClass().getSimpleName() + " is not supported");
    }
}
