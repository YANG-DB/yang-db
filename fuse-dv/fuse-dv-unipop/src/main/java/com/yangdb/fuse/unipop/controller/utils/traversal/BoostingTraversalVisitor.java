package com.yangdb.fuse.unipop.controller.utils.traversal;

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

import com.yangdb.fuse.unipop.step.BoostingStepWrapper;
import com.yangdb.fuse.unipop.step.NestedStepWrapper;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.*;
import org.unipop.process.predicate.Text;

public class BoostingTraversalVisitor {
    public BoostingTraversalVisitor() {
        this(false);
    }

    /**
     * @param scoring F34.4: a full-text predicate (match, match_phrase, query_string, fuzzy) counts as scoring too, so
     *                it lands in the {@code must} clause of its bool query while every other condition stays in
     *                {@code filter}. Under OR / NOT nothing counts as scoring: a should clause beside a filter would
     *                become optional.
     */
    public BoostingTraversalVisitor(boolean scoring) {
        this.scoring = scoring;
    }

    //Public Methods
    public boolean visit(Traversal traversal) {
        return visitRecursive(traversal);
    }
    //endregion

    //Protected Methods
    protected boolean visitRecursive(Object o) {
        if (Traversal.class.isAssignableFrom(o.getClass())) {
            return visitTraversal((Traversal) o);
        } else if (o.getClass() == OrStep.class) {
            return visitOrStep((OrStep) o);
        } else if (o.getClass() == AndStep.class) {
            return visitAndStep((AndStep) o);
        } else if (o.getClass() == NotStep.class) {
            return visitNotStep((NotStep) o);
        } else if (o.getClass() == HasStep.class) {
            return visitHasStep((HasStep) o);
        } else if (o.getClass() == TraversalFilterStep.class) {
            return visitTraversalFilterStep((TraversalFilterStep) o);
        } else if(o.getClass() == BoostingStepWrapper.class){
            return visitBoostingStep((BoostingStepWrapper) o);
        } else {
            //TODO: allow configurable behavior for unsupported or unexpected elements
            throw new UnsupportedOperationException(o.getClass() + " is not supported in promise conditions");
        }
    }

    protected boolean visitBoostingStep(BoostingStepWrapper o) {
        return true;
    }


    protected boolean visitNotStep(NotStep<?> notStep) {
        if (scoring) return false;
        return notStep.getLocalChildren().stream().map(this::visitRecursive).reduce((a,b) -> a || b ).orElse(false);
    }

    protected boolean visitTraversal(Traversal<?, ?> traversal) {
        return traversal.asAdmin().getSteps().stream().map(this::visitRecursive).reduce((a,b) -> a || b ).orElse(false);
    }

    protected boolean visitOrStep(OrStep<?> orStep) {
        if (scoring) return false;
        return orStep.getLocalChildren().stream().map(this::visitRecursive).reduce((a,b) -> a || b ).orElse(false);
    }

    protected boolean visitAndStep(AndStep<?> andStep) {
        return andStep.getLocalChildren().stream().map(this::visitRecursive).reduce((a,b) -> a || b ).orElse(false);
    }

    protected boolean visitHasStep(HasStep<?> hasStep)
    {
        return scoring && hasStep.getHasContainers().stream().anyMatch(c -> isScoringText(c.getPredicate()));
    }

    /** the positive full-text predicates and knn (F16), the ones that give a document a relevance score */
    public static boolean isScoringText(org.apache.tinkerpop.gremlin.process.traversal.P<?> predicate) {
        if (predicate == null || !(predicate.getBiPredicate() instanceof Text.TextPredicate)) return false;
        switch ((Text.TextPredicate) predicate.getBiPredicate()) {
            case MATCH:
            case MATCH_PHRASE:
            case QUERY_STRING:
            case FUZZY:
            case KNN:   // F16: the knn score is the similarity
                return true;
            default:
                return false;
        }
    }

    protected boolean visitTraversalFilterStep(TraversalFilterStep<?> traversalFilterStep) {
        return traversalFilterStep.getLocalChildren().stream().map(this::visitRecursive).reduce((a,b) -> a || b ).orElse(false);


    }

    private final boolean scoring;
}
