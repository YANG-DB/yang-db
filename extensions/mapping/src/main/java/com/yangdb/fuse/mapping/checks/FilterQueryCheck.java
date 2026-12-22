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
import com.yangdb.fuse.mapping.spi.MappingCheck;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.FilterQuery;
import com.yangdb.fuse.model.schema.IndexProvider;
import com.yangdb.fuse.model.schema.IndexProviderRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * Filter entities (ROADMAP F51.1): the rules every engine applies at registration ({@link IndexProviderRules}: a
 * known base with documents, a query on the allow-list, nothing of the base's repeated), and every document field the
 * query names exists in the base's indices (ERROR when no index has it: the entity would be empty; WARNING when some
 * lack it).
 */
public class FilterQueryCheck implements MappingCheck {
    @Override
    public String name() {
        return "filters";
    }

    @Override
    public String description() {
        return "every Filter entity's base and query are valid, and the fields its query reads exist";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        if (ctx.indexProvider().getEntities().stream().noneMatch(IndexProviderRules::isFilter)) {
            return out;
        }
        try {
            IndexProviderRules.validate(new IndexProvider(ctx.indexProvider()), "unknown");
        } catch (FuseError.FuseErrorException e) {
            out.add(ctx.finding(ERROR, "indexProvider", e.getError().getErrorDescription()));
            return out;
        }
        for (Entity e : ctx.indexProvider().getEntities()) {
            if (!IndexProviderRules.isFilter(e)) continue;
            String element = "entity:" + e.getType();
            Optional<Entity> base = ctx.indexProvider().getEntities().stream()
                    .filter(b -> b.getType().equals(IndexProviderRules.of(e))).findFirst();
            if (!base.isPresent()) continue;   // validate reported it
            List<String> indices = ctx.indicesOf(base.get());
            if (indices.isEmpty()) continue;   // the indices check reports the base
            for (String field : FilterQuery.fields(IndexProviderRules.query(e))) {
                List<String> missing = new ArrayList<>();
                for (String index : indices) {
                    Map<String, FieldInfo> fields = ctx.fields(index);
                    if (fields == null || !fields.containsKey(field)) missing.add(index);
                }
                if (missing.size() == indices.size()) {
                    out.add(ctx.finding(ERROR, element, "the query reads " + field + ", which no index of "
                            + base.get().getType() + " has: the entity would be empty").fact("field", field).fact("indices", missing));
                } else if (!missing.isEmpty()) {
                    out.add(ctx.finding(WARNING, element, "the query reads " + field + ", which " + missing + " lack")
                            .fact("field", field).fact("indices", missing));
                }
            }
        }
        return out;
    }
}
