package com.yangdb.fuse.epb.plan.extenders.M1;

/*-
 * #%L
 * fuse-dv-epb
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

import com.google.inject.Inject;
import com.yangdb.fuse.dispatcher.ontology.OntologyProvider;
import com.yangdb.fuse.dispatcher.epb.PlanExtensionStrategy;
import com.yangdb.fuse.epb.plan.extenders.*;
import com.yangdb.fuse.executor.ontology.GraphElementSchemaProviderFactory;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.entity.ETyped;
import com.yangdb.fuse.model.query.entity.EUntyped;
import javaslang.collection.Stream;

/**
 * Created by Roman on 22/05/2017.
 */
public class M1DfsRedundantPlanExtensionStrategy extends CompositePlanExtensionStrategy<Plan, AsgQuery> {
    //region Constructors
    @Inject
    public M1DfsRedundantPlanExtensionStrategy(
            OntologyProvider ontologyProvider,
            GraphElementSchemaProviderFactory schemaProviderFactory) {
        super();

        this.innerExtenders = Stream.<PlanExtensionStrategy<Plan, AsgQuery>>of(
                        new ChainPlanExtensionStrategy<>(
                                new CompositePlanExtensionStrategy<>(
                                        new InitialPlanGeneratorExtensionStrategy(
                                                (plan, query) -> startsAtSearchableEntity(plan, query, ontologyProvider, schemaProviderFactory)),
                                        new StepAdjacentDfsStrategy(),
                                        new OptionalOpExtensionStrategy(this)
                                ),
                                new OptionalInitialExtensionStrategy(),
                                new RedundantFilterPlanExtensionStrategy(
                                        ontologyProvider,
                                        schemaProviderFactory),
                                new RedundantSelectionFilterPlanExtensionStrategy(
                                        ontologyProvider,
                                        schemaProviderFactory)
                        )
        ).toJavaList();
    }
    //endregion

    /**
     * A pattern can only start at an entity that can be searched: one with documents (a vertex schema), or one
     * derived from a field (ROADMAP F21, mapping "Derived"), whose vertices are the distinct values of the
     * relationships that point at it (DerivedVertexSearch). An entity that is neither has no starting point. Nor has a
     * node whose listed types are some with documents and some derived: one search reads only the first (F47).
     */
    static boolean startsAtSearchableEntity(Plan plan, AsgQuery query, OntologyProvider ontologyProvider,
                                            GraphElementSchemaProviderFactory schemaProviderFactory) {
        if (plan.getOps().isEmpty() || !(plan.getOps().get(0) instanceof EntityOp)) {
            return true;
        }
        EEntityBase entity = ((EntityOp) plan.getOps().get(0)).getAsgEbase().geteBase();
        boolean listsTypes = entity instanceof EUntyped && !((EUntyped) entity).getvTypes().isEmpty();
        if (!(entity instanceof ETyped) && !listsTypes) {
            return true;
        }
        java.util.Optional<Ontology> ontology = query.getOnt() == null ? java.util.Optional.empty() : ontologyProvider.get(query.getOnt());
        if (!ontology.isPresent()) {
            return true;
        }
        com.yangdb.fuse.unipop.schemaProviders.GraphElementSchemaProvider schema = schemaProviderFactory.get(ontology.get());
        if (listsTypes) {
            java.util.Set<String> types = ((EUntyped) entity).getvTypes();
            return com.yangdb.fuse.unipop.controller.discrete.DerivedVertexSearch.onlyDerived(schema, types)
                    || types.stream().noneMatch(type -> com.yangdb.fuse.unipop.controller.discrete.DerivedVertexSearch.isDerived(schema, type));
        }
        String type = ((ETyped) entity).geteType();
        // documents of its own, or derived from a field: found through the relationships that point at it (F21.4)
        return schema.getVertexSchemas(type).iterator().hasNext()
                || com.yangdb.fuse.unipop.controller.discrete.DerivedVertexSearch.isDerived(schema, type);
    }
}
