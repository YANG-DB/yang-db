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
 *       matched. The vertex id is the document {@code _id}.</li>
 *   <li>{@code "Derived"} (entity): no documents of its own. It exists only as the end of a {@code Field}
 *       relationship, its id read from the relationship's {@code targetIdField}, its properties from the
 *       relationship's {@code entityB} redundant fields.</li>
 *   <li>{@code "Field"} (relation): stored in the document of its source entity (the ontology pair's {@code eTypeA}),
 *       once; the target id is in {@code targetIdField}. Usable from both ends.</li>
 * </ul>
 * None of them creates templates or indices: the index is the user's.
 */
public final class EventMappings {
    public static final String EVENT = "event";
    public static final String DERIVED = "derived";
    public static final String FIELD = "field";
    public static final String ID_FIELD = "idField";
    public static final String TARGET_ID_FIELD = "targetIdField";

    private EventMappings() {
    }

    public static boolean isEvent(Entity entity) {
        return EVENT.equalsIgnoreCase(entity.getMapping());
    }

    public static boolean isDerived(Entity entity) {
        return DERIVED.equalsIgnoreCase(entity.getMapping());
    }

    public static boolean isField(Relation relation) {
        return FIELD.equalsIgnoreCase(relation.getMapping());
    }

    /** mapped onto an index that already exists: no template, no index creation */
    public static boolean isExisting(Entity entity) {
        return isEvent(entity) || isDerived(entity);
    }

    public static boolean isExisting(Relation relation) {
        return isField(relation);
    }

    public static String idField(Entity entity) {
        return required(entity.getAdditionalProperties(), ID_FIELD, "entity " + entity.getType());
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
