package com.yangdb.fuse.unipop.schemaProviders;

/*-
 * #%L
 * fuse-dv-unipop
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

import com.yangdb.fuse.unipop.controller.utils.map.MapHelper;
import javaslang.collection.Stream;

import java.util.*;

/**
 * Where a vertex's id and properties live in its documents, when that differs from the defaults (the document
 * {@code _id}, and a field named after each property): the vertex schema's {@code idField} and its renamed
 * properties ({@link GraphElementPropertySchema.Field}). ROADMAP F21, existing event indices.
 */
public final class SchemaFields {
    private SchemaFields() {
    }

    public static List<GraphVertexSchema> vertexSchemas(GraphElementSchemaProvider provider, Iterable<String> labels) {
        List<GraphVertexSchema> schemas = new ArrayList<>();
        for (String label : labels) {
            provider.getVertexSchemas(label).forEach(schemas::add);
        }
        return schemas;
    }

    /** the id field shared by all the schemas, if every one of them has the same one */
    public static Optional<String> idField(List<GraphVertexSchema> schemas) {
        Set<Optional<String>> fields = Stream.ofAll(schemas).map(GraphVertexSchema::getIdField).toJavaSet();
        return fields.size() == 1 ? fields.iterator().next() : Optional.empty();
    }

    /** property name -> document field, for the renamed properties of the schemas */
    public static Map<String, String> renames(Iterable<GraphVertexSchema> schemas) {
        Map<String, String> renames = new HashMap<>();
        for (GraphVertexSchema schema : schemas) {
            for (GraphElementPropertySchema property : schema.getProperties()) {
                if (property instanceof GraphElementPropertySchema.Field) {
                    renames.putIfAbsent(property.getName(), ((GraphElementPropertySchema.Field) property).getField());
                }
            }
        }
        return renames;
    }

    /**
     * A document's properties under their property names: each renamed property gets the value of its field. The
     * field itself is kept too, so nothing that read it before stops finding it.
     */
    public static Map<String, Object> rename(GraphVertexSchema schema, Map<String, Object> source) {
        Map<String, String> renames = renames(Collections.singletonList(schema));
        if (renames.isEmpty()) {
            return source;
        }
        Map<String, Object> properties = new HashMap<>(source);
        renames.forEach((property, field) -> {
            if (source.containsKey(field)) {
                properties.put(property, source.get(field));
            } else {
                // a path into an object (resource.service), or a multi-field (name.keyword: name's value)
                List<Object> values = MapHelper.values(source, field);
                if (!values.isEmpty()) properties.put(property, values.size() == 1 ? values.get(0) : values);
            }
        });
        return properties;
    }

    /** the vertex id of a document: its id field's value, or the document {@code _id} */
    public static Object id(GraphVertexSchema schema, Object documentId, Map<String, Object> source) {
        if (schema.getIdField().isPresent()) {
            // by path: an id inside an object, or a keyword sub-field (userId.keyword: userId's value)
            Optional<Object> value = MapHelper.value(source, schema.getIdField().get());
            if (value.isPresent()) return value.get().toString();
        }
        return documentId;
    }
}
