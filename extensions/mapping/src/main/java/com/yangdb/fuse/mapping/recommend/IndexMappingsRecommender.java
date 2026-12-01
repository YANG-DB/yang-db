package com.yangdb.fuse.mapping.recommend;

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

import com.yangdb.fuse.mapping.spi.*;
import com.yangdb.fuse.mapping.spi.Recommender.Recommendation;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Relation;

import java.util.*;
import java.util.stream.Collectors;

import static com.yangdb.fuse.mapping.spi.CheckContext.*;

/**
 * Index mapping changes for the fields the engine looks ids up by: an Event's {@code idField} and a Field
 * relationship's {@code targetIdField}. A text field is searched by its keyword sub-field when it has one (a change
 * to the index provider); otherwise future indices should map it as keyword (an index template change). A keyword
 * field without {@code doc_values} can't be aggregated, which Derived entities need.
 */
public class IndexMappingsRecommender implements Recommender {
    @Override
    public String name() {
        return "index-mappings";
    }

    @Override
    public String description() {
        return "keyword ids, keyword sub-fields and doc_values for the fields ids are looked up by";
    }

    @Override
    public List<Recommendation> recommend(CheckContext ctx) {
        List<Recommendation> out = new ArrayList<>();
        Set<String> derived = ctx.indexProvider().getEntities().stream().filter(e -> DERIVED.equals(mapping(e)))
                .map(Entity::getType).collect(Collectors.toSet());
        for (Entity e : ctx.indexProvider().getEntities()) {
            String id = idField(e);
            if (EVENT.equals(mapping(e)) && id != null && !"_id".equals(id)) {
                advise(ctx, "entity:" + e.getType(), "idField", id, ctx.indicesOf(e), false, out);
            }
        }
        for (Relation r : ctx.indexProvider().getRelations()) {
            String target = targetIdField(r);
            if (!FIELD.equals(mapping(r)) || target == null) continue;
            String[] ends = ctx.ends(r.getType());
            boolean aggregated = ends != null && derived.contains(ends[1]);
            advise(ctx, "relation:" + r.getType(), "targetIdField", target, ctx.indicesOf(r), aggregated, out);
        }
        return out;
    }

    private void advise(CheckContext ctx, String element, String key, String field, List<String> indices, boolean aggregated,
                        List<Recommendation> out) {
        List<String> text = new ArrayList<>(), withKeyword = new ArrayList<>(), noDocValues = new ArrayList<>();
        for (String i : indices) {
            Map<String, FieldInfo> fields = ctx.fields(i);
            FieldInfo f = fields.get(field);
            if (f == null) continue;                       // the fields check reports it
            if ("text".equals(f.type)) {
                FieldInfo kw = fields.get(field + ".keyword");
                (kw != null && kw.isKeyword() ? withKeyword : text).add(i);
            } else if (f.isKeyword() && !f.docValues && aggregated) {
                noDocValues.add(i);
            }
        }
        if (!withKeyword.isEmpty() && text.isEmpty()) {
            Map<String, Object> patch = new LinkedHashMap<>();
            patch.put(key, field + ".keyword");
            out.add(new Recommendation(name(), "mapping", element,
                    field + " is text, which term searches on ids miss; its keyword sub-field is exact: set " + key + " to " + field + ".keyword")
                    .fact("field", field).fact("indices", withKeyword).change(patch));
        } else if (!text.isEmpty() || !withKeyword.isEmpty()) {
            List<String> all = new ArrayList<>(text);
            all.addAll(withKeyword);
            out.add(new Recommendation(name(), "mapping", element,
                    field + " is mapped as text in " + all.size() + " of the indices. Map it as keyword in the index template, so "
                            + "future indices can be searched by id; the indices that exist need a reindex to change")
                    .fact("field", field).fact("indices", all).change(template(field, keywordMapping(false))));
        }
        if (!noDocValues.isEmpty()) {
            out.add(new Recommendation(name(), "mapping", element,
                    field + " has doc_values disabled, so it can't be aggregated, and the Derived entity it points at is read by "
                            + "aggregating it. Enable doc_values in the index template (the default for keyword fields)")
                    .fact("field", field).fact("indices", noDocValues).change(template(field, keywordMapping(true))));
        }
    }

    private static Map<String, Object> keywordMapping(boolean docValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "keyword");
        if (docValues) m.put("doc_values", true);
        return m;
    }

    /** {"mappings": {"properties": {...}}} for a dotted path: a.b becomes a: {properties: {b: ...}} */
    static Map<String, Object> template(String path, Map<String, Object> mapping) {
        Object inner = mapping;
        String[] parts = path.split("\\.");
        for (int i = parts.length - 1; i >= 0; i--) {
            Map<String, Object> props = new LinkedHashMap<>();
            props.put(parts[i], inner);
            if (i == 0) {
                inner = props;
            } else {
                Map<String, Object> obj = new LinkedHashMap<>();
                obj.put("properties", props);
                inner = obj;
            }
        }
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("properties", inner);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mappings", properties);
        return out;
    }
}
