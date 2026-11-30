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
import java.util.Objects;

/** A relationship type of the draft, and where it lives. */
public class DraftRelation {
    public enum Kind {
        /** YANG-DB's own layout: relationship documents with entityA / entityB / direction */
        INDEX,
        /** YANG-DB's own layout: an entity nested in another */
        NESTED,
        /** stored once, as a field of the source entity's documents ({@code mapping: Field}) */
        FIELD
    }

    public String type;
    public Kind kind;
    public List<Pair> pairs = new ArrayList<>();
    /** the relationship's indices (or partition values); for a Field relationship, the source's index */
    public List<String> indices = new ArrayList<>();
    public Partition partition = Partition.STATIC;
    /** Field: the field of the source document that holds the target's id */
    public String targetIdField;
    /** the far end's properties stored with the relationship: property -> field (and sides, for YANG-DB's layout) */
    public Map<String, RedundantRef> redundant = new LinkedHashMap<>();
    /** the relationship's own properties: property -> field */
    public Map<String, PropertyRef> properties = new LinkedHashMap<>();
    public boolean symmetric;
    public Confidence confidence = Confidence.HIGH;
    public String reason;

    public DraftRelation(String type, Kind kind) {
        this.type = type;
        this.kind = kind;
    }

    public static class Pair {
        public final String a;
        public final String b;

        public Pair(String a, String b) {
            this.a = a;
            this.b = b;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Pair && ((Pair) o).a.equals(a) && ((Pair) o).b.equals(b);
        }

        @Override
        public int hashCode() {
            return Objects.hash(a, b);
        }

        @Override
        public String toString() {
            return a + "->" + b;
        }
    }

    public static class RedundantRef {
        public String field;
        public String type;
        /** entityA, entityB (YANG-DB's layout), or entityB (a Field relationship: the target) */
        public List<String> sides = new ArrayList<>();

        public RedundantRef(String field, String type, List<String> sides) {
            this.field = field;
            this.type = type;
            this.sides.addAll(sides);
        }
    }
}
