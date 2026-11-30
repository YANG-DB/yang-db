package com.yangdb.fuse.mapping.core;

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

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.mapping.draft.*;
import com.yangdb.fuse.model.ontology.Ontology;
import com.yangdb.fuse.model.schema.IndexProvider;

import java.util.*;

/**
 * The draft as the documents {@code POST /fuse/catalog/ontology} and {@code POST /fuse/catalog/indexProvider} take.
 * Both are written as JSON first, in the format of the hand-written ones (examples/flights/event, examples/otel, the
 * Dragons provider), then read into the model classes, so what is suggested is exactly what can be registered.
 */
public class DraftWriter {
    private static final ObjectMapper MAPPER = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public Ontology ontology(String name, Draft draft, List<String> notes) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("ont", name);
        Map<String, String> propertyTypes = new LinkedHashMap<>();
        List<Object> entityTypes = new ArrayList<>();
        for (DraftEntity e : draft.entities) {
            e.properties.forEach((p, ref) -> type(propertyTypes, p, ref.type, notes));
            entityTypes.add(map("eType", e.type, "name", e.type, "metadata", Arrays.asList("id", "type"),
                    "properties", new ArrayList<>(e.properties.keySet())));
        }
        List<Object> relationshipTypes = new ArrayList<>();
        for (DraftRelation r : draft.relations) {
            r.properties.forEach((p, ref) -> type(propertyTypes, p, ref.type, notes));
            List<Object> pairs = new ArrayList<>();
            r.pairs.forEach(p -> pairs.add(map("eTypeA", p.a, "eTypeB", p.b)));
            relationshipTypes.add(map("rType", r.type, "name", r.type, "directional", true, "ePairs", pairs,
                    "metadata", Arrays.asList("id", "type"), "properties", new ArrayList<>(r.properties.keySet())));
        }
        o.put("entityTypes", entityTypes);
        o.put("relationshipTypes", relationshipTypes);
        List<Object> properties = new ArrayList<>();
        properties.add(map("pType", "id", "name", "id", "type", "string"));
        properties.add(map("pType", "type", "name", "type", "type", "string"));
        propertyTypes.forEach((p, t) -> { if (!p.equals("id") && !p.equals("type")) properties.add(map("pType", p, "name", p, "type", t)); });
        o.put("properties", properties);
        return MAPPER.convertValue(o, Ontology.class);
    }

    public IndexProvider indexProvider(String name, Draft draft) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("ontology", name);
        List<Object> entities = new ArrayList<>();
        for (DraftEntity e : draft.entities) {
            if (e.kind == DraftEntity.Kind.NESTED) continue;   // written inside its parent, and on its own below
            entities.add(entity(e, draft));
        }
        draft.entities.stream().filter(e -> e.kind == DraftEntity.Kind.NESTED).forEach(e -> entities.add(entity(e, draft)));
        p.put("entities", entities);
        List<Object> relations = new ArrayList<>();
        draft.relations.forEach(r -> relations.add(relation(r)));
        p.put("relations", relations);
        return MAPPER.convertValue(p, IndexProvider.class);
    }

    private Map<String, Object> entity(DraftEntity e, Draft draft) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", e.type);
        m.put("partition", e.partition.kind);
        switch (e.kind) {
            case INDEX:
                m.put("mapping", "Index");
                m.put("props", props(e.partition, e.indices));
                List<Object> nested = new ArrayList<>();
                draft.entities.stream().filter(n -> n.kind == DraftEntity.Kind.NESTED && e.type.equals(n.nestedIn))
                        .forEach(n -> nested.add(entity(n, draft)));
                m.put("nested", nested);
                break;
            case NESTED:
                m.put("mapping", "child");
                m.put("props", props(e.partition, e.indices));
                m.put("nested", Collections.emptyList());
                break;
            case EVENT:
                m.put("mapping", "Event");
                m.put("idField", e.idField);
                m.put("props", props(e.partition, e.indices));
                Map<String, String> renamed = new LinkedHashMap<>();
                e.properties.forEach((prop, ref) -> { if (!prop.equals(ref.field)) renamed.put(prop, ref.field); });
                if (!renamed.isEmpty()) m.put("fields", renamed);
                break;
            case DERIVED:
                m.put("mapping", "Derived");
                m.put("props", props(e.partition, Collections.emptyList()));
                break;
        }
        return m;
    }

    private Map<String, Object> relation(DraftRelation r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", r.type);
        m.put("partition", r.partition.kind);
        m.put("symmetric", r.symmetric);
        m.put("mapping", r.kind == DraftRelation.Kind.FIELD ? "Field" : "child");
        if (r.kind == DraftRelation.Kind.FIELD) m.put("targetIdField", r.targetIdField);
        m.put("props", props(r.partition, r.indices));
        List<Object> redundant = new ArrayList<>();
        r.redundant.forEach((name, ref) -> redundant.add(map("side", ref.sides, "name", name, "redundant_name", ref.field, "type", ref.type)));
        m.put("redundant", redundant);
        m.put("nested", Collections.emptyList());
        return m;
    }

    private static Map<String, Object> props(Partition partition, List<String> values) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("values", new ArrayList<>(values));
        if (partition.isTime()) {
            props.put("partition.field", partition.field);
            props.put("prefix", partition.prefix);
            props.put("index.format", partition.indexFormat);
            props.put("date.format", "yyyy");
        }
        return props;
    }

    private static void type(Map<String, String> types, String property, String type, List<String> notes) {
        String before = types.putIfAbsent(property, type);
        if (before != null && !before.equals(type)) {
            notes.add("property " + property + " is " + before + " in one place and " + type + " in another: " + before + " is used");
        }
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
