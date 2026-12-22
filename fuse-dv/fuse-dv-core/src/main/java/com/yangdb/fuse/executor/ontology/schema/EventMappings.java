package com.yangdb.fuse.executor.ontology.schema;

/*-
 * #%L
 * fuse-dv-core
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

import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.schema.Entity;
import com.yangdb.fuse.model.schema.Relation;

import java.util.Map;

/**
 * Index-provider mapping kinds for indices that already exist and aren't shaped for YANG-DB (ROADMAP F21,
 * docs/revival/F21_EVENT_INDICES.md), set with {@code "mapping"} on an entity or relation:
 * <ul>
 *   <li>{@code "Event"} (entity): one vertex per document of an existing index ({@code props.values}). The documents
 *       carry no {@code type} field; the entity's {@code idField} must exist in each of them, which is how they are
 *       matched, and it holds the vertex id. {@code "fields"} maps property names to
 *       differently named document fields.</li>
 *   <li>{@code "Derived"} (entity): no documents of its own. It exists only as the end of a {@code Field}
 *       relationship, its id read from the relationship's {@code targetIdField}, its properties from the
 *       relationship's {@code entityB} redundant fields.</li>
 *   <li>{@code "Field"} (relation): stored in the document of its source entity (the ontology pair's {@code eTypeA}),
 *       once; the target id is in {@code targetIdField}. Usable from both ends.</li>
 *   <li>{@code "Filter"} (entity, ROADMAP F51.1): the documents of another entity ({@code "of"}) that match an
 *       OpenSearch query ({@code "query"}), with the base's indices, id field and fields. See
 *       {@link com.yangdb.fuse.model.schema.IndexProviderRules} for its rules.</li>
 * </ul>
 * None of them creates templates or indices: the index is the user's.
 */
public final class EventMappings {
    public static final String EVENT = "event";
    public static final String DERIVED = "derived";
    public static final String FIELD = "field";
    public static final String ID_FIELD = "idField";
    public static final String TARGET_ID_FIELD = "targetIdField";
    public static final String FIELDS = "fields";

    private EventMappings() {
    }

    public static boolean isEvent(Entity entity) {
        return EVENT.equalsIgnoreCase(entity.getMapping());
    }

    public static boolean isDerived(Entity entity) {
        return DERIVED.equalsIgnoreCase(entity.getMapping());
    }

    public static boolean isFilter(Entity entity) {
        return com.yangdb.fuse.model.schema.IndexProviderRules.isFilter(entity);
    }

    /**
     * F51.1: a loader writes a Filter entity's documents as its base's: the base's index, type and stored end types.
     * Loading under the Filter entity's type is refused.
     */
    public static Entity loadable(Entity entity) {
        if (isFilter(entity)) {
            throw new FuseError.FuseErrorException(new FuseError.Refusal("Load error", "entity " + entity.getType()
                    + " is a Filter entity of " + com.yangdb.fuse.model.schema.IndexProviderRules.of(entity)
                    + ": load its documents as " + com.yangdb.fuse.model.schema.IndexProviderRules.of(entity)));
        }
        return entity;
    }

    public static boolean isField(Relation relation) {
        return FIELD.equalsIgnoreCase(relation.getMapping());
    }

    /** mapped onto an index that already exists: no template, no index creation */
    public static boolean isExisting(Entity entity) {
        return isEvent(entity) || isDerived(entity) || isFilter(entity);
    }

    public static boolean isExisting(Relation relation) {
        return isField(relation);
    }

    public static String idField(Entity entity) {
        return required(entity.getAdditionalProperties(), ID_FIELD, "entity " + entity.getType());
    }

    /**
     * an Event entity's renamed properties, {@code "fields": {"price": "AvgTicketPrice"}}: ontology property name ->
     * document field. Empty when the properties are named like their fields.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, String> fields(Entity entity) {
        Object fields = entity.getAdditionalProperties() == null ? null : entity.getAdditionalProperties().get(FIELDS);
        if (fields == null) {
            return java.util.Collections.emptyMap();
        }
        if (!(fields instanceof Map)) {
            throw new FuseError.FuseErrorException(new FuseError("Index provider error",
                    "entity " + entity.getType() + ": \"" + FIELDS + "\" must map property names to field names"));
        }
        Map<String, String> result = new java.util.LinkedHashMap<>();
        ((Map<Object, Object>) fields).forEach((property, field) -> result.put(property.toString(), field.toString()));
        return result;
    }

    public static String targetIdField(Relation relation) {
        return required(relation.getAdditionalProperties(), TARGET_ID_FIELD, "relation " + relation.getType());
    }

    private static String required(Map<String, Object> properties, String key, String owner) {
        Object value = properties == null ? null : properties.get(key);
        if (value == null || value.toString().isEmpty()) {
            throw new FuseError.FuseErrorException(new FuseError("Index provider error",
                    owner + " needs \"" + key + "\" for its mapping kind"));
        }
        return value.toString();
    }
}
