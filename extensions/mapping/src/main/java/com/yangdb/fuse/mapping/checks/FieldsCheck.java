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
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Redundant;
import com.yangdb.fuse.model.schema.Relation;

import java.util.*;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;
import static com.yangdb.fuse.mapping.spi.MappingCheck.CheckResult.Severity.*;

/**
 * The fields the mapping reads exist, in every index it reads them from, with a type the engine can search:
 * <ul>
 *   <li>an Event entity's {@code idField} and a Field relationship's {@code targetIdField}: present (ERROR) and
 *   keyword (ERROR for text: term searches on analysed text miss; WARNING for other types);</li>
 *   <li>properties read from a field ({@code fields} renames, or the property's own name), and redundant fields:
 *   present (WARNING: the property would be empty);</li>
 *   <li>a field with different types in the indices of one type (WARNING).</li>
 * </ul>
 */
public class FieldsCheck implements MappingCheck {
    @Override
    public String name() {
        return "fields";
    }

    @Override
    public String description() {
        return "the fields the mapping reads exist, with types the engine can search";
    }

    @Override
    public List<CheckResult> check(CheckContext ctx) {
        List<CheckResult> out = new ArrayList<>();
        for (Entity e : ctx.indexProvider().getEntities()) {
            if (!EVENT.equals(mapping(e))) continue;
            String element = "entity:" + e.getType();
            List<String> indices = ctx.resolve(indexNames(e.getPartition(), e.getProps()));
            if (indices.isEmpty()) continue;   // the indices check reports it
            String id = idField(e);
            if (id == null || id.isEmpty()) {
                out.add(ctx.finding(ERROR, element, "an Event entity needs an idField"));
            } else if (!"_id".equals(id)) {
                key(ctx, out, element, indices, id, "idField");
            }
            Map<String, String> renamed = renamed(e);
            for (String property : ctx.ontologyProperties(e.getType())) {
                String field = renamed.getOrDefault(property, property);
                if (property.equals("id") || property.equals("type")) continue;
                List<String> missing = missing(ctx, indices, field);
                if (!missing.isEmpty()) {
                    out.add(ctx.finding(WARNING, "property:" + e.getType() + "." + property,
                            "reads " + field + (renamed.containsKey(property) ? " (renamed)" : "") + ", which " + missing + " lack: the property will be empty there")
                            .fact("field", field).fact("indices", missing));
                }
            }
        }
        for (Relation r : ctx.indexProvider().getRelations()) {
            if (!FIELD.equals(mapping(r))) continue;
            String element = "relation:" + r.getType();
            List<String> indices = ctx.resolve(indexNames(r.getPartition(), r.getProps()));
            if (indices.isEmpty()) continue;
            String target = targetIdField(r);
            if (target == null || target.isEmpty()) {
                out.add(ctx.finding(ERROR, element, "a Field relationship needs a targetIdField"));
                continue;
            }
            key(ctx, out, element, indices, target, "targetIdField");
            for (Redundant red : r.getRedundant()) {
                List<String> missing = missing(ctx, indices, red.getRedundantName());
                if (!missing.isEmpty()) {
                    out.add(ctx.finding(WARNING, element, "the redundant property " + red.getName() + " reads " + red.getRedundantName()
                            + ", which " + missing + " lack").fact("field", red.getRedundantName()));
                }
            }
        }
        return out;
    }

    /** an id or target-id field: present everywhere, one type, keyword */
    private static void key(CheckContext ctx, List<CheckResult> out, String element, List<String> indices, String field, String role) {
        List<String> missing = missing(ctx, indices, field);
        if (!missing.isEmpty()) {
            out.add(ctx.finding(ERROR, element, "the " + role + " " + field + " is not in the mapping of " + missing)
                    .fact("field", field).fact("indices", missing));
            return;
        }
        Set<String> types = new TreeSet<>();
        indices.forEach(i -> types.add(ctx.fields(i).get(field).type));
        if (types.size() > 1) {
            out.add(ctx.finding(WARNING, element, "the " + role + " " + field + " has different types in these indices: " + types)
                    .fact("types", types));
        }
        if (types.contains("text")) {
            out.add(ctx.finding(ERROR, element, "the " + role + " " + field + " is a text field: term searches on analysed text miss ids;"
                    + " map it as keyword (or use its keyword sub-field)").fact("field", field));
        } else if (!types.equals(Collections.singleton("keyword"))) {
            out.add(ctx.finding(WARNING, element, "the " + role + " " + field + " is " + types + ", not keyword: ids are matched as strings")
                    .fact("field", field));
        }
    }

    private static List<String> missing(CheckContext ctx, List<String> indices, String field) {
        List<String> out = new ArrayList<>();
        for (String i : indices) {
            Map<String, FieldInfo> f = ctx.fields(i);
            if (!f.containsKey(field)) out.add(i);
        }
        return out;
    }
}
