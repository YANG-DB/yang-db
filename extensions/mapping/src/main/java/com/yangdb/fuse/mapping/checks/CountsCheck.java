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
import com.yangdb.fuse.model.schema.IndexProviderRules;
import com.yangdb.fuse.model.schema.Relation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;
import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * What the graph will hold, as INFO: documents per Event entity and per index of YANG-DB's layout, distinct values per
 * Derived entity, documents with a value per Field relationship. A type with none is a WARNING: queries over it
 * return nothing.
 */
public class CountsCheck implements MappingCheck {
    @Override
    public String name() {
        return "counts";
    }

    @Override
    public String description() {
        return "how many vertices and relationships each type will have";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            String element = "entity:" + e.getType();
            if (DERIVED.equals(mapping(e))) {
                long most = 0;
                for (Relation r : ctx.fieldRelationsTo(e.getType())) {
                    List<String> indices = ctx.resolve(indexNames(r.getPartition(), r.getProps()));
                    String field = targetIdField(r);
                    if (field == null || indices.isEmpty() || !aggregatable(ctx, indices, field)) continue;
                    FieldStats st = ctx.stats(String.join(",", indices), field);
                    if (st != null) most = Math.max(most, st.distinct);
                }
                report(ctx, out, element, most, "about %d distinct values (the largest source)");
            } else if (!"nested".equals(e.getPartition()) && !IndexProviderRules.isFilter(e)) {
                List<String> indices = ctx.resolve(indexNames(e.getPartition(), e.getProps()));
                if (indices.isEmpty()) continue;
                report(ctx, out, element, ctx.count(String.join(",", indices)), "%d documents");
            }
        }
        for (Relation r : ctx.indexProvider().getRelations()) {
            if (!FIELD.equals(mapping(r))) continue;
            List<String> indices = ctx.resolve(indexNames(r.getPartition(), r.getProps()));
            String field = targetIdField(r);
            if (field == null || indices.isEmpty() || !aggregatable(ctx, indices, field)) continue;
            FieldStats st = ctx.stats(String.join(",", indices), field);
            if (st != null) report(ctx, out, "relation:" + r.getType(), st.present, "%d documents with " + field);
        }
        return out;
    }

    private static void report(CheckContext ctx, List<CheckResult> out, String element, long n, String format) {
        out.add(ctx.finding(n == 0 ? WARNING : INFO, element, String.format(format, n) + (n == 0 ? ": queries over it return nothing" : ""))
                .fact("count", n));
    }

    private static boolean aggregatable(CheckContext ctx, List<String> indices, String field) {
        return indices.stream().allMatch(i -> {
            FieldInfo f = ctx.fields(i).get(field);
            return f != null && f.isAggregatable();
        });
    }
}
