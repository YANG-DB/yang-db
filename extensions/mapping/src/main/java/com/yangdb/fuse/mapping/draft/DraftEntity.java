package com.yangdb.fuse.mapping.draft;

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

import com.yangdb.fuse.mapping.api.Confidence;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An entity type of the draft, and where it lives. */
public class DraftEntity {
    public enum Kind {
        /** YANG-DB's own layout: an index of entity documents with type and id ({@code mapping: Index}) */
        INDEX,
        /** YANG-DB's own layout: a nested object of another entity's documents ({@code partition: nested}) */
        NESTED,
        /** one entity per document of an existing index ({@code mapping: Event}) */
        EVENT,
        /** no documents of its own: the values of key fields ({@code mapping: Derived}) */
        DERIVED
    }

    public String type;
    public Kind kind;
    /** the indices (or, for a time partition, the partition values); empty for a derived entity */
    public List<String> indices = new ArrayList<>();
    public Partition partition = Partition.STATIC;
    /** an Event entity's id field; "id" for YANG-DB's layout */
    public String idField;
    /** property name -> where its value is read */
    public Map<String, PropertyRef> properties = new LinkedHashMap<>();
    /** for a nested entity: the entity whose documents hold it, and the nested field */
    public String nestedIn;
    public String nestedField;
    /** for a derived entity: the key fields it comes from, as index.field */
    public List<String> sources = new ArrayList<>();
    public Confidence confidence = Confidence.HIGH;
    public String reason;

    public DraftEntity(String type, Kind kind) {
        this.type = type;
        this.kind = kind;
    }

    public DraftEntity property(String name, String field, String type) {
        properties.put(name, new PropertyRef(field, type));
        return this;
    }
}
