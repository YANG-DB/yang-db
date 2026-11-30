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

import java.util.ArrayList;
import java.util.List;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;
import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * An Event entity's ids identify its documents: every document has one (WARNING with the number that don't: they
 * can't be reached), and no two documents share one (ERROR below {@code uniqueShare}: documents would merge into one
 * vertex; WARNING for a few duplicates).
 */
public class UniqueIdsCheck implements MappingCheck {
    @Override
    public String name() {
        return "unique-ids";
    }

    @Override
    public String description() {
        return "an Event entity's id field is in every document, with a different value in each";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            String id = idField(e);
            if (!EVENT.equals(mapping(e)) || id == null || "_id".equals(id)) continue;
            List<String> indices = ctx.resolve(indexNames(e.getPartition(), e.getProps()));
            if (indices.isEmpty() || indices.stream().anyMatch(i -> {
                FieldInfo f = ctx.fields(i).get(id);
                return f == null || !f.isAggregatable();
            })) continue;   // the fields check reports it
            String joined = String.join(",", indices);
            long docs = ctx.count(joined);
            FieldStats st = ctx.stats(joined, id);
            if (docs == 0 || st == null) continue;
            String element = "entity:" + e.getType();
            if (st.present < docs) {
                out.add(ctx.finding(WARNING, element, (docs - st.present) + " of " + docs + " documents have no " + id + ": they can't be reached as " + e.getType())
                        .fact("documents", docs).fact("withId", st.present));
            }
            if (st.present > 0 && st.distinct < st.present) {
                double share = (double) st.distinct / st.present;
                out.add(ctx.finding(share < ctx.settings().uniqueShare ? ERROR : WARNING, element,
                        String.format("%s is not unique: %d distinct values in %d documents; documents with the same %s are one %s",
                                id, st.distinct, st.present, id, e.getType()))
                        .fact("distinct", st.distinct).fact("withId", st.present).fact("share", Math.round(share * 1000) / 1000.0));
            }
        }
        return out;
    }
}
