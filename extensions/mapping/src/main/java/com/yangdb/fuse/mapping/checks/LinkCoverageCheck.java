package com.yangdb.fuse.mapping.checks;

/*-
 * #%L
 * fuse-extension-mapping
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

import com.yangdb.fuse.mapping.spi.Bucket;
import com.yangdb.fuse.mapping.spi.CheckContext;
import com.yangdb.fuse.mapping.spi.FieldInfo;
import com.yangdb.fuse.mapping.spi.MappingCheck;
import com.yangdb.fuse.model.ontology.RelationshipType;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Relation;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;
import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * A Field relationship to an Event entity points at documents that exist: of a sample of the target-id field's
 * values, the share that are the target's ids. Below {@code linkCoverage}, a WARNING with examples of dangling values
 * (traversals from them find nothing); otherwise INFO with the share. Relationships to Derived entities always
 * resolve: their values are the ids.
 */
public class LinkCoverageCheck implements MappingCheck {
    @Override
    public String name() {
        return "link-coverage";
    }

    @Override
    public String description() {
        return "Field relationships to Event entities point at documents that exist";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        Map<String, Entity> entities = ctx.indexProvider().getEntities().stream().collect(Collectors.toMap(Entity::getType, e -> e, (a, b) -> a));
        for (Relation r : ctx.indexProvider().getRelations()) {
            String field = targetIdField(r);
            if (!FIELD.equals(mapping(r)) || field == null) continue;
            List<String> sources = ctx.resolve(indexNames(r.getPartition(), r.getProps()));
            if (sources.isEmpty() || sources.stream().anyMatch(i -> {
                FieldInfo f = ctx.fields(i).get(field);
                return f == null || !f.isAggregatable();
            })) continue;
            for (String targetType : targets(ctx, r.getType())) {
                Entity target = entities.get(targetType);
                if (target == null || !EVENT.equals(mapping(target)) || idField(target) == null || "_id".equals(idField(target))) continue;
                List<String> targetIndices = ctx.resolve(indexNames(target.getPartition(), target.getProps()));
                // the target's id must be aggregatable to count matches; the fields check reports it when it isn't
                if (targetIndices.isEmpty() || !ctx.aggregatableEverywhere(targetIndices, idField(target))) continue;
                List<String> sample = ctx.evidence().terms(String.join(",", sources), field, ctx.settings().sampleValues, Collections.emptyMap())
                        .stream().map(Bucket::keyAsString).collect(Collectors.toList());
                if (sample.isEmpty()) continue;
                long found = ctx.evidence().distinctMatching(String.join(",", targetIndices), idField(target), sample);
                double share = (double) found / sample.size();
                String element = "relation:" + r.getType();
                if (share < ctx.settings().linkCoverage) {
                    Set<String> foundSome = new HashSet<>();
                    List<String> dangling = new ArrayList<>();
                    for (String v : sample) {
                        if (dangling.size() >= 5) break;
                        if (ctx.evidence().distinctMatching(String.join(",", targetIndices), idField(target), Collections.singletonList(v)) == 0) dangling.add(v);
                        else foundSome.add(v);
                    }
                    out.add(ctx.finding(WARNING, element, String.format("%.0f%% of the sampled %s values are %s ids: traversals from the others find nothing",
                            100 * share, field, targetType)).fact("coverage", Math.round(share * 1000) / 1000.0).fact("sampled", sample.size()).fact("dangling", dangling));
                } else {
                    out.add(ctx.finding(INFO, element, String.format("%.0f%% of the sampled %s values are %s ids", 100 * share, field, targetType))
                            .fact("coverage", Math.round(share * 1000) / 1000.0).fact("sampled", sample.size()));
                }
            }
        }
        return out;
    }

    private static Set<String> targets(CheckContext ctx, String relation) {
        return ctx.ontology().getRelationshipTypes().stream().filter(t -> t.getrType().equals(relation))
                .flatMap(t -> t.getePairs().stream()).map(p -> p.geteTypeB()).collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
