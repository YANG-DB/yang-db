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

import com.yangdb.fuse.mapping.spi.CheckContext;
import com.yangdb.fuse.mapping.spi.FieldInfo;
import com.yangdb.fuse.mapping.spi.FieldStats;
import com.yangdb.fuse.mapping.spi.MappingCheck;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Redundant;
import com.yangdb.fuse.model.schema.Relation;

import java.util.*;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;
import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * A Derived entity exists through its Field relationships:
 * <ul>
 *   <li>at least one Field relationship points at it (ERROR: it would have no vertices);</li>
 *   <li>each source field has at most 10,000 distinct values, the most a query starting at the entity reads
 *   (WARNING: the rest are not found from there);</li>
 *   <li>each property read from a source document has one value per entity: the share of entities with one value,
 *   below {@code dependencyShare} a WARNING (the first document's value is shown), else INFO.</li>
 * </ul>
 */
public class DerivedEntitiesCheck implements MappingCheck {
    /** DerivedVertexSearch.MAX_VALUES: the distinct values read per relationship when a query starts at the entity */
    public static final int MAX_VALUES = 10000;

    @Override
    public String name() {
        return "derived";
    }

    @Override
    public String description() {
        return "derived entities have sources, fit the 10,000-value limit, and properties with one value each";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            if (!DERIVED.equals(mapping(e))) continue;
            String element = "entity:" + e.getType();
            List<Relation> sources = ctx.fieldRelationsTo(e.getType());
            if (sources.isEmpty()) {
                out.add(ctx.finding(ERROR, element, e.getType() + " is Derived, but no Field relationship points at it: it would have no vertices"));
                continue;
            }
            for (Relation r : sources) {
                String field = targetIdField(r);
                List<String> indices = ctx.resolve(indexNames(r.getPartition(), r.getProps()));
                if (field == null || indices.isEmpty() || !aggregatable(ctx, indices, field)) continue;
                String joined = String.join(",", indices);
                FieldStats st = ctx.stats(joined, field);
                if (st != null && st.distinct > MAX_VALUES) {
                    out.add(ctx.finding(WARNING, element, String.format("%s has %d distinct values in %s; a query starting at %s reads %d of them",
                            field, st.distinct, joined, e.getType(), MAX_VALUES)).fact("distinct", st.distinct));
                }
                List<String> fields = new ArrayList<>();
                for (Redundant red : r.getRedundant()) {
                    if (aggregatable(ctx, indices, red.getRedundantName())) fields.add(red.getRedundantName());
                }
                if (fields.isEmpty()) continue;
                Map<String, Double> shares = ctx.evidence().determined(joined, field, fields, ctx.settings().dependencyBuckets);
                for (Redundant red : r.getRedundant()) {
                    Double share = shares.get(red.getRedundantName());
                    if (share == null) continue;
                    String p = "property:" + e.getType() + "." + red.getName();
                    if (share < ctx.settings().dependencyShare) {
                        out.add(ctx.finding(WARNING, p, String.format("%s has one value for %.0f%% of the %s values sampled (from %s by %s); for the others the first document's value is shown",
                                red.getRedundantName(), 100 * share, e.getType(), r.getType(), field)).fact("consistency", Math.round(share * 1000) / 1000.0));
                    }
                }
            }
        }
        return out;
    }

    private static boolean aggregatable(CheckContext ctx, List<String> indices, String field) {
        return indices.stream().allMatch(i -> {
            FieldInfo f = ctx.fields(i).get(field);
            return f != null && f.isAggregatable();
        });
    }
}
