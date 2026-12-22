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
import com.yangdb.fuse.mapping.spi.MappingCheck;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.IndexProviderRules;
import com.yangdb.fuse.model.schema.Relation;

import java.util.ArrayList;
import java.util.List;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;
import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * Every type that reads documents names indices that exist: an Event entity's and a Field relationship's indices
 * must match at least one index (ERROR); YANG-DB's own layout may have empty partitions, but not only (WARNING when
 * nothing matches or nothing is stored). Derived and nested entities read their source's documents.
 */
public class IndicesCheck implements MappingCheck {
    @Override
    public String name() {
        return "indices";
    }

    @Override
    public String description() {
        return "every type's indices exist and hold documents";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            // a Filter entity reads its base's indices (F51.1): the filters check covers it
            if (DERIVED.equals(mapping(e)) || "nested".equals(e.getPartition()) || IndexProviderRules.isFilter(e)) continue;
            check(ctx, out, "entity:" + e.getType(), indexNames(e.getPartition(), e.getProps()), EVENT.equals(mapping(e)));
        }
        for (Relation r : ctx.indexProvider().getRelations()) {
            if ("nested".equals(r.getPartition())) continue;
            check(ctx, out, "relation:" + r.getType(), indexNames(r.getPartition(), r.getProps()), FIELD.equals(mapping(r)));
        }
        return out;
    }

    private static void check(CheckContext ctx, List<CheckResult> out, String element, List<String> names, boolean existing) {
        if (names.isEmpty()) {
            out.add(ctx.finding(ERROR, element, "no indices are named (props.values is empty)"));
            return;
        }
        List<String> found = ctx.resolve(names);
        if (found.isEmpty()) {
            out.add(ctx.finding(existing ? ERROR : WARNING, element, "no index matches " + names
                    + (existing ? "" : ": initialising the ontology would create it")).fact("names", names));
            return;
        }
        long docs = ctx.count(String.join(",", found));
        if (docs == 0) {
            out.add(ctx.finding(WARNING, element, "the indices " + found + " hold no documents").fact("indices", found));
        }
    }
}
