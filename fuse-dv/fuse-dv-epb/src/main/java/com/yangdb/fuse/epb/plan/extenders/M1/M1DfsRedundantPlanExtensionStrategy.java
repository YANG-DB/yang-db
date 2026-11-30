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
     * A pattern can only start at an entity whose documents can be searched. An entity derived from a field (ROADMAP
     * F21, mapping "Derived") has no documents of its own and no vertex schema: it is reached through a relationship
     * from a searchable entity, never used as the starting point.
     */
    static boolean startsAtSearchableEntity(Plan plan, AsgQuery query, OntologyProvider ontologyProvider,
                                            GraphElementSchemaProviderFactory schemaProviderFactory) {
        if (plan.getOps().isEmpty() || !(plan.getOps().get(0) instanceof EntityOp)) {
            return true;
        }
        EEntityBase entity = ((EntityOp) plan.getOps().get(0)).getAsgEbase().geteBase();
        if (!(entity instanceof ETyped)) {
            return true;
        }
        java.util.Optional<Ontology> ontology = query.getOnt() == null ? java.util.Optional.empty() : ontologyProvider.get(query.getOnt());
        if (!ontology.isPresent()) {
            return true;
        }
        return schemaProviderFactory.get(ontology.get()).getVertexSchemas(((ETyped) entity).geteType()).iterator().hasNext();
    }
}
