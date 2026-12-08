package com.yangdb.fuse.unipop.controller.common;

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

import com.yangdb.fuse.model.profile.ProfileScope;
import org.apache.tinkerpop.gremlin.process.traversal.Step;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.EmptyStep;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.unipop.query.StepDescriptor;

import java.util.Iterator;
import java.util.Set;
import java.util.function.Supplier;

/**
 * F3 (docs/revival/F3_PROFILE.md): runs a controller's search as the work of its plan step, when the call is
 * profiled. Callers check {@link ProfileScope#current()} themselves and call this only when it is not null, so a call
 * that is not profiled builds nothing here.
 * <p>
 * Attributed today: the discrete controllers of the M1/M2 path (an entity's search, a relationship's search and the
 * entity filter after a relationship). Requests of the promise controllers, of counts for reduce steps, and of
 * anything outside a controller search go to the profile's {@code unattributed}.
 */
public final class ProfiledSearch {
    private ProfiledSearch() {
    }

    /** the search, and the reading of its lazy results, counted under the step's label */
    public static <E extends Element> Iterator<E> search(ProfileScope scope, StepDescriptor descriptor,
                                                         Supplier<Iterator<E>> search) {
        String step = label(descriptor);
        return scope.attribute(step, scope.inStep(step, search), Element::id);
    }

    /**
     * the label a plan step's traversal step carries (the ASG tag the translator set): its own, else that of the step
     * after it (an entity filter is labelled on the vertex step that follows it), else null (unattributed)
     */
    public static String label(StepDescriptor descriptor) {
        if (descriptor == null || descriptor.getStep() == null) {
            return null;
        }
        Step<?, ?> step = descriptor.getStep();
        String own = first(step.getLabels());
        if (own != null) {
            return own;
        }
        Step<?, ?> next = step.getNextStep();
        return next == null || next instanceof EmptyStep ? null : first(next.getLabels());
    }

    private static String first(Set<String> labels) {
        return labels == null || labels.isEmpty() ? null : labels.iterator().next();
    }
}
