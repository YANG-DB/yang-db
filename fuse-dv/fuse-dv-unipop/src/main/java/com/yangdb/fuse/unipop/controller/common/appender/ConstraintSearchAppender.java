package com.yangdb.fuse.unipop.controller.common.appender;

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

import com.yangdb.fuse.unipop.controller.common.context.CompositeControllerContext;
import com.yangdb.fuse.unipop.controller.common.context.ElementControllerContext;
import com.yangdb.fuse.unipop.controller.common.context.VertexControllerContext;
import com.yangdb.fuse.unipop.controller.search.AggregationBuilder;
import com.yangdb.fuse.unipop.controller.search.QueryBuilder;
import com.yangdb.fuse.unipop.controller.search.SearchBuilder;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalHasStepFinder;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalQueryTranslator;
import com.yangdb.fuse.unipop.controller.utils.traversal.TraversalValuesByKeyProvider;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementConstraint;
import com.yangdb.fuse.unipop.schemaProviders.GraphElementSchema;
import com.yangdb.fuse.unipop.structure.ElementType;
import javaslang.collection.Stream;
import org.apache.tinkerpop.gremlin.process.traversal.P;
import org.apache.tinkerpop.gremlin.process.traversal.Traversal;
import com.yangdb.fuse.unipop.process.traversal.dsl.graph.__;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.AndStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.filter.HasStep;
import org.apache.tinkerpop.gremlin.process.traversal.step.util.HasContainer;
import org.apache.tinkerpop.gremlin.structure.Element;
import org.apache.tinkerpop.gremlin.structure.T;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.ArrayList;
import com.yangdb.fuse.unipop.schemaProviders.GraphVertexSchema;
import com.yangdb.fuse.unipop.schemaProviders.SchemaFields;
import java.util.Set;

import static com.yangdb.fuse.unipop.controller.common.appender.EdgeUtils.getLabel;

/**
 * Created by Elad on 4/26/2017.
 */
public class ConstraintSearchAppender implements SearchAppender<CompositeControllerContext> {
    //region ElementControllerContext Implementation
    @Override
    public boolean append(SearchBuilder searchBuilder, CompositeControllerContext context) {
        Set<String> labels = getContextRelevantLabels(context);

        Traversal newConstraint = context.getConstraint().isPresent() ?
                context.getConstraint().get().getTraversal().asAdmin().clone() :
                __.start().has(T.label, P.within(labels));

        List<GraphElementConstraint> elementConstraints =
                    context.getElementType().equals(ElementType.vertex) ?
                            Stream.ofAll(labels)
                                    .flatMap(label -> context.getSchemaProvider().getVertexSchemas(label))
                                    .map(p->p.getConstraint())
                                    .toJavaList() :
                            Stream.ofAll(context.getSchemaProvider().getEdgeSchemas(
                                    getLabel(context,"?"),
                                    context.getDirection(),
                                    Stream.ofAll(new TraversalValuesByKeyProvider().getValueByKey(context.getConstraint().get().getTraversal(), T.label.getAccessor())).get(0)))
                                    .map(p->p.getConstraint())
                                    .toJavaList();

        if (!elementConstraints.isEmpty()) {
            // the schemas' own constraints replace the label conditions. Remove every T.label condition, wherever
            // it sits: when a has-step folds the label together with other conditions (has(label).has(id)), only
            // the label goes, and a schema that doesn't match by a type field (an event index, ROADMAP F21) doesn't
            // get a type-field filter its documents can't satisfy.
            List<HasStep> labelHasSteps = Stream.ofAll(new TraversalHasStepFinder(step -> Stream.ofAll(step.getHasContainers())
                    .exists(container -> container.getKey().equals(T.label.getAccessor())))
                    .getValue(newConstraint)).toJavaList();

            for (HasStep labelHasStep : labelHasSteps) {
                List<HasContainer> labelContainers = Stream.ofAll((List<HasContainer>) labelHasStep.getHasContainers())
                        .filter(container -> container.getKey().equals(T.label.getAccessor()))
                        .toJavaList();
                if (labelContainers.size() == labelHasStep.getHasContainers().size()) {
                    labelHasStep.getTraversal().removeStep(labelHasStep);
                } else {
                    labelContainers.forEach(labelHasStep::removeHasContainer);
                }
            }

            // vertices whose id or properties live in other document fields (an existing event index, F21): conditions
            // on the id and on renamed properties search those fields
            if (context.getElementType().equals(ElementType.vertex)) {
                renameFields(newConstraint, SchemaFields.vertexSchemas(context.getSchemaProvider(), labels));
            }

            Traversal elementConstraintsTraversal = elementConstraints.size() > 1 ?
                    __.start().or(Stream.ofAll(elementConstraints).map(GraphElementConstraint::getTraversalConstraint).toJavaArray(Traversal.class)) :
                    elementConstraints.get(0).getTraversalConstraint();

            newConstraint = Stream.ofAll(new TraversalHasStepFinder(step -> true).getValue(newConstraint)).isEmpty() ?
                    elementConstraintsTraversal :
                    __.start().and(elementConstraintsTraversal, newConstraint);

        }

        if (!(newConstraint.asAdmin().getSteps().get(0) instanceof AndStep)) {
            newConstraint = __.start().and(newConstraint);
        }

        QueryBuilder queryBuilder = searchBuilder.getQueryBuilder().seekRoot().query();//.filtered().filter();
        AggregationBuilder aggregationBuilder = searchBuilder.getAggregationBuilder().seekRoot();
        TraversalQueryTranslator traversalQueryTranslator = new TraversalQueryTranslator(queryBuilder, aggregationBuilder, false, searchBuilder.isScoring());
        traversalQueryTranslator.visit(newConstraint);
        return true;
    }

    //endregion

    //region Private Methods
    /** T.id -> the schemas' id field, a renamed property -> its field; in place, on the (cloned) query constraint */
    @SuppressWarnings("unchecked")
    private static void renameFields(Traversal constraint, List<GraphVertexSchema> schemas) {
        Optional<String> idField = SchemaFields.idField(schemas);
        Map<String, String> renames = SchemaFields.renames(schemas);
        if (!idField.isPresent() && renames.isEmpty()) {
            return;
        }
        for (HasStep<?> step : (List<HasStep<?>>) (List) Stream.ofAll(new TraversalHasStepFinder(any -> true).getValue(constraint)).toJavaList()) {
            for (HasContainer container : new ArrayList<>(step.getHasContainers())) {
                String key = container.getKey();
                // T.id, or the "id" property (Cypher's {id: ...}), is the id field
                String field = key.equals(T.id.getAccessor()) || key.equals(com.yangdb.fuse.model.GlobalConstants.ID) ?
                        idField.orElse(null) : renames.get(key);
                if (field != null && container.getPredicate() != null) {
                    step.removeHasContainer(container);
                    step.addHasContainer(new HasContainer(field, container.getPredicate()));
                }
            }
        }
    }

    private Set<String> getContextRelevantLabels(CompositeControllerContext context) {
        if (context.getVertexControllerContext().isPresent()) {
            Set<String> bulk = getVertexContextRelevantLabels(context);
            // the far-end check of a bulk (DiscreteVertexFilterController) for a Filter entity of the bulk's type
            // (F51.1): the labels checked for, whose constraints AND each Filter entity's query (also when other
            // labels are checked with it, as in (n:BlackDragon|Horse)); otherwise the bulk's type
            if (context.getElementType().equals(ElementType.vertex)) {
                Set<String> filtered = getConstraintLabels(context);
                boolean filterOfBulk = Stream.ofAll(filtered).exists(label ->
                        Stream.ofAll(context.getSchemaProvider().getVertexSchemas(label))
                                .exists(schema -> schema.getFilterOf().isPresent() && bulk.contains(schema.getFilterOf().get())));
                if (filterOfBulk) {
                    return filtered;
                }
            }
            return bulk;
        }

        return getElementContextRelevantLabels(context);
    }

    private Set<String> getConstraintLabels(ElementControllerContext context) {
        return context.getConstraint().isPresent() ?
                new TraversalValuesByKeyProvider().getValueByKey(context.getConstraint().get().getTraversal(), T.label.getAccessor()) :
                Collections.emptySet();
    }

    private Set<String> getElementContextRelevantLabels(ElementControllerContext context) {
        Set<String> labels = getConstraintLabels(context);
        if (labels.isEmpty()) {
            // every type: a Filter entity's documents are its base's, already in the search (F51.1)
            labels = context.getElementType().equals(ElementType.vertex) ?
                    Stream.ofAll(context.getSchemaProvider().getVertexLabels())
                            .filter(label -> Stream.ofAll(context.getSchemaProvider().getVertexSchemas(label))
                                    .forAll(schema -> !schema.getFilterOf().isPresent()))
                            .toJavaSet() :
                    Stream.ofAll(context.getSchemaProvider().getEdgeLabels()).toJavaSet();
        }

        return labels;
    }

    private Set<String> getVertexContextRelevantLabels(VertexControllerContext context) {
        // currently assuming homogeneous bulk
        return Stream.ofAll(context.getBulkVertices())
                .take(1)
                .map(Element::label)
                .toJavaSet();
    }
    //endregion
}
