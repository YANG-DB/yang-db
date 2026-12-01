package com.yangdb.fuse.mapping.spi;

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

/** A field of an index's mapping: its OpenSearch type, and the nested object it sits in, if any. */
public class FieldInfo {
    public final String path;
    /** keyword, text, long, date, geo_point, nested, object, … */
    public final String type;
    /** the path of the nested object that holds it, or null */
    public final String nestedIn;
    /** false when the mapping says {@code doc_values: false}: no aggregations, sorting or scripts on it */
    public boolean docValues = true;

    public FieldInfo(String path, String type, String nestedIn) {
        this.path = path;
        this.type = type;
        this.nestedIn = nestedIn;
    }

    public boolean isKeyword() {
        return "keyword".equals(type);
    }

    public boolean isNested() {
        return "nested".equals(type);
    }

    /** a field aggregations can be asked about: keyword, numbers, dates, booleans, outside nested objects */
    public FieldInfo withoutDocValues() {
        this.docValues = false;
        return this;
    }

    public boolean isAggregatable() {
        if (nestedIn != null || !docValues) return false;
        switch (type) {
            case "keyword": case "long": case "integer": case "short": case "byte": case "double": case "float":
            case "half_float": case "scaled_float": case "date": case "date_nanos": case "boolean": case "ip":
                return true;
            default:
                return false;
        }
    }

    /** the ontology type of a property read from this field */
    public String ontologyType() {
        switch (type) {
            case "long": return "long";
            case "integer": case "short": case "byte": return "int";
            case "double": case "scaled_float": return "double";
            case "float": case "half_float": return "float";
            case "date": case "date_nanos": return "date";
            case "geo_point": return "geo";
            case "text": return "text";
            default: return "string";
        }
    }

    @Override
    public String toString() {
        return path + ":" + type + (nestedIn != null ? " (in " + nestedIn + ")" : "");
    }
}
