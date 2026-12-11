package com.yangdb.fuse.epb.plan.validation;

/*-
 * #%L
 * fuse-dv-epb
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

import com.yangdb.fuse.dispatcher.epb.PlanValidator;
import com.yangdb.fuse.model.asgQuery.AsgEBase;
import com.yangdb.fuse.model.asgQuery.AsgQuery;
import com.yangdb.fuse.model.asgQuery.AsgQueryUtil;
import com.yangdb.fuse.model.execution.plan.PlanOp;
import com.yangdb.fuse.model.execution.plan.composite.Plan;
import com.yangdb.fuse.model.execution.plan.entity.EntityOp;
import com.yangdb.fuse.model.query.EBase;
import com.yangdb.fuse.model.query.entity.EEntityBase;
import com.yangdb.fuse.model.query.properties.EPropGroup;
import com.yangdb.fuse.model.query.properties.constraint.KnnValue;
import com.yangdb.fuse.model.validation.ValidationResult;

import java.util.Optional;

/**
 * ROADMAP F16: a pattern with a knn condition starts at the knn node. Its k nearest are found by one scoring search of
 * size k, the exact k nearest overall; reached through a hop instead, the condition would only filter the hop's
 * targets by the k nearest of each shard. A plan starting elsewhere is invalid, so the planner picks the knn node.
 */
public class KnnStartPlanValidator implements PlanValidator<Plan, AsgQuery> {
    @Override
    public ValidationResult isPlanValid(Plan plan, AsgQuery query) {
        if (plan == null || plan.getOps().isEmpty() || !(plan.getOps().get(0) instanceof EntityOp)) {
            return ValidationResult.OK;
        }
        Optional<Integer> knnNode = knnNode(query);
        if (!knnNode.isPresent()) {
            return ValidationResult.OK;
        }
        PlanOp first = plan.getOps().get(0);
        if (((EntityOp) first).getAsgEbase().geteNum() == knnNode.get()) {
            return ValidationResult.OK;
        }
        return new ValidationResult(false, getClass().getSimpleName(),
                "F16: the plan must start at the knn node " + knnNode.get() + ", not " + ((EntityOp) first).getAsgEbase().geteNum());
    }

    /** the eNum of the entity whose property group holds a knn condition */
    static Optional<Integer> knnNode(AsgQuery query) {
        if (query == null) {
            return Optional.empty();
        }
        for (AsgEBase<EPropGroup> group : AsgQueryUtil.<EPropGroup>elements(query, EPropGroup.class)) {
            if (group.geteBase().getProps().stream().anyMatch(p -> KnnValue.isKnn(p.getCon()))) {
                Optional<AsgEBase<EBase>> entity = AsgQueryUtil.ancestor(group, EEntityBase.class);
                if (entity.isPresent()) {
                    return Optional.of(entity.get().geteNum());
                }
            }
        }
        return Optional.empty();
    }
}
